package com.shamar.safechat.ui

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
fun SettingsTab() {
    val app = App.get()
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val ver by app.repo.changes.collectAsState()
    val p = remember(ver) { app.prefs.profile }
    val myAvatar = remember(ver) { app.repo.myAvatar() }
    var edit by remember { mutableStateOf<String?>(null) } // "name" | "about"
    var showDelete by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var appLock by remember { mutableStateOf(app.prefs.appLock) }
    var secure by remember { mutableStateOf(app.prefs.secureScreen) }
    var relay by remember { mutableStateOf(app.prefs.relayCalls) }
    val link = remember(ver) { app.repo.inviteLink() }

    fun save(fields: JSONObject, ok: String? = null) = scope.launch {
        try { app.repo.updateProfile(fields); ok?.let { snack.showSnackbar(it) } }
        catch (e: Exception) { snack.showSnackbar("Couldn't save. Check your connection.") }
    }
    val pickAvatar = rememberPhotoPicker { uri ->
        scope.launch {
            try { app.repo.setMyAvatar(uri); snack.showSnackbar("Profile photo updated") }
            catch (e: Exception) { snack.showSnackbar("Couldn't upload the photo") }
        }
    }
    val sw = SwitchDefaults.colors(checkedTrackColor = C.Accent, checkedThumbColor = Color.White, uncheckedTrackColor = Color(0xFF39393D), uncheckedBorderColor = Color.Transparent, uncheckedThumbColor = Color.White)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            LargeTitle("Settings")
            // profile card
            Row(
                Modifier.padding(16.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.clickable { pickAvatar() }) {
                    Avatar(p.optString("name").ifBlank { "?" }, 58.dp, myAvatar)
                    Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(C.Blue), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.PhotoCamera, "Change profile photo", tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).clickable { edit = "name" }) {
                    Text(p.optString("name"), color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text("@" + p.optString("username"), color = C.Sub, fontSize = 14.sp, maxLines = 1)
                }
                IconButton(onClick = { showQr = true }, modifier = Modifier.size(36.dp).clip(CircleShape).background(Color(0xFF2C2C2E))) {
                    Icon(Icons.Default.QrCode, "My QR code", tint = C.Blue, modifier = Modifier.size(20.dp))
                }
            }

            IosGroup("Profile") {
                IosRow("Name", Icons.Default.Person, C.Blue, value = p.optString("name")) { edit = "name" }
                IosRow("About", Icons.Default.Info, Color(0xFF5856D6), subtitle = p.optString("about")) { edit = "about" }
                IosRow("Username", Icons.Default.AlternateEmail, Color(0xFF636366), value = "@" + p.optString("username"), chevron = false, last = true)
            }

            IosGroup("Privacy") {
                IosRow("Private account", Icons.Default.Lock, Color(0xFF30B0C7), chevron = false, trailing = {
                    Switch(p.optBoolean("private"), { save(JSONObject().put("private", it), if (it) "Your account is now private" else "Your account is now public") }, colors = sw)
                })
                IosRow("Show last seen", Icons.Default.Schedule, Color(0xFFFF9F0A), chevron = false, trailing = {
                    Switch(!p.optBoolean("hideLastSeen"), { save(JSONObject().put("hideLastSeen", !it)) }, colors = sw)
                })
                IosRow("App lock", Icons.Default.Fingerprint, Color(0xFF5856D6), chevron = false, trailing = {
                    Switch(appLock, { on ->
                        val ok = androidx.biometric.BiometricManager.from(ctx).canAuthenticate(
                            androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK or androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                        ) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
                        if (on && !ok) scope.launch { snack.showSnackbar("Set a screen lock on your phone first") }
                        else { app.prefs.appLock = on; appLock = on }
                    }, colors = sw)
                })
                IosRow("Block screenshots", Icons.Default.ScreenLockPortrait, Color(0xFFFF453A), chevron = false, trailing = {
                    Switch(secure, { app.prefs.secureScreen = it; secure = it; app.secure.value = it }, colors = sw)
                })
                IosRow("Relay calls", Icons.Default.Shield, Color(0xFF30D158), chevron = false, last = true, trailing = {
                    Switch(relay, { app.prefs.relayCalls = it; relay = it }, colors = sw)
                })
            }

            IosGroup("Invite link") {
                IosRow("Show QR code", Icons.Default.QrCode, C.Accent) { showQr = true }
                IosRow("Share invite link", Icons.Default.Share, C.Blue) {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Chat with me on SafeChat: $link"), "Share invite link"))
                }
                IosRow("Copy link", Icons.Default.ContentCopy, Color(0xFF636366)) {
                    clip.setText(AnnotatedString(link)); scope.launch { snack.showSnackbar("Link copied") }
                }
                IosRow("Reset link", Icons.Default.Refresh, Color(0xFFFF9F0A), last = true) {
                    scope.launch {
                        try { app.repo.newInvite(); snack.showSnackbar("New link made. The old one doesn't work any more.") }
                        catch (e: Exception) { snack.showSnackbar("Couldn't reset the link") }
                    }
                }
            }

            IosGroup("Account") {
                IosRow("Email", Icons.Default.Email, C.Blue, subtitle = p.optString("email").ifBlank { "—" }, chevron = false, last = true)
            }

            IosGroup {
                IosRow("Log out", Icons.AutoMirrored.Filled.Logout, Color(0xFF636366)) { confirmLogout = true }
                IosRow("Delete my account", Icons.Default.DeleteForever, C.Danger, danger = true, last = true) { showDelete = true }
            }
            Spacer(Modifier.size(24.dp))
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
    }

    edit?.let { field ->
        var value by remember(field) { mutableStateOf(p.optString(field)) }
        AlertDialog(
            onDismissRequest = { edit = null }, containerColor = C.Surface,
            title = { Text(if (field == "name") "Your name" else "About") },
            text = { OutlinedTextField(value, { value = it.take(if (field == "name") 40 else 140) }, singleLine = field == "name") },
            confirmButton = { TextButton(onClick = { save(JSONObject().put(field, value.trim())); edit = null }) { Text("Save", color = C.Blue) } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("Cancel", color = C.Blue) } },
        )
    }
    if (showQr) {
        val qr = remember(link) { qrBitmap(link) }
        AlertDialog(
            onDismissRequest = { showQr = false }, containerColor = C.Surface,
            title = { Text("My QR code") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(12.dp)) { Image(qr, "Your QR code", Modifier.size(220.dp)) }
                }
            },
            confirmButton = { TextButton(onClick = { showQr = false }) { Text("Done", color = C.Blue) } },
        )
    }
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false }, containerColor = C.Surface,
        title = { Text("Log out?") },
        confirmButton = { TextButton(onClick = { confirmLogout = false; app.repo.logout() }) { Text("Log out", color = C.Danger) } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel", color = C.Blue) } },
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
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

