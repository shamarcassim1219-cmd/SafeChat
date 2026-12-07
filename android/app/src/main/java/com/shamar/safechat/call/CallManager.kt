package com.shamar.safechat.call

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.shamar.safechat.App
import com.shamar.safechat.Db
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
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
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One call at a time, peer-to-peer WebRTC (DTLS-SRTP encrypted end to end; the TURN relay only
 * forwards encrypted packets). Signalling (offer/answer/ICE) is sent through the chat server,
 * encrypted and signed like messages.
 *
 * Stability: ICE keeps gathering candidates on every network (Wi-Fi <-> mobile data). When the
 * connection drops or the phone switches network, the caller does an ICE restart and the call
 * continues ("Reconnecting…" on screen) instead of hanging up.
 */
object CallManager {
    enum class Phase { OUTGOING, RINGING_IN, CONNECTING, CONNECTED, RECONNECTING, ENDED }

    data class State(
        val id: String, val peer: String, val name: String, val avatar: String?, val video: Boolean, val outgoing: Boolean,
        val phase: Phase, val ringing: Boolean = false, val connectedAt: Long = 0, val muted: Boolean = false,
        val speaker: Boolean = false, val camOn: Boolean = video, val remoteCam: Boolean = video,
        val quality: Int = 3, val endReason: String = "",
    )

    val state = MutableStateFlow<State?>(null)

    /** a second call while I'm on a call (call waiting) */
    data class Waiting(val from: String, val id: String, val video: Boolean, val name: String, val offer: JSONObject)
    val waiting = MutableStateFlow<Waiting?>(null)
    private var waitJob: Job? = null

    /** sharing my screen instead of the camera */
    val sharing = MutableStateFlow(false)
    private var videoSender: org.webrtc.RtpSender? = null
    private var screenCap: org.webrtc.ScreenCapturerAndroid? = null
    private var screenSource: VideoSource? = null
    private var screenTrack: VideoTrack? = null
    private var screenHelper: SurfaceTextureHelper? = null
    @Volatile private var pendingScreen: android.content.Intent? = null
    val localVideo = MutableStateFlow<VideoTrack?>(null)
    val remoteVideo = MutableStateFlow<VideoTrack?>(null)
    var egl: EglBase? = null; private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: App
    private var audio: AudioRouter? = null
    private var factory: PeerConnectionFactory? = null
    private var pc: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var texHelper: SurfaceTextureHelper? = null
    private var pendingOffer: JSONObject? = null
    private val pendingIce = mutableListOf<IceCandidate>()
    @Volatile private var remoteSet = false
    private var ringJob: Job? = null
    private var reconnectJob: Job? = null
    private var statsJob: Job? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var lastNetwork: Network? = null
    private var declinedByMe = false
    private var lastLost = 0L; private var lastRecv = 0L

    private fun update(f: (State) -> State) { state.value?.let { state.value = f(it) } }
    private fun active() = state.value?.let { it.phase != Phase.ENDED } == true

    // shared with group calls
    internal fun sharedFactory(app: App): PeerConnectionFactory { this.app = app; ensureFactory(); return factory!! }
    internal suspend fun sharedIce(app: App): List<PeerConnection.IceServer> { this.app = app; return iceServers() }
    fun busy() = active()

    // ================= public API =================

    fun startCall(app: App, peer: String, video: Boolean) {
        this.app = app
        if (active()) return
        val c = app.db.getContact(peer)
        state.value = State(UUID.randomUUID().toString(), peer, c?.name ?: peer, c?.avatar, video, outgoing = true, phase = Phase.OUTGOING)
        declinedByMe = false
        audio = AudioRouter(app).also { it.start(video) }
        update { it.copy(speaker = audio?.route == AudioRouter.Route.SPEAKER) }
        CallService.start(app, video, incoming = false)
        watchNetwork()
        scope.launch {
            try {
                setupPeer(video)
                val offer = createSdp(offer = true)
                signal("offer") { put("sdp", offer.description).put("video", video) }
                ringJob = scope.launch { delay(45_000); if (state.value?.phase == Phase.OUTGOING) { signal("end"); end("No answer", "no answer") } }
            } catch (e: Exception) { end("Call failed", "failed") }
        }
    }

    fun accept() {
        val s = state.value ?: return
        val offer = pendingOffer ?: return
        if (s.phase != Phase.RINGING_IN) return
        ringJob?.cancel()
        audio?.stopRinging()
        audio?.start(s.video)
        update { it.copy(phase = Phase.CONNECTING, speaker = audio?.route == AudioRouter.Route.SPEAKER) }
        CallNotifications.cancelIncoming(app)
        CallService.start(app, s.video, incoming = false)
        watchNetwork()
        scope.launch {
            try {
                setupPeer(s.video)
                setRemote(SessionDescription.Type.OFFER, offer.getString("sdp"))
                val answer = createSdp(offer = false)
                signal("answer") { put("sdp", answer.description) }
            } catch (e: Exception) { end("Call failed", "failed") }
        }
    }

    fun decline() {
        val s = state.value ?: return
        if (s.phase == Phase.RINGING_IN) { declinedByMe = true; signal("reject"); end("Declined", "declined") } else hangup()
    }

    fun hangup() {
        if (!active()) return
        signal("end")
        val s = state.value!!
        end("Call ended", if (s.connectedAt > 0) "answered" else if (s.outgoing) "cancelled" else "missed")
    }

    fun toggleMute() { val m = !(state.value?.muted ?: false); audioTrack?.setEnabled(!m); update { it.copy(muted = m) } }

    fun toggleSpeaker() { audio?.toggleSpeaker(); update { it.copy(speaker = audio?.route == AudioRouter.Route.SPEAKER) } }

    fun toggleCamera() {
        val s = state.value ?: return
        if (!s.video) return
        val on = !s.camOn
        videoTrack?.setEnabled(on)
        if (on) runCatching { capturer?.startCapture(1280, 720, 30) } else runCatching { capturer?.stopCapture() }
        update { it.copy(camOn = on) }
        signal("cam") { put("on", on) }
    }

    fun flipCamera() { capturer?.switchCamera(null) }

    fun declineWaiting() {
        val w = waiting.value ?: return
        waiting.value = null; waitJob?.cancel()
        scope.launch { app.repo.sendSignal(w.from, JSONObject().put("type", "reject").put("callId", w.id)) }
        logCall(Db.Call(w.id, w.from, false, w.video, System.currentTimeMillis(), 0, "declined"))
    }

    /** hang up this call and pick up the waiting one */
    fun acceptWaiting() {
        val w = waiting.value ?: return
        waiting.value = null; waitJob?.cancel()
        hangup()
        scope.launch {
            delay(1500) // let the old call finish cleaning up
            incoming(w.from, w.id, w.offer)
            delay(200)
            accept()
        }
    }

    // ---------------- screen sharing (video calls) ----------------

    /** step 1: the user allowed screen capture; the call service must run as "media projection" first */
    fun requestScreen(app: App, data: android.content.Intent) {
        this.app = app
        if (state.value?.video != true || pc == null) return
        pendingScreen = data
        CallService.start(app, true, incoming = false, screen = true)
    }

    /** step 2: called by CallService once it is in the foreground */
    internal fun onScreenServiceReady() {
        val data = pendingScreen ?: return
        pendingScreen = null
        scope.launch(Dispatchers.Main) { runCatching { startScreen(data) }.onFailure { stopScreen() } }
    }

    private fun startScreen(data: android.content.Intent) {
        val f = factory ?: return
        val p = pc ?: return
        val cap = org.webrtc.ScreenCapturerAndroid(data, object : android.media.projection.MediaProjection.Callback() {
            override fun onStop() { scope.launch(Dispatchers.Main) { stopScreen() } }
        })
        screenHelper = SurfaceTextureHelper.create("screen", egl!!.eglBaseContext)
        screenSource = f.createVideoSource(true)
        cap.initialize(screenHelper, app, screenSource!!.capturerObserver)
        val dm = app.resources.displayMetrics
        cap.startCapture(dm.widthPixels / 2, dm.heightPixels / 2, 15)
        screenCap = cap
        screenTrack = f.createVideoTrack("screen0", screenSource)
        val sender = videoSender ?: p.senders.firstOrNull { it.track()?.kind() == "video" }
        sender?.setTrack(screenTrack, false)
        localVideo.value = screenTrack
        sharing.value = true
        signal("cam") { put("on", true) }
    }

    fun stopScreen() {
        if (!sharing.value && screenCap == null) return
        runCatching { screenCap?.stopCapture() }; screenCap?.dispose(); screenCap = null
        val sender = videoSender ?: pc?.senders?.firstOrNull { it.track()?.kind() == "video" }
        runCatching { sender?.setTrack(videoTrack, false) }
        screenTrack = null; screenSource?.dispose(); screenSource = null
        screenHelper?.dispose(); screenHelper = null
        if (videoTrack != null) localVideo.value = videoTrack
        sharing.value = false
        val camOn = state.value?.camOn == true
        signal("cam") { put("on", camOn) }
    }

    // ================= signalling in =================

    fun onSignal(app: App, from: String, j: JSONObject) {
        this.app = app
        val type = j.optString("type"); val id = j.optString("callId")
        val s = state.value
        if (type == "end" && waiting.value?.id == id && waiting.value?.from == from) {
            val w = waiting.value!!
            waiting.value = null; waitJob?.cancel()
            logCall(Db.Call(w.id, w.from, false, w.video, System.currentTimeMillis(), 0, "missed"))
            app.notifier.message(w.from, w.name, if (w.video) "Missed video call" else "Missed voice call")
            return
        }
        if (type == "offer" && !j.optBoolean("restart")) {
            if (s != null && s.id != id && active() && waiting.value == null && s.phase != Phase.RINGING_IN && !GroupCall.active()) {
                // call waiting: beep, show "End & accept" / "Decline"
                val c = app.db.getContact(from)
                waiting.value = Waiting(from, id, j.optBoolean("video"), c?.name ?: from, j)
                runCatching { android.media.ToneGenerator(android.media.AudioManager.STREAM_VOICE_CALL, 70).startTone(android.media.ToneGenerator.TONE_SUP_CALL_WAITING, 1600) }
                scope.launch { app.repo.sendSignal(from, JSONObject().put("type", "ringing").put("callId", id)) }
                waitJob = scope.launch {
                    delay(45_000)
                    if (waiting.value?.id == id) {
                        waiting.value = null
                        app.repo.sendSignal(from, JSONObject().put("type", "busy").put("callId", id))
                        logCall(Db.Call(id, from, false, j.optBoolean("video"), System.currentTimeMillis(), 0, "missed"))
                    }
                }
                return
            }
            if ((s != null && s.id != id && active()) || GroupCall.active()) { // already in a call
                scope.launch { app.repo.sendSignal(from, JSONObject().put("type", "busy").put("callId", id)) }
                logCall(Db.Call(id, from, false, j.optBoolean("video"), System.currentTimeMillis(), 0, "missed"))
                return
            }
            if (s?.id == id) return
            incoming(from, id, j)
            return
        }
        if (s == null || s.id != id || s.peer != from) return
        when (type) {
            "ringing" -> update { it.copy(ringing = true) }.also { audio?.startRingback() }
            "answer" -> scope.launch {
                ringJob?.cancel(); audio?.stopRingback()
                runCatching { setRemote(SessionDescription.Type.ANSWER, j.getString("sdp")) }
                if (state.value?.phase == Phase.OUTGOING) update { it.copy(phase = Phase.CONNECTING) }
            }
            "offer" -> scope.launch { // ICE restart from the caller
                runCatching {
                    setRemote(SessionDescription.Type.OFFER, j.getString("sdp"))
                    val answer = createSdp(offer = false)
                    signal("answer") { put("sdp", answer.description) }
                }
            }
            "ice" -> {
                val c = j.getJSONObject("c")
                val cand = IceCandidate(c.optString("mid"), c.optInt("idx"), c.getString("sdp"))
                synchronized(pendingIce) { if (remoteSet && pc != null) pc?.addIceCandidate(cand) else pendingIce.add(cand) }
            }
            "restart" -> if (s.outgoing) restartIce()
            "cam" -> update { it.copy(remoteCam = j.optBoolean("on")) }
            "reject" -> end("Declined", "declined")
            "busy" -> end("Busy on another call", "busy")
            "end" -> end("Call ended", if (s.connectedAt > 0) "answered" else if (s.outgoing) "no answer" else "missed")
        }
    }

    /** the other phone has no connection right now */
    fun onPeerOffline(app: App, to: String) {
        val s = state.value ?: return
        if (s.peer != to || !s.outgoing || s.phase != Phase.OUTGOING) return
        app.repo.sendMissedCall(to, s.video)
        end("Unavailable", "unavailable")
    }

    private fun incoming(from: String, id: String, j: JSONObject) {
        val c = app.db.getContact(from)
        pendingOffer = j
        declinedByMe = false
        val video = j.optBoolean("video")
        state.value = State(id, from, c?.name ?: from, c?.avatar, video, outgoing = false, phase = Phase.RINGING_IN)
        audio = AudioRouter(app).also { it.startRinging() }
        CallNotifications.showIncoming(app, state.value!!)
        scope.launch { app.repo.sendSignal(from, JSONObject().put("type", "ringing").put("callId", id)) }
        ringJob = scope.launch { delay(45_000); if (state.value?.phase == Phase.RINGING_IN) end("Missed call", "missed") }
    }

    // ================= WebRTC =================

    private fun signal(type: String, extra: JSONObject.() -> Unit = {}) {
        val s = state.value ?: return
        val payload = JSONObject().put("type", type).put("callId", s.id).apply(extra)
        scope.launch {
            repeat(15) { // the chat socket may be reconnecting after a network change
                if (app.repo.sendSignal(s.peer, JSONObject(payload.toString()))) return@launch
                delay(1000)
            }
        }
    }

    private fun ensureFactory() {
        if (factory != null) return
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
        val e = EglBase.create(); egl = e
        val adm = JavaAudioDeviceModule.builder(app)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext))
            .createPeerConnectionFactory()
    }

    private suspend fun iceServers(): List<PeerConnection.IceServer> {
        val list = mutableListOf<PeerConnection.IceServer>()
        try {
            val arr = app.api.turn().getJSONArray("iceServers")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val urls = o.getJSONArray("urls").let { a -> (0 until a.length()).map { a.getString(it) } }
                val b = PeerConnection.IceServer.builder(urls)
                if (o.has("username")) b.setUsername(o.getString("username")).setPassword(o.getString("credential"))
                list.add(b.createIceServer())
            }
        } catch (_: Exception) {}
        if (list.isEmpty()) list.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        return list
    }

    private suspend fun setupPeer(video: Boolean) {
        ensureFactory()
        val f = factory!!
        val cfg = PeerConnection.RTCConfiguration(iceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            iceCandidatePoolSize = 2
            if (app.prefs.relayCalls) iceTransportsType = PeerConnection.IceTransportsType.RELAY
        }
        remoteSet = false
        synchronized(pendingIce) { pendingIce.clear() }
        pc = f.createPeerConnection(cfg, observer) ?: throw IllegalStateException("no peer connection")
        audioSource = f.createAudioSource(MediaConstraints())
        audioTrack = f.createAudioTrack("audio0", audioSource).also { pc!!.addTrack(it, listOf("s0")) }
        if (video) startCamera(f)
    }

    private fun startCamera(f: PeerConnectionFactory) {
        val en = Camera2Enumerator(app)
        val name = en.deviceNames.firstOrNull { en.isFrontFacing(it) } ?: en.deviceNames.firstOrNull() ?: return
        val cap = en.createCapturer(name, null) ?: return
        texHelper = SurfaceTextureHelper.create("capture", egl!!.eglBaseContext)
        videoSource = f.createVideoSource(false)
        cap.initialize(texHelper, app, videoSource!!.capturerObserver)
        cap.startCapture(1280, 720, 30)
        capturer = cap
        videoTrack = f.createVideoTrack("video0", videoSource).also {
            videoSender = pc!!.addTrack(it, listOf("s0"))
            localVideo.value = it
        }
    }

    private suspend fun createSdp(offer: Boolean): SessionDescription {
        val p = pc ?: throw IllegalStateException()
        val video = state.value?.video == true
        val mc = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", video.toString()))
        }
        val sdp = suspendCancellableCoroutine<SessionDescription> { cont ->
            val obs = object : SdpObserver {
                override fun onCreateSuccess(d: SessionDescription) { cont.resume(d) }
                override fun onCreateFailure(e: String?) { cont.resumeWithException(IllegalStateException(e)) }
                override fun onSetSuccess() {}
                override fun onSetFailure(e: String?) {}
            }
            if (offer) p.createOffer(obs, mc) else p.createAnswer(obs, mc)
        }
        setDesc(local = true, sdp)
        return sdp
    }

    private suspend fun setRemote(type: SessionDescription.Type, sdp: String) {
        setDesc(local = false, SessionDescription(type, sdp))
        synchronized(pendingIce) {
            remoteSet = true
            pendingIce.forEach { pc?.addIceCandidate(it) }
            pendingIce.clear()
        }
    }

    private suspend fun setDesc(local: Boolean, d: SessionDescription) = suspendCancellableCoroutine<Unit> { cont ->
        val obs = object : SdpObserver {
            override fun onCreateSuccess(d: SessionDescription?) {}
            override fun onCreateFailure(e: String?) {}
            override fun onSetSuccess() { cont.resume(Unit) }
            override fun onSetFailure(e: String?) { cont.resumeWithException(IllegalStateException(e)) }
        }
        if (local) pc?.setLocalDescription(obs, d) else pc?.setRemoteDescription(obs, d)
    }

    private val observer = object : PeerConnection.Observer {
        override fun onIceCandidate(c: IceCandidate) {
            signal("ice") { put("c", JSONObject().put("mid", c.sdpMid).put("idx", c.sdpMLineIndex).put("sdp", c.sdp)) }
        }
        override fun onIceConnectionChange(st: PeerConnection.IceConnectionState) {
            when (st) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> {
                    reconnectJob?.cancel()
                    audio?.stopRingback()
                    update { it.copy(phase = Phase.CONNECTED, connectedAt = if (it.connectedAt > 0) it.connectedAt else System.currentTimeMillis()) }
                    if (statsJob?.isActive != true) statsJob = scope.launch { watchQuality() }
                    CallService.update(app)
                }
                PeerConnection.IceConnectionState.DISCONNECTED -> scheduleReconnect(2500)
                PeerConnection.IceConnectionState.FAILED -> scheduleReconnect(0)
                else -> {}
            }
        }
        override fun onTrack(t: RtpTransceiver) {
            (t.receiver.track() as? VideoTrack)?.let { remoteVideo.value = it }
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

    // ================= reconnecting =================

    private fun scheduleReconnect(after: Long) {
        val s = state.value ?: return
        if (s.connectedAt == 0L || s.phase == Phase.ENDED) return
        update { it.copy(phase = Phase.RECONNECTING) }
        CallService.update(app)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(after)
            var tries = 0
            while (isActive && state.value?.phase == Phase.RECONNECTING && tries < 6) {
                restartIce(); tries++
                delay(5000)
            }
            if (state.value?.phase == Phase.RECONNECTING) { signal("end"); end("Connection lost", "answered") }
        }
    }

    /** the caller renegotiates network paths; the callee asks the caller to do it */
    private fun restartIce() {
        val s = state.value ?: return
        if (!s.outgoing) { signal("restart"); return }
        scope.launch {
            runCatching {
                pc?.restartIce()
                val offer = createSdp(offer = true)
                signal("offer") { put("sdp", offer.description).put("restart", true).put("video", s.video) }
            }
        }
    }

    private fun watchNetwork() {
        if (netCallback != null) return
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        lastNetwork = cm.activeNetwork
        netCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (network == lastNetwork) return
                lastNetwork = network
                val ph = state.value?.phase
                if (ph == Phase.CONNECTED || ph == Phase.RECONNECTING) scope.launch { delay(800); restartIce() }
            }
        }.also { cm.registerDefaultNetworkCallback(it) }
    }

    /** 3 = excellent, 2 = good, 1 = poor (from round-trip time and packet loss) */
    private suspend fun watchQuality() {
        while (scope.isActive && active()) {
            val q = withTimeoutOrNull(2000) {
                suspendCancellableCoroutine<Int> { cont ->
                    val p = pc ?: run { cont.resume(3); return@suspendCancellableCoroutine }
                    p.getStats { report ->
                        var rtt = 0.0; var lost = 0L; var recv = 0L
                        for (st in report.statsMap.values) {
                            val m = st.members
                            if (st.type == "candidate-pair" && m["nominated"] == true && m["state"] == "succeeded")
                                rtt = (m["currentRoundTripTime"] as? Number)?.toDouble() ?: rtt
                            if (st.type == "inbound-rtp" && m["kind"] == "audio") {
                                lost = (m["packetsLost"] as? Number)?.toLong() ?: 0
                                recv = (m["packetsReceived"] as? Number)?.toLong() ?: 0
                            }
                        }
                        val dl = lost - lastLost; val dr = recv - lastRecv
                        lastLost = lost; lastRecv = recv
                        val loss = if (dl + dr > 0) dl.toDouble() / (dl + dr) else 0.0
                        val q = when { rtt > 0.6 || loss > 0.1 -> 1; rtt > 0.3 || loss > 0.03 -> 2; else -> 3 }
                        if (cont.isActive) cont.resume(q)
                    }
                }
            } ?: 2
            update { it.copy(quality = q) }
            delay(2000)
        }
    }

    // ================= ending =================

    private fun logCall(c: Db.Call) { app.db.insertCall(c); app.repo.bump() }

    @Synchronized private fun end(reason: String, result: String) {
        val s = state.value ?: return
        if (s.phase == Phase.ENDED) return
        ringJob?.cancel(); reconnectJob?.cancel(); statsJob?.cancel()
        val dur = if (s.connectedAt > 0) (System.currentTimeMillis() - s.connectedAt) / 1000 else 0
        logCall(Db.Call(s.id, s.peer, s.outgoing, s.video, System.currentTimeMillis() - dur * 1000, dur, if (s.connectedAt > 0) "answered" else result))
        if (!s.outgoing && s.connectedAt == 0L && !declinedByMe && result == "missed") {
            app.notifier.message(s.peer, s.name, if (s.video) "Missed video call" else "Missed voice call")
        }
        state.value = s.copy(phase = Phase.ENDED, endReason = reason)
        audio?.stopRinging(); audio?.stopRingback()
        if (s.connectedAt > 0) audio?.beepEnd()
        CallNotifications.cancelIncoming(app)
        releaseMedia()
        scope.launch {
            delay(1200)
            audio?.stop(); audio = null
            CallService.stop(app)
            if (state.value?.id == s.id) state.value = null
        }
    }

    private fun releaseMedia() {
        runCatching { screenCap?.stopCapture() }; screenCap?.dispose(); screenCap = null
        screenTrack = null; screenSource?.dispose(); screenSource = null; screenHelper?.dispose(); screenHelper = null
        sharing.value = false; videoSender = null
        netCallback?.let { runCatching { (app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } }
        netCallback = null
        runCatching { capturer?.stopCapture() }; capturer?.dispose(); capturer = null
        localVideo.value = null; remoteVideo.value = null
        videoTrack = null; videoSource?.dispose(); videoSource = null
        texHelper?.dispose(); texHelper = null
        runCatching { pc?.close() }; pc?.dispose(); pc = null
        audioSource?.dispose(); audioSource = null; audioTrack = null
        pendingOffer = null; remoteSet = false
        synchronized(pendingIce) { pendingIce.clear() }
    }
}
