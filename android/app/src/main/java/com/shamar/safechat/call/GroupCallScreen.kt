package com.shamar.safechat.call

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shamar.safechat.App
import com.shamar.safechat.ui.Avatar
import kotlinx.coroutines.delay

@Composable
fun GroupCallScreen(action: String?, peer: String?, video: Boolean, onDone: () -> Unit) {
    val app = App.get()
    val s by GroupCall.state.collectAsState()
    var pending by remember { mutableStateOf(action) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.RECORD_AUDIO] != true) { if (pending == "accept") GroupCall.decline(); onDone(); return@rememberLauncherForActivityResult }
        when (pending) {
            "start" -> if (peer != null) GroupCall.start(app, peer, video)
            "accept" -> GroupCall.accept()
        }
        pending = null
    }
    LaunchedEffect(action) {
        if (action == "start" || action == "accept") {
            pending = action
            val wantVideo = if (action == "start") video else GroupCall.state.value?.video == true
            val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (wantVideo) list.add(Manifest.permission.CAMERA)
            if (android.os.Build.VERSION.SDK_INT >= 31) list.add(Manifest.permission.BLUETOOTH_CONNECT)
            perms.launch(list.toTypedArray())
        }
    }
    LaunchedEffect(s == null, pending) {
        if (s == null && pending == null) { delay(300); if (GroupCall.state.value == null) onDone() }
    }
    val st = s ?: return
    if (st.phase == GroupCall.Phase.RINGING_IN) GroupIncoming(st)
    else GroupInCall(st, onMinimize = { if (requestPip?.invoke() != true) onDone() })
}

@Composable
private fun GroupIncoming(s: GroupCall.State) {
    val app = App.get()
    val caller = remember(s.caller) { app.db.getContact(s.caller)?.name ?: s.caller }
    Box(Modifier.fillMaxSize().background(Color(0xFF0E0E10))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(60.dp))
            EncryptedLabel(if (s.video) "SafeChat group video call" else "SafeChat group call")
            Text(s.name, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            Text(caller, color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp)
            Spacer(Modifier.height(56.dp))
            Box(Modifier.size(150.dp).clip(CircleShape).background(Color(0xFF3A3A3C)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Groups, null, tint = Color(0xFF8E8E93), modifier = Modifier.size(84.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                RoundButton(Icons.Default.CallEnd, "Decline", Red, size = 76.dp) { GroupCall.decline() }
                RoundButton(if (s.video) Icons.Default.Videocam else Icons.Default.Call, "Accept", Green, size = 76.dp) {
                    val ok = androidx.core.content.ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (ok) GroupCall.accept()
                    else app.startActivity(android.content.Intent(app, CallActivity::class.java).putExtra("action", "accept")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }
}

@Composable
private fun GroupInCall(s: GroupCall.State, onMinimize: () -> Unit) {
    val app = App.get()
    val now = rememberNow()
    val local by GroupCall.localVideo.collectAsState()
    val remote by GroupCall.remoteVideos.collectAsState()
    val members = s.members.values.toList()
    if (pipMode.value) {
        val first = members.firstOrNull { remote[it.user] != null && (it.cam || s.video) }
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (first != null) VideoView(remote[first.user], mirror = false, overlay = false, modifier = Modifier.fillMaxSize())
            else Avatar(s.name, 64.dp, null, group = true)
        }
        return
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF0E0E10))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onMinimize) { Icon(Icons.Default.KeyboardArrowDown, "Minimise", tint = Color.White, modifier = Modifier.size(30.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(s.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sec = ((now - s.startedAt) / 1000).coerceAtLeast(0)
                    Text(
                        if (s.phase == GroupCall.Phase.ENDED) s.endReason
                        else if (members.isEmpty()) "Ringing…" else "%02d:%02d · %d".format(sec / 60, sec % 60, members.size + 1),
                        color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp,
                    )
                }
            }
            LazyVerticalGrid(GridCells.Fixed(if (members.size + 1 <= 2) 1 else 2), Modifier.weight(1f).padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "me") {
                    Tile(app.prefs.name.ifBlank { "You" }, "You", app.repo.myAvatar(), if (s.camOn) local else null, mirror = true, connected = true, count = members.size + 1)
                }
                items(members.size, key = { members[it].user }) { i ->
                    val m = members[i]
                    Tile(m.name, m.name, m.avatar, remote[m.user]?.takeIf { m.cam || s.video }, mirror = false, connected = m.connected, count = members.size + 1)
                }
            }
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.35f)).navigationBarsPadding().padding(vertical = 18.dp),
                horizontalArrangement = Arrangement.SpaceAround,
            ) {
                RoundButton(Icons.AutoMirrored.Filled.VolumeUp, "Speaker", if (s.speaker) Color.White else Color.White.copy(alpha = 0.16f),
                    if (s.speaker) Color.Black else Color.White, size = 56.dp) { GroupCall.toggleSpeaker() }
                RoundButton(if (s.camOn) Icons.Default.Videocam else Icons.Default.VideocamOff, "Camera",
                    if (s.camOn) Color.White else Color.White.copy(alpha = 0.16f), if (s.camOn) Color.Black else Color.White, size = 56.dp) { GroupCall.toggleCamera() }
                if (s.camOn) RoundButton(Icons.Default.Cameraswitch, "Flip", Color.White.copy(alpha = 0.16f), size = 56.dp) { GroupCall.flipCamera() }
                RoundButton(if (s.muted) Icons.Default.MicOff else Icons.Default.Mic, if (s.muted) "Unmute" else "Mute",
                    if (s.muted) Color.White else Color.White.copy(alpha = 0.16f), if (s.muted) Color.Black else Color.White, size = 56.dp) { GroupCall.toggleMute() }
                RoundButton(Icons.Default.CallEnd, "End", Red, size = 56.dp) { GroupCall.hangup() }
            }
        }
    }
}

@Composable
private fun Tile(name: String, label: String, avatar: String?, track: org.webrtc.VideoTrack?, mirror: Boolean, connected: Boolean, count: Int) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(if (count <= 2) 0.9f else 0.75f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF1C1C1E)),
        contentAlignment = Alignment.Center,
    ) {
        if (track != null) VideoView(track, mirror, overlay = true, modifier = Modifier.fillMaxSize())
        else Avatar(name, 84.dp, avatar)
        if (!connected) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(10.dp).size(18.dp), color = Color.White, strokeWidth = 2.dp)
        Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 8.dp, vertical = 3.dp))
    }
}
