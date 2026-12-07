package com.shamar.safechat.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shamar.safechat.App
import com.shamar.safechat.Db
import kotlinx.coroutines.launch

/** Group info: name, members, admins, invite link, leave */
@Composable
fun GroupInfo(g0: Db.Group, onSearch: () -> Unit, onClose: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val ver by app.repo.changes.collectAsState()
    val g = remember(ver) { app.db.getGroup(g0.id) ?: g0 }
    val chat = remember(ver) { app.db.getContact(g.peer) }
    val me = app.prefs.username ?: ""
    val admin = me in g.admins && !g.left
    var rename by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var memberMenu by remember { mutableStateOf<String?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var pickTimer by remember { mutableStateOf(false) }
    fun run(block: suspend () -> Unit) = scope.launch {
        try { block() } catch (e: Exception) { Toast.makeText(ctx, e.message ?: "Couldn't do that", Toast.LENGTH_SHORT).show() }
    }
    LaunchedEffect(g.id) { app.repo.syncGroup(g.id) }
    val members = remember(g) { g.members.sortedWith(compareBy({ it != me }, { it !in g.admins }, { app.db.getContact(it)?.name?.lowercase() ?: it })) }

    FullScreenDialog(onDismiss = onClose, followTheme = true) {
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            TopBar("Group info", onBack = onClose)
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(g.name, 96.dp, null, group = true)
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                            Text(g.name, color = C.Text, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                            if (admin) IconButton(onClick = { rename = true }) { Icon(Icons.Default.Edit, "Rename", tint = C.Sub, modifier = Modifier.size(20.dp)) }
                        }
                        Text("Group · ${g.members.size} members", color = C.Sub, fontSize = 15.sp)
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                    IosRow("Search", Icons.Default.Search, onClick = onSearch)
                    IosRow("Mute notifications", Icons.AutoMirrored.Filled.VolumeOff, trailing = {
                        AppSwitch(chat?.muted == true) { app.repo.setMuted(g.peer, it) }
                    })
                    IosRow("Disappearing messages", Icons.Default.Timer,
                        subtitle = when { (chat?.ephemeral ?: 0) >= 7 * 86400 -> "7 days"; (chat?.ephemeral ?: 0) > 0 -> "24 hours"; else -> "Off" }) { pickTimer = true }
                    if (admin) {
                        HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                        IosGroup("Invite link") {
                            val link = app.repo.groupLink(g)
                            IosRow("Share link", Icons.Default.Share, subtitle = link) {
                                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, "Join \"${g.name}\" on SafeChat: $link"), null))
                            }
                            IosRow("Copy link", Icons.Default.ContentCopy) { clip.setText(AnnotatedString(link)); Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show() }
                            IosRow("Reset link", Icons.Default.Refresh) { run { app.repo.resetGroupInvite(g.peer) } }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                    Text("${g.members.size} members", color = C.Sub, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp))
                    if (admin) Row(
                        Modifier.fillMaxWidth().clickable { adding = true }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(C.Accent), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.PersonAdd, null, tint = C.OnAccent, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(16.dp))
                        Text("Add members", color = C.Text, fontSize = 17.sp)
                    }
                }
                items(members, key = { it }) { u ->
                    val c = remember(u, ver) { app.db.getContact(u) }
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = u != me) { memberMenu = u }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(c?.name ?: u, 44.dp, if (u == me) app.repo.myAvatar() else c?.avatar)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (u == me) "You" else c?.name ?: u, color = C.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(c?.about?.takeIf { it.isNotBlank() } ?: "@$u", color = C.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (u in g.admins) Text("Admin", color = C.Sub, fontSize = 12.sp,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(C.Cell).padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                }
                item {
                    HorizontalDivider(thickness = 0.5.dp, color = C.Sep, modifier = Modifier.padding(top = 8.dp))
                    if (!g.left) IosRow("Exit group", Icons.AutoMirrored.Filled.ExitToApp, danger = true) { confirmLeave = true }
                    else IosRow("Delete group", Icons.Default.Delete, danger = true) { app.repo.deleteChat(g.peer); onClose() }
                    Spacer(Modifier.navigationBarsPadding().height(24.dp))
                }
            }
        }
    }

    if (rename) {
        var v by remember { mutableStateOf(g.name) }
        AlertDialog(
            onDismissRequest = { rename = false }, containerColor = C.Surface,
            title = { Text("Group name") },
            text = { OutlinedTextField(v, { v = it.take(60) }, singleLine = true) },
            confirmButton = { TextButton(enabled = v.isNotBlank(), onClick = { rename = false; run { app.repo.renameGroup(g.peer, v.trim()) } }) { Text("Save", color = C.Text) } },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("Cancel", color = C.Sub) } },
        )
    }
    if (adding) ContactPicker("Add members", multi = true, confirm = "Add", onDismiss = { adding = false }, exclude = g.members.toSet()) { picked ->
        adding = false; run { app.repo.addToGroup(g.peer, picked) }
    }
    memberMenu?.let { u ->
        val c = app.db.getContact(u)
        AlertDialog(
            onDismissRequest = { memberMenu = null }, containerColor = C.Surface,
            title = { Text(c?.name ?: u) },
            text = {
                Column {
                    MenuLine("Message") { memberMenu = null; onClose(); app.navigate.value = u }
                    if (admin) MenuLine(if (u in g.admins) "Dismiss as admin" else "Make group admin") {
                        memberMenu = null; run { app.repo.setGroupAdmin(g.peer, u, u !in g.admins) }
                    }
                    if (admin && u != g.owner) MenuLine("Remove from group", danger = true) { memberMenu = null; run { app.repo.removeFromGroup(g.peer, u) } }
                }
            },
            confirmButton = { TextButton(onClick = { memberMenu = null }) { Text("Cancel", color = C.Sub) } },
        )
    }
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false }, containerColor = C.Surface,
        title = { Text("Exit \"${g.name}\"?") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; run { app.repo.leaveGroup(g.peer) } }) { Text("Exit", color = C.Danger) } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel", color = C.Sub) } },
    )
    if (pickTimer) AlertDialog(
        onDismissRequest = { pickTimer = false }, containerColor = C.Surface,
        title = { Text("Disappearing messages") },
        text = {
            Column {
                listOf(0L to "Off", 86400L to "24 hours", 7 * 86400L to "7 days").forEach { (sec, label) ->
                    MenuLine(label) { app.repo.setDisappearing(g.peer, sec); pickTimer = false }
                }
            }
        },
        confirmButton = { TextButton(onClick = { pickTimer = false }) { Text("Cancel", color = C.Sub) } },
    )
}

@Composable
private fun MenuLine(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(text, color = if (danger) C.Danger else C.Text, fontSize = 17.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 13.dp))
}

/** New group: pick people, then a name */
@Composable
fun NewGroupFlow(onClose: () -> Unit, onCreated: (String) -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var members by remember { mutableStateOf<List<String>?>(null) }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val picked = members
    if (picked == null) ContactPicker("New group", multi = true, confirm = "Next", onDismiss = onClose) { members = it }
    else AlertDialog(
        onDismissRequest = onClose, containerColor = C.Surface,
        title = { Text("New group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text("Group name") })
                Text(picked.joinToString(", ") { app.db.getContact(it)?.name ?: it }, color = C.Sub, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !busy, onClick = {
                busy = true
                scope.launch {
                    try { onCreated(app.repo.createGroup(name.trim(), picked)) }
                    catch (e: Exception) { Toast.makeText(ctx, e.message ?: "Couldn't create the group", Toast.LENGTH_SHORT).show() }
                    finally { busy = false }
                }
            }) { Text("Create", color = C.Text) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = C.Sub) } },
    )
}

/** opened from a group link */
@Composable
fun JoinGroupDialog(code: String, onClose: () -> Unit, onJoined: (String) -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(code) {
        try { info = app.api.groupPreview(code) } catch (e: Exception) { err = e.message ?: "This group link is not valid" }
    }
    AlertDialog(
        onDismissRequest = onClose, containerColor = C.Surface,
        icon = { Avatar("", 64.dp, null, group = true) },
        title = { Text(info?.optString("name") ?: if (err != null) "Group link" else "…") },
        text = {
            Text(err ?: info?.let { "${it.optInt("count")} members" } ?: "", color = if (err != null) C.Danger else C.Sub)
        },
        confirmButton = {
            if (info != null) TextButton(onClick = {
                scope.launch {
                    try {
                        val i = info!!
                        onJoined(if (i.optBoolean("member")) "g:" + i.getString("id") else app.repo.joinGroup(code))
                    } catch (e: Exception) { Toast.makeText(ctx, e.message ?: "Couldn't join", Toast.LENGTH_SHORT).show() }
                }
            }) { Text(if (info?.optBoolean("member") == true) "Open" else "Join group", color = C.Text) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = C.Sub) } },
    )
}
