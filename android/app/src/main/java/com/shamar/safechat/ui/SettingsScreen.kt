package com.shamar.safechat.ui

import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.border

import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Block
import androidx.compose.foundation.layout.height

import androidx.compose.material.icons.filled.Star

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.shamar.safechat.App
import kotlinx.coroutines.launch
import org.json.JSONObject

fun qrBitmap(text: String, size: Int = 512): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Composable
fun SettingsTab(onOpenChat: (String) -> Unit = {}) {
    val app = App.get()
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val ver by app.repo.changes.collectAsState()
    val p = remember(ver) { app.prefs.profile }
    val myAvatar = remember(ver) { app.repo.myAvatar() }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("main") } // main | profile | account | privacy | blocked | invite
    var edit by remember { mutableStateOf<String?>(null) } // "name" | "about"
    var showDelete by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var showStarred by remember { mutableStateOf(false) }
    var appLock by remember { mutableStateOf(app.prefs.appLock) }
    var relay by remember { mutableStateOf(app.prefs.relayCalls) }
    var confirmReset by remember { mutableStateOf(false) }
    var statusMode by remember { mutableStateOf(app.prefs.statusMode) }
    var statusAsk by remember { mutableStateOf(false) }
    var statusPick by remember { mutableStateOf<Int?>(null) }
    val link = remember(ver) { app.repo.inviteLink() }
    androidx.activity.compose.BackHandler(enabled = page != "main") { page = if (page == "blocked") "privacy" else "main" }

    fun save(fields: JSONObject, ok: String? = null) = scope.launch {
        try { app.repo.updateProfile(fields); ok?.let { snack.showSnackbar(it) } }
        catch (e: Exception) { snack.showSnackbar("Couldn't save") }
    }
    val pickWall = rememberPhotoPicker { uri ->
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val f = java.io.File(app.filesDir, "wallpaper_${System.currentTimeMillis()}.jpg")
                app.contentResolver.openInputStream(uri)?.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                java.io.File(app.wallpaper).takeIf { app.wallpaper.startsWith("/") && it.exists() }?.delete()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { app.wallpaper = f.path; app.prefs.wallpaper = f.path }
            } catch (_: Exception) { }
        }
    }
    val pickAvatar = rememberPhotoPicker { uri ->
        scope.launch {
            try { app.repo.setMyAvatar(uri) } catch (e: Exception) { snack.showSnackbar("Couldn't upload the photo") }
        }
    }

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Column(Modifier.fillMaxSize()) {
            when (page) {
                "main" -> {
                    LargeTitle("Settings")
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Row(
                            Modifier.fillMaxWidth().clickable { page = "profile" }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(p.optString("name").ifBlank { "?" }, 64.dp, myAvatar)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.optString("name"), color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                Text(p.optString("about").ifBlank { "@" + p.optString("username") }, color = C.Sub, fontSize = 15.sp, maxLines = 1)
                            }
                            IconButton(onClick = { showQr = true }) { Icon(Icons.Default.QrCode, "My QR code", tint = C.Text) }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                        Spacer(Modifier.height(6.dp))
                        IosRow("Account", Icons.Default.Key, subtitle = "Email, delete account") { page = "account" }
                        IosRow("Privacy", Icons.Default.Lock, subtitle = "Private account, last seen, app lock, blocked") { page = "privacy" }
                        IosRow("Chats", Icons.Default.Wallpaper, subtitle = "Wallpaper") { page = "chats" }
                        IosRow("Starred", Icons.Default.Star, subtitle = "Starred messages") { showStarred = true }
                        IosRow("Invite link", Icons.Default.Link, subtitle = "QR code, share, reset") { page = "invite" }
                        IosRow("Log out", Icons.AutoMirrored.Filled.Logout) { confirmLogout = true }
                        Spacer(Modifier.height(24.dp))
                    }
                }
                "profile" -> {
                    TopBar("Profile", onBack = { page = "main" })
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.clickable { pickAvatar() }) {
                                Avatar(p.optString("name").ifBlank { "?" }, 140.dp, myAvatar)
                                Box(Modifier.align(Alignment.BottomEnd).size(44.dp).clip(CircleShape).background(C.Accent), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.PhotoCamera, "Change profile photo", tint = C.OnAccent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                        IosRow("Name", Icons.Default.Person, subtitle = p.optString("name"), trailing = {
                            Icon(Icons.Default.Edit, null, tint = C.Sub, modifier = Modifier.size(20.dp))
                        }) { edit = "name" }
                        IosRow("About", Icons.Default.Info, subtitle = p.optString("about").ifBlank { "—" }, trailing = {
                            Icon(Icons.Default.Edit, null, tint = C.Sub, modifier = Modifier.size(20.dp))
                        }) { edit = "about" }
                        IosRow("Username", Icons.Default.AlternateEmail, subtitle = "@" + p.optString("username"))
                    }
                }
                "account" -> {
                    TopBar("Account", onBack = { page = "main" })
                    IosRow("Email address", Icons.Default.Email, subtitle = p.optString("email").ifBlank { "—" })
                    IosRow("Delete account", Icons.Default.DeleteForever, danger = true) { showDelete = true }
                }
                "privacy" -> {
                    TopBar("Privacy", onBack = { page = "main" })
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        IosGroup("Who can see my personal info") {
                            IosRow("Private account", subtitle = if (p.optBoolean("private")) "Only people with your invite link" else "Anyone with your username",
                                trailing = { AppSwitch(p.optBoolean("private")) { save(JSONObject().put("private", it)) } })
                            IosRow("Last seen and online", subtitle = if (p.optBoolean("hideLastSeen")) "Nobody" else "Everyone",
                                trailing = { AppSwitch(!p.optBoolean("hideLastSeen")) { save(JSONObject().put("hideLastSeen", !it)) } })
                            IosRow("Status", subtitle = when (statusMode) {
                                1 -> "My contacts except ${app.prefs.statusList.size}"
                                2 -> "Only share with ${app.prefs.statusList.size}"
                                else -> "My contacts"
                            }) { statusAsk = true }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                        IosGroup {
                            val blocked = remember(ver) { app.db.blockedContacts().size }
                            IosRow("Blocked contacts", subtitle = if (blocked == 0) "None" else "$blocked") { page = "blocked" }
                            IosRow("App lock", trailing = {
                                AppSwitch(appLock) { on ->
                                    val ok = androidx.biometric.BiometricManager.from(ctx).canAuthenticate(
                                        androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK or androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                                    ) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
                                    if (on && !ok) scope.launch { snack.showSnackbar("Set a screen lock on your phone first") }
                                    else { app.prefs.appLock = on; appLock = on }
                                }
                            })
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
                        IosGroup("Advanced") {
                            IosRow("Protect IP address in calls", trailing = { AppSwitch(relay) { app.prefs.relayCalls = it; relay = it } })
                        }
                    }
                }
                "blocked" -> {
                    val list = remember(ver) { app.db.blockedContacts() }
                    TopBar("Blocked contacts", onBack = { page = "privacy" })
                    if (list.isEmpty()) Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Block, null, tint = C.Sub, modifier = Modifier.size(34.dp))
                    }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        list.forEach { c ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(c.name, 48.dp, c.avatar)
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(c.name, color = C.Text, fontSize = 17.sp, maxLines = 1)
                                    Text("@" + c.username, color = C.Sub, fontSize = 14.sp, maxLines = 1)
                                }
                                TextButton(onClick = { scope.launch { runCatching { app.repo.block(c.username, false) } } }) { Text("Unblock", color = C.Text) }
                            }
                        }
                    }
                }
                "chats" -> {
                    TopBar("Wallpaper", onBack = { page = "main" })
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        val cur = app.wallpaper
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            WallTile(Modifier.weight(1f), selected = cur.isEmpty(), onClick = { app.wallpaper = ""; app.prefs.wallpaper = "" }) {
                                Box(Modifier.fillMaxSize().background(C.ChatBg), contentAlignment = Alignment.Center) { Text("Default", color = C.Sub, fontSize = 13.sp) }
                            }
                            WallTile(Modifier.weight(1f), selected = cur.isNotEmpty() && !cur.startsWith("#"), onClick = { pickWall() }) {
                                Box(Modifier.fillMaxSize().background(C.Cell), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.PhotoCamera, "Choose photo", tint = C.Text)
                                }
                            }
                            Spacer(Modifier.weight(2f))
                        }
                        Spacer(Modifier.height(12.dp))
                        WALLPAPER_COLORS.chunked(4).forEach { rowCols ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                rowCols.forEach { hex ->
                                    WallTile(Modifier.weight(1f), selected = cur == hex, onClick = { app.wallpaper = hex; app.prefs.wallpaper = hex }) {
                                        Box(Modifier.fillMaxSize().background(Color(android.graphics.Color.parseColor(hex))))
                                    }
                                }
                            }
                        }
                    }
                }
                "invite" -> {
                    TopBar("Invite link", onBack = { page = "main" })
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        val qr = remember(link) { qrBitmap(link) }
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White).padding(14.dp)) { Image(qr, "Your QR code", Modifier.size(220.dp)) }
                        }
                        Text(link, color = C.Sub, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Spacer(Modifier.height(10.dp))
                        IosRow("Share link", Icons.Default.Share) {
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, "Chat with me on SafeChat: $link"), null))
                        }
                        IosRow("Copy link", Icons.Default.ContentCopy) { clip.setText(AnnotatedString(link)); scope.launch { snack.showSnackbar("Copied") } }
                        IosRow("Reset link", Icons.Default.Refresh, danger = true) { confirmReset = true }
                    }
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
    }

    if (showStarred) StarredScreen(onClose = { showStarred = false }) { m -> showStarred = false; app.jumpTo = m.id; onOpenChat(m.peer) }
    edit?.let { field ->
        var value by remember(field) { mutableStateOf(p.optString(field)) }
        AlertDialog(
            onDismissRequest = { edit = null }, containerColor = C.Surface,
            title = { Text(if (field == "name") "Your name" else "About") },
            text = { OutlinedTextField(value, { value = it.take(if (field == "name") 40 else 140) }, singleLine = field == "name") },
            confirmButton = { TextButton(onClick = { save(JSONObject().put(field, value.trim())); edit = null }) { Text("Save", color = C.Text) } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("Cancel", color = C.Sub) } },
        )
    }
    if (showQr) {
        val qr = remember(link) { qrBitmap(link) }
        AlertDialog(
            onDismissRequest = { showQr = false }, containerColor = C.Surface,
            title = { Text("@" + p.optString("username")) },
            text = {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(12.dp)) { Image(qr, "Your QR code", Modifier.size(220.dp)) }
                }
            },
            confirmButton = { TextButton(onClick = { showQr = false }) { Text("Done", color = C.Text) } },
        )
    }
    if (statusAsk) AlertDialog(
        onDismissRequest = { statusAsk = false }, containerColor = C.Surface,
        title = { Text("Who can see my status") },
        text = {
            Column {
                listOf(0 to "My contacts", 1 to "My contacts except…", 2 to "Only share with…").forEach { (mode, label) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                            statusAsk = false
                            if (mode == 0) { app.prefs.statusMode = 0; statusMode = 0 } else statusPick = mode
                        }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(statusMode == mode, null,
                            colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = C.Text, unselectedColor = C.Sub))
                        Spacer(Modifier.width(10.dp))
                        Text(label, color = C.Text, fontSize = 17.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { statusAsk = false }) { Text("Done", color = C.Text) } },
    )
    statusPick?.let { mode ->
        ContactPicker(if (mode == 1) "Hide status from…" else "Share status with…", multi = true, confirm = "Done",
            onDismiss = { statusPick = null }, initial = if (app.prefs.statusMode == mode) app.prefs.statusList else emptySet()) { picked ->
            app.prefs.statusList = picked.toSet(); app.prefs.statusMode = mode; statusMode = mode; statusPick = null
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, containerColor = C.Surface,
        title = { Text("Reset invite link?") },
        confirmButton = {
            TextButton(onClick = {
                confirmReset = false
                scope.launch { try { app.repo.newInvite() } catch (e: Exception) { snack.showSnackbar("Couldn't reset the link") } }
            }) { Text("Reset", color = C.Danger) }
        },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel", color = C.Sub) } },
    )
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false }, containerColor = C.Surface,
        title = { Text("Log out?") },
        confirmButton = { TextButton(onClick = { confirmLogout = false; app.repo.logout() }) { Text("Log out", color = C.Danger) } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel", color = C.Sub) } },
    )
    if (showDelete) DeleteAccountDialog(hasPassword = p.optBoolean("hasPassword"), username = p.optString("username")) { showDelete = false }
}

@Composable
private fun DeleteAccountDialog(hasPassword: Boolean, username: String, onClose: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = C.Surface,
        icon = { Icon(Icons.Default.DeleteForever, null, tint = C.Danger) },
        title = { Text("Delete account?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("This can't be undone.", color = C.Sub)
                OutlinedTextField(
                    input, { input = it }, singleLine = true,
                    label = { Text(if (hasPassword) "Your password" else "Type $username to confirm") },
                    visualTransformation = if (hasPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                )
                err?.let { Text(it, color = C.Danger, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && input.isNotBlank(), onClick = {
                busy = true; err = null
                scope.launch {
                    try { app.repo.deleteAccount(if (hasPassword) input else null, if (hasPassword) null else input.trim()) }
                    catch (e: Exception) { err = e.message ?: "Couldn't delete the account" } finally { busy = false }
                }
            }) { Text("Delete", color = C.Danger) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = C.Sub) } },
    )
}


@Composable
private fun WallTile(modifier: Modifier, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier.aspectRatio(0.6f).clip(RoundedCornerShape(12.dp))
            .border(if (selected) 3.dp else 1.dp, if (selected) C.Text else C.Sep, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) { content() }
}
