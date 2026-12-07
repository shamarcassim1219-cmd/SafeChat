package com.shamar.safechat

import androidx.compose.ui.Modifier

import androidx.compose.foundation.layout.fillMaxSize

import androidx.compose.foundation.layout.Box

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import com.shamar.safechat.ui.LockScreen
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.shamar.safechat.ui.AuthFlow
import com.shamar.safechat.ui.ChatScreen
import com.shamar.safechat.ui.HomeScreen
import com.shamar.safechat.ui.SafeTheme

sealed interface Screen {
    data class Chat(val peer: String) : Screen
}

class MainActivity : FragmentActivity() {
    private val openPeer = mutableStateOf<String?>(null)
    private val invite = mutableStateOf<String?>(null)
    private val locked = mutableStateOf(false)
    private var leftAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        val app = App.get()
        locked.value = app.prefs.appLock && app.prefs.registered
        lifecycleScope.launch {
            app.secure.collect { on ->
                if (on) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        com.shamar.safechat.ui.Overlays.hosted = true // full-screen layers draw inside this window
        setContent {
            SafeTheme {
                Box(Modifier.fillMaxSize()) {
                    if (locked.value) LockScreen(onUnlock = { unlock() })
                    else Root(openPeer.value, invite.value) { openPeer.value = null; invite.value = null }
                    com.shamar.safechat.ui.OverlayHost()
                }
            }
        }
        if (locked.value) unlock()
    }

    override fun onStop() { super.onStop(); leftAt = System.currentTimeMillis() }

    override fun onStart() {
        super.onStart()
        val app = App.get()
        // lock again after 30 s in the background
        if (app.prefs.appLock && app.prefs.registered && leftAt > 0 && System.currentTimeMillis() - leftAt > 30_000) {
            locked.value = true; unlock()
        }
    }

    private fun unlock() {
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) { locked.value = false; return }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { locked.value = false }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock SafeChat").setAllowedAuthenticators(auth).build())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        i?.getStringExtra("peer")?.let { openPeer.value = it }
        i?.data?.takeIf { it.scheme == "safechat" && it.host == "invite" }?.lastPathSegment?.let { invite.value = it }
        i?.data?.takeIf { it.scheme == "safechat" && it.host == "group" }?.lastPathSegment?.let { invite.value = "g/$it" }
    }
}

@Composable
private fun Root(openPeer: String?, invite: String?, consumed: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val signedOut by app.repo.signedOut.collectAsState()
    var registered by remember { mutableStateOf(app.prefs.registered) }
    val stack = remember { mutableStateListOf<Screen>() }

    LaunchedEffect(signedOut) { if (signedOut) { registered = false; stack.clear() } }

    if (!registered) {
        AuthFlow(onSignedIn = { registered = true })
        return
    }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        ChatService.start(ctx)
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(openPeer) {
        if (openPeer != null) { stack.clear(); stack.add(Screen.Chat(openPeer)); consumed() }
    }
    var joinCode by remember { mutableStateOf<String?>(null) }
    joinCode?.let { code -> com.shamar.safechat.ui.JoinGroupDialog(code, onClose = { joinCode = null }) { joinCode = null; stack.clear(); stack.add(Screen.Chat(it)) } }
    LaunchedEffect(invite) {
        if (invite != null && invite.startsWith("g/")) { consumed(); joinCode = invite.removePrefix("g/"); return@LaunchedEffect }
        if (invite != null) {
            consumed()
            try {
                val u = app.repo.openInvite(invite)
                stack.clear(); stack.add(Screen.Chat(u))
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "This invite link doesn't work", Toast.LENGTH_LONG).show()
            }
        }
    }

    val nav by app.navigate.collectAsState()
    LaunchedEffect(nav) { nav?.let { stack.add(Screen.Chat(it)); app.navigate.value = null } }
        BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    val back = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }

    when (val top = stack.lastOrNull()) {
        null -> HomeScreen(onOpenChat = { stack.add(Screen.Chat(it)) })
        is Screen.Chat -> androidx.compose.runtime.key(top.peer) { ChatScreen(top.peer, onBack = { back() }) }
    }
}
