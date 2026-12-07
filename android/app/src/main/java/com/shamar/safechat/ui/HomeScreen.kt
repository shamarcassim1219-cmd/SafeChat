package com.shamar.safechat.ui

import androidx.compose.material.icons.filled.Groups

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.draw.alpha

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
import androidx.compose.runtime.LaunchedEffect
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
    var tab by rememberSaveable { mutableIntStateOf(0) } // 0 Chats, 1 Updates, 2 Calls, 3 Settings
    val chats = remember(ver) { app.db.chats() }
    val unread = chats.count { it.unread > 0 && !it.archived }
    val newStatus = remember(ver) { app.db.statuses().any { !it.viewed && it.owner != app.prefs.username } }
    val missed = remember(ver) { app.db.calls().takeWhile { !it.out && it.result in setOf("missed", "declined") }.size }
    androidx.activity.compose.BackHandler(enabled = tab != 0) { tab = 0 }

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> ChatsTab(chats, onOpenChat, onSettings = { tab = 3 })
                    1 -> StatusTab(ver)
                    2 -> CallsTab(ver, onOpenChat)
                    3 -> SettingsTab(onOpenChat)
                }
            }
            IosTabBar(
                listOf(
                    TabItem("Chats", Icons.AutoMirrored.Filled.Chat, badge = unread),
                    TabItem("Updates", Icons.Default.DonutLarge, dot = newStatus),
                    TabItem("Calls", Icons.Default.Call, badge = missed),
                    TabItem("Settings", Icons.Default.Settings),
                ),
                tab,
            ) { tab = it }
        }
    }
}

@Composable
private fun ChatsTab(chats: List<Db.Chat>, onOpen: (String) -> Unit, onSettings: () -> Unit) {
    val app = App.get()
    val status by app.relay.status.collectAsState()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) } // 0 All, 1 Unread, 2 Pinned
    var selectContact by remember { mutableStateOf(false) }
    var showArchived by remember { mutableStateOf(false) }
    var showLocked by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var actionsFor by remember { mutableStateOf<Db.Chat?>(null) }
    var menu by remember { mutableStateOf(false) }
    var starred by remember { mutableStateOf(false) }
    val archivedCount = chats.count { it.archived && !it.locked }
    val lockedCount = chats.count { it.locked }
    val unreadCount = chats.count { it.unread > 0 && !it.archived }
    var statusPhoto by remember { mutableStateOf<android.net.Uri?>(null) }
    val pick = rememberPhotoPicker { uri -> statusPhoto = uri }
    val lockedPeers = chats.filter { it.locked }.map { it.peer }.toSet()
    val hits = remember(query, chats) {
        if (query.trim().length >= 2) app.db.search(query.trim()).filter { it.peer !in lockedPeers } else emptyList()
    }
    val shown = chats.filter {
        (if (showLocked) it.locked else !it.locked && it.archived == showArchived) &&
            (query.isBlank() || it.name.contains(query, true) || it.peer.contains(query, true)) &&
            when (filter) { 1 -> it.unread > 0; 2 -> it.pinned; 3 -> it.peer.startsWith("g:"); else -> true }
    }
    androidx.activity.compose.BackHandler(enabled = showArchived || showLocked) { showArchived = false; showLocked = false }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                if (showLocked) TopBar("Locked chats", onBack = { showLocked = false })
                else if (showArchived) TopBar("Archived", onBack = { showArchived = false })
                else LargeTitle(
                    if (status.online) "SafeChat" else "Connecting…",
                    right = {
                        IconButton(onClick = pick) { Icon(Icons.Default.CameraAlt, "Camera", tint = C.Text) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = C.Text) }
                            DropdownMenu(menu, { menu = false }, containerColor = C.Menu) {
                                DropdownMenuItem({ Text("New chat", color = C.Text) }, { menu = false; selectContact = true })
                                DropdownMenuItem({ Text("Starred", color = C.Text) }, { menu = false; starred = true })
                                DropdownMenuItem({ Text("Archived", color = C.Text) }, { menu = false; showArchived = true })
                                DropdownMenuItem({ Text("Settings", color = C.Text) }, { menu = false; onSettings() })
                            }
                        }
                    },
                )
                if (!showArchived && !showLocked) {
                    SearchField(query, { query = it }, "Search")
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item { Chip("All", filter == 0) { filter = 0 } }
                        item { Chip("Unread", filter == 1, unreadCount) { filter = 1 } }
                        item { Chip("Pinned", filter == 2) { filter = 2 } }
                        item { Chip("Groups", filter == 3) { filter = 3 } }
                    }
                }
            }
            if (!showArchived && !showLocked && lockedCount > 0 && query.isBlank()) item {
                Row(
                    Modifier.fillMaxWidth().clickable { askPhoneLock(ctx, "Locked chats") { showLocked = true } }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Lock, null, tint = C.Sub, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text("Locked chats", color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("$lockedCount", color = C.Sub, fontSize = 14.sp)
                }
            }
            if (!showArchived && !showLocked && archivedCount > 0 && query.isBlank()) item {
                Row(
                    Modifier.fillMaxWidth().clickable { showArchived = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Archive, null, tint = C.Sub, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text("Archived", color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("$archivedCount", color = C.Sub, fontSize = 14.sp)
                }
            }
            if (shown.isEmpty() && hits.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Lock, null, tint = C.Sub, modifier = Modifier.size(34.dp))
                }
            }
            items(shown, key = { it.peer }) { c -> ChatRow(c, onLong = { actionsFor = c }) { onOpen(c.peer) } }
            if (hits.isNotEmpty()) {
                item {
                    Text("Messages", color = C.Sub, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
                }
                items(hits, key = { "m" + it.id }) { m -> MessageHitRow(m, query.trim()) { app.jumpTo = m.id; onOpen(m.peer) } }
            }
            item { Spacer(Modifier.height(90.dp)) }
        }
        if (!showArchived && !showLocked) Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Fab(Icons.AutoMirrored.Filled.Message, "New chat") { selectContact = true }
        }
    }
    actionsFor?.let { ChatActions(it) { actionsFor = null } }
    if (selectContact) SelectContactScreen(onClose = { selectContact = false }) { selectContact = false; onOpen(it) }
    if (starred) StarredScreen(onClose = { starred = false }) { m -> starred = false; app.jumpTo = m.id; onOpen(m.peer) }
    statusPhoto?.let { PhotoStatusComposer(it) { statusPhoto = null } }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(c: Db.Chat, onLong: () -> Unit, onClick: () -> Unit) {
    val app = App.get()
    val typing by app.repo.typing.collectAsState()
    val presence by app.repo.presence.collectAsState()
    val isTyping = (typing[c.peer] ?: 0L) > System.currentTimeMillis()
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Avatar(c.name, 54.dp, c.avatar, group = c.peer.startsWith("g:"))
            if (presence[c.peer]?.online == true) Box(
                Modifier.align(Alignment.BottomEnd).size(14.dp).clip(CircleShape).background(C.Text).border(2.5.dp, C.Bg, CircleShape),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, color = C.Text, fontWeight = FontWeight.Medium, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(timeShort(c.ts), color = if (c.unread > 0) C.Text else C.Sub, fontSize = 13.sp,
                    fontWeight = if (c.unread > 0) FontWeight.SemiBold else FontWeight.Normal)
            }
            Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isTyping) Text("typing…", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                else {
                    if (c.lastOut) { Ticks(c.lastStatus); Spacer(Modifier.width(3.dp)) }
                    val who = if (c.peer.startsWith("g:") && !c.lastOut && c.lastSender != null)
                        (app.db.getContact(c.lastSender)?.name ?: c.lastSender) + ": " else ""
                    Text(who + c.last, color = C.Sub, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                if (c.muted) Icon(Icons.AutoMirrored.Filled.VolumeOff, "Muted", tint = C.Sub, modifier = Modifier.padding(start = 6.dp).size(17.dp))
                if (c.pinned) Icon(Icons.Default.PushPin, "Pinned", tint = C.Sub, modifier = Modifier.padding(start = 6.dp).size(17.dp))
                if (c.unread > 0) Box(
                    Modifier.padding(start = 6.dp).heightIn(min = 21.dp).widthIn(min = 21.dp).clip(CircleShape).background(C.Accent).padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("${c.unread}", color = C.OnAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** WhatsApp "Select contact": new contact (username / link / QR), invite, contact list */
@Composable
fun SelectContactScreen(onClose: () -> Unit, onOpen: (String) -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val ver by app.repo.changes.collectAsState()
    val contacts = remember(ver) { app.db.contacts() }
    val phoneOnly by app.repo.phoneOnly.collectAsState()
    var allowed by remember { mutableStateOf(app.repo.contactsAllowed()) }
    var syncing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun sync() { syncing = true; scope.launch { app.repo.syncPhoneContacts(); syncing = false } }
    val askContacts = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { ok -> allowed = ok; if (ok) sync() }
    LaunchedEffect(Unit) { if (allowed) sync() }
    var searching by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    var newContact by remember { mutableStateOf(false) }
    var newGroup by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf<String?>(null) }
    val shown = contacts.filter { q.isBlank() || it.name.contains(q, true) || it.username.contains(q, true) }
    fun scan() {
        GmsBarcodeScanning.getClient(ctx).startScan().addOnSuccessListener { code -> code.rawValue?.let { scanned = it; newContact = true } }
    }
    FullScreenDialog(onDismiss = onClose, followTheme = true) {
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            if (searching) Row(Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { searching = false; q = "" }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = C.Text) }
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text("Search name or username…", color = C.Sub, fontSize = 17.sp)
                    androidx.compose.foundation.text.BasicTextField(q, { q = it }, singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = C.Text, fontSize = 17.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(C.Text), modifier = Modifier.fillMaxWidth())
                }
            } else TopBar("Select contact", "${contacts.size} contacts", onBack = onClose) {
                IconButton(onClick = { searching = true }) { Icon(Icons.Default.Search, "Search", tint = C.Text) }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                if (!searching) {
                    item { ActionRow(Icons.Default.Groups, "New group") { newGroup = true } }
                    item { ActionRow(Icons.Default.PersonAdd, "New contact", trailing = {
                        IconButton(onClick = { scan() }) { Icon(Icons.Default.QrCode2, "Scan QR code", tint = C.Text) }
                    }) { scanned = null; newContact = true } }
                    item { ActionRow(Icons.Default.QrCodeScanner, "Scan QR code") { scan() } }
                    item { ActionRow(Icons.Default.Share, "Invite a friend") {
                        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, "Chat with me on SafeChat: " + app.repo.inviteLink()), null))
                    } }
                    if (!allowed) item {
                        Column(
                            Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Cell).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Find people you know", color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text("Allow access to your contacts", color = C.Sub, fontSize = 14.sp)
                            Text("Allow", color = C.OnAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(C.Accent)
                                    .clickable { askContacts.launch(android.Manifest.permission.READ_CONTACTS) }.padding(horizontal = 22.dp, vertical = 9.dp))
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Contacts on SafeChat", color = C.Sub, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            if (syncing) androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = C.Sub, strokeWidth = 1.5.dp)
                        }
                    }
                }
                items(shown, key = { it.username }) { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(c.username) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.then(if (c.blocked) Modifier.alpha(0.45f) else Modifier)) { Avatar(c.name, 48.dp, c.avatar) }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, color = if (c.blocked) C.Sub else C.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (c.blocked) "Blocked" else c.about.ifBlank { "@" + c.username }, color = C.Sub, fontSize = 14.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontStyle = if (c.blocked) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal)
                        }
                    }
                }
                val invite = phoneOnly.filter { q.isBlank() || it.name.contains(q, true) || it.email.contains(q, true) }
                if (allowed && invite.isNotEmpty()) {
                    item {
                        Text("Invite to SafeChat", color = C.Sub, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp))
                    }
                    items(invite, key = { "p" + it.email }) { p ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(p.name, 44.dp, null)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.name, color = C.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(p.email, color = C.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("Invite", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable {
                                    runCatching {
                                        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:" + p.email))
                                            .putExtra(android.content.Intent.EXTRA_SUBJECT, "Chat with me on SafeChat")
                                            .putExtra(android.content.Intent.EXTRA_TEXT, "Chat with me on SafeChat: " + app.repo.inviteLink()))
                                    }
                                }.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                }
                item { Spacer(Modifier.navigationBarsPadding().height(16.dp)) }
            }
        }
    }
    if (newGroup) NewGroupFlow(onClose = { newGroup = false }) { newGroup = false; onOpen(it) }
    if (newContact) NewChatDialog(initial = scanned, onDismiss = { newContact = false }, onOpen = { newContact = false; onOpen(it) })
}

@Composable
private fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(C.Accent), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = C.OnAccent, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(16.dp))
        Text(title, color = C.Text, fontSize = 17.sp, modifier = Modifier.weight(1f))
        if (trailing != null) trailing()
    }
}

/** start a chat: username, invite link, or scan a QR code */
@Composable
fun NewChatDialog(initial: String? = null, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(initial ?: "") }
    var joinCode by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun go(input: String) {
        busy = true; err = null
        scope.launch {
            try {
                val t = input.trim()
                if (t.contains("/g/")) { joinCode = app.repo.groupCode(t); return@launch }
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

    joinCode?.let { code -> JoinGroupDialog(code, onClose = { joinCode = null }) { joinCode = null; onOpen(it) }; return }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.Surface,
        title = { Text("New contact") },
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
fun ContactPicker(
    title: String, multi: Boolean, confirm: String, onDismiss: () -> Unit,
    exclude: Set<String> = emptySet(), withGroups: Boolean = false, initial: Set<String> = emptySet(), onPick: (List<String>) -> Unit,
) {
    val app = App.get()
    val contacts = remember {
        val groups = if (withGroups) app.db.groups().filter { !it.left }.mapNotNull { app.db.getContact(it.peer) } else emptyList()
        (groups + app.db.contacts()).filter { it.username !in exclude }
    }
    val picked = remember { mutableStateListOf<String>().apply { addAll(initial) } }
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
                        Avatar(c.name, 40.dp, c.avatar, group = c.username.startsWith("g:"))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, color = C.Text, fontSize = 16.sp)
                            Text(if (c.username.startsWith("g:")) "Group" else "@" + c.username, color = C.Sub, fontSize = 13.sp)
                        }
                        if (multi) Box(
                            Modifier.size(24.dp).clip(CircleShape).background(if (on) C.Accent else Color.Transparent).border(1.5.dp, if (on) C.Accent else C.Sub, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { if (on) Icon(Icons.Default.Check, null, tint = C.OnAccent, modifier = Modifier.size(16.dp)) }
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
        Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).background(C.Menu)) {
            Text(c.name, color = C.Sub, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(14.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
            SheetItem(if (c.pinned) "Unpin" else "Pin", Icons.Default.PushPin) {
                if (!app.repo.setPinned(c.peer, !c.pinned)) android.widget.Toast.makeText(ctx, "You can only pin up to 3 chats", android.widget.Toast.LENGTH_SHORT).show()
                onClose()
            }
            SheetItem(if (c.muted) "Unmute" else "Mute", Icons.AutoMirrored.Filled.VolumeOff) { app.repo.setMuted(c.peer, !c.muted); onClose() }
            SheetItem(if (c.archived) "Unarchive" else "Archive", Icons.Default.Archive) { app.repo.setArchived(c.peer, !c.archived); onClose() }
            SheetItem(if (c.locked) "Unlock chat" else "Lock chat", Icons.Default.Lock) {
                askPhoneLock(ctx, if (c.locked) "Unlock chat" else "Lock chat") { app.repo.setLocked(c.peer, !c.locked) }
                onClose()
            }
            if (!c.peer.startsWith("g:")) SheetItem(if (contact?.blocked == true) "Unblock" else "Block", Icons.Default.Block, danger = contact?.blocked != true) {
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
