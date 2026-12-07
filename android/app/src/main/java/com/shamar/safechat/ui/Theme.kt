package com.shamar.safechat.ui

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

/** iOS dark palette */
object C {
    val Bg = Color(0xFF000000)
    val Bar = Color(0xB3161618)      // translucent (glass)
    val Surface = Color(0xFF1C1C1E)  // dialogs stay solid
    val Cell = Color(0x1FFFFFFF)     // glass card fill
    val Sep = Color(0xFF38383A)
    val Accent = Color(0xFF30D158)
    val Blue = Color(0xFF0A84FF)
    val Text = Color(0xFFFFFFFF)
    val Sub = Color(0xFF8E8E93)
    val ChatBg = Color(0xFF0B0B0D)
    val BubbleOut = Color(0xFF005C4B)
    val BubbleIn = Color(0xFF262628)
    val Read = Color(0xFF34B7F1)
    val Danger = Color(0xFFFF453A)
    val Yellow = Color(0xFFFFD60A)
}

/** frosted-glass look: translucent fill + light edge */
fun Modifier.glass(shape: androidx.compose.ui.graphics.Shape, fill: Float = 0.10f): Modifier = this
    .clip(shape)
    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.White.copy(alpha = fill + 0.05f), Color.White.copy(alpha = fill))))
    .border(0.6.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.05f))), shape)

/** black background with two soft coloured glows so the glass has something to show */
@Composable
fun GlassBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.fillMaxSize().background(C.Bg).drawBehind {
            drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0x3830D158), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(size.width * 0.1f, size.height * 0.12f), radius = size.width * 0.9f),
                radius = size.width * 0.9f, center = androidx.compose.ui.geometry.Offset(size.width * 0.1f, size.height * 0.12f))
            drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0x300A84FF), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(size.width * 0.95f, size.height * 0.78f), radius = size.width),
                radius = size.width, center = androidx.compose.ui.geometry.Offset(size.width * 0.95f, size.height * 0.78f))
        },
    ) { content() }
}

@Composable
fun SafeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.Accent, onPrimary = Color.Black, background = C.Bg, surface = C.Surface,
            onBackground = C.Text, onSurface = C.Text, surfaceVariant = C.Cell, onSurfaceVariant = C.Sub,
            surfaceContainerHigh = C.Surface, secondaryContainer = C.Cell, error = C.Danger,
        ),
        content = content,
    )
}

private val avatarColors = listOf(0xFF5856D6, 0xFFFF2D55, 0xFF34C759, 0xFFFF9500, 0xFF5AC8FA, 0xFFAF52DE, 0xFFFF3B30, 0xFF0A84FF)

@Composable
fun Avatar(name: String, size: Dp = 52.dp, image: String? = null) {
    val color = Color(avatarColors[(name.hashCode() and 0x7fffffff) % avatarColors.size])
    Box(Modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        if (image != null) {
            coil.compose.AsyncImage(
                model = java.io.File(image), contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(size),
            )
        } else {
            Text(name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.4f).sp)
        }
    }
}

/** iOS large title header: small buttons row, then a 34sp title */
@Composable
fun LargeTitle(title: String, left: @Composable () -> Unit = {}, right: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            left(); Spacer(Modifier.weight(1f)); right()
        }
        Text(title, color = C.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String = "Search") {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().height(40.dp).glass(RoundedCornerShape(20.dp), 0.08f)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Search, null, tint = C.Sub, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, color = C.Sub, fontSize = 17.sp)
            BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = C.Text, fontSize = 17.sp), cursorBrush = SolidColor(C.Blue),
                modifier = Modifier.fillMaxWidth())
        }
    }
}

/** rounded grouped list section (iOS Settings style) */
@Composable
fun IosGroup(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 22.dp)) {
        if (header != null) Text(header.uppercase(), color = C.Sub, fontSize = 13.sp, letterSpacing = 0.3.sp, modifier = Modifier.padding(start = 14.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)), content = content)
        if (footer != null) Text(footer, color = C.Sub, fontSize = 13.sp, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp))
    }
}

/** one row inside [IosGroup]; coloured icon tile, title, value and chevron */
@Composable
fun IosRow(
    title: String, icon: ImageVector? = null, tile: Color = C.Blue, value: String? = null, danger: Boolean = false,
    chevron: Boolean = true, last: Boolean = false, subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 46.dp).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(tile), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(Modifier.heightIn(min = 48.dp).padding(end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                // title never wraps; the value shrinks (…) instead
                Column(Modifier.weight(1f, fill = value == null)) {
                    Text(title, color = if (danger) C.Danger else C.Text, fontSize = 16.sp, maxLines = 1, softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, color = C.Sub, fontSize = 13.sp, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                if (value != null) Text(
                    value, color = C.Sub, fontSize = 15.sp, maxLines = 1, softWrap = false,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
                if (trailing != null) trailing()
                else if (chevron && onClick != null && !danger) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Color(0xFF5A5A5E), modifier = Modifier.size(20.dp))
            }
            if (!last) HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
        }
    }
}

data class TabItem(val label: String, val icon: ImageVector, val badge: Int = 0, val dot: Boolean = false)

@Composable
fun IosTabBar(items: List<TabItem>, selected: Int, onSelect: (Int) -> Unit) {
    // floating glass pill, like iOS
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Color(0xE01C1C1E))
                .glass(RoundedCornerShape(32.dp), 0.06f).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            items.forEachIndexed { i, t ->
                val c = if (i == selected) C.Accent else C.Sub
                Column(
                    Modifier.width(76.dp).clip(RoundedCornerShape(24.dp))
                        .background(if (i == selected) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                        .clickable { onSelect(i) }.padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        Icon(t.icon, t.label, tint = c, modifier = Modifier.size(27.dp))
                        if (t.badge > 0) Box(
                            Modifier.align(Alignment.TopEnd).padding(start = 18.dp).clip(CircleShape).background(Color(0xFFFF3B30)).padding(horizontal = 5.dp),
                        ) { Text("${t.badge}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                        if (t.dot) Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(C.Accent))
                    }
                    Text(t.label, color = c, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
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
