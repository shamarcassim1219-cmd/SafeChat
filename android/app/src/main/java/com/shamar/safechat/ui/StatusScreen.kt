package com.shamar.safechat.ui

import android.net.Uri
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Visibility
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.shamar.safechat.App
import com.shamar.safechat.Db
import java.io.File

val statusColors = listOf(0xFF00796BL, 0xFF5E35B1L, 0xFFC2185BL, 0xFF1565C0L, 0xFFEF6C00L, 0xFF37474FL)

@Composable
fun rememberPhotoPicker(onPick: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) onPick(uri) }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

@Composable
fun StatusTab(ver: Long) {
    val app = App.get()
    val me = app.prefs.username ?: ""
    val all = remember(ver) { app.db.statuses() }
    val byOwner = all.groupBy { it.owner }
    val mine = byOwner[me].orEmpty()
    var query by remember { mutableStateOf("") }
    val others = byOwner.filterKeys { it != me }.toList().sortedByDescending { it.second.last().ts }
        .filter { (o, _) -> query.isBlank() || (app.db.getContact(o)?.name ?: o).contains(query, true) }
    val recent = others.filter { (_, l) -> l.any { !it.viewed } }
    val viewed = others.filter { (_, l) -> l.all { it.viewed } }
    var viewing by remember { mutableStateOf<List<Db.Status>?>(null) }
    var textStatus by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberPhotoPicker { uri -> photo = uri }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            LargeTitle("Status", right = {
                IconButton(onClick = pick) { Icon(Icons.Default.PhotoCamera, "Photo status", tint = C.Blue) }
                IconButton(onClick = { textStatus = true }) { Icon(Icons.Default.Edit, "Text status", tint = C.Blue) }
            })
            SearchField(query, { query = it })
            Row(
                Modifier.padding(16.dp).fillMaxWidth().glass(RoundedCornerShape(18.dp))
                    .clickable { if (mine.isEmpty()) pick() else viewing = mine }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    StatusRing(mine.size, 0, active = mine.isNotEmpty()) { Avatar(app.prefs.name.ifBlank { me }, 50.dp, app.repo.myAvatar()) }
                    if (mine.isEmpty()) Box(
                        Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(C.Accent).border(3.dp, C.Cell, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.Add, null, tint = Color.Black, modifier = Modifier.size(14.dp)) }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("My status", color = C.Text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    Text(if (mine.isEmpty()) "Add to my status" else timeShort(mine.last().ts), color = C.Sub, fontSize = 15.sp)
                }
                IconButton(onClick = pick) { Icon(Icons.Default.PhotoCamera, "Photo status", tint = C.Blue) }
                IconButton(onClick = { textStatus = true }) { Icon(Icons.Default.Edit, "Text status", tint = C.Blue) }
            }
        }
        if (recent.isNotEmpty()) item {
            IosGroup("Recent updates") { recent.forEachIndexed { i, (o, l) -> StatusRow(o, l, i == recent.lastIndex) { viewing = l } } }
        }
        if (viewed.isNotEmpty()) item {
            IosGroup("Viewed updates") { viewed.forEachIndexed { i, (o, l) -> StatusRow(o, l, i == viewed.lastIndex) { viewing = l } } }
        }
    }

    viewing?.let { StatusViewer(it, onClose = { viewing = null }) }
    if (textStatus) TextStatusComposer(onClose = { textStatus = false })
    photo?.let { PhotoStatusComposer(it) { photo = null } }
}

@Composable
private fun StatusRow(owner: String, list: List<Db.Status>, last: Boolean, onClick: () -> Unit) {
    val c = remember(owner, list.size) { App.get().db.getContact(owner) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusRing(list.size, list.count { it.viewed }, active = true) { Avatar(c?.name ?: owner, 50.dp, c?.avatar) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Column(Modifier.padding(vertical = 14.dp)) {
                Text(c?.name ?: owner, color = C.Text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Text(timeShort(list.last().ts) + ", " + clock(list.last().ts), color = C.Sub, fontSize = 15.sp)
            }
            if (!last) androidx.compose.material3.HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
        }
    }
}

/** green ring around the avatar, grey when everything is viewed */
@Composable
private fun StatusRing(count: Int, viewed: Int, active: Boolean, content: @Composable () -> Unit) {
    val color = when { !active -> Color.Transparent; viewed >= count -> C.Sub; else -> C.Accent }
    Box(Modifier.size(58.dp).border(2.5.dp, color, CircleShape).padding(4.dp), contentAlignment = Alignment.Center) { content() }
}

@Composable
fun StatusViewer(list: List<Db.Status>, onClose: () -> Unit) {
    val app = App.get()
    var index by remember { mutableIntStateOf(list.indexOfFirst { !it.viewed }.coerceAtLeast(0)) }
    val s = list.getOrNull(index) ?: run { onClose(); return }
    val mine = s.owner == app.prefs.username
    val c = remember(s.owner) { app.db.getContact(s.owner) }
    val progress = remember(s.id) { Animatable(0f) }
    var paused by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showViews by remember { mutableStateOf(false) }
    val views = remember(s.id, showViews) { if (mine) app.db.statusViews(s.id) else emptyList() }

    LaunchedEffect(s.id, paused) {
        app.repo.viewStatus(s)
        if (s.kind == "image" && s.media == null) app.repo.fetchStatusMedia(s.id)
        if (paused) { progress.stop(); return@LaunchedEffect }
        progress.animateTo(1f, tween(((1f - progress.value) * 5000).toInt().coerceAtLeast(1), easing = LinearEasing))
        if (index < list.lastIndex) index++ else onClose()
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(if (s.kind == "text") Color(s.bg) else Color.Black)
                .clickable { if (index < list.lastIndex) index++ else onClose() },
        ) {
            when {
                s.kind == "text" -> Text(s.body, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(32.dp))
                s.media != null -> AsyncImage(File(s.media), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                else -> Text("Loading…", color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
            if (s.kind == "image" && s.body.isNotBlank()) Text(s.body, color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (mine) 90.dp else 40.dp).fillMaxWidth().background(Color(0x66000000)).padding(16.dp))
            if (mine) Row(
                Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 18.dp)
                    .glass(RoundedCornerShape(22.dp), 0.14f).clickable { paused = true; showViews = true }.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Visibility, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("${views.size}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }

            Column(Modifier.safeDrawingPadding().padding(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    list.forEachIndexed { i, _ ->
                        val f = when { i < index -> 1f; i == index -> progress.value; else -> 0f }
                        Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
                            Box(Modifier.fillMaxWidth(f).height(3.dp).background(Color.White))
                        }
                    }
                }
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close", tint = Color.White) }
                    Avatar(if (mine) "Me" else c?.name ?: s.owner, 36.dp, if (mine) app.repo.myAvatar() else c?.avatar)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (mine) "My status" else c?.name ?: s.owner, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(timeShort(s.ts) + " · " + clock(s.ts), color = Color(0xCCFFFFFF), fontSize = 12.sp)
                    }
                    if (mine) IconButton(onClick = { paused = true; confirmDelete = true }) {
                        Icon(Icons.Default.Delete, "Delete status", tint = Color.White)
                    }
                }
            }
        }
    }
    if (showViews) SeenBySheet(views) { showViews = false; paused = false }
    if (confirmDelete) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmDelete = false; paused = false }, containerColor = C.Surface,
        title = { Text("Delete this status?") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { confirmDelete = false; app.repo.deleteMyStatus(s.id); onClose() }) { Text("Delete", color = C.Danger) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmDelete = false; paused = false }) { Text("Cancel", color = C.Blue) } },
    )
}

@Composable
private fun SeenBySheet(views: List<Pair<String, Long>>, onClose: () -> Unit) {
    val app = App.get()
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Surface).padding(vertical = 14.dp)) {
            Text("Viewed by ${views.size}", color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
            if (views.isEmpty()) Text("No views yet", color = C.Sub, fontSize = 15.sp, modifier = Modifier.padding(18.dp))
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(views, key = { it.first }) { (u, ts) ->
                    val c = remember(u) { app.db.getContact(u) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c?.name ?: u, 42.dp, c?.avatar)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(c?.name ?: u, color = C.Text, fontSize = 16.sp)
                            Text(timeShort(ts) + ", " + clock(ts), color = C.Sub, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

/** WhatsApp-style: preview the photo, add a caption, then send */
@Composable
fun PhotoStatusComposer(uri: Uri, onClose: () -> Unit) {
    val app = App.get()
    var caption by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().imePadding()) {
            AsyncImage(uri, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            IconButton(onClick = onClose, modifier = Modifier.padding(8.dp).glass(CircleShape, 0.14f)) {
                Icon(Icons.Default.Close, "Close", tint = Color.White)
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).glass(RoundedCornerShape(24.dp), 0.14f).padding(horizontal = 16.dp, vertical = 12.dp)) {
                    if (caption.isEmpty()) Text("Add a caption…", color = Color(0xAAFFFFFF), fontSize = 16.sp)
                    BasicTextField(caption, { caption = it.take(300) }, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 16.sp),
                        cursorBrush = SolidColor(Color.White), modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.width(10.dp))
                IconButton(
                    onClick = { app.repo.postImageStatus(uri, caption.trim()); onClose() },
                    modifier = Modifier.size(52.dp).clip(CircleShape).background(C.Accent),
                ) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.Black) }
            }
        }
    }
}

@Composable
fun TextStatusComposer(onClose: () -> Unit) {
    val app = App.get()
    var text by remember { mutableStateOf("") }
    var colorIdx by remember { mutableIntStateOf(0) }
    val bg = statusColors[colorIdx]
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color(bg)).safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp)) {
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { colorIdx = (colorIdx + 1) % statusColors.size }) { Icon(Icons.Default.Palette, "Change colour", tint = Color.White) }
            }
            TextField(
                value = text, onValueChange = { text = it.take(500) },
                placeholder = { Text("Type a status", color = Color(0xAAFFFFFF), fontSize = 28.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 28.sp, textAlign = TextAlign.Center),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Color.White,
                ),
                modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(24.dp),
            )
            if (text.isNotBlank()) IconButton(
                onClick = { app.repo.postTextStatus(text.trim(), bg); onClose() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp).size(56.dp).clip(CircleShape).background(C.Accent),
            ) { Icon(Icons.AutoMirrored.Filled.Send, "Post status", tint = Color.White) }
        }
    }
}
