package com.shamar.safechat.ui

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
    var filter by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var callWho by remember { mutableStateOf<String?>(null) }
    val calls = all.filter { (filter == 0 || isMissed(it)) && (query.isBlank() || (app.db.getContact(it.peer)?.name ?: it.peer).contains(query, true)) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            LargeTitle("Calls", right = {
                Row(Modifier.padding(end = 4.dp).clip(RoundedCornerShape(9.dp)).background(C.Cell).padding(2.dp)) {
                    listOf("All", "Missed").forEachIndexed { i, t ->
                        Text(t, color = if (filter == i) C.Text else Color(0xFFEBEBF5), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(if (filter == i) Color(0xFF636366) else Color.Transparent)
                                .clickable { filter = i }.padding(horizontal = 14.dp, vertical = 5.dp))
                    }
                }
                IconButton(onClick = { picking = true }) { Icon(Icons.Default.AddIcCall, "New call", tint = C.Blue) }
            })
            SearchField(query, { query = it })
            Row(
                Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Cell).clickable { picking = true }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF0F3A22)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.AddIcCall, null, tint = C.Accent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("New call", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Voice or video, end-to-end encrypted", color = C.Sub, fontSize = 14.sp)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = C.Sub)
            }
            Text("Recent", color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp))
        }
        if (calls.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (filter == 1) "No missed calls" else "No calls yet", color = C.Sub, fontSize = 16.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, null, tint = C.Sub, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Your calls are end-to-end encrypted", color = C.Sub, fontSize = 13.sp)
                }
            }
        }
        items(calls, key = { it.id }) { c -> CallRow(c, onInfo = { onOpenChat(c.peer) }) { CallActivity.start(ctx, c.peer, c.video) } }
    }

    if (picking) ContactPicker("New call", multi = false, confirm = "", onDismiss = { picking = false }) { picked ->
        picking = false; callWho = picked.firstOrNull()
    }
    callWho?.let { who ->
        AlertDialog(
            onDismissRequest = { callWho = null }, containerColor = C.Surface,
            title = { Text(app.db.getContact(who)?.name ?: who) },
            text = { Text("Choose call type", color = C.Sub) },
            confirmButton = { TextButton(onClick = { callWho = null; CallActivity.start(ctx, who, true) }) { Text("Video", color = C.Blue) } },
            dismissButton = { TextButton(onClick = { callWho = null; CallActivity.start(ctx, who, false) }) { Text("Voice", color = C.Blue) } },
        )
    }
}

private fun isMissed(c: Db.Call) = !c.out && (c.result == "missed" || c.result == "declined")

@Composable
private fun CallRow(call: Db.Call, onInfo: () -> Unit, onCall: () -> Unit) {
    val c = remember(call.peer) { App.get().db.getContact(call.peer) }
    val missed = isMissed(call)
    Row(Modifier.fillMaxWidth().clickable(onClick = onCall).padding(start = 16.dp).height(66.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(c?.name ?: call.peer, 44.dp, c?.avatar)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).fillMaxSize()) {
            Row(Modifier.weight(1f).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c?.name ?: call.peer, color = if (missed) C.Danger else C.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val icon = when { call.out -> Icons.AutoMirrored.Filled.CallMade; missed -> Icons.AutoMirrored.Filled.CallMissed; else -> Icons.AutoMirrored.Filled.CallReceived }
                        Icon(if (call.video) Icons.Default.Videocam else icon, null, tint = C.Sub, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        val label = when { missed -> "Missed"; call.out -> "Outgoing"; else -> "Incoming" }
                        val dur = if (call.duration > 0) " · ${call.duration / 60}:${(call.duration % 60).toString().padStart(2, '0')}" else ""
                        Text(label + dur, color = C.Sub, fontSize = 14.sp)
                    }
                }
                Text(timeShort(call.ts), color = C.Sub, fontSize = 15.sp, modifier = Modifier.padding(end = 4.dp))
                IconButton(onClick = onInfo) { Icon(if (call.video) Icons.Default.Videocam else Icons.Default.Call, "Open chat", tint = C.Blue, modifier = Modifier.size(22.dp)) }
            }
            HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
        }
    }
}
