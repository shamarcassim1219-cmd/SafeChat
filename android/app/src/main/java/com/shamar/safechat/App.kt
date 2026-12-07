package com.shamar.safechat

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var db: Db
    lateinit var api: Api
    lateinit var notifier: Notifier
    lateinit var repo: Repo
    lateinit var relay: Relay

    /** screenshot blocking on/off (MainActivity watches this) */
    val secure by lazy { kotlinx.coroutines.flow.MutableStateFlow(false) }

    /** username of the chat that is open on screen (no notification for it) */
    @Volatile var openChat: String? = null

    /** message to scroll to when a chat opens (from search / starred) */
    @Volatile var jumpTo: String? = null

    /** locked chats stay open for a minute after fingerprint / PIN */
    @Volatile var lockedChatsOpenUntil = 0L

    /** open this chat (from a contact card etc.) */
    val navigate = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    // chat wallpaper: "" = default, "#RRGGBB" colour, or a file path
    var wallpaper by androidx.compose.runtime.mutableStateOf("")

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        inst = this
        prefs = Prefs(this)
        Crypto.init(this)
        db = Db(this)
        api = Api(http)
        notifier = Notifier(this)
        repo = Repo(this)
        relay = Relay(this)
        wallpaper = prefs.wallpaper
    }

    companion object {
        private lateinit var inst: App
        fun get(): App = inst
    }
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("safechat", Context.MODE_PRIVATE)

    var token: String?
        get() = sp.getString("token", null)
        set(v) = sp.edit().putString("token", v).apply()

    /** last known profile from the server (JSON) */
    var profileJson: String
        get() = sp.getString("profile", "{}") ?: "{}"
        set(v) = sp.edit().putString("profile", v).apply()

    val profile: JSONObject get() = JSONObject(profileJson)
    val username: String? get() = profile.optString("username").ifBlank { null }
    val name: String get() = profile.optString("name")

    /** server that answered fastest last time (used before the socket is up) */
    var lastServer: String?
        get() = sp.getString("lastServer", null)
        set(v) = sp.edit().putString("lastServer", v).apply()

    val registered get() = token != null && username != null

    // privacy switches (this phone only)
    var appLock: Boolean
        get() = sp.getBoolean("appLock", false)
        set(v) = sp.edit().putBoolean("appLock", v).apply()
    var secureScreen: Boolean
        get() = sp.getBoolean("secureScreen", false)
        set(v) = sp.edit().putBoolean("secureScreen", v).apply()
    /** send all call audio/video through the TURN relay (hides your IP, helps on blocked networks) */
    var relayCalls: Boolean
        get() = sp.getBoolean("relayCalls", false)
        set(v) = sp.edit().putBoolean("relayCalls", v).apply()

    /** status privacy: 0 my contacts, 1 my contacts except…, 2 only share with… */
    var statusMode: Int
        get() = sp.getInt("statusMode", 0)
        set(v) = sp.edit().putInt("statusMode", v).apply()
    var statusList: Set<String>
        get() = sp.getStringSet("statusList", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("statusList", v).apply()

    var contactsSyncedAt: Long
        get() = sp.getLong("contactsSyncedAt", 0)
        set(v) = sp.edit().putLong("contactsSyncedAt", v).apply()

    var wallpaper: String
        get() = sp.getString("wallpaper", "") ?: ""
        set(v) = sp.edit().putString("wallpaper", v).apply()

    fun clear() = sp.edit().clear().apply()
}
