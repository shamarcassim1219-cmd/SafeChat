package com.shamar.safechat.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Edit

import androidx.compose.material.icons.filled.MoreVert

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile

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
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.activity.result.PickVisualMediaRequest
import com.shamar.safechat.Files
import com.shamar.safechat.LinkPreview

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
    val isGroup = app.repo.isGroup(peer)
    val group = remember(ver, peer) { if (isGroup) app.db.getGroup(peer.removePrefix("g:")) else null }
    val me = app.prefs.username ?: ""
    val names = remember(ver, peer) { mutableMapOf<String, String>() }
    fun nameOf(u: String?): String = when {
        u == null -> ""
        u == me -> "You"
        else -> names.getOrPut(u) { app.db.getContact(u)?.name ?: u }
    }
    val sub = if (group != null) (if (group.left) "" else group.members.sortedBy { it != me }.joinToString(", ") { nameOf(it) })
        else presenceText(pr?.online == true, pr?.lastSeen, (typingMap[peer] ?: 0L) > System.currentTimeMillis())
    val listState = rememberLazyListState()
    var tf by remember { mutableStateOf(TextFieldValue("")) }
    val text = tf.text
    fun setText(s: String) { tf = TextFieldValue(s, TextRange(s.length)) }
    var emojiOpen by remember { mutableStateOf(false) }
    var attach by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val inputFocus = remember { FocusRequester() }
    // link preview while typing
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    var noPreviewFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(text) {
        val url = LinkPreview.firstUrl(text)
        if (url == null) { preview = null; return@LaunchedEffect }
        if (preview?.optString("url") == url || url == noPreviewFor) return@LaunchedEffect
        delay(600)
        preview = app.repo.linkPreview(url)
    }
    // search inside this chat
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hit by remember { mutableStateOf(0) }
    // jump from global search / starred
    var flash by remember { mutableStateOf(app.jumpTo.also { app.jumpTo = null }) }
    var replyTo by remember { mutableStateOf<Db.Msg?>(null) }
    var editing by remember { mutableStateOf<Db.Msg?>(null) }
    var infoFor by remember { mutableStateOf<Db.Msg?>(null) }
    val selected = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val selMsgs = msgs.filter { it.id in selected }
    var deleteMany by remember { mutableStateOf<List<Db.Msg>?>(null) }
    var forwardMany by remember { mutableStateOf<List<Db.Msg>?>(null) }
    var gateOpen by remember(peer) { mutableStateOf(lockedChatsOpen()) }
    val clipboard = LocalClipboardManager.current
    fun select(m: Db.Msg) { if (m.kind == "deleted" || m.kind == "sys") return; if (m.id in selected) selected.remove(m.id) else selected.add(m.id) }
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
    LaunchedEffect(msgs.size) {
        if (msgs.isEmpty()) return@LaunchedEffect
        val target = flash?.let { id -> msgs.indexOfFirst { it.id == id } } ?: -1
        if (target >= 0) {
            listState.scrollToItem(target + 1)
            delay(1800); flash = null
        } else listState.animateScrollToItem(msgs.size)
    }
    val matches = remember(msgs, query, searching) {
        if (!searching || query.isBlank()) emptyList()
        else msgs.indices.filter { i -> msgs[i].kind in setOf("text", "file") && msgs[i].body.contains(query, ignoreCase = true) }.reversed()
    }
    LaunchedEffect(matches, hit) { matches.getOrNull(hit)?.let { listState.animateScrollToItem(it + 1) } }
    val pick = rememberPhotoPicker { uri -> app.repo.sendImage(peer, uri) }
    var composeUris by remember { mutableStateOf<List<android.net.Uri>?>(null) }
    var locSheet by remember { mutableStateOf(false) }
    var shareContact by remember { mutableStateOf(false) }
    var onceView by remember { mutableStateOf<Db.Msg?>(null) }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { list ->
        if (list.isNotEmpty()) composeUris = list
    }
    var camUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null) composeUris = listOf(u)
    }
    fun openCamera() { val u = cameraUri(ctx); camUri = u; runCatching { takePhoto.launch(u) } }
    val pickDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !app.repo.sendFile(peer, uri, asVideo = false)) tooBig(ctx)
    }
    androidx.activity.compose.BackHandler(enabled = emojiOpen || searching || selected.isNotEmpty() || editing != null) {
        when {
            selected.isNotEmpty() -> selected.clear()
            emojiOpen -> emojiOpen = false
            editing != null -> { editing = null; setText("") }
            else -> { searching = false; query = "" }
        }
    }
    fun startEdit(m: Db.Msg) { editing = m; replyTo = null; setText(m.body); selected.clear(); inputFocus.requestFocus(); keyboard?.show() }

    // locked chat opened from a notification / search: ask for the phone lock first
    if (contact?.locked == true && !gateOpen) {
        GlassBackground {
            Column(Modifier.fillMaxSize().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Default.Lock, null, tint = C.Text, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(20.dp))
                TextButton(onClick = { askPhoneLock(ctx, "Locked chat") { gateOpen = true } }) { Text("Unlock", color = C.Text, fontSize = 17.sp) }
                TextButton(onClick = onBack) { Text("Back", color = C.Sub) }
            }
        }
        LaunchedEffect(Unit) { askPhoneLock(ctx, "Locked chat") { gateOpen = true } }
        return
    }

    GlassBackground(Modifier.background(C.ChatBg)) { Column(Modifier.fillMaxSize().background(C.ChatBg).imePadding()) {
        // ---------- nav bar ----------
        Column(Modifier.fillMaxWidth().background(C.Bar).statusBarsPadding()) {
            if (searching) Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val fr = remember { FocusRequester() }
                LaunchedEffect(Unit) { fr.requestFocus() }
                Row(Modifier.weight(1f).height(36.dp).glass(RoundedCornerShape(10.dp), 0.08f).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null, tint = C.Sub, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text("Search", color = C.Sub, fontSize = 16.sp)
                        BasicTextField(query, { query = it; hit = 0 }, singleLine = true, textStyle = TextStyle(color = C.Text, fontSize = 16.sp),
                            cursorBrush = SolidColor(C.Blue), modifier = Modifier.fillMaxWidth().focusRequester(fr))
                    }
                    if (query.isNotBlank()) Text(if (matches.isEmpty()) "0" else "${hit + 1}/${matches.size}", color = C.Sub, fontSize = 13.sp)
                }
                IconButton(onClick = { if (hit < matches.size - 1) hit++ }, enabled = hit < matches.size - 1) {
                    Icon(Icons.Default.KeyboardArrowUp, "Older", tint = if (hit < matches.size - 1) C.Blue else C.Sub)
                }
                IconButton(onClick = { if (hit > 0) hit-- }, enabled = hit > 0) {
                    Icon(Icons.Default.KeyboardArrowDown, "Newer", tint = if (hit > 0) C.Blue else C.Sub)
                }
                TextButton(onClick = { searching = false; query = "" }) { Text("Cancel", color = C.Blue, fontSize = 16.sp) }
            } else if (selected.isNotEmpty()) Row(Modifier.fillMaxWidth().height(52.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selected.clear() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Cancel", tint = C.Text) }
                Text("${selected.size}", color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                val one = selMsgs.singleOrNull()
                if (one != null) IconButton(onClick = { replyTo = one; editing = null; selected.clear() }) { Icon(Icons.AutoMirrored.Filled.Reply, "Reply", tint = C.Text) }
                IconButton(onClick = {
                    val on = !selMsgs.all { it.starred }; selMsgs.forEach { app.repo.setStarred(it, on) }; selected.clear()
                }) { Icon(if (selMsgs.isNotEmpty() && selMsgs.all { it.starred }) Icons.Default.StarBorder else Icons.Default.Star, "Star", tint = C.Text) }
                IconButton(onClick = { deleteMany = selMsgs }) { Icon(Icons.Default.Delete, "Delete", tint = C.Text) }
                if (selMsgs.all { (it.kind == "text" || it.media != null || it.kind == "location" || it.kind == "contact") && !app.repo.isOnce(it) }) IconButton(onClick = { forwardMany = selMsgs }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, "Forward", tint = C.Text)
                }
                Box {
                    var more by remember { mutableStateOf(false) }
                    IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, "More", tint = C.Text) }
                    androidx.compose.material3.DropdownMenu(more, { more = false }, containerColor = C.Menu) {
                        if (selMsgs.all { it.kind == "text" }) androidx.compose.material3.DropdownMenuItem({ Text("Copy", color = C.Text) }, {
                            more = false; clipboard.setText(AnnotatedString(selMsgs.joinToString("\n") { it.body })); selected.clear()
                        })
                        if (one != null && one.out) androidx.compose.material3.DropdownMenuItem({ Text("Info", color = C.Text) }, { more = false; infoFor = one; selected.clear() })
                        if (one != null && app.repo.canEdit(one)) androidx.compose.material3.DropdownMenuItem({ Text("Edit", color = C.Text) }, { more = false; startEdit(one) })
                        if (one != null) androidx.compose.material3.DropdownMenuItem({ Text(if (contact?.pinnedMsg == one.id) "Unpin" else "Pin", color = C.Text) }, {
                            more = false; app.repo.pinMessage(peer, if (contact?.pinnedMsg == one.id) null else one); selected.clear()
                        })
                        if (one != null && one.media != null && one.kind in setOf("file", "video", "image") && !app.repo.isOnce(one)) androidx.compose.material3.DropdownMenuItem({ Text("Share", color = C.Text) }, {
                            more = false
                            val mime = runCatching { JSONObject(one.meta ?: "{}").optString("mime") }.getOrNull()
                            Files.share(ctx, one.media, if (one.kind == "image") "image/jpeg" else mime); selected.clear()
                        })
                    }
                }
            } else Row(Modifier.fillMaxWidth().height(52.dp).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = C.Text) }
                Row(Modifier.weight(1f).clickable { showSafety = true }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(name, 38.dp, contact?.avatar, group = isGroup)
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
                if (group?.left != true) IconButton(onClick = { CallActivity.start(ctx, peer, true) }) { Icon(Icons.Default.Videocam, "Video call", tint = C.Blue, modifier = Modifier.size(27.dp)) }
                if (group?.left != true) IconButton(onClick = { CallActivity.start(ctx, peer, false) }) { Icon(Icons.Default.Call, "Voice call", tint = C.Blue, modifier = Modifier.size(23.dp)) }
                Box {
                    var more by remember { mutableStateOf(false) }
                    IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, "More", tint = C.Text) }
                    androidx.compose.material3.DropdownMenu(more, { more = false }, containerColor = C.Menu) {
                        androidx.compose.material3.DropdownMenuItem({ Text(if (isGroup) "Group info" else "View contact", color = C.Text) }, { more = false; showSafety = true })
                        androidx.compose.material3.DropdownMenuItem({ Text("Search", color = C.Text) }, { more = false; searching = true; emojiOpen = false })
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
            val pinned = remember(contact?.pinnedMsg, ver) { contact?.pinnedMsg?.let { app.db.getMsg(it) }?.takeIf { it.kind != "deleted" } }
            if (pinned != null && selected.isEmpty()) {
                Row(
                    Modifier.fillMaxWidth().clickable {
                        val i = msgs.indexOfFirst { it.id == pinned.id }
                        if (i >= 0) { flash = pinned.id; scope.launch { listState.animateScrollToItem(i + 1); delay(1500); flash = null } }
                    }.padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.PushPin, "Pinned", tint = C.Sub, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(app.repo.summary(pinned), color = C.Text, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
            }
            selMsgs.singleOrNull()?.let { one ->
                val mine = remember(one) { one.reactions?.let { runCatching { JSONObject(it).optString(app.prefs.username ?: "") }.getOrNull() }.orEmpty() }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.Center) {
                    Row(Modifier.clip(RoundedCornerShape(28.dp)).background(C.Menu).padding(horizontal = 8.dp, vertical = 4.dp)) {
                        REACTIONS.forEach { e ->
                            Box(
                                Modifier.size(42.dp).clip(CircleShape).background(if (e == mine) C.Cell else Color.Transparent)
                                    .clickable { app.repo.react(one, if (e == mine) "" else e); selected.clear() },
                                contentAlignment = Alignment.Center,
                            ) { Text(e, fontSize = 24.sp) }
                        }
                    }
                }
            }
        }

        // ---------- messages ----------
        Box(Modifier.weight(1f).fillMaxWidth()) {
        Wallpaper()
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { E2eeBanner() }
            items(msgs.size, key = { msgs[it].id }) { i ->
                val m = msgs[i]
                if (i == 0 || !sameDay(msgs[i - 1].ts, m.ts)) DayChip(m.ts)
                when (m.kind) {
                    "sys" -> SysLine(m.body)
                    else -> Bubble(m, name, senderName = if (isGroup && !m.out) nameOf(m.sender) else null, nameOf = { nameOf(it) }, onImage = { viewer = it }, onRetry = { app.repo.retry(m) }, onOnce = { onceView = m },
                        onLong = { select(m) },
                        highlight = if (searching) query.takeIf { it.isNotBlank() } else null,
                        flash = flash == m.id || (searching && matches.getOrNull(hit) == i),
                        selecting = selected.isNotEmpty(), isSelected = m.id in selected,
                        onSelect = { select(m) },
                        onSwipeReply = { if (m.kind != "deleted") { replyTo = m; editing = null; inputFocus.requestFocus() } })
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
        }

        // ---------- edit bar ----------
        editing?.let { e ->
            Row(Modifier.fillMaxWidth().background(C.Bar).padding(start = 12.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Edit, null, tint = C.Text, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Edit message", color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(e.body, color = C.Sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { editing = null; setText("") }) { Icon(Icons.Default.Close, "Cancel edit", tint = C.Sub) }
            }
        }

        // ---------- reply bar ----------
        replyTo?.let { r ->
            Row(Modifier.fillMaxWidth().background(C.Bar).padding(start = 12.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(36.dp).background(C.Accent))
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(if (r.out) "You" else if (isGroup) nameOf(r.sender) else name, color = C.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(app.repo.summary(r), color = C.Sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { replyTo = null }) { Icon(Icons.Default.Close, "Cancel reply", tint = C.Sub) }
            }
        }

        // ---------- link preview ----------
        val pv = preview
        if (pv != null && contact?.blocked != true && !recording) {
            Box(Modifier.fillMaxWidth().background(C.Bar).padding(start = 10.dp, end = 10.dp, top = 8.dp)) {
                PreviewCard(pv.toString(), Modifier.fillMaxWidth()) { noPreviewFor = pv.optString("url"); preview = null }
            }
        }

        // ---------- input ----------
        if (group?.left == true) {
            Text("You can't send messages to this group because you're no longer a participant.", color = C.Sub, fontSize = 14.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().background(C.Bar).navigationBarsPadding().padding(16.dp))
        } else if (contact?.blocked == true) {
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
                        Icon(Icons.AutoMirrored.Filled.Send, "Send voice message", tint = C.OnAccent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        } else Row(
            Modifier.fillMaxWidth().background(C.Bar).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IconButton(onClick = { attach = true }) { Icon(Icons.Default.AttachFile, "Attach", tint = C.Sub, modifier = Modifier.size(25.dp)) }
            Row(
                Modifier.weight(1f).heightIn(min = 38.dp, max = 140.dp).glass(RoundedCornerShape(19.dp), 0.08f)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text("Message", color = C.Sub, fontSize = 16.sp)
                    BasicTextField(
                        tf, { tf = it; if (it.text.isNotBlank()) app.repo.sendTyping(peer) },
                        textStyle = TextStyle(color = C.Text, fontSize = 16.sp), cursorBrush = SolidColor(C.Blue),
                        modifier = Modifier.fillMaxWidth().focusRequester(inputFocus).onFocusChanged { if (it.isFocused) emojiOpen = false },
                    )
                }
                Box(Modifier.size(32.dp).clip(CircleShape).clickable {
                    if (emojiOpen) { emojiOpen = false; inputFocus.requestFocus(); keyboard?.show() }
                    else { keyboard?.hide(); emojiOpen = true }
                }, contentAlignment = Alignment.Center) {
                    Icon(if (emojiOpen) Icons.Default.Keyboard else Icons.Default.EmojiEmotions, if (emojiOpen) "Keyboard" else "Emoji",
                        tint = C.Sub, modifier = Modifier.size(22.dp))
                }
            }
            if (text.isBlank()) {
                IconButton(onClick = { openCamera() }) { Icon(Icons.Default.CameraAlt, "Camera", tint = C.Blue, modifier = Modifier.size(25.dp)) }
                IconButton(onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRec()
                    else micPerm.launch(Manifest.permission.RECORD_AUDIO)
                }) { Icon(Icons.Default.Mic, "Record voice message", tint = C.Blue, modifier = Modifier.size(25.dp)) }
            } else {
                IconButton(onClick = {
                    val t = text.trim()
                    val ed = editing
                    if (ed != null) { app.repo.editMessage(ed, t); editing = null; setText(""); preview = null }
                    else {
                        val pvSend = preview?.takeIf { t.contains(it.optString("url")) }
                        app.repo.sendText(peer, t, replyTo, preview = pvSend); setText(""); replyTo = null; preview = null; noPreviewFor = null
                    }
                }) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(C.Accent), contentAlignment = Alignment.Center) {
                        Icon(if (editing != null) Icons.Default.Done else Icons.AutoMirrored.Filled.Send, "Send", tint = C.OnAccent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        if (emojiOpen && contact?.blocked != true && !recording) EmojiPanel(
            onPick = { e ->
                val v = tf; val st = v.selection.min; val en = v.selection.max
                val s2 = v.text.substring(0, st) + e + v.text.substring(en)
                tf = TextFieldValue(s2, TextRange(st + e.length))
            },
            onBackspace = {
                val v = tf
                if (v.selection.collapsed && v.selection.start > 0) {
                    val before = v.text.substring(0, v.selection.start)
                    val bi = java.text.BreakIterator.getCharacterInstance(); bi.setText(before)
                    val cut = bi.preceding(before.length).coerceAtLeast(0)
                    tf = TextFieldValue(before.substring(0, cut) + v.text.substring(v.selection.start), TextRange(cut))
                } else if (!v.selection.collapsed) {
                    tf = TextFieldValue(v.text.substring(0, v.selection.min) + v.text.substring(v.selection.max), TextRange(v.selection.min))
                }
            },
        )
    } }

    if (attach) AttachGrid(
        onDismiss = { attach = false },
        onGallery = { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        onCamera = { openCamera() },
        onDocument = { pickDoc.launch(arrayOf("*/*")) },
        onLocation = { locSheet = true },
        onContact = { shareContact = true },
    )
    composeUris?.let { MediaComposer(peer, it) { composeUris = null } }
    if (locSheet) LocationSheet(peer) { locSheet = false }
    if (shareContact) ContactPicker("Share contact", multi = false, confirm = "", onDismiss = { shareContact = false }) { picked ->
        shareContact = false
        picked.firstOrNull()?.let { u -> app.db.getContact(u)?.let { app.repo.sendContact(peer, it) } }
    }
    onceView?.let { OnceViewer(it) { onceView = null } }

    menuFor?.let { m ->
        MessageMenu(
            m, onDismiss = { menuFor = null },
            onReply = { replyTo = m; menuFor = null },
            onForward = { forward = m; menuFor = null },
            onDelete = { deleteFor = m; menuFor = null },
        )
    }
    deleteFor?.let { m -> DeleteSheet(listOf(m)) { deleteFor = null } }
    deleteMany?.let { l -> DeleteSheet(l) { deleteMany = null; selected.clear() } }
    forwardMany?.let { l ->
        ContactPicker("Forward to…", multi = true, confirm = "Send", withGroups = true, onDismiss = { forwardMany = null }) { peers ->
            l.sortedBy { it.ts }.forEach { app.repo.forward(it, peers) }; forwardMany = null; selected.clear()
        }
    }
    infoFor?.let { m -> MessageInfo(m) { infoFor = null } }
    forward?.let { m ->
        ContactPicker("Forward to…", multi = true, confirm = "Send", withGroups = true, onDismiss = { forward = null }) { peers ->
            app.repo.forward(m, peers); forward = null
        }
    }
    if (showSafety && group != null) GroupInfo(group, onSearch = { showSafety = false; searching = true; emojiOpen = false }) { showSafety = false }
    else if (showSafety && contact != null) ContactInfo(contact, onSearch = { showSafety = false; searching = true; emojiOpen = false }) { showSafety = false }
    viewer?.let { path ->
        FullScreenDialog(onDismiss = { viewer = null }) {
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
private fun Bubble(
    m: Db.Msg, peerName: String, senderName: String? = null, nameOf: (String) -> String = { it }, onImage: (String) -> Unit, onRetry: () -> Unit, onLong: () -> Unit,
    highlight: String? = null, flash: Boolean = false,
    selecting: Boolean = false, isSelected: Boolean = false, onSelect: () -> Unit = {}, onSwipeReply: () -> Unit = {},
    onOnce: () -> Unit = {},
) {
    val once = App.get().repo.isOnce(m)
    val opened = once && m.meta?.contains("\"opened\":true") == true
    var dx by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val back by androidx.compose.animation.core.animateFloatAsState(if (dragging) dx else 0f, label = "swipe")
    val density = androidx.compose.ui.platform.LocalDensity.current
    val trigger = with(density) { 64.dp.toPx() }
    val app = App.get()
    val ctx = LocalContext.current
    val big = m.kind == "text" && m.reply == null && m.preview == null && bigEmoji(m.body)
    val fill = when { flash -> Color(0xFF3A3A1E); big -> Color.Transparent; m.out -> C.BubbleOut; else -> C.BubbleIn }
    val shape = if (m.out) RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
    val reactions = remember(m.reactions) {
        m.reactions?.let { r -> runCatching { JSONObject(r).let { j -> j.keys().asSequence().map { j.getString(it) }.toList() } }.getOrNull() }.orEmpty()
    }
    Column(
        Modifier.fillMaxWidth().background(if (isSelected) C.Text.copy(alpha = 0.12f) else Color.Transparent)
            .then(if (selecting) Modifier.clickable(onClick = onSelect) else Modifier)
            .padding(horizontal = 10.dp, vertical = 1.dp)
            .offset { androidx.compose.ui.unit.IntOffset((if (dragging) dx else back).toInt(), 0) }
            .then(if (selecting || m.kind == "deleted") Modifier else Modifier.pointerInput(m.id) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; dx = 0f },
                    onDragEnd = { if (dx > trigger) onSwipeReply(); dx = 0f; dragging = false },
                    onDragCancel = { dx = 0f; dragging = false },
                ) { change, d -> change.consume(); dx = (dx + d).coerceIn(0f, trigger * 1.6f) }
            }),
        horizontalAlignment = if (m.out) Alignment.End else Alignment.Start,
    ) {
        Column(
            Modifier.widthIn(max = 290.dp).clip(shape).background(fill)
                .combinedClickable(
                    onClick = {
                        when {
                            selecting -> onSelect()
                            m.status == -1 -> onRetry()
                            once -> if (!m.out && !opened && m.media != null) onOnce() else if (!m.out && !opened && m.kind == "video") App.get().repo.fetchMedia(m.id)
                            m.kind == "image" && m.media != null -> onImage(m.media)
                            m.kind == "file" || m.kind == "video" -> mediaTap(ctx, m)
                        }
                    },
                    onLongClick = { if (m.kind != "deleted") onLong() },
                )
                .padding(if ((m.kind == "image" || m.kind == "video") && !once) 4.dp else 0.dp),
        ) {
            if (senderName != null && !big) Text(senderName, color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.padding(start = 12.dp, end = 10.dp, top = 6.dp))
            if (m.fwd) Row(Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = C.Sub, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(3.dp))
                Text("Forwarded", color = C.Sub, fontSize = 12.sp, fontStyle = FontStyle.Italic)
            }
            m.reply?.let { r ->
                val j = remember(r) { runCatching { JSONObject(r) }.getOrNull() }
                if (j != null) Row(
                    Modifier.padding(6.dp).clip(RoundedCornerShape(8.dp)).background(C.Text.copy(alpha = 0.07f)).height(IntrinsicSize.Min),
                ) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(C.Accent))
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                        Text(if (j.optString("from") == app.prefs.username) "You" else if (senderName != null || m.peer.startsWith("g:")) nameOf(j.optString("from")) else peerName, color = C.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(j.optString("text"), color = C.Text.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            when (m.kind) {
                "image", "video" -> if (once) OnceBubble(m)
                else if (m.kind == "video") {
                    VideoBubble(m)
                    val cap = remember(m.meta) { runCatching { JSONObject(m.meta ?: "{}").optString("caption") }.getOrDefault("") }
                    if (cap.isNotBlank()) Text(remember(cap) { richText(cap, null) }, color = C.Text, fontSize = 16.sp, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp))
                } else if (m.media != null) {
                    AsyncImage(File(m.media), "Photo", contentScale = ContentScale.Crop,
                        modifier = Modifier.width(250.dp).heightIn(min = 120.dp, max = 340.dp).clip(RoundedCornerShape(14.dp)))
                    if (m.body.isNotBlank()) Text(remember(m.body, highlight) { richText(m.body, highlight) }, color = C.Text, fontSize = 16.sp,
                        modifier = Modifier.widthIn(max = 250.dp).padding(start = 8.dp, end = 8.dp, top = 6.dp))
                } else {
                    LaunchedEffect(m.id) { app.repo.fetchMedia(m.id) }
                    Box(Modifier.size(230.dp, 160.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x33000000)), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp), color = C.Accent, strokeWidth = 2.dp)
                    }
                }
                "voice" -> VoiceBubble(m)
                "file" -> FileBubble(m)
                "location" -> LocationBubble(m)
                "contact" -> ContactBubble(m)
                "deleted" -> Row(Modifier.padding(start = 12.dp, end = 10.dp, top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Block, null, tint = C.Sub, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (m.out) "You deleted this message" else "This message was deleted", color = C.Sub, fontSize = 15.sp, fontStyle = FontStyle.Italic)
                }
                else -> {
                    m.preview?.let { PreviewCard(it, Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp).widthIn(max = 278.dp)) }
                    if (big) Text(m.body, fontSize = 46.sp, lineHeight = 54.sp, modifier = Modifier.padding(horizontal = 4.dp))
                    else Text(remember(m.body, highlight) { richText(m.body, highlight) }, color = C.Text, fontSize = 16.5.sp, lineHeight = 21.sp,
                        modifier = Modifier.padding(start = 12.dp, end = 10.dp, top = 7.dp))
                }
            }
            Row(Modifier.align(Alignment.End).padding(start = 8.dp, end = 8.dp, bottom = 5.dp, top = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                if (m.edited) { Text("Edited", color = C.Sub, fontSize = 11.5.sp); Spacer(Modifier.width(4.dp)) }
                if (m.starred) { Icon(Icons.Default.Star, "Starred", tint = C.Sub, modifier = Modifier.size(12.dp)); Spacer(Modifier.width(3.dp)) }
                Text(clock(m.ts), color = C.Sub, fontSize = 11.5.sp)
                if (m.out && m.kind != "deleted") { Spacer(Modifier.width(3.dp)); Ticks(m.status) }
            }
        }
        if (reactions.isNotEmpty()) {
            Text(
                reactions.groupingBy { it }.eachCount().entries.joinToString(" ") { (e, n) -> if (n > 1) "$e $n" else e },
                fontSize = 14.sp,
                modifier = Modifier.offset(y = (-6).dp).padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp)).background(C.Menu)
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
                Modifier.clip(RoundedCornerShape(28.dp)).background(C.Menu).padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                REACTIONS.forEach { e ->
                    Box(
                        Modifier.size(42.dp).clip(CircleShape).background(if (e == mine) C.Cell else Color.Transparent)
                            .clickable { app.repo.react(m, if (e == mine) "" else e); onDismiss() },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 24.sp) }
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Menu)) {
                MenuItem("Reply", Icons.AutoMirrored.Filled.Reply, onClick = onReply)
                if (m.kind == "text") MenuItem("Copy", Icons.Default.ContentCopy) { clip.setText(AnnotatedString(m.body)); onDismiss() }
                if (m.kind == "text" || m.media != null) MenuItem("Forward", Icons.AutoMirrored.Filled.ArrowForward, onClick = onForward)
                MenuItem(if (m.starred) "Unstar" else "Star", if (m.starred) Icons.Default.StarBorder else Icons.Default.Star) {
                    app.repo.setStarred(m, !m.starred); onDismiss()
                }
                val ctx = LocalContext.current
                if (m.media != null && m.kind in setOf("file", "video", "image")) MenuItem("Share", Icons.Default.Share) {
                    val mime = runCatching { JSONObject(m.meta ?: "{}").optString("mime") }.getOrNull()
                    Files.share(ctx, m.media, if (m.kind == "image") "image/jpeg" else mime); onDismiss()
                }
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
private fun DeleteSheet(list: List<Db.Msg>, onClose: () -> Unit) {
    val app = App.get()
    val everyone = list.isNotEmpty() && list.all { app.repo.canDeleteForEveryone(it) }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Menu)) {
                Text(if (list.size > 1) "Delete ${list.size} messages?" else "Delete message?", color = C.Sub, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(14.dp))
                HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                if (everyone) {
                    SheetButton("Delete for everyone", C.Danger) { list.forEach { app.repo.deleteForEveryone(it) }; onClose() }
                    HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                }
                SheetButton("Delete for me", C.Danger) { list.forEach { app.repo.deleteForMe(it) }; onClose() }
            }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Menu)) {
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
            modifier = Modifier.size(38.dp).clip(CircleShape).background(if (m.out) C.Text.copy(alpha = 0.12f) else C.Accent),
        ) {
            if (m.media == null) CircularProgressIndicator(Modifier.size(18.dp), color = C.Text, strokeWidth = 2.dp)
            else Icon(if (isMe) Icons.Default.Pause else Icons.Default.PlayArrow, if (isMe) "Pause" else "Play",
                tint = if (m.out) C.Text else C.OnAccent)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(C.Text.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxWidth(if (isMe) progress else 0f).height(4.dp).background(C.Text))
            }
            Spacer(Modifier.height(4.dp))
            Text(durText(if (isMe) (dur * progress).toLong() else dur), color = C.Sub, fontSize = 12.sp)
        }
    }
}

/** tap on the name in the chat header: disappearing messages, mute, block, safety number */
@Composable
private fun ContactInfo(c: Db.Contact, onSearch: () -> Unit, onClose: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var showNumber by remember { mutableStateOf(false) }
    var pickTimer by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    val sw = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = C.Accent, checkedThumbColor = C.OnAccent)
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
                IosRow("Search", Icons.Default.Search, C.Blue, onClick = onSearch)
                IosRow("Disappearing messages", Icons.Default.Timer, Color(0xFF5856D6),
                    value = when { c.ephemeral >= 7 * 86400 -> "7 days"; c.ephemeral > 0 -> "24 hours"; else -> "Off" }) { pickTimer = true }
                IosRow("Mute", Icons.AutoMirrored.Filled.VolumeOff, Color(0xFFFF9F0A), chevron = false, trailing = {
                    androidx.compose.material3.Switch(c.muted, { app.repo.setMuted(c.username, it) }, colors = sw)
                })
                IosRow(if (c.verified) "Verified" else "Safety number", Icons.Default.VerifiedUser, C.Accent) { showNumber = !showNumber }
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
