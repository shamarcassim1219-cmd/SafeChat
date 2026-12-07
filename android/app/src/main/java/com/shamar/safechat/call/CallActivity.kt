package com.shamar.safechat.call

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.automirrored.filled.StopScreenShare
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.shamar.safechat.App
import com.shamar.safechat.ui.Avatar
import com.shamar.safechat.ui.SafeTheme
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

/** true while the call screen is a small picture-in-picture window */
internal val pipMode = mutableStateOf(false)
/** shrink the call into picture-in-picture; false when the phone can't */
internal var requestPip: (() -> Boolean)? = null

class CallActivity : ComponentActivity() {
    private val action = mutableStateOf<String?>(null)

    private fun videoCallActive(): Boolean {
        val s = CallManager.state.value
        if (s != null && s.video && s.phase != CallManager.Phase.ENDED && s.phase != CallManager.Phase.RINGING_IN) return true
        val g = GroupCall.state.value
        return g != null && g.phase == GroupCall.Phase.IN_CALL
    }

    private fun enterPip(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 26 || !packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        return runCatching {
            enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(9, 16)).build())
        }.getOrDefault(false)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (videoCallActive()) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode.value = isInPictureInPictureMode
    }

    override fun onDestroy() { if (requestPip != null) requestPip = null; pipMode.value = false; super.onDestroy() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true); setTurnScreenOn(true)
        action.value = intent.getStringExtra("action")
        requestPip = { videoCallActive() && enterPip() }
        val peer = intent.getStringExtra("peer"); val video = intent.getBooleanExtra("video", false)
        setContent {
            SafeTheme {
                val gs by GroupCall.state.collectAsState()
                if (peer?.startsWith("g:") == true || gs != null) GroupCallScreen(action.value, peer, video, onDone = { finish() })
                else CallScreen(action.value, peer, video, onDone = { finish() })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra("action")?.let { action.value = it }
    }

    companion object {
        fun start(ctx: Context, peer: String, video: Boolean) {
            ctx.startActivity(Intent(ctx, CallActivity::class.java).putExtra("action", "start").putExtra("peer", peer).putExtra("video", video))
        }
        fun open(ctx: Context) = ctx.startActivity(Intent(ctx, CallActivity::class.java))
    }
}

internal val Red = Color(0xFFFF453A)
internal val Green = Color(0xFF30D158)

@Composable
private fun CallScreen(action: String?, peer: String?, video: Boolean, onDone: () -> Unit) {
    val app = App.get()
    val s by CallManager.state.collectAsState()
    var pendingAction by remember { mutableStateOf(action) }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.RECORD_AUDIO] != true) { if (pendingAction == "accept") CallManager.decline(); onDone(); return@rememberLauncherForActivityResult }
        when (pendingAction) {
            "start" -> if (peer != null) CallManager.startCall(app, peer, video)
            "accept" -> CallManager.accept()
        }
        pendingAction = null
    }
    LaunchedEffect(action) {
        if (action == "start" || action == "accept") {
            pendingAction = action
            val wantVideo = if (action == "start") video else CallManager.state.value?.video == true
            val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (wantVideo) list.add(Manifest.permission.CAMERA)
            if (android.os.Build.VERSION.SDK_INT >= 31) list.add(Manifest.permission.BLUETOOTH_CONNECT)
            perms.launch(list.toTypedArray())
        }
    }
    // nothing to show any more
    LaunchedEffect(s == null, pendingAction) {
        if (s == null && pendingAction == null) { delay(300); if (CallManager.state.value == null) onDone() }
    }

    val st = s ?: return
    Box(Modifier.fillMaxSize()) {
    when {
        st.phase == CallManager.Phase.RINGING_IN -> IncomingCall(st)
        st.video -> VideoCall(st, onMinimize = { if (requestPip?.invoke() != true) onDone() })
        else -> VoiceCall(st, onMinimize = onDone)
    }
    if (!pipMode.value) WaitingBanner()
    }
}

private fun statusLine(s: CallManager.State, now: Long): String = when (s.phase) {
    CallManager.Phase.OUTGOING -> if (s.ringing) "Ringing…" else "Calling…"
    CallManager.Phase.CONNECTING -> "Connecting…"
    CallManager.Phase.RECONNECTING -> "Reconnecting…"
    CallManager.Phase.ENDED -> s.endReason
    CallManager.Phase.RINGING_IN -> "Ringing…"
    CallManager.Phase.CONNECTED -> {
        val sec = ((now - s.connectedAt) / 1000).coerceAtLeast(0)
        if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%02d:%02d".format(sec / 60, sec % 60)
    }
}

@Composable
internal fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    return now
}

@Composable
internal fun EncryptedLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Lock, null, tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp)
    }
}

@Composable
internal fun RoundButton(icon: ImageVector, label: String, bg: Color, tint: Color = Color.White, size: Dp = 70.dp, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.width(84.dp)) {
        IconButton(onClick = onClick, modifier = Modifier.size(size).clip(CircleShape).background(bg)) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(size * 0.42f))
        }
        Text(label, color = Color.White, fontSize = 13.sp)
    }
}

// ---------------------------------------------------------------- incoming

@Composable
private fun IncomingCall(s: CallManager.State) {
    val pulse by rememberInfiniteTransition(label = "p").animateFloat(1f, 1.18f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "s")
    Box(Modifier.fillMaxSize().background(Color(0xFF1A1A2E))) {
        Box(Modifier.offset((-80).dp, 120.dp).size(550.dp).clip(CircleShape).background(Color(0xFF5856D6).copy(alpha = 0.22f)))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(60.dp))
            EncryptedLabel(if (s.video) "SafeChat video call" else "SafeChat voice call")
            Text(s.name, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            Text("Ringing…", color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp)
            Spacer(Modifier.height(56.dp))
            Box(contentAlignment = Alignment.Center) {
                Box(Modifier.size(190.dp).scale(pulse).clip(CircleShape).background(Color(0xFF5856D6).copy(alpha = 0.18f)))
                Avatar(s.name, 150.dp, s.avatar)
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                RoundButton(Icons.Default.CallEnd, "Decline", Red, size = 76.dp) { CallManager.decline() }
                RoundButton(if (s.video) Icons.Default.Videocam else Icons.Default.Call, "Accept", Green, size = 76.dp) {
                    CallActivityHelper.accept()
                }
            }
        }
    }
}

/** accepting needs the mic permission first: route through the activity */
private object CallActivityHelper {
    fun accept() {
        val app = App.get()
        val ok = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            (CallManager.state.value?.video != true || ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        if (ok) CallManager.accept()
        else app.startActivity(Intent(app, CallActivity::class.java).putExtra("action", "accept").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

// ---------------------------------------------------------------- voice

@Composable
private fun QualityBadge(q: Int, reconnecting: Boolean) {
    val (txt, col) = when {
        reconnecting -> "Reconnecting…" to Color(0xFFFFD60A)
        q >= 3 -> "Excellent connection" to Green
        q == 2 -> "Good connection" to Color(0xFFFFD60A)
        else -> "Poor connection" to Color(0xFFFF9F0A)
    }
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).background(col.copy(alpha = 0.15f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.height(12.dp)) {
            for (i in 1..3) Box(Modifier.width(3.dp).height((4 * i).dp).clip(RoundedCornerShape(1.dp)).background(if (i <= q || reconnecting) col else col.copy(alpha = 0.3f)))
        }
        Spacer(Modifier.width(8.dp))
        Text(txt, color = col, fontSize = 13.sp)
    }
}

@Composable
private fun VoiceCall(s: CallManager.State, onMinimize: () -> Unit) {
    val now = rememberNow()
    Box(Modifier.fillMaxSize().background(Color(0xFF0E0E10))) {
        Box(Modifier.offset((-120).dp, 60.dp).size(620.dp).clip(CircleShape).background(Green.copy(alpha = 0.10f)))
        Column(Modifier.fillMaxSize().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(8.dp)) {
                IconButton(onClick = onMinimize) { Icon(Icons.Default.KeyboardArrowDown, "Minimise", tint = Color.White, modifier = Modifier.size(30.dp)) }
            }
            Spacer(Modifier.height(12.dp))
            Avatar(s.name, 120.dp, s.avatar)
            Text(s.name, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp))
            Text(statusLine(s, now), color = Color.White.copy(alpha = 0.8f), fontSize = 17.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(12.dp))
            EncryptedLabel("End-to-end encrypted")
            if (s.phase == CallManager.Phase.CONNECTED || s.phase == CallManager.Phase.RECONNECTING) {
                Spacer(Modifier.height(14.dp))
                QualityBadge(s.quality, s.phase == CallManager.Phase.RECONNECTING)
            }
            Spacer(Modifier.weight(1f))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).background(Color.Black.copy(alpha = 0.25f))
                    .navigationBarsPadding().padding(start = 18.dp, end = 18.dp, top = 28.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    RoundButton(Icons.AutoMirrored.Filled.VolumeUp, "Speaker", if (s.speaker) Color.White else Color.White.copy(alpha = 0.16f),
                        if (s.speaker) Color.Black else Color.White) { CallManager.toggleSpeaker() }
                    RoundButton(if (s.muted) Icons.Default.MicOff else Icons.Default.Mic, if (s.muted) "Unmute" else "Mute",
                        if (s.muted) Color.White else Color.White.copy(alpha = 0.16f), if (s.muted) Color.Black else Color.White) { CallManager.toggleMute() }
                    RoundButton(Icons.Default.CallEnd, "End", Red) { CallManager.hangup() }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- video

@Composable
internal fun VideoView(track: VideoTrack?, mirror: Boolean, overlay: Boolean, modifier: Modifier) {
    val egl = CallManager.egl ?: return
    var renderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(egl.eglBaseContext, null)
                setMirror(mirror)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                if (overlay) setZOrderMediaOverlay(true)
                renderer = this
            }
        },
        onRelease = { it.release() },
        modifier = modifier,
    )
    DisposableEffect(track, renderer) {
        val r = renderer
        if (r != null) track?.addSink(r)
        onDispose { if (r != null) track?.removeSink(r) }
    }
}

@Composable
private fun VideoCall(s: CallManager.State, onMinimize: () -> Unit) {
    val now = rememberNow()
    val remote by CallManager.remoteVideo.collectAsState()
    val local by CallManager.localVideo.collectAsState()
    val sharing by CallManager.sharing.collectAsState()
    val app = App.get()
    val shareScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        if (res.resultCode == android.app.Activity.RESULT_OK && data != null) CallManager.requestScreen(app, data)
    }
    if (pipMode.value) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (remote != null && s.remoteCam) VideoView(remote, mirror = false, overlay = false, modifier = Modifier.fillMaxSize())
            else Avatar(s.name, 72.dp, s.avatar)
        }
        return
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF2A2F3A))) {
        if (remote != null && s.remoteCam && s.phase != CallManager.Phase.OUTGOING) {
            VideoView(remote, mirror = false, overlay = false, modifier = Modifier.fillMaxSize())
        } else {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(s.name, 170.dp, s.avatar)
                Text(if (s.phase == CallManager.Phase.CONNECTED && !s.remoteCam) "${s.name}'s camera is off" else statusLine(s, now),
                    color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp, modifier = Modifier.padding(top = 16.dp))
            }
        }
        // top bar
        Row(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.25f)).statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onMinimize) { Icon(Icons.Default.KeyboardArrowDown, "Minimise", tint = Color.White, modifier = Modifier.size(30.dp)) }
            Column {
                Text(s.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(statusLine(s, now) + " · Encrypted", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                }
            }
        }
        // my camera
        if (local != null && (s.camOn || sharing)) {
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 70.dp, end = 16.dp).size(112.dp, 160.dp)
                    .clip(RoundedCornerShape(16.dp)).border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
            ) { VideoView(local, mirror = !sharing, overlay = true, modifier = Modifier.fillMaxSize()) }
        }
        if (s.phase == CallManager.Phase.RECONNECTING) Box(Modifier.align(Alignment.Center).alpha(0.95f)) { QualityBadge(1, true) }
        // controls
        Row(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth()
                .clip(RoundedCornerShape(30.dp)).background(Color(0xBF141416)).padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SmallCtl(Icons.Default.Cameraswitch, "Flip camera", false) { CallManager.flipCamera() }
            SmallCtl(if (sharing) Icons.AutoMirrored.Filled.StopScreenShare else Icons.AutoMirrored.Filled.ScreenShare, if (sharing) "Stop sharing" else "Share screen", sharing) {
                if (sharing) CallManager.stopScreen()
                else runCatching {
                    val pm = app.getSystemService(android.media.projection.MediaProjectionManager::class.java)
                    shareScreen.launch(pm.createScreenCaptureIntent())
                }
            }
            SmallCtl(if (s.camOn) Icons.Default.Videocam else Icons.Default.VideocamOff, if (s.camOn) "Turn camera off" else "Turn camera on", s.camOn) { CallManager.toggleCamera() }
            SmallCtl(if (s.muted) Icons.Default.MicOff else Icons.Default.Mic, if (s.muted) "Unmute" else "Mute", s.muted) { CallManager.toggleMute() }
            SmallCtl(Icons.AutoMirrored.Filled.VolumeUp, "Speaker", s.speaker) { CallManager.toggleSpeaker() }
            IconButton(onClick = { CallManager.hangup() }, modifier = Modifier.size(56.dp).clip(CircleShape).background(Red)) {
                Icon(Icons.Default.CallEnd, "End call", tint = Color.White)
            }
        }
    }
}

@Composable
private fun SmallCtl(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(56.dp).clip(CircleShape).background(if (on) Color.White else Color.White.copy(alpha = 0.16f))) {
        Icon(icon, label, tint = if (on) Color.Black else Color.White)
    }
}


/** someone else is calling while I'm on a call */
@Composable
private fun WaitingBanner() {
    val w by CallManager.waiting.collectAsState()
    val ww = w ?: return
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp).fillMaxWidth()
                .clip(RoundedCornerShape(22.dp)).background(Color(0xF21C1C1E)).padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(ww.name, 44.dp, App.get().db.getContact(ww.from)?.avatar)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(ww.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (ww.video) "Incoming video call" else "Incoming voice call", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Decline", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Red).clickable { CallManager.declineWaiting() }.padding(vertical = 12.dp))
                Text("End & accept", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Green).clickable { CallManager.acceptWaiting() }.padding(vertical = 12.dp))
            }
        }
    }
}
