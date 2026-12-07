package com.shamar.safechat.ui

import androidx.compose.material.icons.filled.Person

import androidx.compose.foundation.border
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.filled.Email
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.togetherWith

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
    var loginEmail by remember { mutableStateOf("") }
    var loginPass by remember { mutableStateOf("") }
    var loginQuota by remember { mutableStateOf<org.json.JSONObject?>(null) }
    when (screen) {
        "loginCode" -> LoginCodeScreen(loginEmail, loginPass, loginQuota, onBack = { screen = "login" }, onSignedIn = onSignedIn)
        "login" -> LoginScreen(
            notice = notice,
            onSignedIn = onSignedIn,
            onNeedCode = { e, p, q -> loginEmail = e; loginPass = p; loginQuota = q; notice = null; screen = "loginCode" },
            onSignup = { notice = null; screen = "signup" },
            onForgot = { notice = null; screen = "forgot" },
            onGoogleNew = { token, name -> googleToken = token; googleName = name; screen = "google" },
        )
        "signup" -> SignupScreen(onBack = { screen = "login" }, onSignedIn = onSignedIn)
        "forgot" -> ForgotScreen(onBack = { screen = "login" }, onDone = { notice = null; screen = "login" })
        "google" -> GoogleUsernameScreen(googleToken ?: "", googleName, onBack = { screen = "login" }, onSignedIn = onSignedIn)
    }
}

// ---------------------------------------------------------------- shared parts

@Composable
private fun HeroField(
    label: String, value: String, onChange: (String) -> Unit, placeholder: String,
    password: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, trailing: @Composable (() -> Unit)? = null,
    leading: androidx.compose.ui.graphics.vector.ImageVector? = null,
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
            leadingIcon = leading?.let { ic -> { Icon(ic, null, tint = H.Muted, modifier = Modifier.size(20.dp)) } },
            shape = RoundedCornerShape(16.dp),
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
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, Color(0xFF747775)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = Color(0xFF1F1F1F)),
        modifier = Modifier.fillMaxWidth().height(50.dp),
    ) {
        GoogleG(Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
        Text("Continue with Google", fontSize = 15.sp, fontWeight = FontWeight.Medium)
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
    else -> "Can't reach the server. Check your internet and try again." + (e.message?.let { " ($it)" } ?: "")
}

suspend fun googleIdToken(activity: Activity): String {
    // the Web client id comes from the server (GOOGLE_CLIENT_ID), so no rebuild is needed to switch it on
    val clientId = Config.GOOGLE_WEB_CLIENT_ID.ifBlank {
        runCatching { com.shamar.safechat.App.get().api.config().optString("google") }.getOrDefault("")
    }
    require(clientId.isNotBlank()) { "Google sign-in isn't set up yet" }
    val opt = GetGoogleIdOption.Builder().setFilterByAuthorizedAccounts(false).setServerClientId(clientId).build()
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
        if (sub.isNotBlank()) Text(sub, color = H.Soft, fontSize = 15.sp, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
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
private fun LoginScreen(
    notice: String?, onSignedIn: () -> Unit, onNeedCode: (String, String, org.json.JSONObject?) -> Unit,
    onSignup: () -> Unit, onForgot: () -> Unit, onGoogleNew: (String, String) -> Unit,
) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as Activity
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    HeroPage(header = { AnimatedHero() }) {
        Text("Welcome back", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = H.Ink)
        notice?.let {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFDCFCE7)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, null, tint = H.Ok, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(it, color = H.Ok, fontSize = 14.sp)
            }
        }
        HeroField("Email or username", email, { email = it.trim() }, "you@example.com", keyboard = KeyboardType.Email, leading = Icons.Default.Person)
        HeroField("Password", pass, { pass = it }, "Enter password", password = true, leading = Icons.Default.Lock)
        Text("Forgot password?", color = H.Link, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            modifier = Modifier.align(Alignment.End).clickable(onClick = onForgot).padding(4.dp))
        ErrorText(error)
        PrimaryButton("Log in", busy, enabled = email.isNotBlank() && pass.isNotBlank()) {
            busy = true; error = null
            scope.launch {
                try {
                    if (!app.relay.ensureServer()) throw java.io.IOException()
                    val res = app.api.login(email, pass)
                    if (res.has("token")) { app.repo.signedIn(res); onSignedIn() } else onNeedCode(email, pass, res)
                } catch (e: ApiError) {
                    // still waiting for the last code: go to the code page anyway
                    if (e.code == 429 && e.body?.has("wait") == true) onNeedCode(email, pass, e.body) else error = errorOf(e)
                } catch (e: Exception) { error = errorOf(e) } finally { busy = false }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(Color(0xFFE5E7EB)))
            Text("or", color = H.Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
            Box(Modifier.weight(1f).height(1.dp).background(Color(0xFFE5E7EB)))
        }
        GoogleButton(enabled = !busy) {
            busy = true; error = null
            scope.launch {
                try {
                    if (!app.relay.ensureServer()) throw java.io.IOException()
                    val token = googleIdToken(activity)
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
        OutlinedButton(
            onClick = onSignup, enabled = !busy, shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.5.dp, H.Bubble),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = H.Bubble),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Create account", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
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

/** after the password: the 6-digit code from the email */
@Composable
private fun LoginCodeScreen(email: String, pass: String, first: org.json.JSONObject?, onBack: () -> Unit, onSignedIn: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val quota = rememberQuota()
    var sentTo by remember { mutableStateOf(first?.optString("sentTo").orEmpty()) }
    LaunchedEffect(Unit) { quota.from(first) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    fun verify() {
        busy = true; error = null; bad = false
        scope.launch {
            try { app.repo.signedIn(app.api.loginVerify(email, code)); onSignedIn() }
            catch (e: Exception) { error = errorOf(e); bad = true } finally { busy = false }
        }
    }
    HeroPage(header = { SmallHeader("Enter code", "Sent to " + sentTo.ifBlank { "your email" }, onBack) }) {
        CodeBoxes(code, { code = it; bad = false; if (it.length == 6 && !busy) verify() }, bad)
        ErrorText(error)
        PrimaryButton("Log in", busy, enabled = code.length == 6) { verify() }
        ResendLine(quota, busy) {
            busy = true; error = null
            scope.launch {
                try { val res = app.api.login(email, pass); quota.from(res); res.optString("sentTo").takeIf { it.isNotBlank() }?.let { sentTo = it }; code = "" }
                catch (e: ApiError) { quota.from(e.body); error = errorOf(e) }
                catch (e: Exception) { error = errorOf(e) } finally { busy = false }
            }
        }
    }
}

/** sign up: you -> email + password -> code -> welcome */
@Composable
private fun SignupScreen(onBack: () -> Unit, onSignedIn: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val available = rememberAvailability(username)
    val quota = rememberQuota()
    androidx.activity.compose.BackHandler(enabled = step in 1..4) { step -= 1; error = null }

    fun sendCode(then: () -> Unit) {
        busy = true; error = null
        scope.launch {
            try {
                if (!app.relay.ensureServer()) throw java.io.IOException()
                quota.from(app.api.signupStart(email, username)); code = ""; then()
            } catch (e: ApiError) { quota.from(e.body); error = errorOf(e) }
            catch (e: Exception) { error = errorOf(e) } finally { busy = false }
        }
    }
    fun create() {
        busy = true; error = null; bad = false
        scope.launch {
            try { app.repo.signedIn(app.api.signup(email, code, pass, username, name.ifBlank { username })); step = 5 }
            catch (e: Exception) { error = errorOf(e); bad = true } finally { busy = false }
        }
    }

    androidx.compose.animation.AnimatedContent(
        targetState = step,
        transitionSpec = {
            val fwd = targetState > initialState
            (androidx.compose.animation.slideInHorizontally { if (fwd) it else -it } + androidx.compose.animation.fadeIn())
                .togetherWith(androidx.compose.animation.slideOutHorizontally { if (fwd) -it else it } + androidx.compose.animation.fadeOut())
        },
        label = "signup",
    ) { s ->
        when (s) {
            0 -> HeroPage(header = { SmallHeader("Your name", "Shown to your contacts", onBack) }) {
                StepBar(1, 5)
                HeroField("Name", name, { name = it.take(40) }, "e.g. Kasun Perera", leading = Icons.Default.Person)
                PrimaryButton("Next", false, enabled = name.isNotBlank()) { step = 1 }
            }
            1 -> HeroPage(header = { SmallHeader("Pick a username", "People can find you with it", onBack = { step = 0 }) }) {
                StepBar(2, 5)
                UsernameField(username, { username = it }, available)
                PrimaryButton("Next", false, enabled = username.length >= 3 && available == true) { step = 2 }
            }
            2 -> HeroPage(header = { SmallHeader("Your email", "We'll send a code to check it", onBack = { step = 1; error = null }) }) {
                StepBar(3, 5)
                HeroField("Email", email, { email = it.trim() }, "you@example.com", keyboard = KeyboardType.Email, leading = Icons.Default.Email)
                PrimaryButton("Next", false, enabled = email.contains('@') && email.substringAfter('@').contains('.')) { step = 3 }
            }
            3 -> HeroPage(header = { SmallHeader("Create a password", "At least 8 characters", onBack = { step = 2; error = null }) }) {
                StepBar(4, 5)
                HeroField("Password", pass, { pass = it }, "At least 8 characters", password = true, leading = Icons.Default.Lock)
                HeroField("Confirm password", pass2, { pass2 = it }, "Type it again", password = true, leading = Icons.Default.Lock)
                if (pass2.isNotEmpty() && pass2 != pass) Text("Passwords don't match", color = H.Error, fontSize = 13.sp)
                PasswordStrength(pass)
                ErrorText(error)
                PrimaryButton("Send code", busy, enabled = pass.length >= 8 && pass == pass2) { sendCode { step = 4 } }
            }
            4 -> HeroPage(header = { SmallHeader("Verify your email", "Sent to $email", onBack = { step = 3; error = null }) }) {
                StepBar(5, 5)
                CodeBoxes(code, { code = it; bad = false; if (it.length == 6 && !busy) create() }, bad)
                ErrorText(error)
                PrimaryButton("Create account", busy, enabled = code.length == 6) { create() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    ResendLine(quota, busy) { sendCode { } }
                    Text("Change email", color = H.Link, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { step = 2; error = null }.padding(vertical = 6.dp))
                }
            }
            else -> Column(
                Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                SuccessTick()
                Spacer(Modifier.height(24.dp))
                Text("Welcome, ${name.ifBlank { username }}", color = H.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text("@$username", color = H.Muted, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(40.dp))
                PrimaryButton("Start chatting", false) { onSignedIn() }
            }
        }
    }
}

@Composable
private fun GoogleUsernameScreen(idToken: String, googleName: String, onBack: () -> Unit, onSignedIn: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val available = rememberAvailability(username)

    HeroPage(header = { SmallHeader("Pick a username", if (googleName.isNotBlank()) "Hi $googleName! One last step." else "One last step.", onBack) }) {
        UsernameField(username, { username = it }, available)
        ErrorText(error)
        PrimaryButton("Continue", busy, enabled = username.length >= 3 && available != false) {
            busy = true; error = null
            scope.launch {
                try { app.repo.signedIn(app.api.google(idToken, username)); onSignedIn() }
                catch (e: Exception) { error = errorOf(e) } finally { busy = false }
            }
        }
    }
}

// ---------------------------------------------------------------- email codes

/** resend allowance from the server: codes left today + seconds until the next one */
private class CodeQuota {
    var left by mutableStateOf(5)
    var wait by mutableStateOf(0)
    fun from(j: org.json.JSONObject?) { if (j == null) return; if (j.has("left")) left = j.optInt("left"); if (j.has("wait")) wait = j.optInt("wait") }
}

@Composable
private fun rememberQuota(): CodeQuota {
    val q = remember { CodeQuota() }
    LaunchedEffect(q.wait) { if (q.wait > 0) { delay(1000); q.wait -= 1 } }
    return q
}

/** "Send again in 0:42" / "Send again (3 left today)" / "No more codes today" */
@Composable
private fun ResendLine(q: CodeQuota, busy: Boolean, onResend: () -> Unit) {
    val text = when {
        q.left <= 0 -> "No more codes today"
        q.wait > 0 -> "Send again in %d:%02d".format(q.wait / 60, q.wait % 60)
        else -> "Send again · ${q.left} left today"
    }
    val can = q.left > 0 && q.wait <= 0 && !busy
    Text(text, color = if (can) H.Link else H.Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clickable(enabled = can, onClick = onResend).padding(vertical = 6.dp))
}

/** six boxes, one digit each */
@Composable
private fun CodeBoxes(code: String, onChange: (String) -> Unit, error: Boolean) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { delay(250); runCatching { focus.requestFocus() } }
    val shake = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(error) {
        if (error) for (x in listOf(14f, -12f, 9f, -6f, 3f, 0f)) shake.animateTo(x, tween(45))
    }
    androidx.compose.foundation.text.BasicTextField(
        value = code, onValueChange = { onChange(it.filter(Char::isDigit).take(6)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.focusRequester(focus).graphicsLayer { translationX = shake.value * density },
        decorationBox = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in 0 until 6) {
                    val ch = code.getOrNull(i)
                    val active = i == code.length
                    Box(
                        Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(14.dp)).background(H.Field)
                            .border(if (active) 2.dp else 1.dp, when { error -> H.Error; active -> H.Bubble; else -> Color(0xFFE0E7FF) }, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Text(ch?.toString() ?: "", color = H.Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
                }
            }
        },
    )
}

/** big tick that draws itself */
@Composable
private fun SuccessTick() {
    val circle = remember { androidx.compose.animation.core.Animatable(0f) }
    val tick = remember { androidx.compose.animation.core.Animatable(0f) }
    val pulse by rememberInfiniteTransition(label = "ok").animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "p")
    LaunchedEffect(Unit) {
        circle.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 300f))
        tick.animateTo(1f, tween(450))
    }
    Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(120.dp).scale(1f + 0.35f * pulse).alpha(0.35f * (1f - pulse) * circle.value).clip(CircleShape).background(H.Ok))
        Canvas(Modifier.size(120.dp).scale(circle.value)) {
            drawCircle(H.Ok)
            val w = size.width
            val a = androidx.compose.ui.geometry.Offset(w * 0.28f, w * 0.52f)
            val b = androidx.compose.ui.geometry.Offset(w * 0.44f, w * 0.67f)
            val c = androidx.compose.ui.geometry.Offset(w * 0.73f, w * 0.37f)
            val p = tick.value
            val stroke = w * 0.075f
            val p1 = (p / 0.4f).coerceIn(0f, 1f)
            drawLine(Color.White, a, a + (b - a) * p1, stroke, androidx.compose.ui.graphics.StrokeCap.Round)
            if (p > 0.4f) {
                val p2 = ((p - 0.4f) / 0.6f).coerceIn(0f, 1f)
                drawLine(Color.White, b, b + (c - b) * p2, stroke, androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}

// ---------------------------------------------------------------- forgot password (email -> code -> new password -> done)

@Composable
private fun ForgotScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val app = App.get()
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) } // 0 email, 1 code, 2 password, 3 done
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf(false) }
    val quota = rememberQuota()
    androidx.activity.compose.BackHandler(enabled = step in 1..2) { step -= 1; error = null }

    fun send(then: () -> Unit) {
        busy = true; error = null
        scope.launch {
            try { app.relay.ensureServer(); quota.from(app.api.forgot(email)); code = ""; then() }
            catch (e: ApiError) { quota.from(e.body); error = errorOf(e) }
            catch (e: Exception) { error = errorOf(e) } finally { busy = false }
        }
    }
    fun verify() {
        busy = true; error = null; bad = false
        scope.launch {
            try { app.api.resetVerify(email, code); step = 2 }
            catch (e: Exception) { error = errorOf(e); bad = true }
            finally { busy = false }
        }
    }

    androidx.compose.animation.AnimatedContent(
        targetState = step,
        transitionSpec = {
            val fwd = targetState > initialState
            (androidx.compose.animation.slideInHorizontally { if (fwd) it else -it } + androidx.compose.animation.fadeIn())
                .togetherWith(androidx.compose.animation.slideOutHorizontally { if (fwd) -it else it } + androidx.compose.animation.fadeOut())
        },
        label = "forgot",
    ) { s ->
        when (s) {
            0 -> HeroPage(header = { SmallHeader("Forgot password?", "We'll email you a 6-digit code.", onBack) }) {
                HeroField("Email", email, { email = it.trim() }, "you@example.com", keyboard = KeyboardType.Email)
                ErrorText(error)
                PrimaryButton("Send code", busy, enabled = email.contains('@') && quota.left > 0) { send { step = 1 } }
            }
            1 -> HeroPage(header = { SmallHeader("Enter code", "Sent to $email", onBack = { step = 0; error = null }) }) {
                CodeBoxes(code, { code = it; bad = false; if (it.length == 6 && !busy) verify() }, bad)
                ErrorText(error)
                PrimaryButton("Continue", busy, enabled = code.length == 6) { verify() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    ResendLine(quota, busy) { send { } }
                    Text("Change email", color = H.Link, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { step = 0; error = null }.padding(vertical = 6.dp))
                }
            }
            2 -> HeroPage(header = { SmallHeader("New password", email, onBack = { step = 1; error = null }) }) {
                HeroField("New password", pass, { pass = it }, "At least 8 characters", password = true)
                HeroField("Confirm password", pass2, { pass2 = it }, "Type it again", password = true)
                if (pass2.isNotEmpty() && pass2 != pass) Text("Passwords don't match", color = H.Error, fontSize = 13.sp)
                PasswordStrength(pass)
                ErrorText(error)
                PrimaryButton("Change password", busy, enabled = pass.length >= 8 && pass == pass2) {
                    busy = true; error = null
                    scope.launch {
                        try { app.api.reset(email, code, pass); step = 3 }
                        catch (e: Exception) { error = errorOf(e) } finally { busy = false }
                    }
                }
            }
            else -> Column(
                Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                SuccessTick()
                Spacer(Modifier.height(24.dp))
                Text("Password changed", color = H.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(40.dp))
                PrimaryButton("Log in", false) { onDone() }
            }
        }
    }
}

/** thin progress bar for multi-page flows */
@Composable
private fun StepBar(at: Int, of: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 1..of) Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i <= at) H.Bubble else Color(0xFFE5E7EB)))
    }
}

/** four little bars: length, upper+lower, number, symbol */
@Composable
private fun PasswordStrength(p: String) {
    if (p.isEmpty()) return
    val score = listOf(p.length >= 8, p.any(Char::isUpperCase) && p.any(Char::isLowerCase), p.any(Char::isDigit), p.any { !it.isLetterOrDigit() }).count { it }
    val col = when (score) { 0, 1 -> H.Error; 2 -> Color(0xFFF59E0B); 3 -> Color(0xFF22C55E); else -> H.Ok }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 1..4) Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(if (i <= score) col else Color(0xFFE5E7EB)))
        Text(when (score) { 0, 1 -> "Weak"; 2 -> "Okay"; 3 -> "Good"; else -> "Strong" }, color = col, fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
    }
}
