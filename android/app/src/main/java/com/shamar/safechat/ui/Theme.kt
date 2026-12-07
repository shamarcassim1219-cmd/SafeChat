package com.shamar.safechat.ui

import androidx.compose.material.icons.filled.Groups

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Black & white palette; follows the phone's light / dark mode (like WhatsApp) */
object C {
    var dark by androidx.compose.runtime.mutableStateOf(true)
    private fun p(d: Long, l: Long) = Color(if (dark) d else l)

    val Bg get() = p(0xFF000000, 0xFFFFFFFF)
    val Bar get() = p(0xFF000000, 0xFFFFFFFF)
    val Surface get() = p(0xFF1C1C1E, 0xFFFFFFFF)       // dialogs, sheets
    val Menu get() = p(0xFF2C2C2E, 0xFFFFFFFF)          // popup menus
    val Cell get() = p(0xFF1C1C1E, 0xFFF0F0F0)          // search pill, chips, cards
    val Pill get() = p(0xFF2C2C2E, 0xFFE4E4E4)          // selected tab
    val Sep get() = p(0xFF262628, 0xFFE8E8E8)
    val Accent get() = p(0xFFFFFFFF, 0xFF000000)
    val OnAccent get() = p(0xFF000000, 0xFFFFFFFF)
    val Blue get() = Accent
    val Tile get() = p(0xFF2C2C2E, 0xFFF0F0F0)
    val Text get() = p(0xFFFFFFFF, 0xFF0B0B0B)
    val Sub get() = p(0xFF8E8E93, 0xFF6B6B6F)
    val ChatBg get() = p(0xFF000000, 0xFFF2F2F2)
    val BubbleOut get() = p(0xFF2C2C2E, 0xFFDDDDDF)
    val BubbleIn get() = p(0xFF161618, 0xFFFFFFFF)
    val Read get() = Text
    val Danger get() = p(0xFFFF453A, 0xFFE5262C)
    val Missed get() = p(0xFFFF453A, 0xFFD3263C)
    val Yellow get() = p(0xFFFFD60A, 0xFF8A6D00)
}

/** flat filled surface (kept the old name so every screen picks up the new look) */
fun Modifier.glass(shape: androidx.compose.ui.graphics.Shape, @Suppress("UNUSED_PARAMETER") fill: Float = 0.10f): Modifier =
    this.clip(shape).then(Modifier.drawBehind { drawRect(C.Cell) })

/** see-through dark pill for buttons over photos / videos */
fun Modifier.frost(shape: androidx.compose.ui.graphics.Shape): Modifier = this.clip(shape).background(Color.White.copy(alpha = 0.16f))

@Composable
fun GlassBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize().background(C.Bg)) { content() }
}

@Composable
fun SafeTheme(content: @Composable () -> Unit) {
    C.dark = androidx.compose.foundation.isSystemInDarkTheme()
    // everything ~12% smaller than Android's default size
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * 0.88f, d.fontScale),
    ) {
        MaterialTheme(
            colorScheme = if (C.dark) darkColorScheme(
                primary = C.Accent, onPrimary = C.OnAccent, background = C.Bg, surface = C.Surface,
                onBackground = C.Text, onSurface = C.Text, surfaceVariant = C.Cell, onSurfaceVariant = C.Sub,
                surfaceContainerHigh = C.Surface, secondaryContainer = C.Cell, error = C.Danger,
            ) else androidx.compose.material3.lightColorScheme(
                primary = C.Accent, onPrimary = C.OnAccent, background = C.Bg, surface = C.Surface,
                onBackground = C.Text, onSurface = C.Text, surfaceVariant = C.Cell, onSurfaceVariant = C.Sub,
                surfaceContainerHigh = C.Surface, secondaryContainer = C.Cell, error = C.Danger,
            ),
            content = content,
        )
    }
}

@Composable
fun Avatar(name: String, size: Dp = 52.dp, image: String? = null, group: Boolean = false) {
    Box(Modifier.size(size).clip(CircleShape).background(if (C.dark) Color(0xFF3A3A3C) else Color(0xFFDCDCDE)), contentAlignment = Alignment.Center) {
        if (image != null) {
            coil.compose.AsyncImage(
                model = java.io.File(image), contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(size),
            )
        } else {
            Icon(if (group) Icons.Default.Groups else Icons.Default.Person, null, tint = if (C.dark) Color(0xFF8E8E93) else Color(0xFF8A8A8E), modifier = Modifier.size(size * 0.62f))
        }
    }
}

/** WhatsApp-style top bar: title on the left, action icons on the right */
@Composable
fun LargeTitle(title: String, left: @Composable () -> Unit = {}, right: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(C.Bar).statusBarsPadding().height(60.dp).padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        left()
        Text(title, color = C.Text, fontSize = 24.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            modifier = Modifier.weight(1f).padding(start = 12.dp))
        right()
    }
}

/** sub-page header: back arrow + title */
@Composable
fun TopBar(title: String, subtitle: String? = null, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(C.Bar).statusBarsPadding().height(60.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = C.Text)
        }
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(title, color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            if (subtitle != null) Text(subtitle, color = C.Sub, fontSize = 13.sp, maxLines = 1)
        }
        actions()
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String = "Search") {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(C.Cell)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Search, null, tint = C.Sub, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, color = C.Sub, fontSize = 17.sp)
            BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = C.Text, fontSize = 17.sp), cursorBrush = SolidColor(C.Text),
                modifier = Modifier.fillMaxWidth())
        }
    }
}

/** filter chip (All / Unread …) */
@Composable
fun Chip(text: String, selected: Boolean, count: Int = 0, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(20.dp))
            .then(if (selected) Modifier.background(C.Accent) else Modifier.border(1.dp, C.Sep, RoundedCornerShape(20.dp)))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = if (selected) C.OnAccent else C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (count > 0) Text("  $count", color = if (selected) C.OnAccent else C.Sub, fontSize = 13.sp)
    }
}

/** floating action button (rounded square, like WhatsApp) */
@Composable
fun Fab(icon: ImageVector, desc: String, small: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(if (small) 44.dp else 58.dp).clip(RoundedCornerShape(if (small) 12.dp else 17.dp))
            .background(if (small) C.Menu else C.Accent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = if (small) C.Text else C.OnAccent, modifier = Modifier.size(if (small) 22.dp else 25.dp)) }
}

/** list section: small grey header, no card */
@Composable
fun IosGroup(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        if (header != null) Text(header, color = C.Sub, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp))
        Column(Modifier.fillMaxWidth(), content = content)
        if (footer != null) Text(footer, color = C.Sub, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp))
    }
}

/** settings row: grey icon, title + optional subtitle / value, optional switch */
@Composable
fun IosRow(
    title: String, icon: ImageVector? = null, @Suppress("UNUSED_PARAMETER") tile: Color = Color.Unspecified, value: String? = null, danger: Boolean = false,
    @Suppress("UNUSED_PARAMETER") chevron: Boolean = true, @Suppress("UNUSED_PARAMETER") last: Boolean = false, subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 60.dp)
            .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (danger) C.Danger else C.Sub, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (danger) C.Danger else C.Text, fontSize = 17.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            val sub = subtitle ?: value
            if (!sub.isNullOrBlank()) Text(sub, color = C.Sub, fontSize = 14.sp, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
    }
}

@Composable
fun AppSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    androidx.compose.material3.Switch(
        checked, onChange,
        colors = androidx.compose.material3.SwitchDefaults.colors(
            checkedTrackColor = C.Accent, checkedThumbColor = C.OnAccent,
            uncheckedTrackColor = C.Cell, uncheckedThumbColor = C.Sub, uncheckedBorderColor = C.Sub,
        ),
    )
}

data class TabItem(val label: String, val icon: ImageVector, val badge: Int = 0, val dot: Boolean = false)

/** bottom navigation with a pill behind the selected icon (WhatsApp / Material 3) */
@Composable
fun IosTabBar(items: List<TabItem>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().background(C.Bar)) {
        HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 10.dp, bottom = 10.dp), horizontalArrangement = Arrangement.SpaceAround) {
            items.forEachIndexed { i, t ->
                val on = i == selected
                Column(
                    Modifier.weight(1f).clickable(
                        interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        Box(Modifier.width(64.dp).height(32.dp).clip(RoundedCornerShape(16.dp)).background(if (on) C.Pill else Color.Transparent),
                            contentAlignment = Alignment.Center) {
                            Icon(t.icon, t.label, tint = C.Text, modifier = Modifier.size(24.dp))
                        }
                        if (t.badge > 0) Box(
                            Modifier.align(Alignment.TopEnd).padding(end = 6.dp).clip(CircleShape).background(C.Accent).padding(horizontal = 6.dp, vertical = 1.dp),
                        ) { Text(if (t.badge > 99) "99+" else "${t.badge}", color = C.OnAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                        if (t.dot) Box(Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = 2.dp).size(9.dp).clip(CircleShape).background(C.Accent))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(t.label, color = C.Text, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

fun timeShort(ts: Long): String {
    val now = Calendar.getInstance()
    val t = Calendar.getInstance().apply { timeInMillis = ts }
    val days = daysBetween(t, now)
    return when {
        days == 0 -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
        days == 1 -> "Yesterday"
        days < 7 -> SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(ts))
        else -> SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(Date(ts))
    }
}

private fun daysBetween(a: Calendar, b: Calendar): Int =
    b.get(Calendar.DAY_OF_YEAR) - a.get(Calendar.DAY_OF_YEAR) + 365 * (b.get(Calendar.YEAR) - a.get(Calendar.YEAR))

fun clock(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))

/** "online", "typing…", "last seen today at 10:42" */
fun presenceText(online: Boolean, lastSeen: Long?, typing: Boolean): String = when {
    typing -> "typing…"
    online -> "online"
    lastSeen == null -> ""
    else -> {
        val days = daysBetween(Calendar.getInstance().apply { timeInMillis = lastSeen }, Calendar.getInstance())
        when (days) {
            0 -> "last seen today at ${clock(lastSeen)}"
            1 -> "last seen yesterday at ${clock(lastSeen)}"
            else -> "last seen ${SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(Date(lastSeen))}"
        }
    }
}

/**
 * Full-screen layer drawn inside the app's own window (not a separate dialog window),
 * so it always covers the whole screen, status bar to navigation bar, on every phone.
 * Shown by [OverlayHost] at the root of the activity.
 */
@Composable
fun FullScreenDialog(onDismiss: () -> Unit, followTheme: Boolean = false, secure: Boolean = false, content: @Composable () -> Unit) {
    val dismiss = androidx.compose.runtime.rememberUpdatedState(onDismiss)
    val body = androidx.compose.runtime.rememberUpdatedState(content)
    val entry = androidx.compose.runtime.remember {
        Overlays.Entry({ dismiss.value() }, followTheme, secure) { body.value() }
    }
    if (!Overlays.hosted) {
        // no host (e.g. another activity): fall back to a plain dialog
        androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize()) { content() }
        }
        return
    }
    androidx.compose.runtime.DisposableEffect(entry) {
        Overlays.stack.add(entry)
        onDispose { Overlays.stack.remove(entry) }
    }
}

object Overlays {
    class Entry(val onDismiss: () -> Unit, val followTheme: Boolean, val secure: Boolean, val content: @Composable () -> Unit)
    val stack = androidx.compose.runtime.mutableStateListOf<Entry>()
    var hosted = false
}

/** put once at the root of the activity, above everything else */
@Composable
fun OverlayHost() {
    val top = Overlays.stack.lastOrNull()
    val view = androidx.compose.ui.platform.LocalView.current
    val activity = view.context as? android.app.Activity
    val lightTheme = !C.dark
    // status bar icons + screenshots follow the top layer
    androidx.compose.runtime.SideEffect {
        val w = activity?.window ?: return@SideEffect
        val ctl = androidx.core.view.WindowCompat.getInsetsController(w, view)
        val darkLayer = top != null && !top.followTheme
        ctl.isAppearanceLightStatusBars = lightTheme && !darkLayer
        ctl.isAppearanceLightNavigationBars = lightTheme && !darkLayer
        if (top?.secure == true) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else if (!com.shamar.safechat.App.get().secure.value) w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }
    Overlays.stack.forEachIndexed { i, e ->
        androidx.compose.runtime.key(e) {
            Box(
                Modifier.fillMaxSize()
                    // swallow touches so nothing underneath reacts
                    .then(Modifier.clickable(
                        interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null, onClick = {},
                    )),
            ) { e.content() }
            if (i == Overlays.stack.lastIndex) androidx.activity.compose.BackHandler { e.onDismiss() }
        }
    }
}
