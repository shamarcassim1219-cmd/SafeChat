package com.shamar.safechat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Archive
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.shamar.safechat.App
import com.shamar.safechat.Db
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(onOpenChat: (String) -> Unit) {
    val app = App.get()
    val ver by app.repo.changes.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(2) } // 0 Status, 1 Calls, 2 Chats, 3 Settings
    val chats = remember(ver) { app.db.chats() }
    val unread = chats.sumOf { it.unread }
    val newStatus = remember(ver) { app.db.statuses().any { !it.viewed && it.owner != app.prefs.username } }

    GlassBackground { Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            IosTabBar(
                listOf(
                    TabItem("Status", Icons.Default.DonutLarge, dot = newStatus),
                    TabItem("Calls", Icons.Default.Call),
                    TabItem("Chats", Icons.AutoMirrored.Filled.Chat, badge = unread),
                    TabItem("Settings", Icons.Default.Settings),
                ),
                tab,
            ) { tab = it }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
            when (tab) {
                0 -> StatusTab(ver)
                1 -> CallsTab(ver, onOpenChat)
                2 -> ChatsTab(chats, onOpenChat)
                3 -> SettingsTab()
            }
        }
    } }
}

@Composable
private fun ChatsTab(chats: List<Db.Chat>, onOpen: (String) -> Unit) {
    val app = App.get()
    val status by app.relay.status.collectAsState()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var newChat by remember { mutableStateOf(false) }
    var showArchived by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<Db.Chat?>(null) }
    val archivedCount = chats.count { it.archived }
    var statusPhoto by remember { mutableStateOf<android.net.Uri?>(null) }
    val pick = rememberPhotoPicker { uri -> statusPhoto = uri }
    val shown = chats.filter {
        it.archived == showArchived &&
            (query.isBlank() || it.name.contains(query, true) || it.last.contains(query, true)) && (filter == 0 || it.unread > 0)
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            LargeTitle(
                when { showArchived -> "Archived"; status.online -> "Chats"; else -> "Connecting…" },
                left = {
                    if (showArchived) IconButton(onClick = { showArchived = false }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", tint = C.Blue, modifier = Modifier.size(32.dp))
                    } else IconButton(onClick = { newChat = true }) { Icon(Icons.Default.QrCodeScanner, "Scan QR or add contact", tint = C.Blue) }
                },
                right = {
                    IconButton(onClick = pick) { Icon(Icons.Default.CameraAlt, "Post a photo status", tint = C.Blue) }
                    IconButton(onClick = { newChat = true }) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(C.Accent), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Add, "New chat", tint = Color.Black, modifier = Modifier.size(20.dp))
                        }
                    }
                },
            )
            SearchField(query, { query = it })
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("All", "Unread").forEachIndexed { i, t ->
                    Text(
                        t, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (filter == i) C.Accent else Color(0xFFEBEBF5),
                        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (filter == i) Color(0xFF0F3A22) else C.Cell)
                            .clickable { filter = i }.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }
        if (shown.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Lock, null, tint = C.Sub, modifier = Modifier.size(36.dp))
                Text(if (chats.isEmpty()) "No chats yet. Tap + to start one." else "Nothing here", color = C.Sub, fontSize = 15.sp)
            }
        }
        if (!showArchived && archivedCount > 0) item {
            Row(
                Modifier.fillMaxWidth().clickable { showArchived = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Archive, null, tint = C.Sub, modifier = Modifier.padding(horizontal = 14.dp).size(22.dp))
                Text("Archived", color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text("$archivedCount", color = C.Sub, fontSize = 15.sp)
            }
        }
        items(shown, key = { it.peer }) { c -> ChatRow(c, onLong = { actionsFor = c }) { onOpen(c.peer) } }
    }
    actionsFor?.let { ChatActions(it) { actionsFor = null } }

    if (newChat) NewChatDialog(onDismiss = { newChat = false }, onOpen = { newChat = false; onOpen(it) })
    statusPhoto?.let { PhotoStatusComposer(it) { statusPhoto = null } }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(c: Db.Chat, onLong: () -> Unit, onClick: () -> Unit) {
    val app = App.get()
    val typing by app.repo.typing.collectAsState()
    val presence by app.repo.presence.collectAsState()
    val isTyping = (typing[c.peer] ?: 0L) > System.currentTimeMillis()
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(start = 16.dp).height(76.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Avatar(c.name, 52.dp, c.avatar)
            if (presence[c.peer]?.online == true) Box(
                Modifier.align(Alignment.BottomEnd).size(14.dp).clip(CircleShape).background(C.Accent).border(2.5.dp, C.Bg, CircleShape),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).fillMaxSize()) {
            Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.name, color = C.Text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(timeShort(c.ts), color = if (c.unread > 0) C.Accent else C.Sub, fontSize = 15.sp)
                }
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isTyping) Text("typing…", color = C.Accent, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    else {
                        if (c.lastOut) { Ticks(c.lastStatus); Spacer(Modifier.width(3.dp)) }
                        Text(c.last, color = C.Sub, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                    if (c.muted) Icon(Icons.AutoMirrored.Filled.VolumeOff, "Muted", tint = C.Sub, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                    if (c.pinned) Icon(Icons.Default.PushPin, "Pinned", tint = C.Sub, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                    if (c.unread > 0) Box(
                        Modifier.heightIn(min = 20.dp).clip(CircleShape).background(C.Accent).padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("${c.unread}", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
        }
    }
}

/** start a chat: username, invite link, or scan a QR code */
@Composable
fun NewChatDialog(onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun go(input: String) {
        busy = true; err = null
        scope.launch {
            try {
                val t = input.trim()
                val user = if (t.contains('/') || t.length > 20) app.repo.openInvite(t) else {
                    val u = t.lowercase().removePrefix("@")
                    if (u == app.prefs.username) throw IllegalArgumentException("That's your own username")
                    app.repo.contact(u, refresh = true)?.username
                        ?: throw IllegalArgumentException("No user named '$u'. If they're private, ask for their invite link.")
                }
                onOpen(user)
            } catch (e: IllegalArgumentException) { err = e.message }
            catch (e: Exception) { err = e.message ?: "Couldn't find that user" }
            finally { busy = false }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.Surface,
        title = { Text("New chat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(text, { text = it }, label = { Text("Username or invite link") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                err?.let { Text(it, color = C.Danger, fontSize = 13.sp) }
                HorizontalDivider(color = C.Sep)
                Row(
                    Modifier.fillMaxWidth().clickable {
                        GmsBarcodeScanning.getClient(ctx).startScan()
                            .addOnSuccessListener { code -> code.rawValue?.let { go(it) } }
                            .addOnFailureListener { err = "Couldn't open the scanner" }
                    }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.QrCodeScanner, null, tint = C.Blue)
                    Spacer(Modifier.width(12.dp))
                    Text("Scan QR code", color = C.Blue, fontSize = 16.sp)
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy && text.isNotBlank(), onClick = { go(text) }) { Text("Chat", color = C.Blue) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.Blue) } },
    )
}

/** pick one or more contacts (forward, new call) */
@Composable
fun ContactPicker(title: String, multi: Boolean, confirm: String, onDismiss: () -> Unit, onPick: (List<String>) -> Unit) {
    val app = App.get()
    val contacts = remember { app.db.contacts() }
    val picked = remember { mutableStateListOf<String>() }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.Surface,
        title = { Text(title) },
        text = {
            if (contacts.isEmpty()) Text("No contacts yet.", color = C.Sub)
            else LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(contacts, key = { it.username }) { c ->
                    val on = c.username in picked
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (!multi) { onPick(listOf(c.username)); return@clickable }
                            if (on) picked.remove(c.username) else picked.add(c.username)
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(c.name, 40.dp, c.avatar)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, color = C.Text, fontSize = 16.sp)
                            Text("@" + c.username, color = C.Sub, fontSize = 13.sp)
                        }
                        if (multi) Box(
                            Modifier.size(24.dp).clip(CircleShape).background(if (on) C.Accent else Color.Transparent).border(1.5.dp, if (on) C.Accent else C.Sub, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { if (on) Icon(Icons.Default.Check, null, tint = Color.Black, modifier = Modifier.size(16.dp)) }
                    }
                }
            }
        },
        confirmButton = { if (multi) TextButton(enabled = picked.isNotEmpty(), onClick = { onPick(picked.toList()) }) { Text(confirm, color = C.Blue) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.Blue) } },
    )
}


/** long-press on a chat: pin, mute, archive, block, delete (WhatsApp style) */
@Composable
private fun ChatActions(c: Db.Chat, onClose: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    val contact = remember(c.peer) { app.db.getContact(c.peer) }
    var confirm by remember { mutableStateOf<String?>(null) } // "block" | "delete"
    val ctx = LocalContext.current
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).background(C.Surface)) {
            Text(c.name, color = C.Sub, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(14.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
            SheetItem(if (c.pinned) "Unpin" else "Pin", Icons.Default.PushPin) {
                if (!app.repo.setPinned(c.peer, !c.pinned)) android.widget.Toast.makeText(ctx, "You can only pin up to 3 chats", android.widget.Toast.LENGTH_SHORT).show()
                onClose()
            }
            SheetItem(if (c.muted) "Unmute" else "Mute", Icons.AutoMirrored.Filled.VolumeOff) { app.repo.setMuted(c.peer, !c.muted); onClose() }
            SheetItem(if (c.archived) "Unarchive" else "Archive", Icons.Default.Archive) { app.repo.setArchived(c.peer, !c.archived); onClose() }
            SheetItem(if (contact?.blocked == true) "Unblock" else "Block", Icons.Default.Block, danger = contact?.blocked != true) {
                if (contact?.blocked == true) { scope.launch { runCatching { app.repo.block(c.peer, false) } }; onClose() } else confirm = "block"
            }
            SheetItem("Delete chat", Icons.Default.Delete, danger = true, last = true) { confirm = "delete" }
        }
    }
    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null }, containerColor = C.Surface,
            title = { Text(if (what == "block") "Block ${c.name}?" else "Delete this chat?") },
            confirmButton = {
                TextButton(onClick = {
                    if (what == "block") scope.launch { runCatching { app.repo.block(c.peer, true) } } else app.repo.deleteChat(c.peer)
                    confirm = null; onClose()
                }) { Text(if (what == "block") "Block" else "Delete", color = C.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel", color = C.Blue) } },
        )
    }
}

@Composable
fun SheetItem(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, danger: Boolean = false, last: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = if (danger) C.Danger else C.Text, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Icon(icon, null, tint = if (danger) C.Danger else C.Text, modifier = Modifier.size(20.dp))
        }
        if (!last) HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
    }
}
