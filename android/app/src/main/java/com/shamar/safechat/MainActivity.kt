package com.shamar.safechat

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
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

class MainActivity : ComponentActivity() {
    private val openPeer = mutableStateOf<String?>(null)
    private val invite = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent {
            SafeTheme {
                Root(openPeer.value, invite.value) { openPeer.value = null; invite.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        i?.getStringExtra("peer")?.let { openPeer.value = it }
        i?.data?.takeIf { it.scheme == "safechat" && it.host == "invite" }?.lastPathSegment?.let { invite.value = it }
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
    LaunchedEffect(invite) {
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

    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    val back = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }

    when (val top = stack.lastOrNull()) {
        null -> HomeScreen(onOpenChat = { stack.add(Screen.Chat(it)) })
        is Screen.Chat -> ChatScreen(top.peer, onBack = { back() })
    }
}
