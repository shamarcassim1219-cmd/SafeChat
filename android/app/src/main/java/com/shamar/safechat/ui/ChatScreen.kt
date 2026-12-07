package com.shamar.safechat.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import com.shamar.safechat.durText
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Mic
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.content.pm.PackageManager
import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.shamar.safechat.App
import com.shamar.safechat.Crypto
import com.shamar.safechat.Db
import com.shamar.safechat.call.CallActivity
import org.json.JSONObject
import java.io.File
import java.util.Calendar

private val REACTIONS = listOf("❤️", "👍", "😂", "😮", "😢", "🙏")

@Composable
fun ChatScreen(peer: String, onBack: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val ver by app.repo.changes.collectAsState()
    val msgs = remember(ver, peer) { app.db.messages(peer) }
    val contact = remember(ver, peer) { app.db.getContact(peer) }
    val presence by app.repo.presence.collectAsState()
    val typingMap by app.repo.typing.collectAsState()
    val pr = presence[peer]
    val sub = presenceText(pr?.online == true, pr?.lastSeen, (typingMap[peer] ?: 0L) > System.currentTimeMillis())
    val listState = rememberLazyListState()
    var text by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<Db.Msg?>(null) }
    var menuFor by remember { mutableStateOf<Db.Msg?>(null) }
    var deleteFor by remember { mutableStateOf<Db.Msg?>(null) }
    var forward by remember { mutableStateOf<Db.Msg?>(null) }
    var showSafety by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf<String?>(null) }
    val name = contact?.name ?: peer
    val scope = rememberCoroutineScope()
    val recorder = remember { com.shamar.safechat.VoiceRecorder(ctx) }
    var recording by remember { mutableStateOf(false) }
    var recMs by remember { mutableStateOf(0L) }
    fun startRec() { com.shamar.safechat.VoicePlayer.stop(); if (recorder.start()) recording = true }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) startRec() }
    LaunchedEffect(recording) { while (recording) { recMs = recorder.elapsedMs; delay(200) } }
    DisposableEffect(Unit) { onDispose { recorder.cancel(); com.shamar.safechat.VoicePlayer.stop() } }

    DisposableEffect(peer) {
        app.openChat = peer
        app.notifier.cancel(peer)
        onDispose { if (app.openChat == peer) app.openChat = null }
    }
    LaunchedEffect(ver) { app.repo.markRead(peer) }
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size) }
    val pick = rememberPhotoPicker { uri -> app.repo.sendImage(peer, uri) }

    GlassBackground { Column(Modifier.fillMaxSize().imePadding()) {
        // ---------- nav bar ----------
        Column(Modifier.fillMaxWidth().background(C.Bar).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", tint = C.Blue, modifier = Modifier.size(34.dp)) }
                Row(Modifier.weight(1f).clickable { showSafety = true }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(name, 38.dp, contact?.avatar)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            if (contact?.verified == true) {
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Default.VerifiedUser, "Verified", tint = C.Accent, modifier = Modifier.size(15.dp))
                            }
                        }
                        if (sub.isNotBlank()) Text(sub, fontSize = 13.sp, color = if (sub == "typing…" || sub == "online") C.Accent else C.Sub, maxLines = 1)
                    }
                }
                IconButton(onClick = { CallActivity.start(ctx, peer, true) }) { Icon(Icons.Default.Videocam, "Video call", tint = C.Blue, modifier = Modifier.size(27.dp)) }
                IconButton(onClick = { CallActivity.start(ctx, peer, false) }) { Icon(Icons.Default.Call, "Voice call", tint = C.Blue, modifier = Modifier.size(23.dp)) }
            }
            HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
        }

        // ---------- messages ----------
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { E2eeBanner() }
            items(msgs.size, key = { msgs[it].id }) { i ->
                val m = msgs[i]
                if (i == 0 || !sameDay(msgs[i - 1].ts, m.ts)) DayChip(m.ts)
                when (m.kind) {
                    "sys" -> SysLine(m.body)
                    else -> Bubble(m, name, onImage = { viewer = it }, onRetry = { app.repo.retry(m) }, onLong = { menuFor = m })
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }

        // ---------- reply bar ----------
        replyTo?.let { r ->
            Row(Modifier.fillMaxWidth().background(C.Bar).padding(start = 12.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(36.dp).background(C.Accent))
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(if (r.out) "You" else name, color = C.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (r.kind == "image") "📷 Photo" else r.body, color = C.Sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { replyTo = null }) { Icon(Icons.Default.Close, "Cancel reply", tint = C.Sub) }
            }
        }

        // ---------- input ----------
        if (contact?.blocked == true) {
            Row(
                Modifier.fillMaxWidth().background(C.Bar).navigationBarsPadding().padding(14.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("You blocked this contact.", color = C.Sub, fontSize = 15.sp)
                TextButton(onClick = { scope.launch { runCatching { app.repo.block(peer, false) } } }) { Text("Unblock", color = C.Blue) }
            }
        } else if (recording) {
            Row(
                Modifier.fillMaxWidth().background(C.Bar).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { recorder.cancel(); recording = false }) { Icon(Icons.Default.Delete, "Cancel recording", tint = C.Danger) }
                Box(Modifier.size(10.dp).clip(CircleShape).background(C.Danger))
                Spacer(Modifier.width(8.dp))
                Text(durText(recMs), color = C.Text, fontSize = 17.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    recording = false
                    recorder.stop()?.let { (f, d) -> app.repo.sendVoice(peer, f, d) }
                }) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(C.Accent), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Send voice message", tint = Color.Black, modifier = Modifier.size(20.dp))
                    }
                }
            }
        } else Row(
            Modifier.fillMaxWidth().background(C.Bar).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IconButton(onClick = pick) { Icon(Icons.Default.Add, "Send photo", tint = C.Blue, modifier = Modifier.size(28.dp)) }
            Box(
                Modifier.weight(1f).heightIn(min = 38.dp, max = 140.dp).glass(RoundedCornerShape(19.dp), 0.08f)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (text.isEmpty()) Text("Message", color = C.Sub, fontSize = 16.sp)
                BasicTextField(
                    text, { text = it; if (it.isNotBlank()) app.repo.sendTyping(peer) },
                    textStyle = TextStyle(color = C.Text, fontSize = 16.sp), cursorBrush = SolidColor(C.Blue), modifier = Modifier.fillMaxWidth(),
                )
            }
            if (text.isBlank()) {
                IconButton(onClick = pick) { Icon(Icons.Default.CameraAlt, "Send photo", tint = C.Blue, modifier = Modifier.size(25.dp)) }
                IconButton(onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRec()
                    else micPerm.launch(Manifest.permission.RECORD_AUDIO)
                }) { Icon(Icons.Default.Mic, "Record voice message", tint = C.Blue, modifier = Modifier.size(25.dp)) }
            } else {
                IconButton(onClick = {
                    app.repo.sendText(peer, text.trim(), replyTo); text = ""; replyTo = null
                }) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(C.Accent), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.Black, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    } }

    menuFor?.let { m ->
        MessageMenu(
            m, onDismiss = { menuFor = null },
            onReply = { replyTo = m; menuFor = null },
            onForward = { forward = m; menuFor = null },
            onDelete = { deleteFor = m; menuFor = null },
        )
    }
    deleteFor?.let { m -> DeleteSheet(m) { deleteFor = null } }
    forward?.let { m ->
        ContactPicker("Forward to…", multi = true, confirm = "Send", onDismiss = { forward = null }) { peers ->
            app.repo.forward(m, peers); forward = null
        }
    }
    if (showSafety && contact != null) ContactInfo(contact) { showSafety = false }
    viewer?.let { path ->
        Dialog(onDismissRequest = { viewer = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { viewer = null }, contentAlignment = Alignment.Center) {
                AsyncImage(model = File(path), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private fun sameDay(a: Long, b: Long): Boolean {
    val x = Calendar.getInstance().apply { timeInMillis = a }; val y = Calendar.getInstance().apply { timeInMillis = b }
    return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
}

@Composable
private fun DayChip(ts: Long) {
    val t = timeShort(ts).let { if (it.contains(':')) "Today" else it }
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(t, color = C.Sub, fontSize = 12.5.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(C.Cell).padding(horizontal = 10.dp, vertical = 3.dp))
    }
}

@Composable
private fun E2eeBanner() {
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.clip(RoundedCornerShape(8.dp)).background(C.Cell).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Lock, null, tint = C.Yellow, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(6.dp))
            Text("Messages and calls are end-to-end encrypted.", color = C.Yellow, fontSize = 12.5.sp)
        }
    }
}

@Composable
private fun SysLine(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, color = C.Text, fontSize = 12.5.sp, textAlign = TextAlign.Center,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(C.Cell).padding(10.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(m: Db.Msg, peerName: String, onImage: (String) -> Unit, onRetry: () -> Unit, onLong: () -> Unit) {
    val app = App.get()
    val shape = if (m.out) RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
    val reactions = remember(m.reactions) {
        m.reactions?.let { r -> runCatching { JSONObject(r).let { j -> j.keys().asSequence().map { j.getString(it) }.toList() } }.getOrNull() }.orEmpty()
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.out) Alignment.End else Alignment.Start) {
        Column(
            Modifier.widthIn(max = 290.dp).clip(shape).background(if (m.out) C.BubbleOut else C.BubbleIn)
                .combinedClickable(
                    onClick = { if (m.status == -1) onRetry() else if (m.kind == "image" && m.media != null) onImage(m.media) },
                    onLongClick = { if (m.kind != "deleted") onLong() },
                )
                .padding(if (m.kind == "image") 4.dp else 0.dp),
        ) {
            if (m.fwd) Row(Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = C.Sub, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(3.dp))
                Text("Forwarded", color = C.Sub, fontSize = 12.sp, fontStyle = FontStyle.Italic)
            }
            m.reply?.let { r ->
                val j = remember(r) { runCatching { JSONObject(r) }.getOrNull() }
                if (j != null) Row(
                    Modifier.padding(6.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.22f)).height(IntrinsicSize.Min),
                ) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(C.Accent))
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                        Text(if (j.optString("from") == app.prefs.username) "You" else peerName, color = C.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(j.optString("text"), color = C.Text.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            when (m.kind) {
                "image" -> if (m.media != null) {
                    AsyncImage(File(m.media), "Photo", contentScale = ContentScale.Crop,
                        modifier = Modifier.width(250.dp).heightIn(min = 120.dp, max = 340.dp).clip(RoundedCornerShape(14.dp)))
                } else {
                    LaunchedEffect(m.id) { app.repo.fetchMedia(m.id) }
                    Box(Modifier.size(230.dp, 160.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x33000000)), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp), color = C.Accent, strokeWidth = 2.dp)
                    }
                }
                "voice" -> VoiceBubble(m)
                "deleted" -> Row(Modifier.padding(start = 12.dp, end = 10.dp, top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Block, null, tint = C.Sub, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (m.out) "You deleted this message" else "This message was deleted", color = C.Sub, fontSize = 15.sp, fontStyle = FontStyle.Italic)
                }
                else -> Text(m.body, color = C.Text, fontSize = 16.5.sp, lineHeight = 21.sp, modifier = Modifier.padding(start = 12.dp, end = 10.dp, top = 7.dp))
            }
            Row(Modifier.align(Alignment.End).padding(start = 8.dp, end = 8.dp, bottom = 5.dp, top = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(clock(m.ts), color = Color.White.copy(alpha = 0.6f), fontSize = 11.5.sp)
                if (m.out && m.kind != "deleted") { Spacer(Modifier.width(3.dp)); Ticks(m.status) }
            }
        }
        if (reactions.isNotEmpty()) {
            Text(
                reactions.groupingBy { it }.eachCount().entries.joinToString(" ") { (e, n) -> if (n > 1) "$e $n" else e },
                fontSize = 14.sp,
                modifier = Modifier.offset(y = (-6).dp).padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2C2C2E))
                    .border(1.dp, C.ChatBg, RoundedCornerShape(12.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
fun Ticks(status: Int) {
    val mod = Modifier.size(16.dp)
    when (status) {
        -1 -> Icon(Icons.Default.ErrorOutline, "Failed, tap to retry", tint = C.Danger, modifier = mod)
        0 -> Icon(Icons.Default.Schedule, "Sending", tint = C.Sub, modifier = mod)
        1 -> Icon(Icons.Default.Done, "Sent", tint = C.Sub, modifier = mod)
        2 -> Icon(Icons.Default.DoneAll, "Delivered", tint = C.Sub, modifier = mod)
        3 -> Icon(Icons.Default.DoneAll, "Read", tint = C.Read, modifier = mod)
    }
}

/** long-press menu: reactions + Reply / Copy / Forward / Delete */
@Composable
private fun MessageMenu(m: Db.Msg, onDismiss: () -> Unit, onReply: () -> Unit, onForward: () -> Unit, onDelete: () -> Unit) {
    val app = App.get()
    val clip = LocalClipboardManager.current
    val mine = remember(m) { m.reactions?.let { runCatching { JSONObject(it).optString(app.prefs.username ?: "") }.getOrNull() }.orEmpty() }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.clip(RoundedCornerShape(28.dp)).background(Color(0xFF2C2C2E)).padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                REACTIONS.forEach { e ->
                    Box(
                        Modifier.size(42.dp).clip(CircleShape).background(if (e == mine) Color(0xFF48484A) else Color.Transparent)
                            .clickable { app.repo.react(m, if (e == mine) "" else e); onDismiss() },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 24.sp) }
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF2C2C2E))) {
                MenuItem("Reply", Icons.AutoMirrored.Filled.Reply, onClick = onReply)
                if (m.kind == "text") MenuItem("Copy", Icons.Default.ContentCopy) { clip.setText(AnnotatedString(m.body)); onDismiss() }
                if (m.kind == "text" || m.media != null) MenuItem("Forward", Icons.AutoMirrored.Filled.ArrowForward, onClick = onForward)
                MenuItem("Delete", Icons.Default.Delete, danger = true, last = true, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun MenuItem(title: String, icon: ImageVector, danger: Boolean = false, last: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = if (danger) C.Danger else C.Text, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Icon(icon, null, tint = if (danger) C.Danger else C.Text, modifier = Modifier.size(20.dp))
        }
        if (!last) HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
    }
}

/** iOS-style action sheet: Delete for everyone / Delete for me */
@Composable
private fun DeleteSheet(m: Db.Msg, onClose: () -> Unit) {
    val app = App.get()
    val everyone = app.repo.canDeleteForEveryone(m)
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF2C2C2E))) {
                Text("Delete message?", color = C.Sub, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(14.dp))
                HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                if (everyone) {
                    SheetButton("Delete for everyone", C.Danger) { app.repo.deleteForEveryone(m); onClose() }
                    HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                }
                SheetButton("Delete for me", C.Danger) { app.repo.deleteForMe(m); onClose() }
            }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF2C2C2E))) {
                SheetButton("Cancel", C.Blue, bold = true, onClick = onClose)
            }
        }
    }
}

@Composable
private fun SheetButton(text: String, color: Color, bold: Boolean = false, onClick: () -> Unit) {
    Text(text, color = color, fontSize = 18.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp))
}

@Composable
private fun SafetyDialog(c: Db.Contact, onClose: () -> Unit) {
    val app = App.get()
    val me = app.prefs.username ?: ""
    val number = remember(c) { Crypto.safetyNumber(me, Crypto.myEncKey(), Crypto.mySignKey(), c.username, c.encKey, c.signKey) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = C.Surface,
        title = { Text(c.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("@${c.username}" + if (c.about.isNotBlank()) "\n${c.about}" else "", color = C.Sub, fontSize = 14.sp)
                HorizontalDivider(color = C.Sep)
                Text("Safety number", color = C.Text, fontWeight = FontWeight.SemiBold)
                Text(number, fontFamily = FontFamily.Monospace, fontSize = 17.sp, color = C.Text, lineHeight = 26.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { app.repo.verify(c.username, !c.verified); onClose() }) {
                Text(if (c.verified) "Unverify" else "Mark as verified", color = C.Blue)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Close", color = C.Blue) } },
    )
}

@Composable
private fun VoiceBubble(m: Db.Msg) {
    val app = App.get()
    val playing by com.shamar.safechat.VoicePlayer.playing.collectAsState()
    val progress by com.shamar.safechat.VoicePlayer.progress.collectAsState()
    val isMe = playing == m.id
    val dur = m.body.toLongOrNull() ?: 0
    if (m.media == null) LaunchedEffect(m.id) { app.repo.fetchMedia(m.id) }
    Row(Modifier.width(240.dp).padding(start = 8.dp, end = 10.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { m.media?.let { com.shamar.safechat.VoicePlayer.toggle(m.id, it) } },
            enabled = m.media != null,
            modifier = Modifier.size(38.dp).clip(CircleShape).background(if (m.out) Color.White.copy(alpha = 0.18f) else C.Accent),
        ) {
            if (m.media == null) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            else Icon(if (isMe) Icons.Default.Pause else Icons.Default.PlayArrow, if (isMe) "Pause" else "Play",
                tint = if (m.out) Color.White else Color.Black)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth(if (isMe) progress else 0f).height(4.dp).background(if (m.out) Color.White else C.Accent))
            }
            Spacer(Modifier.height(4.dp))
            Text(durText(if (isMe) (dur * progress).toLong() else dur), color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        }
    }
}

/** tap on the name in the chat header: disappearing messages, mute, block, safety number */
@Composable
private fun ContactInfo(c: Db.Contact, onClose: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var showNumber by remember { mutableStateOf(false) }
    var pickTimer by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    val sw = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = C.Accent, checkedThumbColor = Color.White)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.Surface).padding(vertical = 18.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(c.name, 84.dp, c.avatar)
                Text(c.name, color = C.Text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                Text("@" + c.username, color = C.Sub, fontSize = 14.sp)
                if (c.about.isNotBlank()) Text(c.about, color = C.Sub, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, start = 20.dp, end = 20.dp), textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(14.dp))
            IosGroup {
                IosRow("Disappearing messages", Icons.Default.Timer, Color(0xFF5856D6),
                    value = when { c.ephemeral >= 7 * 86400 -> "7 days"; c.ephemeral > 0 -> "24 hours"; else -> "Off" }) { pickTimer = true }
                IosRow("Mute", Icons.AutoMirrored.Filled.VolumeOff, Color(0xFFFF9F0A), chevron = false, trailing = {
                    androidx.compose.material3.Switch(c.muted, { app.repo.setMuted(c.username, it) }, colors = sw)
                })
                IosRow(if (c.verified) "Verified ✓" else "Safety number", Icons.Default.VerifiedUser, C.Accent) { showNumber = !showNumber }
                if (showNumber) {
                    val number = remember(c) { Crypto.safetyNumber(app.prefs.username ?: "", Crypto.myEncKey(), Crypto.mySignKey(), c.username, c.encKey, c.signKey) }
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(number, fontFamily = FontFamily.Monospace, fontSize = 16.sp, color = C.Text, lineHeight = 25.sp)
                        TextButton(onClick = { app.repo.verify(c.username, !c.verified) }) {
                            Text(if (c.verified) "Unverify" else "Mark as verified", color = C.Blue)
                        }
                    }
                }
                IosRow(if (c.blocked) "Unblock" else "Block ${c.name}", Icons.Default.Block, C.Danger, danger = !c.blocked, last = true) {
                    if (c.blocked) scope.launch { runCatching { app.repo.block(c.username, false) } } else confirmBlock = true
                }
            }
        }
    }
    if (pickTimer) AlertDialog(
        onDismissRequest = { pickTimer = false }, containerColor = C.Surface,
        title = { Text("Disappearing messages") },
        text = {
            Column {
                listOf(0L to "Off", 86400L to "24 hours", 7 * 86400L to "7 days").forEach { (sec, label) ->
                    Row(Modifier.fillMaxWidth().clickable { app.repo.setDisappearing(c.username, sec); pickTimer = false; onClose() }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(label, color = C.Text, fontSize = 17.sp, modifier = Modifier.weight(1f))
                        if ((c.ephemeral == sec) || (sec == 0L && c.ephemeral <= 0)) Icon(Icons.Default.Done, null, tint = C.Accent)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { pickTimer = false }) { Text("Cancel", color = C.Blue) } },
    )
    if (confirmBlock) AlertDialog(
        onDismissRequest = { confirmBlock = false }, containerColor = C.Surface,
        title = { Text("Block ${c.name}?") },
        confirmButton = { TextButton(onClick = { confirmBlock = false; scope.launch { runCatching { app.repo.block(c.username, true) } }; onClose() }) { Text("Block", color = C.Danger) } },
        dismissButton = { TextButton(onClick = { confirmBlock = false }) { Text("Cancel", color = C.Blue) } },
    )
}
