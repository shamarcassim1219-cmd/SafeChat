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

    fun logout() {
        val t = app.prefs.token
        if (t != null) scope.launch { runCatching { app.api.push("", t) } } // stop push to this phone
        onSignedOut()
    }

    /** send this phone's Firebase push token to the server (no-op when Firebase isn't set up) */
    fun registerPush(token: String? = null) {
        if (!app.prefs.registered) return
        if (token != null) { scope.launch { runCatching { app.api.push(token) } }; return }
        try {
            com.google.firebase.messaging.FirebaseMessaging.getInstance().token.addOnSuccessListener { t ->
                if (t != null) scope.launch { runCatching { app.api.push(t) } }
            }
        } catch (_: Throwable) { } // no google-services.json -> no push, the background service still works
    }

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
                sysMsg(u, "${fresh.name}'s security code changed (they may have a new phone). Verify it in the chat menu.")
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
        if (isGroup(u)) return local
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
        if (isGroup(peer)) return
        val now = System.currentTimeMillis()
        if (now - lastTypingSent < 3000) return
        lastTypingSent = now
        app.relay.send(JSONObject().put("t", "typing").put("to", peer).put("on", true))
    }

    // ================= sending =================

    /** quoted message as stored/sent: {id, from, text} */
    fun replyJson(m: Db.Msg): JSONObject = JSONObject().put("id", m.id).put("from", if (m.out) me else (m.sender ?: m.peer))
        .put("text", summary(m).take(200))

    /** one-line text for a message (chat list, reply quote, search) */
    fun summary(m: Db.Msg): String = when (m.kind) {
        "image" -> m.body.ifBlank { "Photo" }
        "video" -> "Video"
        "voice" -> "Voice message"
        "file" -> m.body
        "location" -> if (m.meta?.contains("\"live\":true") == true) "Live location" else "Location"
        "contact" -> "Contact: " + m.body
        "deleted" -> "This message was deleted"
        else -> m.body
    }

    fun sendText(peer: String, text: String, replyTo: Db.Msg? = null, fwd: Boolean = false, preview: JSONObject? = null) {
        val reply = replyTo?.let { replyJson(it) }
        val m = Db.Msg(UUID.randomUUID().toString(), peer, true, "text", text, null, null, System.currentTimeMillis(), 0,
            reply = reply?.toString(), fwd = fwd, preview = preview?.toString())
        app.db.insertMsg(m); bump(); lastTypingSent = 0
        scope.launch { dispatch(m.id, peer, textPayload(text, reply, fwd, preview)) }
    }

    private fun textPayload(text: String, reply: JSONObject?, fwd: Boolean, preview: JSONObject? = null) =
        JSONObject().put("kind", "text").put("body", text).apply {
            if (reply != null) put("reply", reply)
            if (fwd) put("fwd", true)
            if (preview != null) put("preview", preview)
        }

    // ---------------- link previews (fetched by the sender, like WhatsApp) ----------------

    private val previewCache = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()

    suspend fun linkPreview(url: String): JSONObject? = previewCache[url] ?: kotlinx.coroutines.withContext(Dispatchers.IO) {
        try { LinkPreview.fetch(app.http, url)?.also { previewCache[url] = it } } catch (_: Exception) { null }
    }

    // ---------------- files + videos ----------------

    /** a picked document or video; false when it is too big */
    fun sendFile(peer: String, uri: Uri, asVideo: Boolean? = null, caption: String = "", once: Boolean = false): Boolean {
        val info = Files.info(app, uri)
        if (info.size > Config.MAX_FILE) return false
        scope.launch {
            val id = UUID.randomUUID().toString()
            val video = asVideo ?: info.mime.startsWith("video/")
            val dest = File(app.filesDir, "media/$id.${Files.ext(info.name, info.mime)}").apply { parentFile?.mkdirs() }
            try {
                app.contentResolver.openInputStream(uri)?.use { inp -> dest.outputStream().use { inp.copyTo(it) } } ?: return@launch
            } catch (_: Exception) { return@launch }
            if (dest.length() > Config.MAX_FILE) { dest.delete(); return@launch }
            val meta = JSONObject().put("name", info.name).put("size", dest.length()).put("mime", info.mime)
            if (video) Files.videoInfo(dest)?.let { (thumb, dur) -> meta.put("thumb", thumb).put("dur", dur) }
            if (video && caption.isNotBlank()) meta.put("caption", caption.take(4000))
            if (video && once) meta.put("once", true)
            app.db.insertMsg(Db.Msg(id, peer, true, if (video) "video" else "file", info.name, dest.path, meta.toString(),
                System.currentTimeMillis(), 0)); bump()
            uploadAndSend(id, peer, dest)
        }
        return true
    }

    /** download state for the UI (ids being fetched) */
    val busy = MutableStateFlow<Set<String>>(emptySet())

    // ---------------- starred ----------------

    fun setStarred(m: Db.Msg, on: Boolean) { app.db.setStarred(m.id, on); bump() }

    /** [hd] keeps full resolution; [once] = view once */
    fun sendImage(peer: String, uri: Uri, caption: String = "", hd: Boolean = false, once: Boolean = false) = scope.launch {
        val bytes = (if (hd) Images.compress(app, uri, 4096, 92) else Images.compress(app, uri)) ?: return@launch
        sendImageBytes(peer, bytes, false, caption, once)
    }

    private suspend fun sendImageBytes(peer: String, bytes: ByteArray, fwd: Boolean, caption: String = "", once: Boolean = false) {
        val id = UUID.randomUUID().toString()
        val f = File(app.filesDir, "media/$id.jpg").apply { parentFile?.mkdirs(); writeBytes(bytes) }
        val meta = if (once) JSONObject().put("once", true).toString() else null
        app.db.insertMsg(Db.Msg(id, peer, true, "image", caption.take(4000), f.path, meta, System.currentTimeMillis(), 0, fwd = fwd)); bump()
        uploadAndSend(id, peer, f)
    }

    fun isOnce(m: Db.Msg) = m.meta?.contains("\"once\":true") == true

    /** receiver closed a view-once photo / video: wipe it here and tell the sender */
    fun openedOnce(m: Db.Msg) = scope.launch {
        if (m.out || !isOnce(m)) return@launch
        m.media?.let { File(it).delete() }
        val meta = runCatching { JSONObject(m.meta ?: "{}") }.getOrDefault(JSONObject())
        listOf("id", "key", "iv", "thumb").forEach { meta.remove(it) }
        app.db.setMeta(m.id, meta.put("opened", true).toString()); app.db.clearMedia(m.id); bump()
        sendRaw(m.peer, JSONObject().put("kind", "opened").put("target", m.id))
    }

    // ---------------- location ----------------

    /** one-off pin, or live location for [liveMs] */
    fun sendLocation(peer: String, lat: Double, lng: Double, liveMs: Long = 0) {
        val id = UUID.randomUUID().toString()
        val until = if (liveMs > 0) System.currentTimeMillis() + liveMs else 0L
        val meta = JSONObject().put("lat", lat).put("lng", lng).put("live", liveMs > 0).put("until", until)
        app.db.insertMsg(Db.Msg(id, peer, true, "location", "", null, meta.toString(), System.currentTimeMillis(), 0)); bump()
        scope.launch { dispatch(id, peer, JSONObject().put("kind", "location").put("lat", lat).put("lng", lng).put("live", liveMs > 0).put("until", until)) }
        if (liveMs > 0) LiveLocationService.start(app, id, peer, until)
    }

    /** a live location update from [LiveLocationService] */
    fun liveUpdate(id: String, peer: String, lat: Double, lng: Double, stop: Boolean = false) = scope.launch {
        app.db.getMsg(id)?.let { m ->
            val meta = runCatching { JSONObject(m.meta ?: "{}") }.getOrDefault(JSONObject())
            if (!stop) meta.put("lat", lat).put("lng", lng) else meta.put("until", System.currentTimeMillis())
            app.db.setMeta(id, meta.toString()); bump()
        }
        sendRaw(peer, JSONObject().put("kind", "liveloc").put("target", id).put("lat", lat).put("lng", lng).put("stop", stop))
    }

    fun stopLive(m: Db.Msg) { LiveLocationService.stop(app, m.id); liveUpdate(m.id, m.peer, 0.0, 0.0, stop = true) }

    // ---------------- contact card ----------------

    fun sendContact(peer: String, c: Db.Contact) {
        val id = UUID.randomUUID().toString()
        val meta = JSONObject().put("username", c.username).put("name", c.name)
        app.db.insertMsg(Db.Msg(id, peer, true, "contact", c.name, null, meta.toString(), System.currentTimeMillis(), 0)); bump()
        scope.launch { dispatch(id, peer, JSONObject().put("kind", "contact").put("username", c.username).put("name", c.name)) }
    }

    // ---------------- message actions ----------------

    fun forward(m: Db.Msg, peers: List<String>) = scope.launch {
        for (p in peers) when (m.kind) {
            "text" -> sendText(p, m.body, fwd = true)
            "image" -> if (!isOnce(m)) m.media?.let { sendImageBytes(p, File(it).readBytes(), true, m.body) }
            "location" -> runCatching { JSONObject(m.meta ?: "{}") }.getOrNull()?.let { sendLocation(p, it.optDouble("lat"), it.optDouble("lng")) }
            "contact" -> app.db.getContact(runCatching { JSONObject(m.meta ?: "{}").optString("username") }.getOrDefault(""))?.let { sendContact(p, it) }
            "voice" -> m.media?.let { src ->
                val tmp = File(app.cacheDir, "fwd_${UUID.randomUUID()}.m4a"); File(src).copyTo(tmp)
                sendVoice(p, tmp, m.body.toLongOrNull() ?: 0)
            }
            "file", "video" -> m.media?.let { src ->
                val id = UUID.randomUUID().toString()
                val dest = File(app.filesDir, "media/$id.${File(src).extension}"); File(src).copyTo(dest)
                val meta = runCatching { JSONObject(m.meta ?: "{}") }.getOrDefault(JSONObject())
                    .apply { remove("id"); remove("key"); remove("iv") }
                app.db.insertMsg(Db.Msg(id, p, true, m.kind, m.body, dest.path, meta.toString(), System.currentTimeMillis(), 0, fwd = true)); bump()
                uploadAndSend(id, p, dest)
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
            val g = o.optString("g")
            if (j.optString("g") != g) return
            if (g.isNotEmpty()) {
                val grp = groupFor(g, from) ?: return
                com.shamar.safechat.call.GroupCall.onSignal(app, grp, from, j)
                return
            }
            com.shamar.safechat.call.CallManager.onSignal(app, from, j)
        } catch (_: Exception) {}
    }

    fun retry(m: Db.Msg) = scope.launch {
        app.db.setStatus(m.id, 0); bump()
        when (m.kind) {
            "text" -> dispatch(m.id, m.peer, textPayload(m.body, m.reply?.let { JSONObject(it) }, m.fwd))
            "image", "voice", "file", "video" -> m.media?.let { uploadAndSend(m.id, m.peer, File(it)) }
            "location" -> runCatching { JSONObject(m.meta ?: "{}") }.getOrNull()?.let {
                dispatch(m.id, m.peer, JSONObject().put("kind", "location").put("lat", it.optDouble("lat")).put("lng", it.optDouble("lng"))
                    .put("live", it.optBoolean("live")).put("until", it.optLong("until")))
            }
            "contact" -> runCatching { JSONObject(m.meta ?: "{}") }.getOrNull()?.let {
                dispatch(m.id, m.peer, JSONObject().put("kind", "contact").put("username", it.optString("username")).put("name", it.optString("name")))
            }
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

    /** locked chats are hidden from the list and need the phone's lock to open */
    fun setLocked(u: String, on: Boolean) { app.db.setFlag(u, "locked", if (on) 1 else 0); bump() }

    // ---------------- edit / pin ----------------

    /** own text messages, up to 15 minutes old (like WhatsApp) */
    fun canEdit(m: Db.Msg) = m.out && m.kind == "text" && m.status >= 0 && System.currentTimeMillis() - m.ts < 15 * 60_000L

    fun editMessage(m: Db.Msg, text: String) = scope.launch {
        val t = text.trim()
        if (!canEdit(m) || t.isEmpty() || t == m.body) return@launch
        app.db.edit(m.id, t); bump()
        sendRaw(m.peer, JSONObject().put("kind", "edit").put("target", m.id).put("body", t))
    }

    /** pin a message at the top of the chat for both people (null = unpin) */
    fun pinMessage(peer: String, m: Db.Msg?) = scope.launch {
        app.db.setPinnedMsg(peer, m?.id)
        sysMsg(peer, if (m != null) "You pinned a message" else "You unpinned a message")
        bump()
        sendRaw(peer, JSONObject().put("kind", "pin").put("target", m?.id ?: ""))
    }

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
                if (m != null && isOnce(m)) put("once", true)
                if (kind == "image" && !m?.body.isNullOrBlank()) put("body", m?.body)
                if (kind == "video") runCatching { JSONObject(m?.meta ?: "{}").optString("caption") }.getOrNull()?.takeIf { it.isNotBlank() }?.let { put("caption", it) }
                if (kind == "file" || kind == "video") {
                    val info = runCatching { JSONObject(m?.meta ?: "{}") }.getOrDefault(JSONObject())
                    put("name", m?.body ?: f.name).put("size", f.length()).put("mime", info.optString("mime"))
                    if (kind == "video") { put("thumb", info.optString("thumb")); put("dur", info.optLong("dur")) }
                }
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
            if (isGroup(peer)) {
                val cs = sealForGroup(id, peer, payload) ?: throw IllegalStateException("not in group")
                app.db.setRcpt(id, JSONObject().put("n", cs.length()).toString())
                app.db.setWire(id, cs.toString())
                app.relay.send(JSONObject().put("t", "gmsg").put("g", peer.removePrefix("g:")).put("id", id).put("cs", cs))
                return
            }
            val wire = seal(id, peer, payload) ?: throw IllegalStateException("unknown user")
            app.db.setWire(id, wire)
            app.relay.send(JSONObject().put("t", "msg").put("id", id).put("to", peer).put("c", wire))
        } catch (e: Exception) { app.db.setStatus(id, -1); bump() }
    }

    /** fire-and-forget encrypted message that is not a chat bubble (statuses) */
    private suspend fun sendRaw(peer: String, payload: JSONObject) {
        val id = UUID.randomUUID().toString()
        if (isGroup(peer)) {
            val cs = try { sealForGroup(id, peer, payload) } catch (e: Exception) { null } ?: return
            app.relay.send(JSONObject().put("t", "gmsg").put("g", peer.removePrefix("g:")).put("id", id).put("cs", cs))
            return
        }
        val wire = try { seal(id, peer, payload) } catch (e: Exception) { null } ?: return
        app.relay.send(JSONObject().put("t", "msg").put("id", id).put("to", peer).put("c", wire))
    }

    private fun resendPending() = scope.launch {
        for ((id, peer, wire) in app.db.pendingWire()) {
            if (isGroup(peer)) runCatching {
                app.relay.send(JSONObject().put("t", "gmsg").put("g", peer.removePrefix("g:")).put("id", id).put("cs", JSONObject(wire)))
            } else app.relay.send(JSONObject().put("t", "msg").put("id", id).put("to", peer).put("c", wire))
        }
    }

    fun markRead(peer: String) = scope.launch {
        if (isGroup(peer)) {
            val map = app.db.markReadBySender(peer)
            for ((u, ids) in map) app.relay.send(JSONObject().put("t", "read").put("to", u).put("ids", JSONArray(ids)))
            if (map.isNotEmpty()) bump()
            return@launch
        }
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

    /** video status (up to [Config.MAX_STATUS_VIDEO]); false when too big */
    fun postVideoStatus(uri: Uri, caption: String): Boolean {
        val info = Files.info(app, uri)
        if (info.size > Config.MAX_STATUS_VIDEO) return false
        scope.launch {
            val id = UUID.randomUUID().toString()
            val f = File(app.filesDir, "media/st_$id.mp4").apply { parentFile?.mkdirs() }
            try { app.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } ?: return@launch } catch (_: Exception) { return@launch }
            if (f.length() > Config.MAX_STATUS_VIDEO) { f.delete(); return@launch }
            val st = JSONObject().put("id", id).put("kind", "video").put("body", caption).put("bg", 0)
            Files.videoInfo(f)?.let { (thumb, dur) -> st.put("thumb", thumb).put("dur", dur) }
            publishStatus(st, f)
        }
        return true
    }

    /** who sees my status: 0 all my contacts, 1 all except [Prefs.statusList], 2 only [Prefs.statusList] */
    private fun statusAudience(): List<String> {
        val list = app.prefs.statusList
        return app.db.contacts().map { it.username }.filter {
            when (app.prefs.statusMode) { 1 -> it !in list; 2 -> it in list; else -> true }
        }
    }

    private suspend fun publishStatus(st: JSONObject, file: File?) {
        val now = System.currentTimeMillis()
        st.put("ts", now)
        val meta = if (st.has("dur")) JSONObject().put("dur", st.optLong("dur")).toString() else null
        app.db.insertStatus(Db.Status(st.getString("id"), me, st.getString("kind"), st.optString("body"), st.optLong("bg"),
            file?.path, meta, now, true), now + Config.STATUS_TTL_MS)
        bump()
        if (file != null) st.put("media", uploadMedia(file)) // one encrypted copy, key goes to each contact
        for (u in statusAudience()) sendRaw(u, JSONObject().put("kind", "status").put("st", st))
    }

    /** reply to someone's status: a normal chat message quoting the status */
    fun replyToStatus(s: Db.Status, text: String) {
        val label = when (s.kind) { "image" -> "Status"; "video" -> "Status"; else -> "Status: " + s.body.take(80) }
        val reply = JSONObject().put("id", s.id).put("from", s.owner).put("text", label).put("status", true)
        val m = Db.Msg(UUID.randomUUID().toString(), s.owner, true, "text", text, null, null, System.currentTimeMillis(), 0, reply = reply.toString())
        app.db.insertMsg(m); bump()
        scope.launch { dispatch(m.id, s.owner, textPayload(text, reply, false)) }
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
                registerPush()
                scope.launch { syncGroups() }
                if (System.currentTimeMillis() - app.prefs.contactsSyncedAt > 6 * 3600_000L) scope.launch { syncPhoneContacts() }
                subscribe(app.db.contacts().map { it.username })
                scope.launch { refreshMe() }
            }
            "sent" -> { app.db.advance(o.getString("id"), 1); app.db.setWire(o.getString("id"), null); bump() }
            "delivered" -> { receipt(o.getString("id"), o.optString("by"), 2); bump() }
            "read" -> {
                val ids = o.optJSONArray("ids") ?: return
                for (i in 0 until ids.length()) receipt(ids.getString(i), o.optString("by"), 3)
                bump()
            }
            "group" -> scope.launch { syncGroup(o.optString("id")) }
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
            // group messages: the group id is inside the signed part too, so the server can't move messages between chats
            val g = o.optString("g")
            if (j.optString("g") != g) { ack(id); return }
            val grp = if (g.isNotEmpty()) groupFor(g, from) ?: run { ack(id); return } else null
            val chat = grp?.peer ?: from
            val title = grp?.name ?: c.name
            val snd = if (grp != null) from else null
            fun body(t: String) = if (grp != null) "${c.name}: $t" else t
            fun ins(m: Db.Msg) = app.db.insertMsg(m.copy(peer = chat, sender = snd))
            fun mine(t: Db.Msg) = t.peer == chat && (grp == null || t.sender == from)
            val kind = j.optString("kind")
            if (grp != null && kind in setOf("status", "stseen", "missedcall")) { ack(id); return }
            typing.update { it - from }
            when (kind) {
                "gsys" -> if (grp != null) {
                    sysMsg(chat, gsysText(from, j))
                    syncGroup(g)
                }
                "text" -> {
                    val pv = j.optJSONObject("preview")?.let { LinkPreview.clean(it) }
                    ins(Db.Msg(id, from, false, "text", j.getString("body"), null, null, ts, 10,
                        reply = j.optJSONObject("reply")?.toString(), fwd = j.optBoolean("fwd"), preview = pv?.toString()))
                    notify(chat, title, body(j.getString("body")))
                }
                "edit" -> {
                    val t = app.db.getMsg(j.optString("target"))
                    val body = j.optString("body").take(65_000)
                    if (t != null && mine(t) && !t.out && t.kind == "text" && body.isNotBlank()) app.db.edit(t.id, body)
                }
                "pin" -> {
                    val target = j.optString("target")
                    if (target.isEmpty()) { app.db.setPinnedMsg(chat, null); sysMsg(chat, "${c.name} unpinned a message") }
                    else if (app.db.getMsg(target)?.peer == chat) { app.db.setPinnedMsg(chat, target); sysMsg(chat, "${c.name} pinned a message") }
                }
                "react" -> {
                    val t = app.db.getMsg(j.optString("target"))
                    if (t != null && t.peer == chat) app.db.setReaction(t.id, from, j.optString("emoji"))
                }
                "delete" -> {
                    val t = app.db.getMsg(j.optString("target"))
                    if (t != null && mine(t) && !t.out) app.db.markDeleted(t.id)
                }
                "stseen" -> {
                    val st = app.db.getStatus(j.optString("id"))
                    if (st != null && st.owner == me) app.db.addStatusView(st.id, from, ts)
                }
                "timer" -> {
                    val sec = j.optLong("sec")
                    app.db.setFlag(chat, "ephemeral", sec)
                    sysMsg(chat, timerText(c.name, sec))
                }
                "voice" -> {
                    ins(Db.Msg(id, from, false, "voice", j.optLong("dur").toString(), null, j.getJSONObject("media").toString(), ts, 10, fwd = j.optBoolean("fwd")))
                    fetchMedia(id)
                    notify(chat, title, body("Voice message"))
                }
                "file", "video" -> {
                    val k = j.optString("kind")
                    val name = j.optString("name").take(120).replace(Regex("[\\\\/\\u0000-\\u001f]"), "_").ifBlank { "file" }
                    val meta = j.getJSONObject("media").put("name", name).put("size", j.optLong("size")).put("mime", j.optString("mime").take(100))
                    if (k == "video") meta.put("thumb", if (j.optBoolean("once")) "" else j.optString("thumb").take(60_000)).put("dur", j.optLong("dur"))
                        .put("caption", j.optString("caption").take(4000))
                    if (j.optBoolean("once")) meta.put("once", true)
                    ins(Db.Msg(id, from, false, k, name, null, meta.toString(), ts, 10, fwd = j.optBoolean("fwd")))
                    if (k == "file" && j.optLong("size") in 1..(512 * 1024)) fetchMedia(id) // small files come down at once
                    notify(chat, title, body(if (k == "video") "Video" else name))
                }
                "missedcall" -> app.db.insertCall(Db.Call(id, from, false, j.optBoolean("video"), ts, 0, "missed"))
                "image" -> {
                    val once = j.optBoolean("once")
                    val meta = j.getJSONObject("media").apply { if (once) put("once", true) }
                    val cap = if (once) "" else j.optString("body").take(4000)
                    ins(Db.Msg(id, from, false, "image", cap, null, meta.toString(), ts, 10, fwd = j.optBoolean("fwd")))
                    fetchMedia(id)
                    notify(chat, title, body(cap.ifBlank { "Photo" }))
                }
                "location" -> {
                    val meta = JSONObject().put("lat", j.optDouble("lat")).put("lng", j.optDouble("lng"))
                        .put("live", j.optBoolean("live")).put("until", j.optLong("until").coerceAtMost(ts + 9 * 3600_000L))
                    ins(Db.Msg(id, from, false, "location", "", null, meta.toString(), ts, 10))
                    notify(chat, title, body(if (j.optBoolean("live")) "Live location" else "Location"))
                }
                "liveloc" -> {
                    val t = app.db.getMsg(j.optString("target"))
                    if (t != null && mine(t) && !t.out && t.kind == "location") {
                        val meta = runCatching { JSONObject(t.meta ?: "{}") }.getOrDefault(JSONObject())
                        if (j.optBoolean("stop")) meta.put("until", ts) else meta.put("lat", j.optDouble("lat")).put("lng", j.optDouble("lng")).put("at", ts)
                        app.db.setMeta(t.id, meta.toString())
                    }
                }
                "contact" -> {
                    val u = j.optString("username").take(40); val n = j.optString("name").take(80).ifBlank { u }
                    if (u.isNotBlank()) {
                        ins(Db.Msg(id, from, false, "contact", n, null, JSONObject().put("username", u).put("name", n).toString(), ts, 10))
                        notify(chat, title, body("Contact: $n"))
                    }
                }
                "opened" -> {
                    val t = app.db.getMsg(j.optString("target"))
                    if (t != null && t.peer == chat && t.out && isOnce(t)) {
                        t.media?.let { File(it).delete() }
                        app.db.clearMedia(t.id)
                        app.db.setMeta(t.id, runCatching { JSONObject(t.meta ?: "{}") }.getOrDefault(JSONObject()).put("opened", true).toString())
                    }
                }
                "status" -> {
                    val st = j.getJSONObject("st")
                    val sts = st.optLong("ts", ts).coerceAtMost(System.currentTimeMillis())
                    val smeta = st.optJSONObject("media")?.apply { if (st.has("dur")) put("dur", st.optLong("dur")) }
                    app.db.insertStatus(Db.Status(st.getString("id"), from, st.optString("kind"), st.optString("body"), st.optLong("bg"),
                        null, smeta?.toString(), sts, false), sts + Config.STATUS_TTL_MS)
                    if (st.has("media")) fetchStatusMedia(st.getString("id"))
                }
            }
            if (j.has("exp") && j.optString("kind") in setOf("text", "image", "voice", "file", "video", "location", "contact")) app.db.setExpires(id, ts + j.optLong("exp") * 1000)
            ack(id); bump()
        } catch (e: GeneralSecurityException) {
            ack(id) // not decryptable for us (old key) -> drop
        } catch (e: Exception) {
            // network/db problem -> no ack, it comes again on reconnect
        }
    }

    // ================= phone contacts =================

    data class PhoneContact(val name: String, val email: String)

    /** people in the phone's contacts who are not on SafeChat (for "Invite") */
    val phoneOnly = MutableStateFlow<List<PhoneContact>>(emptyList())

    fun contactsAllowed() = androidx.core.content.ContextCompat.checkSelfPermission(app, android.Manifest.permission.READ_CONTACTS) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun emailHash(e: String) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(("e:" + e.trim().lowercase()).toByteArray()).joinToString("") { "%02x".format(it) }

    /** find phone contacts that use SafeChat (matched by email, hashed; private accounts never show up) */
    suspend fun syncPhoneContacts(): Int = kotlinx.coroutines.withContext(Dispatchers.IO) {
        if (!contactsAllowed() || !app.prefs.registered) return@withContext 0
        val list = mutableListOf<PhoneContact>()
        runCatching {
            app.contentResolver.query(
                android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(android.provider.ContactsContract.CommonDataKinds.Email.DISPLAY_NAME_PRIMARY, android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val email = c.getString(1)?.trim()?.lowercase() ?: continue
                    if ('@' !in email) continue
                    list += PhoneContact(c.getString(0)?.ifBlank { null } ?: email, email)
                }
            }
        }
        val unique = list.distinctBy { it.email }
        val byHash = unique.associateBy { emailHash(it.email) }
        val found = mutableSetOf<String>()
        try {
            for (chunk in byHash.keys.chunked(3000)) {
                val arr = app.api.matchContacts(chunk).optJSONArray("users") ?: continue
                for (i in 0 until arr.length()) {
                    val j = arr.getJSONObject(i)
                    found += j.optString("hash")
                    if (j.optString("username") != me) saveContact(j)
                }
            }
        } catch (e: Exception) { return@withContext 0 }
        phoneOnly.value = byHash.filterKeys { it !in found }.values.sortedBy { it.name.lowercase() }
        app.prefs.contactsSyncedAt = System.currentTimeMillis()
        bump()
        found.size
    }

    // ================= groups =================

    fun isGroup(peer: String) = peer.startsWith("g:")

    /** one sealed copy per member: {user: cipher} */
    private suspend fun sealForGroup(id: String, peer: String, payload: JSONObject): JSONObject? {
        val g = app.db.getGroup(peer.removePrefix("g:")) ?: return null
        if (g.left || me !in g.members) return null
        val cs = JSONObject()
        for (u in g.members) {
            if (u == me) continue
            val p = JSONObject(payload.toString()).put("g", g.id)
            runCatching { seal(id, u, p) }.getOrNull()?.let { cs.put(u, it) }
        }
        return cs
    }

    /** group receipts: delivered / read once every member got / read it */
    @Synchronized private fun receipt(id: String, by: String, level: Int) {
        val m = app.db.getMsg(id) ?: return
        if (!isGroup(m.peer) || !m.out) { app.db.advance(id, level); return }
        val r = runCatching { JSONObject(m.rcpt ?: "{}") }.getOrDefault(JSONObject())
        if (by.isNotEmpty() && r.optInt(by) < level) r.put(by, level)
        app.db.setRcpt(id, r.toString())
        val n = r.optInt("n").coerceAtLeast(1)
        val got = r.keys().asSequence().filter { it != "n" }.map { r.optInt(it) }.toList()
        if (got.count { it >= 2 } >= n) app.db.advance(id, 2)
        if (got.count { it >= 3 } >= n) app.db.advance(id, 3)
    }

    private fun gname(u: String) = if (u == me) "You" else app.db.getContact(u)?.name ?: u

    private fun gsysText(from: String, j: JSONObject): String {
        val users = j.optJSONArray("users")?.let { a -> (0 until a.length()).map { gname(a.getString(it)) } }.orEmpty().joinToString(", ")
        val who = gname(from)
        return when (j.optString("type")) {
            "create" -> "$who created group \"${j.optString("name")}\""
            "add" -> "$who added $users"
            "remove" -> "$who removed $users"
            "leave" -> "$who left"
            "join" -> "$who joined using the group link"
            "name" -> "$who changed the group name to \"${j.optString("name")}\""
            "admin" -> "$who made $users ${if (j.optBoolean("on")) "an admin" else "no longer an admin"}"
            else -> "$who changed the group"
        }
    }

    private suspend fun groupFor(g: String, from: String): Db.Group? {
        var grp = app.db.getGroup(g)
        if (grp == null || from !in grp.members) { syncGroup(g); grp = app.db.getGroup(g) }
        return grp?.takeIf { from in it.members }
    }

    private fun groupFromJson(j: JSONObject): Db.Group {
        fun arr(k: String) = j.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        return Db.Group(j.getString("id"), j.optString("name"), j.optString("desc"), j.optString("owner"), arr("admins"), arr("members"),
            j.optString("invite"), j.optLong("v"))
    }

    private suspend fun saveGroup(g: Db.Group) {
        val old = app.db.getGroup(g.id)
        app.db.upsertGroup(g)
        if (old == null || old.left) {
            if (app.db.messages(g.peer).isEmpty()) sysMsg(g.peer, if (g.owner == me) "You created group \"${g.name}\"" else "You joined \"${g.name}\"")
            else if (old?.left == true) sysMsg(g.peer, "You joined \"${g.name}\"")
        }
        for (u in g.members) if (u != me && app.db.getContact(u) == null) contact(u)
        bump()
    }

    private fun markLeft(id: String) {
        val old = app.db.getGroup(id) ?: return
        if (old.left) return
        app.db.upsertGroup(old.copy(left = true, members = old.members - me))
        sysMsg(old.peer, "You're no longer a participant")
        bump()
    }

    suspend fun syncGroups() {
        val list = try { app.api.groups().getJSONArray("groups") } catch (e: Exception) { return }
        val seen = mutableSetOf<String>()
        for (i in 0 until list.length()) { val g = groupFromJson(list.getJSONObject(i)); seen += g.id; saveGroup(g) }
        for (g in app.db.groups()) if (g.id !in seen && !g.left) markLeft(g.id)
    }

    suspend fun syncGroup(id: String) {
        if (id.isEmpty()) return
        val j = try { app.api.group(id) } catch (e: Exception) { return }
        if (j == null) markLeft(id) else saveGroup(groupFromJson(j))
    }

    private suspend fun gsys(peer: String, type: String, users: List<String> = emptyList(), extra: JSONObject.() -> Unit = {}) {
        val p = JSONObject().put("kind", "gsys").put("type", type).put("users", JSONArray(users)).apply(extra)
        sysMsg(peer, gsysText(me, p)); bump()
        sendRaw(peer, p)
    }

    suspend fun createGroup(name: String, members: List<String>): String {
        val g = groupFromJson(app.api.createGroup(name, members))
        saveGroup(g)
        gsys(g.peer, "create") { put("name", g.name) }
        return g.peer
    }

    suspend fun renameGroup(peer: String, name: String) {
        val g = groupFromJson(app.api.editGroup(peer.removePrefix("g:"), name = name)); saveGroup(g)
        gsys(peer, "name") { put("name", name) }
    }

    suspend fun addToGroup(peer: String, users: List<String>) {
        val j = app.api.groupAdd(peer.removePrefix("g:"), users)
        saveGroup(groupFromJson(j))
        val added = j.optJSONArray("added")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        if (added.isNotEmpty()) gsys(peer, "add", added)
    }

    suspend fun removeFromGroup(peer: String, user: String) {
        gsys(peer, "remove", listOf(user))
        saveGroup(groupFromJson(app.api.groupRemove(peer.removePrefix("g:"), user)))
    }

    suspend fun setGroupAdmin(peer: String, user: String, on: Boolean) {
        saveGroup(groupFromJson(app.api.groupAdmin(peer.removePrefix("g:"), user, on)))
        gsys(peer, "admin", listOf(user)) { put("on", on) }
    }

    suspend fun leaveGroup(peer: String) {
        gsys(peer, "leave")
        app.api.groupLeave(peer.removePrefix("g:"))
        markLeft(peer.removePrefix("g:"))
    }

    suspend fun resetGroupInvite(peer: String) { saveGroup(groupFromJson(app.api.groupInviteReset(peer.removePrefix("g:")))) }

    fun groupLink(g: Db.Group) = Config.SERVERS.first() + "/g/" + g.invite

    /** code from a group link or the code itself */
    fun groupCode(link: String) = link.trim().substringAfterLast("/g/").substringAfterLast("/").substringBefore("?").trim()

    suspend fun joinGroup(code: String): String {
        val g = groupFromJson(app.api.groupJoin(code))
        saveGroup(g)
        gsys(g.peer, "join")
        return g.peer
    }

    /** encrypted call signal to one member of a group call */
    suspend fun sendGroupSignal(peer: String, to: String, payload: JSONObject): Boolean {
        val gid = peer.removePrefix("g:")
        val wire = try { seal(UUID.randomUUID().toString(), to, payload.put("kind", "call").put("g", gid)) } catch (e: Exception) { null } ?: return false
        return app.relay.send(JSONObject().put("t", "gsig").put("g", gid).put("to", to).put("c", wire))
    }

    private fun notify(from: String, name: String, text: String) {
        val c = app.db.getContact(from)
        if (app.openChat == from || c?.muted == true) return
        if (c?.locked == true) app.notifier.message(from, "SafeChat", "New message") else app.notifier.message(from, name, text)
    }

    private suspend fun downloadDecrypt(meta: JSONObject, dest: File): File {
        val enc = app.api.download(meta.getString("id"))
        val plain = Crypto.decryptMedia(enc, Crypto.unb64(meta.getString("key")), Crypto.unb64(meta.getString("iv")))
        return dest.apply { parentFile?.mkdirs(); writeBytes(plain) }
    }

    /** download + decrypt a chat photo (also called by the UI for photos that failed earlier) */
    fun fetchMedia(id: String) {
        if (!downloading.add(id)) return
        busy.update { it + id }
        scope.launch {
            try {
                val m = app.db.getMsg(id) ?: return@launch
                if (m.media != null || m.meta == null) return@launch
                val meta = JSONObject(m.meta)
                val ext = when (m.kind) {
                    "voice" -> "m4a"
                    "file", "video" -> Files.ext(meta.optString("name"), meta.optString("mime"))
                    else -> "jpg"
                }
                val f = downloadDecrypt(meta, File(app.filesDir, "media/$id.$ext"))
                app.db.setMedia(id, f.path); bump()
            } catch (_: Exception) {
            } finally { downloading.remove(id); busy.update { it - id } }
        }
    }

    fun fetchStatusMedia(id: String) {
        if (!downloading.add("st$id")) return
        scope.launch {
            try {
                val s = app.db.statuses().firstOrNull { it.id == id } ?: return@launch
                if (s.media != null || s.meta == null) return@launch
                val f = downloadDecrypt(JSONObject(s.meta), File(app.filesDir, "media/st_$id." + if (s.kind == "video") "mp4" else "jpg"))
                app.db.setStatusMedia(id, f.path); bump()
            } catch (_: Exception) {
            } finally { downloading.remove("st$id") }
        }
    }
}

object Images {
    /** decode, fix rotation, scale to [max] px, JPEG 80 */
    fun compress(ctx: Context, uri: Uri, max: Int = 1600, quality: Int = 80): ByteArray? = try {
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
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
    } catch (e: Exception) { null }
}
