package com.shamar.safechat.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.shamar.safechat.App
import com.shamar.safechat.Db
import com.shamar.safechat.Locate
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan
import kotlin.math.cos

// ---------------- attach sheet (WhatsApp grid) ----------------

@Composable
fun AttachGrid(
    onDismiss: () -> Unit, onGallery: () -> Unit, onCamera: () -> Unit, onDocument: () -> Unit,
    onLocation: () -> Unit, onContact: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.Menu).padding(vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                AttachItem(Icons.Default.PhotoLibrary, "Gallery") { onDismiss(); onGallery() }
                AttachItem(Icons.Default.CameraAlt, "Camera") { onDismiss(); onCamera() }
                AttachItem(Icons.Default.LocationOn, "Location") { onDismiss(); onLocation() }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                AttachItem(Icons.AutoMirrored.Filled.InsertDriveFile, "Document") { onDismiss(); onDocument() }
                AttachItem(Icons.Default.Person, "Contact") { onDismiss(); onContact() }
                Spacer(Modifier.width(72.dp))
            }
        }
    }
}

@Composable
private fun AttachItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.width(72.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(C.Accent), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = C.OnAccent, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, color = C.Text, fontSize = 13.sp)
    }
}

/** camera: returns a content uri the camera app can write to */
fun cameraUri(ctx: android.content.Context): Uri {
    val f = File(ctx.cacheDir, "camera/${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
    return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
}

// ---------------- photo / video composer ----------------

/** preview of picked photos / videos: caption per item, HD, view once, send */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaComposer(peer: String, uris: List<Uri>, onClose: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val pager = rememberPagerState { uris.size }
    val captions = remember { mutableStateMapOf<Int, String>() }
    var hd by remember { mutableStateOf(false) }
    var once by remember { mutableStateOf(false) }
    val isVideo = remember(uris) { uris.map { ctx.contentResolver.getType(it).orEmpty().startsWith("video/") } }
    val scope = rememberCoroutineScope()

    FullScreenDialog(onDismiss = onClose) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AsyncImage(uris[i], null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    if (isVideo[i]) Box(Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Videocam, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }
            }
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose, modifier = Modifier.frost(CircleShape)) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
                    Spacer(Modifier.weight(1f))
                    if (isVideo.any { !it }) Text(
                        "HD", color = if (hd) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (hd) Color.White else Color.White.copy(alpha = 0.16f))
                            .clickable { hd = !hd }.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (uris.size > 1) LazyRow(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(uris.size) { i ->
                        AsyncImage(uris[i], null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                                .border(if (pager.currentPage == i) 2.dp else 0.dp, Color.White, RoundedCornerShape(8.dp))
                                .clickable { scope.launch { pager.animateScrollToPage(i) } })
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).heightIn(min = 46.dp).frost(RoundedCornerShape(24.dp)).padding(start = 16.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                            val cap = captions[pager.currentPage] ?: ""
                            if (cap.isEmpty()) Text("Add a caption…", color = Color.White.copy(alpha = 0.65f), fontSize = 16.sp)
                            BasicTextField(cap, { captions[pager.currentPage] = it.take(1000) },
                                textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(Color.White),
                                modifier = Modifier.fillMaxWidth())
                        }
                        // view once
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(if (once) Color.White else Color.Transparent)
                                .border(1.6.dp, Color.White, CircleShape).clickable {
                                    once = !once
                                    if (once) Toast.makeText(ctx, "View once", Toast.LENGTH_SHORT).show()
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text("1", color = if (once) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                    Spacer(Modifier.width(10.dp))
                    IconButton(
                        onClick = {
                            uris.forEachIndexed { i, u ->
                                val cap = captions[i]?.trim().orEmpty()
                                if (isVideo[i]) { if (!app.repo.sendFile(peer, u, asVideo = true, caption = cap, once = once)) tooBig(ctx) }
                                else app.repo.sendImage(peer, u, cap, hd, once)
                            }
                            onClose()
                        },
                        modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.White),
                    ) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.Black) }
                }
            }
        }
    }
}

// ---------------- view once ----------------

/** small "①" pill used in bubbles */
@Composable
fun OnceBubble(m: Db.Msg) {
    val app = App.get()
    val meta = remember(m.meta) { runCatching { JSONObject(m.meta ?: "{}") }.getOrDefault(JSONObject()) }
    val opened = meta.optBoolean("opened")
    val video = m.kind == "video"
    if (!m.out && !opened && m.media == null && !video) LaunchedEffect(m.id) { app.repo.fetchMedia(m.id) }
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).border(1.6.dp, if (opened) C.Sub else C.Text, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text("1", color = if (opened) C.Sub else C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(10.dp))
        Text(
            when { opened -> "Opened"; video -> "Video"; else -> "Photo" },
            color = if (opened) C.Sub else C.Text, fontSize = 16.sp,
            fontStyle = if (opened) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
        )
    }
}

/** full screen, screenshots blocked; wiped when closed */
@Composable
fun OnceViewer(m: Db.Msg, onClose: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val path = m.media ?: return onClose()
    fun close() { app.repo.openedOnce(m); onClose() }
    FullScreenDialog(onDismiss = { close() }, secure = true) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable { close() }, contentAlignment = Alignment.Center) {
            if (m.kind == "video") {
                LaunchedEffect(Unit) { com.shamar.safechat.Files.open(ctx, path, "video/mp4") }
                Text("Tap to close", color = Color.White.copy(alpha = 0.7f))
            } else AsyncImage(File(path), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp).size(30.dp).clip(CircleShape).border(1.6.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center) { Text("1", color = Color.White, fontWeight = FontWeight.Bold) }
        }
    }
}

// ---------------- location ----------------

private fun tileXY(lat: Double, lng: Double, z: Int): Pair<Double, Double> {
    val n = (1 shl z).toDouble()
    val x = (lng + 180.0) / 360.0 * n
    val r = Math.toRadians(lat)
    val y = (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * n
    return x to y
}

/** small OpenStreetMap preview with a pin in the middle */
@Composable
fun MapPreview(lat: Double, lng: Double, w: Int = 250, h: Int = 150, z: Int = 16) {
    val ctx = LocalContext.current
    val d = LocalDensity.current
    val (tx, ty) = remember(lat, lng) { tileXY(lat, lng, z) }
    val px = tx * 256; val py = ty * 256
    val left = px - w / 2.0; val top = py - h / 2.0
    Box(Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(12.dp)).background(if (C.dark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA))) {
        for (ix in floor(left / 256).toInt()..floor((left + w) / 256).toInt())
            for (iy in floor(top / 256).toInt()..floor((top + h) / 256).toInt()) {
                val url = "https://tile.openstreetmap.org/$z/$ix/$iy.png"
                val ox = with(d) { (ix * 256 - left).dp.roundToPx() }
                val oy = with(d) { (iy * 256 - top).dp.roundToPx() }
                AsyncImage(
                    ImageRequest.Builder(ctx).data(url).addHeader("User-Agent", "SafeChat/1.0 (Android)").build(), null,
                    modifier = Modifier.offset { IntOffset(ox, oy) }.size(256.dp),
                )
            }
        Icon(Icons.Default.LocationOn, null, tint = Color(0xFFE5262C), modifier = Modifier.align(Alignment.Center).offset(y = (-14).dp).size(32.dp))
    }
}

@Composable
fun LocationBubble(m: Db.Msg) {
    val app = App.get()
    val ctx = LocalContext.current
    val meta = remember(m.meta) { runCatching { JSONObject(m.meta ?: "{}") }.getOrDefault(JSONObject()) }
    val lat = meta.optDouble("lat"); val lng = meta.optDouble("lng")
    val live = meta.optBoolean("live"); val until = meta.optLong("until")
    val running = live && until > System.currentTimeMillis()
    Column(Modifier.padding(4.dp).width(250.dp)) {
        Box(Modifier.clickable {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$lat,$lng")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(i) }.onFailure {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=17/$lat/$lng")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }) { if (!lat.isNaN() && !lng.isNaN()) MapPreview(lat, lng) }
        if (live) Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.ShareLocation, null, tint = if (running) C.Text else C.Sub, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (running) "Live until ${clock(until)}" else "Live location ended", color = if (running) C.Text else C.Sub, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (running && m.out) Text("Stop", color = C.Danger, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { app.repo.stopLive(m) }.padding(6.dp))
        }
    }
}

/** Location: send current position or share live location */
@Composable
fun LocationSheet(peer: String, onClose: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    var loc by remember { mutableStateOf<android.location.Location?>(null) }
    var busy by remember { mutableStateOf(true) }
    var askLive by remember { mutableStateOf(false) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.none { it }) { busy = false }
    }
    var tries by remember { mutableStateOf(0) }
    LaunchedEffect(tries) {
        if (!Locate.allowed(ctx)) {
            perm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            // wait for the answer
            while (!Locate.allowed(ctx) && busy) kotlinx.coroutines.delay(300)
        }
        if (Locate.allowed(ctx)) { loc = Locate.current(ctx); busy = false }
    }
    AlertDialog(
        onDismissRequest = onClose, containerColor = C.Surface,
        title = { Text("Location") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    val l = loc
                    when {
                        l != null -> MapPreview(l.latitude, l.longitude, 270, 160)
                        busy -> CircularProgressIndicator(color = C.Text, strokeWidth = 2.dp)
                        else -> TextButton(onClick = { busy = true; tries++ }) { Text("Try again", color = C.Text) }
                    }
                }
                HorizontalDivider(color = C.Sep)
                LocRow(Icons.Default.ShareLocation, "Share live location", enabled = loc != null) { askLive = true }
                LocRow(Icons.Default.MyLocation, "Send your current location", enabled = loc != null) {
                    loc?.let { app.repo.sendLocation(peer, it.latitude, it.longitude) }; onClose()
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Cancel", color = C.Sub) } },
    )
    if (askLive) AlertDialog(
        onDismissRequest = { askLive = false }, containerColor = C.Surface,
        title = { Text("Share live location") },
        text = {
            Column {
                listOf(15 * 60_000L to "15 minutes", 3600_000L to "1 hour", 8 * 3600_000L to "8 hours").forEach { (ms, label) ->
                    Text(label, color = C.Text, fontSize = 17.sp, modifier = Modifier.fillMaxWidth().clickable {
                        loc?.let { app.repo.sendLocation(peer, it.latitude, it.longitude, ms) }; askLive = false; onClose()
                    }.padding(vertical = 13.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { askLive = false }) { Text("Cancel", color = C.Sub) } },
    )
}

@Composable
private fun LocRow(icon: ImageVector, text: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (enabled) C.Accent else C.Cell), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (enabled) C.OnAccent else C.Sub, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(text, color = if (enabled) C.Text else C.Sub, fontSize = 16.sp)
    }
}

// ---------------- contact card ----------------

@Composable
fun ContactBubble(m: Db.Msg) {
    val app = App.get()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val meta = remember(m.meta) { runCatching { JSONObject(m.meta ?: "{}") }.getOrDefault(JSONObject()) }
    val u = meta.optString("username")
    val local = remember(u) { app.db.getContact(u) }
    Column(Modifier.width(240.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(m.body, 44.dp, local?.avatar)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(m.body, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("@$u", color = C.Sub, fontSize = 13.sp, maxLines = 1)
            }
        }
        if (u != app.prefs.username) {
            HorizontalDivider(Modifier.padding(top = 10.dp), thickness = 0.5.dp, color = C.Sep)
            Text("Message", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch {
                        if (app.repo.contact(u, refresh = true) != null) app.navigate.value = u
                        else Toast.makeText(ctx, "Not found", Toast.LENGTH_SHORT).show()
                    }
                }.padding(vertical = 10.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
