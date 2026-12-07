package com.shamar.safechat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/** og:title / og:description / og:image for the first link in a message */
object LinkPreview {
    private val URL_RE = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    fun firstUrl(text: String): String? = URL_RE.find(text)?.value?.trimEnd('.', ',', ')', '!', '?', ';', ':')

    fun fetch(base: OkHttpClient, url: String): JSONObject? {
        val http = base.newBuilder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).build()
        val html = http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android) SafeChat")
            .header("Accept", "text/html").build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val ct = r.header("Content-Type").orEmpty()
            if (ct.isNotEmpty() && !ct.contains("html")) return null
            val src = r.body?.source() ?: return null
            src.request(400_000); src.buffer.clone().readUtf8(minOf(src.buffer.size, 400_000))
        }
        val title = meta(html, "og:title") ?: meta(html, "twitter:title")
            ?: Regex("<title[^>]*>([^<]{1,300})</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        if (title.isNullOrBlank()) return null
        val desc = meta(html, "og:description") ?: meta(html, "description")
        val img = (meta(html, "og:image") ?: meta(html, "twitter:image"))?.let { resolve(url, it) }
        val j = JSONObject().put("url", url).put("title", unescape(title).take(200))
        if (!desc.isNullOrBlank()) j.put("desc", unescape(desc).take(300))
        val host = runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()
        if (host != null) j.put("site", host)
        img?.let { thumb(http, it) }?.let { j.put("thumb", it) }
        return j
    }

    /** limits what a received preview can carry */
    fun clean(j: JSONObject): JSONObject? {
        val url = j.optString("url"); val title = j.optString("title")
        if (!url.startsWith("http") || title.isBlank()) return null
        return JSONObject().put("url", url.take(2000)).put("title", title.take(200)).apply {
            j.optString("desc").takeIf { it.isNotBlank() }?.let { put("desc", it.take(300)) }
            j.optString("site").takeIf { it.isNotBlank() }?.let { put("site", it.take(100)) }
            j.optString("thumb").takeIf { it.isNotBlank() && it.length < 60_000 }?.let { put("thumb", it) }
        }
    }

    private fun meta(html: String, key: String): String? {
        val k = Regex.escape(key)
        val a = Regex("""<meta[^>]+(?:property|name)\s*=\s*["']$k["'][^>]*content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        val b = Regex("""<meta[^>]+content\s*=\s*["']([^"']*)["'][^>]*(?:property|name)\s*=\s*["']$k["']""", RegexOption.IGNORE_CASE)
        return (a.find(html) ?: b.find(html))?.groupValues?.get(1)?.trim()?.ifBlank { null }
    }

    private fun resolve(page: String, img: String): String? = try { java.net.URI(page).resolve(img.trim()).toString() } catch (_: Exception) { null }

    private fun thumb(http: OkHttpClient, url: String): String? = try {
        if (!url.startsWith("http")) null else http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            val len = r.body?.contentLength() ?: -1
            if (!r.isSuccessful || len > 3_000_000) return null
            val bytes = r.body?.bytes() ?: return null
            if (bytes.size > 3_000_000) return null
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
            var sample = 1
            while (b.outWidth / (sample * 2) >= 240 && b.outHeight / (sample * 2) >= 240) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val s = minOf(1f, 240f / maxOf(bmp.width, bmp.height))
            val small = Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
            val out = ByteArrayOutputStream(); small.compress(Bitmap.CompressFormat.JPEG, 70, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    } catch (_: Exception) { null }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim()
}
