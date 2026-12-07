package com.shamar.safechat.ui

import androidx.compose.material.icons.automirrored.filled.Backspace

import android.graphics.BitmapFactory
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.shamar.safechat.App
import com.shamar.safechat.Db
import com.shamar.safechat.Files
import com.shamar.safechat.durText
import org.json.JSONObject

// ---------------- helpers ----------------

fun b64Image(s: String?): ImageBitmap? = try {
    if (s.isNullOrBlank()) null else Base64.decode(s, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
} catch (_: Exception) { null }

private val LINK_RE = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

private val FORMAT_RE = Regex("```([\\s\\S]+?)```|(?<![\\w*])\\*(?!\\s)([^*\\n]+?)(?<!\\s)\\*(?![\\w*])|(?<![\\w_])_(?!\\s)([^_\\n]+?)(?<!\\s)_(?![\\w_])|(?<![\\w~])~(?!\\s)([^~\\n]+?)(?<!\\s)~(?![\\w~])")

/** WhatsApp formatting: *bold* _italic_ ~strike~ ```monospace``` */
private fun AnnotatedString.Builder.formatted(s: String) {
    var i = 0
    for (m in FORMAT_RE.findAll(s)) {
        append(s.substring(i, m.range.first))
        val g = m.groupValues
        val style = when {
            g[1].isNotEmpty() -> SpanStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            g[2].isNotEmpty() -> SpanStyle(fontWeight = FontWeight.Bold)
            g[3].isNotEmpty() -> SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            else -> SpanStyle(textDecoration = TextDecoration.LineThrough)
        }
        withStyle(style) { append(g.drop(1).first { it.isNotEmpty() }) }
        i = m.range.last + 1
    }
    append(s.substring(i))
}

/** message text with tappable links, formatting and the search word highlighted */
fun richText(text: String, highlight: String?): AnnotatedString = buildAnnotatedString {
    var i = 0
    val links = LINK_RE.findAll(text).toList()
    fun plain(s: String) {
        if (highlight.isNullOrBlank()) { formatted(s); return }
        var p = 0
        while (true) {
            val k = s.indexOf(highlight, p, ignoreCase = true)
            if (k < 0) { formatted(s.substring(p)); break }
            formatted(s.substring(p, k))
            withStyle(SpanStyle(background = Color(0x99FFD60A), color = Color.Black)) { append(s.substring(k, k + highlight.length)) }
            p = k + highlight.length
        }
    }
    for (l in links) {
        val url = l.value.trimEnd('.', ',', ')', '!', '?', ';', ':')
        plain(text.substring(i, l.range.first))
        withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = Color.Unspecified, textDecoration = TextDecoration.Underline)))) { append(url) }
        i = l.range.first + url.length
    }
    plain(text.substring(i))
}

/** 1–3 emoji and nothing else -> shown big, without a bubble */
fun bigEmoji(text: String): Boolean {
    val t = text.trim()
    if (t.isEmpty() || t.length > 40) return false
    var cps = 0; var i = 0; var base = 0
    while (i < t.length) {
        val cp = t.codePointAt(i); i += Character.charCount(cp)
        val joiner = cp == 0x200D || cp == 0xFE0F || cp in 0x1F3FB..0x1F3FF || cp == 0x20E3 || cp in 0xE0020..0xE007F
        val emoji = cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF || cp in 0x2B00..0x2BFF ||
            cp in 0x2190..0x21FF || cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049 || cp == 0x2122 || cp == 0x3030
        if (!joiner && !emoji) return false
        if (emoji && cp !in 0x1F1E6..0x1F1FF) base++
        if (cp in 0x1F1E6..0x1F1FF) cps++
        if (cp == 0x200D) base--
    }
    val count = base + cps / 2
    return count in 1..3
}

// ---------------- bubbles ----------------

/** tap on a file / video bubble: download, then open */
fun mediaTap(ctx: android.content.Context, m: Db.Msg) {
    val app = App.get()
    val p = m.media
    if (p == null) { app.repo.fetchMedia(m.id); return }
    val mime = runCatching { JSONObject(m.meta ?: "{}").optString("mime") }.getOrNull()
    if (!Files.open(ctx, p, if (m.kind == "video") mime?.ifBlank { "video/mp4" } else mime)) Files.share(ctx, p, mime)
}

@Composable
fun FileBubble(m: Db.Msg) {
    val app = App.get()
    val ctx = LocalContext.current
    val busy by app.repo.busy.collectAsState()
    val meta = remember(m.meta) { runCatching { JSONObject(m.meta ?: "{}") }.getOrDefault(JSONObject()) }
    val ext = m.body.substringAfterLast('.', "").uppercase().take(5)
    Row(
        Modifier.width(260.dp).padding(6.dp).clip(RoundedCornerShape(12.dp)).background(C.Text.copy(alpha = 0.06f))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(C.Tile), contentAlignment = Alignment.Center) {
            if (ext.isNotEmpty() && ext.length <= 4) Text(ext, color = C.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            else Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, tint = C.Text, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(m.body, color = C.Text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(Files.size(meta.optLong("size")), ext).filter { it.isNotBlank() }.joinToString(" · "), color = C.Sub, fontSize = 12.5.sp)
        }
        if (m.media == null && !m.out) {
            Spacer(Modifier.width(6.dp))
            if (m.id in busy) CircularProgressIndicator(Modifier.size(24.dp), color = C.Accent, strokeWidth = 2.dp)
            else Box(Modifier.size(32.dp).clip(CircleShape).background(C.Text.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Download, "Download", tint = C.Text, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun VideoBubble(m: Db.Msg) {
    val app = App.get()
    val ctx = LocalContext.current
    val busy by app.repo.busy.collectAsState()
    val meta = remember(m.meta) { runCatching { JSONObject(m.meta ?: "{}") }.getOrDefault(JSONObject()) }
    val thumb = remember(m.meta) { b64Image(meta.optString("thumb")) }
    Box(
        Modifier.width(250.dp).heightIn(min = 140.dp, max = 320.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x55000000)),
        contentAlignment = Alignment.Center,
    ) {
        if (thumb != null) Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.width(250.dp).heightIn(min = 140.dp, max = 320.dp))
        Box(Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
            when {
                m.id in busy -> CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 2.dp)
                m.media == null && !m.out -> Icon(Icons.Default.Download, "Download", tint = Color.White, modifier = Modifier.size(28.dp))
                else -> Icon(Icons.Default.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(34.dp))
            }
        }
        Row(Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Videocam, null, tint = Color.White, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(listOf(durText(meta.optLong("dur")), if (m.media == null) Files.size(meta.optLong("size")) else "")
                .filter { it.isNotBlank() }.joinToString(" · "), color = Color.White, fontSize = 11.5.sp)
        }
    }
}

/** link preview card (in a bubble or above the input) */
@Composable
fun PreviewCard(json: String, modifier: Modifier = Modifier, onClose: (() -> Unit)? = null) {
    val j = remember(json) { runCatching { JSONObject(json) }.getOrNull() } ?: return
    val img = remember(json) { b64Image(j.optString("thumb")) }
    Row(modifier.clip(RoundedCornerShape(10.dp)).background(C.Text.copy(alpha = 0.06f)), verticalAlignment = Alignment.CenterVertically) {
        if (img != null) Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(j.optString("title"), color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            j.optString("desc").takeIf { it.isNotBlank() }?.let { Text(it, color = C.Sub, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            j.optString("site").takeIf { it.isNotBlank() }?.let { Text(it, color = C.Sub, fontSize = 11.5.sp, maxLines = 1) }
        }
        if (onClose != null) IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Remove preview", tint = C.Sub) }
    }
}

// ---------------- attach sheet ----------------

@Composable
fun AttachSheet(onDismiss: () -> Unit, onMedia: () -> Unit, onDocument: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Menu)) {
                SheetItem("Photos & Videos", Icons.Default.PhotoLibrary) { onDismiss(); onMedia() }
                SheetItem("Document", Icons.AutoMirrored.Filled.InsertDriveFile, last = true) { onDismiss(); onDocument() }
            }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Menu).clickable(onClick = onDismiss)) {
                Text("Cancel", color = C.Blue, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center).padding(vertical = 16.dp))
            }
        }
    }
}

fun tooBig(ctx: android.content.Context) = Toast.makeText(ctx, "Max 25 MB", Toast.LENGTH_SHORT).show()

// ---------------- emoji ----------------

private val EMOJI_TABS = listOf(
    "😀" to "😀 😃 😄 😁 😆 😅 😂 🤣 🥲 ☺️ 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥸 🤩 🥳 😏 😒 😞 😔 😟 😕 🙁 ☹️ 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🫣 🤭 🫢 🤫 🤥 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 👻 💀 👽 🤖 💩 😺 😸 😹 😻 😼 😽 🙀 😿 😾",
    "👍" to "👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 🫶 👐 🤲 🤝 🙏 ✍️ 💅 🤳 💪 🦵 🦶 👂 👃 🧠 👀 👁️ 👅 👄 💋 👶 🧒 👦 👧 🧑 👱 👨 🧔 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🧏 🙇 🤦 🤷 👮 👷 💂 🕵️ 👩‍⚕️ 👨‍🎓 👩‍💻 👨‍🍳 🤰 👼 🎅 🦸 🧚 🧜 💃 🕺 👯 🧘 🛀 👫 👭 👬 💏 💑 👪",
    "❤️" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❤️‍🔥 ❤️‍🩹 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ☮️ ✝️ ☪️ 🕉️ ☸️ ✡️ 🔯 ☯️ ☦️ 🛐 ⛎ ♈ ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓ 🆔 ⚛️ 💯 💢 💥 💫 💦 💨 🕳️ 💬 💭 💤 ✅ ☑️ ✔️ ❌ ❎ ➕ ➖ ➗ ✖️ ♾️ ‼️ ⁉️ ❓ ❔ ❕ ❗ 〰️ ⚠️ 🚫 🔞 ⭕ 🛑 ⛔ 🔥 ✨ ⭐ 🌟 🎉 🎊 🎈 🎁 🏆 🥇 🎵 🎶",
    "🐶" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 🐛 🦋 🐌 🐞 🐜 🐢 🐍 🦎 🐙 🦑 🦐 🦀 🐡 🐠 🐟 🐬 🐳 🐋 🦈 🐊 🐅 🐆 🦓 🦍 🐘 🦒 🐪 🐫 🐄 🐎 🐖 🐑 🐐 🦌 🐕 🐈 🐓 🦚 🦜 🕊️ 🐇 🌵 🎄 🌲 🌳 🌴 🌱 🌿 ☘️ 🍀 🍁 🍂 🍃 🌷 🌹 🥀 🌺 🌸 🌼 🌻 🌞 🌝 🌛 🌙 🌎 🪐 ⭐ ⚡ ☄️ 🌈 ☀️ ⛅ ☁️ 🌧️ ⛈️ ❄️ ☃️ 🌊",
    "🍔" to "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌶️ 🌽 🥕 🧄 🧅 🥔 🍠 🥐 🥯 🍞 🥖 🧀 🥚 🍳 🧈 🥞 🧇 🥓 🥩 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🌮 🌯 🥗 🥘 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍘 🍥 🥮 🍢 🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🥛 ☕ 🍵 🧃 🥤 🧋 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🧉 🧊",
    "⚽" to "⚽ 🏀 🏈 ⚾ 🥎 🎾 🏐 🏉 🥏 🎱 🏓 🏸 🏒 🏑 🏏 ⛳ 🏹 🎣 🥊 🥋 ⛸️ 🎿 🏂 🏋️ 🤸 ⛹️ 🤺 🏌️ 🏇 🧘 🏄 🏊 🚴 🏆 🎖️ 🎫 🎪 🎭 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🎷 🎺 🎸 🎻 🎲 🎯 🎳 🎮 🎰 🧩 🚗 🚕 🚙 🚌 🏎️ 🚓 🚑 🚒 🚚 🛵 🏍️ 🚲 ✈️ 🚀 🛸 🚁 ⛵ 🚤 🛳️ 🚂 🗽 🗼 🏰 🕌 🕋 ⛪ 🏠 🏡 🏢 🏝️ 🏖️ 🏜️ 🌋 ⛰️ 🗻 🏕️ ⛺ 🌃 🌆 🌉 📱 💻 ⌚ 📷 🎥 📞 ⏰ 💡 💸 💵 💰 💳 💎 🔑 🔒 🎀 📦 ✉️ 📌 ✏️ 📝 📚",
)

/** WhatsApp-style emoji keyboard (replaces the system keyboard while open) */
@Composable
fun EmojiPanel(onPick: (String) -> Unit, onBackspace: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val list = remember(tab) { EMOJI_TABS[tab].second.split(' ').filter { it.isNotBlank() } }
    Column(Modifier.fillMaxWidth().background(C.Bar).navigationBarsPadding()) {
        HorizontalDivider(thickness = 0.5.dp, color = C.Sep)
        LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.fillMaxWidth().height(250.dp).padding(horizontal = 6.dp)) {
            items(list) { e ->
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable { onPick(e) }, contentAlignment = Alignment.Center) {
                    Text(e, fontSize = 27.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            EMOJI_TABS.forEachIndexed { i, (icon, _) ->
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(if (i == tab) C.Cell else Color.Transparent)
                        .clickable { tab = i },
                    contentAlignment = Alignment.Center,
                ) { Text(icon, fontSize = 20.sp) }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBackspace), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.Backspace, "Delete", tint = C.Text, modifier = Modifier.size(22.dp))
            }
        }
    }
}

// ---------------- search results / starred ----------------

@Composable
fun MessageHitRow(m: Db.Msg, query: String?, onClick: () -> Unit) {
    val app = App.get()
    val c = remember(m.peer) { app.db.getContact(m.peer) }
    val who = c?.name ?: m.peer
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(who, 44.dp, c?.avatar)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (m.out) "You → $who" else who, color = C.Text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(timeShort(m.ts), color = C.Sub, fontSize = 13.sp)
            }
            Text(richText(app.repo.summary(m).replace('\n', ' '), query), color = C.Sub, fontSize = 14.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Settings → Starred messages */
@Composable
fun StarredScreen(onClose: () -> Unit, onOpen: (Db.Msg) -> Unit) {
    val app = App.get()
    val ver by app.repo.changes.collectAsState()
    val list = remember(ver) { app.db.starred() }
    FullScreenDialog(onDismiss = onClose, followTheme = true) {
        GlassBackground {
            Column(Modifier.fillMaxWidth()) {
                TopBar("Starred messages", onBack = onClose)
                if (list.isEmpty()) Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Star, null, tint = C.Sub, modifier = Modifier.size(40.dp))
                }
                androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth()) {
                    items(list.size, key = { list[it].id }) { i -> MessageHitRow(list[i], null) { onOpen(list[i]) } }
                }
            }
        }
    }
}

// ---------------- message info / wallpaper ----------------

/** Message info: when it was delivered and read */
@Composable
fun MessageInfo(m: Db.Msg, onClose: () -> Unit) {
    val app = App.get()
    fun t(ts: Long) = if (ts <= 0) "—" else timeShort(ts).let { if (it.contains(':')) "Today, $it" else it + ", " + clock(ts) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose, containerColor = C.Surface,
        title = { Text("Message info") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.BubbleOut).padding(12.dp)) {
                    Text(app.repo.summary(m), color = C.Text, fontSize = 15.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                if (m.peer.startsWith("g:")) {
                    val r = remember(m.rcpt) { runCatching { org.json.JSONObject(m.rcpt ?: "{}") }.getOrDefault(org.json.JSONObject()) }
                    val n = r.optInt("n")
                    val users = r.keys().asSequence().filter { it != "n" }.toList()
                    fun who(level: Int) = users.filter { r.optInt(it) >= level }.joinToString(", ") { app.db.getContact(it)?.name ?: it }
                    InfoLine(Icons.Default.DoneAll, "Read by", "${users.count { r.optInt(it) >= 3 }}/$n", bold = true)
                    who(3).takeIf { it.isNotBlank() }?.let { Text(it, color = C.Sub, fontSize = 13.sp, modifier = Modifier.padding(start = 32.dp)) }
                    InfoLine(Icons.Default.DoneAll, "Delivered to", "${users.count { r.optInt(it) >= 2 }}/$n")
                } else {
                    InfoLine(Icons.Default.DoneAll, "Read", t(if (m.status >= 3) m.readAt else 0), bold = true)
                    InfoLine(Icons.Default.DoneAll, "Delivered", t(if (m.status >= 2) m.deliveredAt.takeIf { it > 0 } ?: m.readAt else 0))
                }
                InfoLine(Icons.Default.Done, "Sent", t(m.ts))
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text("OK", color = C.Text) } },
    )
}

@Composable
private fun InfoLine(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, bold: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (bold) C.Text else C.Sub, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = C.Text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(value, color = C.Sub, fontSize = 14.sp)
    }
}

val WALLPAPER_COLORS = listOf("#000000", "#1C1C1E", "#2C2C2E", "#3A3A3C", "#F2F2F2", "#E5E5EA", "#D1D1D6", "#FFFFFF",
    "#1B2A3A", "#2E2A3D", "#25352B", "#3D2A2A")

/** chat background from Settings → Chats → Wallpaper */
@Composable
fun Wallpaper() {
    val w = App.get().wallpaper
    when {
        w.startsWith("#") -> Box(Modifier.fillMaxSize().background(Color(android.graphics.Color.parseColor(w))))
        w.isNotBlank() && java.io.File(w).exists() -> coil.compose.AsyncImage(java.io.File(w), null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(), alpha = if (C.dark) 0.75f else 0.9f)
        else -> Box(Modifier.fillMaxSize().background(C.ChatBg))
    }
}
