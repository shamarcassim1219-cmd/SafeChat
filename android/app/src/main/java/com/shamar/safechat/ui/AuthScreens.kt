package com.shamar.safechat.ui

import android.app.Activity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.shamar.safechat.ApiError
import com.shamar.safechat.App
import com.shamar.safechat.Config
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private object H {
    val Bg = Color(0xFF1E1B4B)
    val Bubble = Color(0xFF4F46E5)
    val Card = Color(0xFF312E81)
    val Soft = Color(0xFFC7D2FE)
    val Field = Color(0xFFEEF2FF)
    val Ink = Color(0xFF111827)
    val Label = Color(0xFF374151)
    val Muted = Color(0xFF4B5563)
    val Link = Color(0xFF4338CA)
    val Error = Color(0xFFDC2626)
    val Ok = Color(0xFF15803D)
}

/** login / sign up / forgot password / pick username after Google */
@Composable
fun AuthFlow(onSignedIn: () -> Unit) {
    var screen by remember { mutableStateOf("login") }
    var googleToken by remember { mutableStateOf<String?>(null) }
    var googleName by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    when (screen) {
        "login" -> LoginScreen(
            notice = notice,
            onSignedIn = onSignedIn,
            onSignup = { notice = null; screen = "signup" },
            onForgot = { notice = null; screen = "forgot" },
            onGoogleNew = { token, name -> googleToken = token; googleName = name; screen = "google" },
        )
        "signup" -> SignupScreen(onBack = { screen = "login" }, onSignedIn = onSignedIn)
        "forgot" -> ForgotScreen(onBack = { screen = "login" }, onDone = { notice = "Password changed. Log in with your new password."; screen = "login" })
        "google" -> GoogleUsernameScreen(googleToken ?: "", googleName, onBack = { screen = "login" }, onSignedIn = onSignedIn)
    }
}

// ---------------------------------------------------------------- shared parts

@Composable
private fun HeroField(
    label: String, value: String, onChange: (String) -> Unit, placeholder: String,
    password: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, trailing: @Composable (() -> Unit)? = null,
) {
    var show by remember { mutableStateOf(false) }
    val trailingIcon: (@Composable () -> Unit)? = if (password) ({
        IconButton(onClick = { show = !show }) {
            Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (show) "Hide password" else "Show password", tint = H.Muted)
        }
    }) else trailing
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = H.Label)
        TextField(
            value = value, onValueChange = onChange, singleLine = true,
            placeholder = { Text(placeholder, color = Color(0xFF6B7280)) },
            visualTransformation = if (password && !show) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
            trailingIcon = trailingIcon,
            shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = H.Field, unfocusedContainerColor = H.Field,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedTextColor = H.Ink, unfocusedTextColor = H.Ink, cursorColor = H.Bubble,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PrimaryButton(text: String, busy: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled && !busy, shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = H.Bubble, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
        else Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun GoogleButton(enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Color(0xFFD1D5DB)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = H.Ink),
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
        GoogleG(Modifier.size(20.dp)); Spacer(Modifier.width(12.dp))
        Text("Continue with Google", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** the four-colour G, drawn with arcs */
@Composable
private fun GoogleG(modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension; val stroke = s * 0.2f
        val r = androidx.compose.ui.geometry.Size(s - stroke, s - stroke)
        val o = Offset(stroke / 2, stroke / 2)
        val st = androidx.compose.ui.graphics.drawscope.Stroke(stroke)
        drawArc(Color(0xFFEA4335), -150f, 105f, false, o, r, style = st)
        drawArc(Color(0xFFFBBC05), 150f, 60f, false, o, r, style = st)
        drawArc(Color(0xFF34A853), 45f, 105f, false, o, r, style = st)
        drawArc(Color(0xFF4285F4), -10f, 55f, false, o, r, style = st)
        drawRect(Color(0xFF4285F4), Offset(s / 2, s / 2 - stroke / 2), androidx.compose.ui.geometry.Size(s / 2, stroke))
    }
}

@Composable
private fun ErrorText(msg: String?) { msg?.let { Text(it, color = H.Error, fontSize = 14.sp) } }

private fun errorOf(e: Exception) = when (e) {
    is ApiError -> e.message ?: "Something went wrong"
    else -> "No connection. Check your internet and try again."
}

suspend fun googleIdToken(activity: Activity): String {
    require(Config.GOOGLE_WEB_CLIENT_ID.isNotBlank()) { "Google sign-in isn't set up yet" }
    val opt = GetGoogleIdOption.Builder().setFilterByAuthorizedAccounts(false).setServerClientId(Config.GOOGLE_WEB_CLIENT_ID).build()
    val res = CredentialManager.create(activity).getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(opt).build())
    val cred = res.credential
    if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        return GoogleIdTokenCredential.createFrom(cred.data).idToken
    }
    throw IllegalStateException("Google sign-in failed")
}

/** white sheet under a dark header, like the Hero Card design */
@Composable
private fun HeroPage(header: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(H.Bg).imePadding()) {
        Box(Modifier.statusBarsPadding()) { header() }
        Column(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color.White)
                .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) { content() }
    }
}

@Composable
private fun SmallHeader(title: String, sub: String, onBack: () -> Unit) {
    Column(Modifier.padding(start = 8.dp, end = 24.dp, top = 8.dp, bottom = 24.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
        Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp))
        Text(sub, color = H.Soft, fontSize = 15.sp, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
    }
}

// ---------------------------------------------------------------- animated hero

/** 0..1 visibility of a bubble that pops in between [inStart]..[inEnd] % and fades at 86..93 % of the 9 s loop */
private fun vis(p: Float, inStart: Float, inEnd: Float) = when {
    p < inStart -> 0f
    p < inEnd -> (p - inStart) / (inEnd - inStart)
    p < 86f -> 1f
    p < 93f -> 1f - (p - 86f) / 7f
    else -> 0f
}

@Composable
private fun AnimatedHero() {
    val tr = rememberInfiniteTransition(label = "hero")
    val t by tr.animateFloat(0f, 100f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "t")
    val bounce by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "dots")
    val ring by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "ring")
    val float by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(6000), RepeatMode.Reverse), label = "float")

    Box(Modifier.fillMaxWidth().height(300.dp).padding(horizontal = 28.dp)) {
        // floating dots
        Box(Modifier.offset(300.dp, (20 - 14 * float).dp).size(10.dp).clip(CircleShape).background(Color(0xFF6366F1)))
        Box(Modifier.offset(250.dp, (230 - 14 * (1 - float)).dp).size(6.dp).clip(CircleShape).background(Color(0xFF818CF8)))
        Box(Modifier.offset((-14).dp, (190 - 14 * float).dp).size(8.dp).clip(CircleShape).background(H.Bubble))

        Box(Modifier.fillMaxWidth().padding(top = 20.dp).height(158.dp)) {
            // typing dots
            val typingAlpha = when { t < 11f -> 1f; t < 12f -> 12f - t; else -> 0f }
            Row(
                Modifier.alpha(typingAlpha).clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)).background(H.Bubble)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                for (i in 0..2) {
                    val ph = ((bounce - i * 0.166f) + 1f) % 1f
                    val up = if (ph < 0.3f) ph / 0.3f else if (ph < 0.6f) (0.6f - ph) / 0.3f else 0f
                    Box(Modifier.offset(y = (-5 * up).dp).size(7.dp).alpha(0.5f + 0.5f * up).clip(CircleShape).background(H.Soft))
                }
            }
            HeroBubble(vis(t, 12f, 17f), TransformOrigin(0f, 1f), Modifier) {
                Text("Hi! Are you free for a call?", color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)).background(H.Bubble).padding(horizontal = 14.dp, vertical = 10.dp))
            }
            HeroBubble(vis(t, 28f, 33f), TransformOrigin(1f, 1f), Modifier.align(Alignment.TopEnd).offset(y = 50.dp)) {
                Row(
                    Modifier.clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Sure, calling you now", color = H.Bg, fontSize = 14.sp)
                    Spacer(Modifier.width(6.dp))
                    Text("✓✓", color = if (t >= 45f) Color(0xFF2563EB) else Color(0xFF9CA3AF), fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = (-3).sp)
                }
            }
            HeroBubble(vis(t, 50f, 55f), TransformOrigin(0f, 1f), Modifier.offset(y = 102.dp)) {
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(H.Card).padding(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxSize().scale(1f + ring).alpha(0.7f * (1f - ring)).clip(CircleShape).background(Color(0xFF22C55E)))
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF22C55E)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Call, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Voice call", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Lock, null, tint = H.Soft, modifier = Modifier.size(11.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("End-to-end encrypted", color = H.Soft, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(bottom = 26.dp)) {
            Text("SafeChat", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text("Chats, calls, photos. Private by default.", color = H.Soft, fontSize = 15.sp)
        }
    }
}

@Composable
private fun HeroBubble(v: Float, origin: TransformOrigin, modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.graphicsLayer {
        alpha = v
        val s = if (v < 1f) 0.85f + 0.15f * v else 1f
        scaleX = s; scaleY = s; translationY = (1f - v) * 12.dp.toPx(); transformOrigin = origin
    }) { content() }
}

// ---------------------------------------------------------------- login

@Composable
private fun LoginScreen(notice: String?, onSignedIn: () -> Unit, onSignup: () -> Unit, onForgot: () -> Unit, onGoogleNew: (String, String) -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as Activity
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    HeroPage(header = { AnimatedHero() }) {
        Text("Welcome back", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = H.Ink)
        notice?.let { Text(it, color = H.Ok, fontSize = 14.sp) }
        HeroField("Email", email, { email = it.trim() }, "you@example.com", keyboard = KeyboardType.Email)
        HeroField("Password", pass, { pass = it }, "Enter password", password = true)
        Text("Forgot password?", color = H.Link, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            modifier = Modifier.align(Alignment.End).clickable(onClick = onForgot).padding(4.dp))
        ErrorText(error)
        PrimaryButton("Login", busy, enabled = email.isNotBlank() && pass.isNotBlank()) {
            busy = true; error = null
            scope.launch {
                try {
                    if (!app.relay.ensureServer()) throw java.io.IOException()
                    app.repo.signedIn(app.api.login(email, pass)); onSignedIn()
                } catch (e: Exception) { error = errorOf(e) } finally { busy = false }
            }
        }
        GoogleButton(enabled = !busy) {
            busy = true; error = null
            scope.launch {
                try {
                    val token = googleIdToken(activity)
                    if (!app.relay.ensureServer()) throw java.io.IOException()
                    try {
                        app.repo.signedIn(app.api.google(token)); onSignedIn()
                    } catch (e: ApiError) {
                        if (e.code == 404 && e.body?.optBoolean("needUsername") == true) onGoogleNew(token, e.body.optString("name"))
                        else throw e
                    }
                } catch (e: ApiError) { error = errorOf(e) } catch (e: java.io.IOException) { error = errorOf(e) }
                catch (e: Exception) { error = e.message ?: "Google sign-in was cancelled" }
                finally { busy = false }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Text("Don’t have an account? ", color = H.Muted, fontSize = 14.sp)
            Text("Sign up", color = H.Link, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onSignup))
        }
    }
}

// ---------------------------------------------------------------- username + privacy (sign up and Google)

@Composable
private fun UsernameField(value: String, onChange: (String) -> Unit, available: Boolean?) {
    HeroField("Username", value, { onChange(it.lowercase().filter { c -> c in 'a'..'z' || c in '0'..'9' || c == '_' }.take(20)) }, "e.g. kasun_99",
        trailing = {
            when (available) {
                true -> Icon(Icons.Default.CheckCircle, "Available", tint = H.Ok)
                false -> Text("Taken", color = H.Error, fontSize = 13.sp, modifier = Modifier.padding(end = 12.dp))
                null -> {}
            }
        })
}

@Composable
private fun rememberAvailability(username: String): Boolean? {
    val app = App.get()
    var available by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(username) {
        available = null
        if (username.length < 3) return@LaunchedEffect
        delay(400)
        available = try { app.relay.ensureServer(); app.api.checkUsername(username).optBoolean("available") } catch (_: Exception) { null }
    }
    return available
}

@Composable
private fun PrivacyChooser(private: Boolean, onChange: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Who can find you?", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = H.Label)
        PrivacyOption(Icons.Default.Public, "Public", "Anyone can find you by your username.", !private) { onChange(false) }
        PrivacyOption(Icons.Default.Lock, "Private", "Hidden from search. People add you with your invite link or QR code.", private) { onChange(true) }
    }
}

@Composable
private fun PrivacyOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (selected) H.Field else Color.White)
            .clickable(onClick = onClick)
            .then(if (selected) Modifier else Modifier.background(Color(0xFFF9FAFB)))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) H.Bubble else H.Muted)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = H.Ink)
            Text(sub, fontSize = 13.sp, color = H.Muted)
        }
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(if (selected) H.Bubble else Color(0xFFD1D5DB)),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(if (selected) 8.dp else 16.dp).clip(CircleShape).background(Color.White)) }
    }
}

@Composable
private fun SignupScreen(onBack: () -> Unit, onSignedIn: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var private by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val available = rememberAvailability(username)

    HeroPage(header = { SmallHeader("Create account", "Takes less than a minute.", onBack) }) {
        HeroField("Your name", name, { name = it.take(40) }, "Name shown to your contacts")
        UsernameField(username, { username = it }, available)
        HeroField("Email", email, { email = it.trim() }, "you@example.com", keyboard = KeyboardType.Email)
        HeroField("Password", pass, { pass = it }, "At least 8 characters", password = true)
        PrivacyChooser(private) { private = it }
        ErrorText(error)
        PrimaryButton("Create account", busy, enabled = username.length >= 3 && available != false && email.contains('@') && pass.length >= 8) {
            busy = true; error = null
            scope.launch {
                try {
                    if (!app.relay.ensureServer()) throw java.io.IOException()
                    app.repo.signedIn(app.api.signup(email, pass, username, name.ifBlank { username }, private)); onSignedIn()
                } catch (e: Exception) { error = errorOf(e) } finally { busy = false }
            }
        }
        Text("Your messages, photos, statuses and calls are end-to-end encrypted. Your email is never shown to anyone.",
            fontSize = 12.sp, color = H.Muted)
    }
}

@Composable
private fun GoogleUsernameScreen(idToken: String, googleName: String, onBack: () -> Unit, onSignedIn: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var private by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val available = rememberAvailability(username)

    HeroPage(header = { SmallHeader("Pick a username", if (googleName.isNotBlank()) "Hi $googleName! One last step." else "One last step.", onBack) }) {
        UsernameField(username, { username = it }, available)
        PrivacyChooser(private) { private = it }
        ErrorText(error)
        PrimaryButton("Continue", busy, enabled = username.length >= 3 && available != false) {
            busy = true; error = null
            scope.launch {
                try { app.repo.signedIn(app.api.google(idToken, username, private)); onSignedIn() }
                catch (e: Exception) { error = errorOf(e) } finally { busy = false }
            }
        }
    }
}

// ---------------------------------------------------------------- forgot password

@Composable
private fun ForgotScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    HeroPage(header = { SmallHeader("Reset password", if (sent) "Check your email for a 6-digit code." else "We'll email you a code.", onBack) }) {
        HeroField("Email", email, { email = it.trim() }, "you@example.com", keyboard = KeyboardType.Email)
        if (sent) {
            HeroField("Code", code, { code = it.filter(Char::isDigit).take(6) }, "6-digit code", keyboard = KeyboardType.Number)
            HeroField("New password", pass, { pass = it }, "At least 8 characters", password = true)
        }
        ErrorText(error)
        if (!sent) {
            PrimaryButton("Send code", busy, enabled = email.contains('@')) {
                busy = true; error = null
                scope.launch {
                    try { app.relay.ensureServer(); app.api.forgot(email); sent = true }
                    catch (e: Exception) { error = errorOf(e) } finally { busy = false }
                }
            }
        } else {
            PrimaryButton("Change password", busy, enabled = code.length == 6 && pass.length >= 8) {
                busy = true; error = null
                scope.launch {
                    try { app.api.reset(email, code, pass); onDone() }
                    catch (e: Exception) { error = errorOf(e) } finally { busy = false }
                }
            }
            Text("Didn’t get it? Send again", color = H.Link, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { sent = false; code = "" }.padding(4.dp))
        }
    }
}
