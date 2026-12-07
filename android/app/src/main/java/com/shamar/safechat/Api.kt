package com.shamar.safechat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiError(val code: Int, msg: String, val body: JSONObject? = null) : IOException(msg)

/** Talks to whichever server is fastest right now (picked by Relay). */
class Api(private val http: OkHttpClient) {
    private val json = "application/json".toMediaType()
    private val bin = "application/octet-stream".toMediaType()
    private val probeClient by lazy {
        http.newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()
    }

    private val app get() = App.get()
    private val base get() = app.relay.status.value.server ?: app.prefs.lastServer ?: Config.SERVERS.first()
    private val token get() = app.prefs.token ?: ""

    private fun call(req: Request): ByteArray = http.newCall(req).execute().use { r ->
        val body = r.body?.bytes() ?: ByteArray(0)
        if (!r.isSuccessful) {
            val j = runCatching { JSONObject(String(body)) }.getOrNull()
            throw ApiError(r.code, j?.optString("error")?.ifBlank { null } ?: "Server error (${r.code})", j)
        }
        body
    }

    private suspend fun req(method: String, path: String, body: JSONObject? = null, auth: Boolean = true): JSONObject =
        withContext(Dispatchers.IO) {
            val b = Request.Builder().url(base + path)
            if (auth) b.header("Authorization", "Bearer $token")
            when (method) {
                "GET" -> b.get()
                "DELETE" -> b.delete((body ?: JSONObject()).toString().toRequestBody(json))
                else -> b.post((body ?: JSONObject()).toString().toRequestBody(json))
            }
            JSONObject(String(call(b.build())))
        }

    private fun keys() = JSONObject().put("encKey", Crypto.myEncKey()).put("signKey", Crypto.mySignKey())

    // ---- auth ----
    suspend fun checkUsername(u: String) = req("GET", "/api/check?u=$u", auth = false)
    /** public settings from the server (Google client id) */
    suspend fun config() = req("GET", "/api/config", auth = false)
    /** step 1: server emails a 6-digit code */
    suspend fun signupStart(email: String, username: String) =
        req("POST", "/api/signup/start", JSONObject().put("email", email).put("username", username), auth = false)
    /** step 2: create the account with that code */
    suspend fun signup(email: String, code: String, password: String, username: String, name: String) =
        req("POST", "/api/signup", keys().put("email", email).put("code", code).put("password", password).put("username", username)
            .put("name", name), auth = false)
    /** step 1: password ok -> {needCode, left, wait}; the code goes to the email */
    suspend fun login(email: String, password: String) =
        req("POST", "/api/login", keys().put("email", email).put("password", password), auth = false)
    /** step 2: email code -> {token, profile} */
    suspend fun loginVerify(email: String, code: String) =
        req("POST", "/api/login/verify", keys().put("email", email).put("code", code), auth = false)
    /** throws ApiError(404) with body.needUsername when this Google account is new */
    suspend fun google(idToken: String, username: String? = null) =
        req("POST", "/api/google", keys().put("idToken", idToken).apply { if (username != null) put("username", username) }, auth = false)
    suspend fun forgot(email: String) = req("POST", "/api/forgot", JSONObject().put("email", email), auth = false)
    suspend fun resetVerify(email: String, code: String) =
        req("POST", "/api/reset/verify", JSONObject().put("email", email).put("code", code), auth = false)
    suspend fun reset(email: String, code: String, password: String) =
        req("POST", "/api/reset", JSONObject().put("email", email).put("code", code).put("password", password), auth = false)

    // ---- profile ----
    suspend fun me() = req("GET", "/api/me")
    /** STUN/TURN servers for calls (short-lived TURN password) */
    suspend fun turn() = req("GET", "/api/turn")
    suspend fun updateProfile(fields: JSONObject) = req("POST", "/api/profile", fields)
    suspend fun resetInvite() = req("POST", "/api/invite/reset")
    suspend fun resolveInvite(code: String) = req("GET", "/api/invite/$code")
    suspend fun block(user: String, on: Boolean) = req("POST", "/api/block", JSONObject().put("user", user).put("on", on))
    suspend fun deleteAccount(password: String?, confirm: String?) =
        req("DELETE", "/api/account", JSONObject().put("password", password ?: "").put("confirm", confirm ?: ""))

    /** null if the user doesn't exist or is private */
    suspend fun user(username: String): JSONObject? = try { req("GET", "/api/users/$username") } catch (e: ApiError) {
        if (e.code == 404) null else throw e
    }

    suspend fun uploadAvatar(jpeg: ByteArray): Long = withContext(Dispatchers.IO) {
        JSONObject(String(call(Request.Builder().url("$base/api/avatar").header("Authorization", "Bearer $token")
            .post(jpeg.toRequestBody("image/jpeg".toMediaType())).build()))).getLong("avatarV")
    }
    suspend fun avatar(username: String): ByteArray = withContext(Dispatchers.IO) {
        call(Request.Builder().url("$base/api/avatar/$username").header("Authorization", "Bearer $token").build())
    }

    /** Firebase push token for wake-ups ("" = stop). [auth] overrides the saved session (used on logout). */
    suspend fun push(fcmToken: String, auth: String? = null) = withContext(Dispatchers.IO) {
        JSONObject(String(call(Request.Builder().url("$base/api/push").header("Authorization", "Bearer ${auth ?: token}")
            .post(JSONObject().put("token", fcmToken).toString().toRequestBody(json)).build())))
    }

    /** phone contacts: hashed emails -> public SafeChat accounts */
    suspend fun matchContacts(hashes: List<String>) = req("POST", "/api/contacts/match", JSONObject().put("hashes", org.json.JSONArray(hashes)))

    // ---- groups ----
    suspend fun groups() = req("GET", "/api/groups")
    suspend fun group(id: String): JSONObject? = try { req("GET", "/api/groups/$id") } catch (e: ApiError) { if (e.code == 404) null else throw e }
    suspend fun createGroup(name: String, members: List<String>) =
        req("POST", "/api/groups", JSONObject().put("name", name).put("members", org.json.JSONArray(members)))
    suspend fun editGroup(id: String, name: String? = null, desc: String? = null) =
        req("POST", "/api/groups/$id", JSONObject().apply { if (name != null) put("name", name); if (desc != null) put("desc", desc) })
    suspend fun groupAdd(id: String, users: List<String>) = req("POST", "/api/groups/$id/add", JSONObject().put("users", org.json.JSONArray(users)))
    suspend fun groupRemove(id: String, user: String) = req("POST", "/api/groups/$id/remove", JSONObject().put("user", user))
    suspend fun groupAdmin(id: String, user: String, on: Boolean) = req("POST", "/api/groups/$id/admin", JSONObject().put("user", user).put("on", on))
    suspend fun groupLeave(id: String) = req("POST", "/api/groups/$id/leave", JSONObject())
    suspend fun groupInviteReset(id: String) = req("POST", "/api/groups/$id/invite", JSONObject())
    suspend fun groupPreview(code: String) = req("GET", "/api/groups/join/$code")
    suspend fun groupJoin(code: String) = req("POST", "/api/groups/join/$code", JSONObject())

    // ---- media ----
    suspend fun upload(data: ByteArray): String = withContext(Dispatchers.IO) {
        JSONObject(String(call(Request.Builder().url("$base/api/media").header("Authorization", "Bearer $token")
            .post(data.toRequestBody(bin)).build()))).getString("id")
    }
    suspend fun download(id: String): ByteArray = withContext(Dispatchers.IO) {
        call(Request.Builder().url("$base/api/media/$id").header("Authorization", "Bearer $token").build())
    }

    /** round-trip time to a server in ms, -1 if unreachable (2nd request reuses TLS, fair comparison) */
    suspend fun probe(server: String): Long = withContext(Dispatchers.IO) {
        try {
            var best = Long.MAX_VALUE
            repeat(2) {
                val t0 = System.nanoTime()
                probeClient.newCall(Request.Builder().url("$server/health").build()).execute().use { if (!it.isSuccessful) throw IOException() }
                best = minOf(best, (System.nanoTime() - t0) / 1_000_000)
            }
            best
        } catch (e: Exception) { -1L }
    }
}
