package com.shamar.safechat.ui

import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.height

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddIcCall
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shamar.safechat.App
import com.shamar.safechat.Db
import com.shamar.safechat.call.CallActivity

@Composable
fun CallsTab(ver: Long, onOpenChat: (String) -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val all = remember(ver) { app.db.calls() }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Boolean?>(null) } // null = closed, true = video
    var clearAsk by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val calls = all.filter { query.isBlank() || (app.db.getContact(it.peer)?.name ?: it.peer).contains(query, true) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                LargeTitle("Calls", right = {
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Default.Search, "Search", tint = C.Text) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = C.Text) }
                        DropdownMenu(menu, { menu = false }, containerColor = C.Menu) {
                            DropdownMenuItem({ Text("Clear call log", color = C.Text) }, { menu = false; clearAsk = true })
                        }
                    }
                })
                if (searching) SearchField(query, { query = it })
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    QuickAction(Icons.Default.Call, "Call") { picking = false }
                    QuickAction(Icons.Default.Videocam, "Video") { picking = true }
                    QuickAction(Icons.Default.Share, "Invite") {
                        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, "Chat with me on SafeChat: " + app.repo.inviteLink()), null))
                    }
                }
                Text("Recent", color = C.Text, fontSize = 21.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp))
            }
            if (calls.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Call, null, tint = C.Sub, modifier = Modifier.size(34.dp))
                }
            }
            items(calls, key = { it.id }) { c -> CallRow(c, onOpen = { onOpenChat(c.peer) }) { CallActivity.start(ctx, c.peer, c.video) } }
            item { Spacer(Modifier.height(90.dp)) }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Fab(Icons.Default.AddIcCall, "New call") { picking = false } }
    }

    picking?.let { video ->
        ContactPicker(if (video) "Video call" else "Voice call", multi = false, confirm = "", onDismiss = { picking = null }) { picked ->
            picking = null; picked.firstOrNull()?.let { CallActivity.start(ctx, it, video) }
        }
    }
    if (clearAsk) AlertDialog(
        onDismissRequest = { clearAsk = false }, containerColor = C.Surface,
        title = { Text("Clear call log?") },
        confirmButton = { TextButton(onClick = { app.db.clearCalls(); app.repo.bump(); clearAsk = false }) { Text("Clear", color = C.Danger) } },
        dismissButton = { TextButton(onClick = { clearAsk = false }) { Text("Cancel", color = C.Text) } },
    )
}

@Composable
private fun QuickAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(6.dp)) {
        Box(Modifier.size(60.dp).clip(CircleShape).background(C.Cell), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = C.Text, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, color = C.Sub, fontSize = 14.sp)
    }
}

private fun isMissed(c: Db.Call) = !c.out && (c.result == "missed" || c.result == "declined")

@Composable
private fun CallRow(call: Db.Call, onOpen: () -> Unit, onCall: () -> Unit) {
    val c = remember(call.peer) { App.get().db.getContact(call.peer) }
    val missed = isMissed(call)
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(c?.name ?: call.peer, 52.dp, c?.avatar)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(c?.name ?: call.peer, color = if (missed) C.Missed else C.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = when { call.out -> Icons.AutoMirrored.Filled.CallMade; missed -> Icons.AutoMirrored.Filled.CallMissed; else -> Icons.AutoMirrored.Filled.CallReceived }
                Icon(icon, null, tint = if (missed) C.Missed else C.Sub, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                val dur = if (call.duration > 0) " · ${call.duration / 60}:${(call.duration % 60).toString().padStart(2, '0')}" else ""
                Text(timeShort(call.ts).let { if (it.contains(':')) "Today, $it" else it + ", " + clock(call.ts) } + dur, color = C.Sub, fontSize = 15.sp)
            }
        }
        IconButton(onClick = onCall) { Icon(if (call.video) Icons.Default.Videocam else Icons.Default.Call, if (call.video) "Video call" else "Voice call", tint = C.Text) }
    }
}
