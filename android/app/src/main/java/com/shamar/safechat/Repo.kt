package com.shamar.safechat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.GeneralSecurityException
import java.util.Collections
import java.util.UUID

/** All app logic: account, contacts, send/receive, receipts, photos, presence, statuses. */
class Repo(private val app: App) {

    data class Presence(val online: Boolean, val lastSeen: Long?)

    /** bumps on every local change; screens re-query the DB when it changes */
    val changes = MutableStateFlow(0L)
    fun bump() = changes.update { it + 1 }

    /** becomes true when the session ends (logout, deleted, logged in elsewhere) */
    val signedOut = MutableStateFlow(false)
    val presence = MutableStateFlow<Map<String, Presence>>(emptyMap())
    /** username -> time until which "typing…" is shown */
    val typing = MutableStateFlow<Map<String, Long>>(emptyMap())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val me get() = app.prefs.username ?: ""
    private val downloading = Collections.synchronizedSet(HashSet<String>())
    private var lastTypingSent = 0L

    // ================= account =================

    fun signedIn(res: JSONObject) {
        app.prefs.token = res.getString("token")
        app.prefs.profileJson = res.getJSONObject("profile").toString()
        signedOut.value = false
    }

    suspend fun refreshMe(): JSONObject? = try {
        app.api.me().also { app.prefs.profileJson = it.toString(); bump() }
    } catch (e: ApiError) { if (e.code == 401) onSignedOut(); null } catch (e: Exception) { null }

    suspend fun updateProfile(fields: JSONObject) {
        app.prefs.profileJson = app.api.updateProfile(fields).toString(); bump()
    }

    suspend fun setMyAvatar(uri: Uri) {
        val jpeg = Images.compress(app, uri, 640) ?: throw IllegalStateException("Couldn't read that photo")
        app.api.uploadAvatar(jpeg)
        File(app.filesDir, "avatars").mkdirs()
        File(app.filesDir, "avatars/me.jpg").writeBytes(jpeg)
        refreshMe()
    }

    fun myAvatar(): String? = File(app.filesDir, "avatars/me.jpg").takeIf { it.exists() }?.path

    suspend fun newInvite() { app.api.resetInvite(); refreshMe() }

    fun inviteLink(): String {
        val code = app.prefs.profile.optString("inviteCode")
        return "${Config.SERVERS.first()}/i/$code"
    }

    /** accepts a full invite link, safechat://invite/CODE or just the code; returns the username */
    suspend fun openInvite(text: String): String {
        val code = text.trim().trimEnd('/').substringAfterLast('/').substringAfterLast('=')
        val j = app.api.resolveInvite(code)
        saveContact(j)
        subscribe(listOf(j.getString("username")))
        return j.getString("username")
    }

    fun logout() = onSignedOut()

    suspend fun deleteAccount(password: String?, confirm: String?) {
        app.api.deleteAccount(password, confirm)
        onSignedOut()
    }

    /** wipe everything local: messages, keys stay (they belong to this phone) */
    fun onSignedOut() {
        app.relay.stop()
        app.db.wipe()
        File(app.filesDir, "media").deleteRecursively()
        File(app.filesDir, "avatars").deleteRecursively()
        app.prefs.clear()
        presence.value = emptyMap(); typing.value = emptyMap()
        signedOut.value = true
        bump()
    }

    // ================= contacts =================

    private fun saveContact(j: JSONObject): Db.Contact {
        val u = j.getString("username")
        val local = app.db.getContact(u)
        val fresh = Db.Contact(u, j.optString("name").ifBlank { u }, j.getString("encKey"), j.getString("signKey"), false,
            j.optString("about"), j.optLong("avatarV"))
        when {
            local == null -> app.db.upsertContact(fresh)
            local.encKey != fresh.encKey || local.signKey != fresh.signKey -> {
                app.db.upsertContact(fresh)
                sysMsg(u, "⚠ ${fresh.name}'s security code changed (they may have a new phone). Verify it in the chat menu.")
            }
            else -> app.db.upsertContact(fresh.copy(verified = local.verified))
        }
        if (fresh.avatarV > 0 && fresh.avatarV != local?.avatarV) fetchAvatar(u, fresh.avatarV)
        if (fresh.avatarV == 0L && local?.avatar != null) app.db.setAvatarPath(u, null)
        bump()
        return app.db.getContact(u)!!
    }

    /** local contact, or fetch keys/profile from the server. refresh=true re-checks keys (detects key changes). */
    suspend fun contact(u: String, refresh: Boolean = false): Db.Contact? {
        val local = app.db.getContact(u)
        if (local != null && !refresh) return local
        val j = try { app.api.user(u) } catch (e: Exception) { return local } ?: return local
        return saveContact(j)
    }

    private fun fetchAvatar(u: String, v: Long) = scope.launch {
        try {
            val bytes = app.api.avatar(u)
            val f = File(app.filesDir, "avatars/${u}_$v.jpg").apply { parentFile?.mkdirs(); writeBytes(bytes) }
            app.db.getContact(u)?.avatar?.let { if (it != f.path) File(it).delete() }
            app.db.setAvatarPath(u, f.path); bump()
        } catch (_: Exception) {}
    }

    fun verify(u: String, v: Boolean) { app.db.setVerified(u, v); bump() }

    private fun sysMsg(peer: String, text: String) {
        app.db.insertMsg(Db.Msg(UUID.randomUUID().toString(), peer, false, "sys", text, null, null, System.currentTimeMillis(), 11))
    }

    // ================= presence / typing =================

    private fun subscribe(users: List<String>) {
        if (users.isNotEmpty()) app.relay.send(JSONObject().put("t", "sub").put("users", JSONArray(users)))
    }

    fun sendTyping(peer: String) {
        val now = System.currentTimeMillis()
        if (now - lastTypingSent < 3000) return
        lastTypingSent = now
        app.relay.send(JSONObject().put("t", "typing").put("to", peer).put("on", true))
    }

    // ================= sending =================

    /** quoted message as stored/sent: {id, from, text} */
    fun replyJson(m: Db.Msg): JSONObject = JSONObject().put("id", m.id).put("from", if (m.out) me else m.peer)
        .put("text", when (m.kind) { "image" -> "📷 Photo"; else -> m.body.take(200) })

    fun sendText(peer: String, text: String, replyTo: Db.Msg? = null, fwd: Boolean = false) {
        val reply = replyTo?.let { replyJson(it) }
        val m = Db.Msg(UUID.randomUUID().toString(), peer, true, "text", text, null, null, System.currentTimeMillis(), 0,
            reply = reply?.toString(), fwd = fwd)
        app.db.insertMsg(m); bump(); lastTypingSent = 0
        scope.launch { dispatch(m.id, peer, textPayload(text, reply, fwd)) }
    }

    private fun textPayload(text: String, reply: JSONObject?, fwd: Boolean) = JSONObject().put("kind", "text").put("body", text).apply {
        if (reply != null) put("reply", reply)
        if (fwd) put("fwd", true)
    }

    fun sendImage(peer: String, uri: Uri) = scope.launch {
        val bytes = Images.compress(app, uri) ?: return@launch
        sendImageBytes(peer, bytes, false)
    }

    private suspend fun sendImageBytes(peer: String, bytes: ByteArray, fwd: Boolean) {
        val id = UUID.randomUUID().toString()
        val f = File(app.filesDir, "media/$id.jpg").apply { parentFile?.mkdirs(); writeBytes(bytes) }
        app.db.insertMsg(Db.Msg(id, peer, true, "image", "", f.path, null, System.currentTimeMillis(), 0, fwd = fwd)); bump()
        uploadAndSend(id, peer, f)
    }

    // ---------------- message actions ----------------

    fun forward(m: Db.Msg, peers: List<String>) = scope.launch {
        for (p in peers) when (m.kind) {
            "text" -> sendText(p, m.body, fwd = true)
            "image" -> m.media?.let { sendImageBytes(p, File(it).readBytes(), true) }
            "voice" -> m.media?.let { src ->
                val tmp = File(app.cacheDir, "fwd_${UUID.randomUUID()}.m4a"); File(src).copyTo(tmp)
                sendVoice(p, tmp, m.body.toLongOrNull() ?: 0)
            }
        }
    }

    fun react(m: Db.Msg, emoji: String) = scope.launch {
        app.db.setReaction(m.id, me, emoji); bump()
        sendRaw(m.peer, JSONObject().put("kind", "react").put("target", m.id).put("emoji", emoji))
    }

    fun deleteForMe(m: Db.Msg) { app.db.deleteMsg(m.id); bump() }

    /** own messages, up to 2 days old */
    fun canDeleteForEveryone(m: Db.Msg) = m.out && m.kind != "deleted" && System.currentTimeMillis() - m.ts < 48 * 3600_000L

    fun deleteForEveryone(m: Db.Msg) = scope.launch {
        if (!canDeleteForEveryone(m)) return@launch
        app.db.markDeleted(m.id); bump()
        sendRaw(m.peer, JSONObject().put("kind", "delete").put("target", m.id))
    }

    // ---------------- calls: encrypted signalling ----------------

    /** send an encrypted call signal (offer/answer/ice/end...) to an online user */
    suspend fun sendSignal(peer: String, payload: JSONObject): Boolean {
        val wire = try { seal(UUID.randomUUID().toString(), peer, payload.put("kind", "call")) } catch (e: Exception) { null } ?: return false
        return app.relay.send(JSONObject().put("t", "sig").put("to", peer).put("c", wire))
    }

    /** tell the other phone about a call it missed while offline (goes through the normal queue) */
    fun sendMissedCall(peer: String, video: Boolean) = scope.launch {
        sendRaw(peer, JSONObject().put("kind", "missedcall").put("video", video))
    }

    private suspend fun incomingSignal(o: JSONObject) {
        val from = o.getString("from")
        try {
            val (inner, sig) = Crypto.open(me, o.getString("c"))
            var c = contact(from) ?: return
            if (!Crypto.verify(c.signKey, inner, sig)) {
                c = contact(from, refresh = true) ?: return
                if (!Crypto.verify(c.signKey, inner, sig)) return
            }
            val j = JSONObject(String(inner))
            if (j.optString("from") != from || j.optString("to") != me || j.optString("kind") != "call") return
            if (System.currentTimeMillis() - j.optLong("ts") > 60_000) return // stale / replayed
            com.shamar.safechat.call.CallManager.onSignal(app, from, j)
        } catch (_: Exception) {}
    }

    fun retry(m: Db.Msg) = scope.launch {
        app.db.setStatus(m.id, 0); bump()
        when (m.kind) {
            "text" -> dispatch(m.id, m.peer, textPayload(m.body, m.reply?.let { JSONObject(it) }, m.fwd))
            "image", "voice" -> m.media?.let { uploadAndSend(m.id, m.peer, File(it)) }
        }
    }

    // ---------------- voice notes ----------------

    fun sendVoice(peer: String, file: File, durMs: Long) = scope.launch {
        val id = UUID.randomUUID().toString()
        val dest = File(app.filesDir, "media/$id.m4a").apply { parentFile?.mkdirs() }
        file.copyTo(dest, overwrite = true); file.delete()
        app.db.insertMsg(Db.Msg(id, peer, true, "voice", durMs.toString(), dest.path, null, System.currentTimeMillis(), 0)); bump()
        uploadAndSend(id, peer, dest)
    }

    // ---------------- chat settings: block / mute / archive / pin / disappearing ----------------

    suspend fun block(u: String, on: Boolean) {
        app.api.block(u, on)
        app.db.setFlag(u, "blocked", if (on) 1 else 0); bump()
    }

    fun setMuted(u: String, on: Boolean) { app.db.setFlag(u, "muted", if (on) 1 else 0); bump() }
    fun setArchived(u: String, on: Boolean) { app.db.setFlag(u, "archived", if (on) 1 else 0); bump() }

    /** max 3 pinned chats, like WhatsApp; returns false when full */
    fun setPinned(u: String, on: Boolean): Boolean {
        if (on && app.db.chats().count { it.pinned } >= 3) return false
        app.db.setFlag(u, "pinned", if (on) 1 else 0); bump(); return true
    }

    fun deleteChat(u: String) { app.db.clearChat(u); bump() }

    fun setDisappearing(peer: String, seconds: Long) = scope.launch {
        if (contact(peer) == null) return@launch
        app.db.setFlag(peer, "ephemeral", seconds)
        sysMsg(peer, timerText("You", seconds)); bump()
        sendRaw(peer, JSONObject().put("kind", "timer").put("sec", seconds))
    }

    private fun timerText(who: String, sec: Long) = if (sec <= 0) "$who turned off disappearing messages"
        else "$who turned on disappearing messages (${if (sec >= 7 * 86400) "7 days" else "24 hours"})"

    init {
        scope.launch { while (true) { if (app.db.purgeExpired()) bump(); delay(30_000) } }
    }

    private suspend fun uploadMedia(f: File): JSONObject {
        val s = Crypto.encryptMedia(f.readBytes())
        val mediaId = app.api.upload(s.data)
        return JSONObject().put("id", mediaId).put("key", Crypto.b64(s.key)).put("iv", Crypto.b64(s.iv))
    }

    private suspend fun uploadAndSend(id: String, peer: String, f: File) {
        try {
            val m = app.db.getMsg(id)
            val kind = m?.kind ?: "image"
            dispatch(id, peer, JSONObject().put("kind", kind).put("media", uploadMedia(f)).apply {
                if (m?.fwd == true) put("fwd", true)
                if (kind == "voice") put("dur", m?.body?.toLongOrNull() ?: 0)
            })
        } catch (e: Exception) { app.db.setStatus(id, -1); bump() }
    }

    /** encrypt + sign + send. Returns the wire text or null. */
    private suspend fun seal(id: String, peer: String, payload: JSONObject): String? {
        val c = contact(peer) ?: return null
        val inner = payload.put("v", 1).put("from", me).put("to", peer).put("id", id).put("ts", System.currentTimeMillis())
        return Crypto.seal(peer, c.encKey, inner.toString().toByteArray())
    }

    private suspend fun dispatch(id: String, peer: String, payload: JSONObject) {
        try {
            val eph = app.db.getContact(peer)?.ephemeral ?: 0
            if (eph > 0) { payload.put("exp", eph); app.db.setExpires(id, System.currentTimeMillis() + eph * 1000) }
            val wire = seal(id, peer, payload) ?: throw IllegalStateException("unknown user")
            app.db.setWire(id, wire)
            app.relay.send(JSONObject().put("t", "msg").put("id", id).put("to", peer).put("c", wire))
        } catch (e: Exception) { app.db.setStatus(id, -1); bump() }
    }

    /** fire-and-forget encrypted message that is not a chat bubble (statuses) */
    private suspend fun sendRaw(peer: String, payload: JSONObject) {
        val id = UUID.randomUUID().toString()
        val wire = try { seal(id, peer, payload) } catch (e: Exception) { null } ?: return
        app.relay.send(JSONObject().put("t", "msg").put("id", id).put("to", peer).put("c", wire))
    }

    private fun resendPending() = scope.launch {
        for ((id, peer, wire) in app.db.pendingWire()) {
            app.relay.send(JSONObject().put("t", "msg").put("id", id).put("to", peer).put("c", wire))
        }
    }

    fun markRead(peer: String) = scope.launch {
        val ids = app.db.markRead(peer)
        if (ids.isNotEmpty()) {
            app.relay.send(JSONObject().put("t", "read").put("to", peer).put("ids", JSONArray(ids)))
            bump()
        }
    }

    // ================= statuses =================

    fun postTextStatus(text: String, bg: Long) = scope.launch {
        val st = JSONObject().put("id", UUID.randomUUID().toString()).put("kind", "text").put("body", text).put("bg", bg)
        publishStatus(st, null)
    }

    fun postImageStatus(uri: Uri, caption: String) = scope.launch {
        val id = UUID.randomUUID().toString()
        val bytes = Images.compress(app, uri) ?: return@launch
        val f = File(app.filesDir, "media/st_$id.jpg").apply { parentFile?.mkdirs(); writeBytes(bytes) }
        val st = JSONObject().put("id", id).put("kind", "image").put("body", caption).put("bg", 0)
        publishStatus(st, f)
    }

    private suspend fun publishStatus(st: JSONObject, file: File?) {
        val now = System.currentTimeMillis()
        st.put("ts", now)
        app.db.insertStatus(Db.Status(st.getString("id"), me, st.getString("kind"), st.optString("body"), st.optLong("bg"),
            file?.path, null, now, true), now + Config.STATUS_TTL_MS)
        bump()
        if (file != null) st.put("media", uploadMedia(file)) // one encrypted copy, key goes to each contact
        for (c in app.db.contacts()) sendRaw(c.username, JSONObject().put("kind", "status").put("st", st))
    }

    fun deleteMyStatus(id: String) { app.db.deleteStatus(id); bump() }

    /** mark seen + tell the owner (WhatsApp "seen by") */
    fun viewStatus(s: Db.Status) {
        if (s.viewed || s.owner == me) return
        app.db.setStatusViewed(s.id); bump()
        scope.launch { sendRaw(s.owner, JSONObject().put("kind", "stseen").put("id", s.id)) }
    }

    // ================= receiving =================

    fun onFrame(o: JSONObject) {
        when (o.optString("t")) {
            "hello" -> {
                resendPending()
                subscribe(app.db.contacts().map { it.username })
                scope.launch { refreshMe() }
            }
            "sent" -> { app.db.advance(o.getString("id"), 1); app.db.setWire(o.getString("id"), null); bump() }
            "delivered" -> { app.db.advance(o.getString("id"), 2); bump() }
            "read" -> {
                val ids = o.optJSONArray("ids") ?: return
                for (i in 0 until ids.length()) app.db.advance(ids.getString(i), 3)
                bump()
            }
            "msg" -> scope.launch { incoming(o) }
            "sig" -> scope.launch { incomingSignal(o) }
            "sig-offline" -> com.shamar.safechat.call.CallManager.onPeerOffline(app, o.optString("to"))
            "err" -> { o.optString("id").takeIf { it.isNotEmpty() }?.let { app.db.setStatus(it, -1); bump() } }
            "presence" -> {
                val u = o.getString("user")
                val p = Presence(o.optBoolean("online"), if (o.isNull("lastSeen")) null else o.optLong("lastSeen"))
                presence.update { it + (u to p) }
                if (p.online) typing.update { it - u }
            }
            "typing" -> {
                val u = o.getString("from")
                typing.update { it + (u to System.currentTimeMillis() + 5000) }
                scope.launch { delay(5200); typing.update { m -> m.filterValues { it > System.currentTimeMillis() } } }
            }
        }
    }

    private fun ack(id: String) = app.relay.send(JSONObject().put("t", "ack").put("ids", JSONArray(listOf(id))))

    private suspend fun incoming(o: JSONObject) {
        val id = o.getString("id")
        val from = o.getString("from")
        try {
            if (app.db.hasMsg(id)) { ack(id); return }
            val (inner, sig) = Crypto.open(me, o.getString("c"))
            val known = app.db.getContact(from) != null
            var c = contact(from) ?: return
            if (!known) subscribe(listOf(from))
            if (!Crypto.verify(c.signKey, inner, sig)) {
                c = contact(from, refresh = true) ?: return
                if (!Crypto.verify(c.signKey, inner, sig)) { ack(id); return } // forged -> drop
            }
            val j = JSONObject(String(inner))
            if (j.optString("from") != from || j.optString("to") != me || j.optString("id") != id) { ack(id); return }
            val ts = o.optLong("ts", System.currentTimeMillis())
            typing.update { it - from }
            when (j.optString("kind")) {
                "text" -> {
                    app.db.insertMsg(Db.Msg(id, from, false, "text", j.getString("body"), null, null, ts, 10,
                        reply = j.optJSONObject("reply")?.toString(), fwd = j.optBoolean("fwd")))
                    notify(from, c.name, j.getString("body"))
                }
                "react" -> {
                    val t = app.db.getMsg(j.optString("target"))
                    if (t != null && t.peer == from) app.db.setReaction(t.id, from, j.optString("emoji"))
                }
                "delete" -> {
                    val t = app.db.getMsg(j.optString("target"))
                    if (t != null && t.peer == from && !t.out) app.db.markDeleted(t.id)
                }
                "stseen" -> {
                    val st = app.db.getStatus(j.optString("id"))
                    if (st != null && st.owner == me) app.db.addStatusView(st.id, from, ts)
                }
                "timer" -> {
                    val sec = j.optLong("sec")
                    app.db.setFlag(from, "ephemeral", sec)
                    sysMsg(from, timerText(c.name, sec))
                }
                "voice" -> {
                    app.db.insertMsg(Db.Msg(id, from, false, "voice", j.optLong("dur").toString(), null, j.getJSONObject("media").toString(), ts, 10, fwd = j.optBoolean("fwd")))
                    fetchMedia(id)
                    notify(from, c.name, "🎤 Voice message")
                }
                "missedcall" -> app.db.insertCall(Db.Call(id, from, false, j.optBoolean("video"), ts, 0, "missed"))
                "image" -> {
                    app.db.insertMsg(Db.Msg(id, from, false, "image", "", null, j.getJSONObject("media").toString(), ts, 10, fwd = j.optBoolean("fwd")))
                    fetchMedia(id)
                    notify(from, c.name, "📷 Photo")
                }
                "status" -> {
                    val st = j.getJSONObject("st")
                    val sts = st.optLong("ts", ts).coerceAtMost(System.currentTimeMillis())
                    app.db.insertStatus(Db.Status(st.getString("id"), from, st.optString("kind"), st.optString("body"), st.optLong("bg"),
                        null, st.optJSONObject("media")?.toString(), sts, false), sts + Config.STATUS_TTL_MS)
                    if (st.has("media")) fetchStatusMedia(st.getString("id"))
                }
            }
            if (j.has("exp") && j.optString("kind") in setOf("text", "image", "voice")) app.db.setExpires(id, ts + j.optLong("exp") * 1000)
            ack(id); bump()
        } catch (e: GeneralSecurityException) {
            ack(id) // not decryptable for us (old key) -> drop
        } catch (e: Exception) {
            // network/db problem -> no ack, it comes again on reconnect
        }
    }

    private fun notify(from: String, name: String, text: String) {
        if (app.openChat != from && app.db.getContact(from)?.muted != true) app.notifier.message(from, name, text)
    }

    private suspend fun downloadDecrypt(meta: JSONObject, dest: File): File {
        val enc = app.api.download(meta.getString("id"))
        val plain = Crypto.decryptMedia(enc, Crypto.unb64(meta.getString("key")), Crypto.unb64(meta.getString("iv")))
        return dest.apply { parentFile?.mkdirs(); writeBytes(plain) }
    }

    /** download + decrypt a chat photo (also called by the UI for photos that failed earlier) */
    fun fetchMedia(id: String) {
        if (!downloading.add(id)) return
        scope.launch {
            try {
                val m = app.db.getMsg(id) ?: return@launch
                if (m.media != null || m.meta == null) return@launch
                val ext = if (m.kind == "voice") "m4a" else "jpg"
                val f = downloadDecrypt(JSONObject(m.meta), File(app.filesDir, "media/$id.$ext"))
                app.db.setMedia(id, f.path); bump()
            } catch (_: Exception) {
            } finally { downloading.remove(id) }
        }
    }

    fun fetchStatusMedia(id: String) {
        if (!downloading.add("st$id")) return
        scope.launch {
            try {
                val s = app.db.statuses().firstOrNull { it.id == id } ?: return@launch
                if (s.media != null || s.meta == null) return@launch
                val f = downloadDecrypt(JSONObject(s.meta), File(app.filesDir, "media/st_$id.jpg"))
                app.db.setStatusMedia(id, f.path); bump()
            } catch (_: Exception) {
            } finally { downloading.remove("st$id") }
        }
    }
}

object Images {
    /** decode, fix rotation, scale to [max] px, JPEG 80 */
    fun compress(ctx: Context, uri: Uri, max: Int = 1600): ByteArray? = try {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= max || bounds.outHeight / (sample * 2) >= max) sample *= 2
        var bmp = cr.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IllegalStateException("decode failed")
        val rot = cr.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val scale = minOf(1f, max.toFloat() / maxOf(bmp.width, bmp.height))
        if (rot != 0f || scale < 1f) {
            val mx = Matrix().apply { postScale(scale, scale); postRotate(rot) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, mx, true)
        }
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    } catch (e: Exception) { null }
}
