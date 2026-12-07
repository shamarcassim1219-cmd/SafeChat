package com.shamar.safechat.call

import com.shamar.safechat.App
import com.shamar.safechat.Db
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Group voice / video calls: every phone connects to every other phone (mesh, up to 8 people).
 * Signals go through the server encrypted end-to-end, like 1:1 calls.
 *  gring  -> "join the call" invitation to every member
 *  join   -> "I'm in" to every member; for each pair the smaller username sends the offer
 *  hi     -> reply to join when the other one must send the offer
 *  offer / answer / ice / leave / cam
 */
object GroupCall {
    const val MAX = 8
    enum class Phase { RINGING_IN, IN_CALL, ENDED }

    data class Member(val user: String, val name: String, val avatar: String?, val connected: Boolean = false, val cam: Boolean = false)
    data class State(
        val id: String, val peer: String, val name: String, val video: Boolean, val phase: Phase,
        val caller: String, val members: Map<String, Member> = emptyMap(), val startedAt: Long = 0,
        val muted: Boolean = false, val speaker: Boolean = false, val camOn: Boolean = video, val endReason: String = "",
    )

    val state = MutableStateFlow<State?>(null)
    val localVideo = MutableStateFlow<VideoTrack?>(null)
    val remoteVideos = MutableStateFlow<Map<String, VideoTrack>>(emptyMap())

    private class Peer(val pc: PeerConnection) {
        val pendingIce = mutableListOf<IceCandidate>()
        @Volatile var remoteSet = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: App
    private val peers = ConcurrentHashMap<String, Peer>()
    private var audio: AudioRouter? = null
    private var factory: PeerConnectionFactory? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var texHelper: SurfaceTextureHelper? = null
    private var ice: List<PeerConnection.IceServer> = emptyList()
    private var ringJob: Job? = null
    private var aloneJob: Job? = null

    private fun me() = app.prefs.username ?: ""
    fun active() = state.value?.let { it.phase != Phase.ENDED } == true
    private fun update(f: (State) -> State) { state.value?.let { state.value = f(it) } }
    private fun member(u: String) = app.db.getContact(u).let { Member(u, it?.name ?: u, it?.avatar) }

    // ================= public =================

    fun start(app: App, peer: String, video: Boolean) {
        this.app = app
        if (active() || CallManager.busy()) return
        val g = app.db.getGroup(peer.removePrefix("g:")) ?: return
        val id = UUID.randomUUID().toString()
        state.value = State(id, peer, g.name, video, Phase.IN_CALL, caller = me(), startedAt = System.currentTimeMillis())
        audio = AudioRouter(app).also { it.start(video) }
        update { it.copy(speaker = audio?.route == AudioRouter.Route.SPEAKER) }
        CallService.start(app, video, incoming = false)
        scope.launch {
            try {
                setupLocal(video)
                val others = g.members.filter { it != me() }.take(MAX * 4)
                for (u in others) send(u, "gring") { put("video", video).put("name", g.name) }
            } catch (e: Exception) { end("Call failed") }
        }
        aloneJob = scope.launch { delay(60_000); if (state.value?.members?.isEmpty() == true) { end("No answer") } }
    }

    fun accept() {
        val s = state.value ?: return
        if (s.phase != Phase.RINGING_IN) return
        ringJob?.cancel()
        audio?.stopRinging(); audio?.start(s.video)
        CallNotifications.cancelIncoming(app)
        update { it.copy(phase = Phase.IN_CALL, startedAt = System.currentTimeMillis(), speaker = audio?.route == AudioRouter.Route.SPEAKER) }
        CallService.start(app, s.video, incoming = false)
        scope.launch {
            try {
                setupLocal(s.video)
                val g = app.db.getGroup(s.peer.removePrefix("g:")) ?: return@launch end("Call failed")
                for (u in g.members) if (u != me()) send(u, "join")
            } catch (e: Exception) { end("Call failed") }
        }
    }

    fun decline() {
        val s = state.value ?: return
        if (s.phase == Phase.RINGING_IN) { logCall(false, s.video, "declined"); end("Declined") }
    }

    fun hangup() {
        val s = state.value ?: return
        if (s.phase == Phase.RINGING_IN) return decline()
        for (u in peers.keys) send(u, "leave")
        end("Call ended")
    }

    fun toggleMute() { val m = !(state.value?.muted ?: false); audioTrack?.setEnabled(!m); update { it.copy(muted = m) } }
    fun toggleSpeaker() { audio?.toggleSpeaker(); update { it.copy(speaker = audio?.route == AudioRouter.Route.SPEAKER) } }
    fun flipCamera() { capturer?.switchCamera(null) }
    fun toggleCamera() {
        val on = !(state.value?.camOn ?: false)
        if (on && videoTrack == null) { factory?.let { startCamera(it) }; renegotiateAll() }
        videoTrack?.setEnabled(on)
        if (on) capturer?.startCapture(960, 540, 24) else capturer?.stopCapture()
        update { it.copy(camOn = on) }
        for (u in peers.keys) send(u, "cam") { put("on", on) }
    }

    // ================= signals in =================

    fun onSignal(app: App, g: Db.Group, from: String, j: JSONObject) {
        this.app = app
        val type = j.optString("type"); val id = j.optString("callId")
        val s = state.value
        if (type == "gring") {
            if (active() || CallManager.busy()) return
            val video = j.optBoolean("video")
            state.value = State(id, g.peer, g.name, video, Phase.RINGING_IN, caller = from)
            audio = AudioRouter(app).also { it.startRinging() }
            CallNotifications.showIncoming(app, CallManager.State(id, g.peer, g.name, null, video, outgoing = false, phase = CallManager.Phase.RINGING_IN))
            ringJob = scope.launch {
                delay(45_000)
                if (state.value?.phase == Phase.RINGING_IN) { logCall(false, video, "missed"); end("Missed call") }
            }
            return
        }
        if (s == null || s.id != id || s.peer != g.peer) return
        if (s.phase == Phase.RINGING_IN) {
            // someone left before I answered: nothing to do; joins are collected when I accept
            return
        }
        when (type) {
            "join", "hi" -> if (!peers.containsKey(from) && peers.size < MAX - 1) {
                if (me() < from) scope.launch { offerTo(from) } else if (type == "join") send(from, "hi")
                addMember(from, false)
            }
            "offer" -> scope.launch {
                runCatching {
                    val p = peers[from] ?: newPeer(from)
                    setRemote(p, SessionDescription.Type.OFFER, j.getString("sdp"))
                    val answer = createSdp(p.pc, offer = false)
                    send(from, "answer") { put("sdp", answer.description) }
                    addMember(from, false)
                }
            }
            "answer" -> scope.launch { peers[from]?.let { runCatching { setRemote(it, SessionDescription.Type.ANSWER, j.getString("sdp")) } } }
            "ice" -> {
                val c = j.getJSONObject("c")
                val cand = IceCandidate(c.optString("mid"), c.optInt("idx"), c.getString("sdp"))
                val p = peers[from] ?: return
                synchronized(p.pendingIce) { if (p.remoteSet) p.pc.addIceCandidate(cand) else p.pendingIce.add(cand) }
            }
            "cam" -> update { st -> st.copy(members = st.members[from]?.let { st.members + (from to it.copy(cam = j.optBoolean("on"))) } ?: st.members) }
            "leave" -> dropPeer(from)
        }
    }

    // ================= mesh =================

    private fun send(to: String, type: String, extra: JSONObject.() -> Unit = {}) {
        val s = state.value ?: return
        val payload = JSONObject().put("type", type).put("callId", s.id).apply(extra)
        scope.launch {
            repeat(10) {
                if (app.repo.sendGroupSignal(s.peer, to, JSONObject(payload.toString()))) return@launch
                delay(1000)
            }
        }
    }

    private fun addMember(u: String, connected: Boolean) {
        aloneJob?.cancel()
        update { st -> st.copy(members = st.members + (u to (st.members[u] ?: member(u)).copy(connected = connected || st.members[u]?.connected == true))) }
    }

    private suspend fun setupLocal(video: Boolean) {
        val f = CallManager.sharedFactory(app); factory = f
        ice = CallManager.sharedIce(app)
        audioSource = f.createAudioSource(MediaConstraints())
        audioTrack = f.createAudioTrack("gaudio", audioSource)
        if (video) startCamera(f)
    }

    private fun startCamera(f: PeerConnectionFactory) {
        val en = Camera2Enumerator(app)
        val name = en.deviceNames.firstOrNull { en.isFrontFacing(it) } ?: en.deviceNames.firstOrNull() ?: return
        val cap = en.createCapturer(name, null) ?: return
        texHelper = SurfaceTextureHelper.create("gcapture", CallManager.egl!!.eglBaseContext)
        videoSource = f.createVideoSource(false)
        cap.initialize(texHelper, app, videoSource!!.capturerObserver)
        cap.startCapture(960, 540, 24) // smaller than 1:1 calls: several uploads at once
        capturer = cap
        videoTrack = f.createVideoTrack("gvideo", videoSource).also { localVideo.value = it }
    }

    private fun newPeer(u: String): Peer {
        val cfg = PeerConnection.RTCConfiguration(ice).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            if (app.prefs.relayCalls) iceTransportsType = PeerConnection.IceTransportsType.RELAY
        }
        val pc = factory!!.createPeerConnection(cfg, observer(u)) ?: throw IllegalStateException("no peer connection")
        audioTrack?.let { pc.addTrack(it, listOf("g_$u")) }
        videoTrack?.let { pc.addTrack(it, listOf("g_$u")) }
        return Peer(pc).also { peers[u] = it }
    }

    private suspend fun offerTo(u: String) {
        runCatching {
            val p = peers[u] ?: newPeer(u)
            val offer = createSdp(p.pc, offer = true)
            send(u, "offer") { put("sdp", offer.description) }
        }
    }

    /** camera switched on later: new offers to everyone */
    private fun renegotiateAll() {
        for ((u, p) in peers) {
            videoTrack?.let { t -> if (p.pc.senders.none { it.track()?.id() == t.id() }) p.pc.addTrack(t, listOf("g_$u")) }
            scope.launch { runCatching { val o = createSdp(p.pc, true); send(u, "offer") { put("sdp", o.description) } } }
        }
    }

    private fun dropPeer(u: String) {
        peers.remove(u)?.pc?.let { runCatching { it.close() } }
        remoteVideos.value = remoteVideos.value - u
        update { st -> st.copy(members = st.members - u) }
        val s = state.value ?: return
        if (s.phase == Phase.IN_CALL && peers.isEmpty() && s.members.isEmpty())
            aloneJob = scope.launch { delay(20_000); if (state.value?.members?.isEmpty() == true) end("Call ended") }
    }

    private fun observer(u: String) = object : PeerConnection.Observer {
        override fun onIceCandidate(c: IceCandidate) {
            send(u, "ice") { put("c", JSONObject().put("mid", c.sdpMid).put("idx", c.sdpMLineIndex).put("sdp", c.sdp)) }
        }
        override fun onIceConnectionChange(st: PeerConnection.IceConnectionState) {
            when (st) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> addMember(u, true)
                PeerConnection.IceConnectionState.FAILED -> if (me() < u) scope.launch {
                    peers[u]?.pc?.let { pc -> runCatching { pc.restartIce(); val o = createSdp(pc, true); send(u, "offer") { put("sdp", o.description) } } }
                }
                PeerConnection.IceConnectionState.CLOSED -> dropPeer(u)
                else -> {}
            }
        }
        override fun onTrack(t: RtpTransceiver) {
            (t.receiver.track() as? VideoTrack)?.let { v -> remoteVideos.value = remoteVideos.value + (u to v) }
        }
        override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
        override fun onIceConnectionReceivingChange(b: Boolean) {}
        override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
        override fun onAddStream(s: MediaStream?) {}
        override fun onRemoveStream(s: MediaStream?) {}
        override fun onDataChannel(d: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
    }

    private suspend fun createSdp(pc: PeerConnection, offer: Boolean): SessionDescription {
        val mc = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        val d = suspendCancellableCoroutine<SessionDescription> { cont ->
            val obs = object : SdpObserver {
                override fun onCreateSuccess(d: SessionDescription) { cont.resume(d) }
                override fun onCreateFailure(e: String?) { cont.resumeWithException(IllegalStateException(e)) }
                override fun onSetSuccess() {}
                override fun onSetFailure(e: String?) {}
            }
            if (offer) pc.createOffer(obs, mc) else pc.createAnswer(obs, mc)
        }
        setDesc(pc, true, d)
        return d
    }

    private suspend fun setRemote(p: Peer, type: SessionDescription.Type, sdp: String) {
        setDesc(p.pc, false, SessionDescription(type, sdp))
        synchronized(p.pendingIce) { p.remoteSet = true; p.pendingIce.forEach { p.pc.addIceCandidate(it) }; p.pendingIce.clear() }
    }

    private suspend fun setDesc(pc: PeerConnection, local: Boolean, d: SessionDescription) = suspendCancellableCoroutine<Unit> { cont ->
        val obs = object : SdpObserver {
            override fun onCreateSuccess(d: SessionDescription?) {}
            override fun onCreateFailure(e: String?) {}
            override fun onSetSuccess() { cont.resume(Unit) }
            override fun onSetFailure(e: String?) { cont.resumeWithException(IllegalStateException(e)) }
        }
        if (local) pc.setLocalDescription(obs, d) else pc.setRemoteDescription(obs, d)
    }

    private fun logCall(out: Boolean, video: Boolean, result: String) {
        val s = state.value ?: return
        app.db.insertCall(Db.Call(s.id, s.peer, out, video, System.currentTimeMillis(), 0, result)); app.repo.bump()
    }

    @Synchronized private fun end(reason: String) {
        val s = state.value ?: return
        if (s.phase == Phase.ENDED) return
        ringJob?.cancel(); aloneJob?.cancel()
        if (s.startedAt > 0 && s.phase == Phase.IN_CALL)
            runCatching { app.db.insertCall(Db.Call(s.id, s.peer, s.caller == me(), s.video, s.startedAt, (System.currentTimeMillis() - s.startedAt) / 1000, "answered")) }
        state.value = s.copy(phase = Phase.ENDED, endReason = reason)
        CallNotifications.cancelIncoming(app)
        CallService.stop(app)
        audio?.stopRinging(); audio?.stop(); audio = null
        for (p in peers.values) runCatching { p.pc.close() }
        peers.clear()
        runCatching { capturer?.stopCapture() }; capturer?.dispose(); capturer = null
        videoSource?.dispose(); videoSource = null; texHelper?.dispose(); texHelper = null
        audioSource?.dispose(); audioSource = null
        audioTrack = null; videoTrack = null
        localVideo.value = null; remoteVideos.value = emptyMap()
        app.repo.bump()
        scope.launch { delay(1500); if (state.value?.phase == Phase.ENDED) state.value = null }
    }

    @Suppress("unused") private fun membersJson(s: State) = JSONArray(s.members.keys.toList())
}
