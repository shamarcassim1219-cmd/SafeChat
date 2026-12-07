package com.shamar.safechat

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local store (only on the phone, in the app's private folder).
 * Outgoing message status: 0 pending, 1 sent (on server), 2 delivered, 3 read, -1 failed
 * Incoming status: 10 unread, 11 read.  kind: text | image | sys | deleted
 * reply = JSON {id, from, text} of the quoted message; reactions = JSON {username: emoji}
 */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "safechat.db", null, 5) {

    data class Contact(
        val username: String, val name: String, val encKey: String, val signKey: String, val verified: Boolean,
        val about: String = "", val avatarV: Long = 0, val avatar: String? = null,
        val blocked: Boolean = false, val muted: Boolean = false, val archived: Boolean = false,
        val pinned: Boolean = false, val ephemeral: Long = 0, // disappearing timer in seconds
    )
    data class Msg(
        val id: String, val peer: String, val out: Boolean, val kind: String, val body: String,
        val media: String?, val meta: String?, val ts: Long, val status: Int,
        val reply: String? = null, val reactions: String? = null, val fwd: Boolean = false,
    )
    data class Chat(
        val peer: String, val name: String, val avatar: String?, val last: String, val lastOut: Boolean, val lastStatus: Int, val ts: Long, val unread: Int,
        val pinned: Boolean = false, val muted: Boolean = false, val archived: Boolean = false,
    )
    data class Status(
        val id: String, val owner: String, val kind: String, val body: String, val bg: Long,
        val media: String?, val meta: String?, val ts: Long, val viewed: Boolean,
    )
    data class Call(val id: String, val peer: String, val out: Boolean, val video: Boolean, val ts: Long, val duration: Long, val result: String)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE contacts(username TEXT PRIMARY KEY, name TEXT, enc TEXT, sign TEXT, verified INTEGER DEFAULT 0, " +
                "about TEXT DEFAULT '', avatarV INTEGER DEFAULT 0, avatar TEXT, blocked INTEGER DEFAULT 0, muted INTEGER DEFAULT 0, archived INTEGER DEFAULT 0, " +
                "pinned INTEGER DEFAULT 0, ephemeral INTEGER DEFAULT 0)"
        )
        db.execSQL(
            "CREATE TABLE messages(id TEXT PRIMARY KEY, peer TEXT, out INTEGER, kind TEXT, body TEXT, media TEXT, meta TEXT, " +
                "ts INTEGER, status INTEGER, wire TEXT, reply TEXT, reactions TEXT, fwd INTEGER DEFAULT 0, expires INTEGER DEFAULT 0)"
        )
        db.execSQL("CREATE INDEX msg_peer ON messages(peer, ts)")
        db.execSQL(
            "CREATE TABLE statuses(id TEXT PRIMARY KEY, owner TEXT, kind TEXT, body TEXT, bg INTEGER, media TEXT, meta TEXT, " +
                "ts INTEGER, expires INTEGER, viewed INTEGER DEFAULT 0)"
        )
        createViews(db)
        db.execSQL("CREATE TABLE calls(id TEXT PRIMARY KEY, peer TEXT, out INTEGER, video INTEGER, ts INTEGER, duration INTEGER, result TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {
        // keep chats when upgrading from 3 or 4
        if (o == 3) createViews(db)
        if (o == 3 || o == 4) {
            db.execSQL("ALTER TABLE contacts ADD COLUMN pinned INTEGER DEFAULT 0")
            db.execSQL("ALTER TABLE contacts ADD COLUMN ephemeral INTEGER DEFAULT 0")
            return
        }
        // pre-release: start fresh
        for (t in listOf("contacts", "messages", "statuses", "calls", "status_views")) db.execSQL("DROP TABLE IF EXISTS $t")
        onCreate(db)
    }

    fun wipe() {
        val w = writableDatabase
        for (t in listOf("contacts", "messages", "statuses", "calls", "status_views")) w.execSQL("DELETE FROM $t")
    }

    // ---------------- contacts ----------------
    @Synchronized fun upsertContact(c: Contact) {
        val w = writableDatabase
        val cv = ContentValues().apply {
            put("name", c.name); put("enc", c.encKey); put("sign", c.signKey)
            put("verified", if (c.verified) 1 else 0); put("about", c.about); put("avatarV", c.avatarV)
        }
        if (w.update("contacts", cv, "username=?", arrayOf(c.username)) == 0) {
            cv.put("username", c.username); w.insert("contacts", null, cv)
        }
    }

    fun getContact(u: String): Contact? =
        readableDatabase.rawQuery("SELECT $CCOLS FROM contacts WHERE username=?", arrayOf(u)).use {
            if (it.moveToFirst()) contactRow(it) else null
        }

    fun contacts(): List<Contact> =
        readableDatabase.rawQuery("SELECT $CCOLS FROM contacts WHERE blocked=0 ORDER BY name COLLATE NOCASE", null)
            .use { c -> buildList { while (c.moveToNext()) add(contactRow(c)) } }

    private fun contactRow(it: Cursor) = Contact(
        it.getString(0), it.getString(1), it.getString(2), it.getString(3), it.getInt(4) == 1,
        it.getString(5) ?: "", it.getLong(6), it.getString(7),
        it.getInt(8) == 1, it.getInt(9) == 1, it.getInt(10) == 1, it.getInt(11) == 1, it.getLong(12),
    )

    /** column = blocked | muted | archived | pinned | ephemeral */
    fun setFlag(u: String, column: String, value: Long) {
        require(column in setOf("blocked", "muted", "archived", "pinned", "ephemeral"))
        writableDatabase.execSQL("UPDATE contacts SET $column=? WHERE username=?", arrayOf<Any>(value, u))
    }

    fun clearChat(peer: String) {
        messages(peer).forEach { m -> m.media?.let { java.io.File(it).delete() } }
        writableDatabase.execSQL("DELETE FROM messages WHERE peer=?", arrayOf(peer))
    }

    fun setExpires(id: String, at: Long) =
        writableDatabase.execSQL("UPDATE messages SET expires=? WHERE id=?", arrayOf<Any>(at, id))

    /** remove disappearing messages whose time is up; returns true if anything went */
    @Synchronized fun purgeExpired(): Boolean {
        val now = System.currentTimeMillis()
        val gone = readableDatabase.rawQuery("SELECT media FROM messages WHERE expires>0 AND expires<?", arrayOf(now.toString())).use { c ->
            var n = 0; while (c.moveToNext()) { c.getString(0)?.let { java.io.File(it).delete() }; n++ }; n
        }
        if (gone > 0) writableDatabase.execSQL("DELETE FROM messages WHERE expires>0 AND expires<?", arrayOf<Any>(now))
        return gone > 0
    }

    /** text search across all chats (newest first) */
    fun search(q: String): List<Msg> =
        readableDatabase.rawQuery("SELECT $COLS FROM messages WHERE kind='text' AND body LIKE ? ORDER BY ts DESC LIMIT 100", arrayOf("%$q%")).use { c ->
            buildList { while (c.moveToNext()) add(row(c)) }
        }

    fun setVerified(u: String, v: Boolean) =
        writableDatabase.execSQL("UPDATE contacts SET verified=? WHERE username=?", arrayOf<Any>(if (v) 1 else 0, u))

    fun setAvatarPath(u: String, path: String?) =
        writableDatabase.execSQL("UPDATE contacts SET avatar=? WHERE username=?", arrayOf<Any?>(path, u))

    // ---------------- messages ----------------
    @Synchronized fun insertMsg(m: Msg): Boolean {
        val r = writableDatabase.insertWithOnConflict("messages", null, ContentValues().apply {
            put("id", m.id); put("peer", m.peer); put("out", if (m.out) 1 else 0); put("kind", m.kind)
            put("body", m.body); put("media", m.media); put("meta", m.meta); put("ts", m.ts); put("status", m.status)
            put("reply", m.reply); put("fwd", if (m.fwd) 1 else 0)
        }, SQLiteDatabase.CONFLICT_IGNORE)
        return r != -1L
    }

    fun hasMsg(id: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM messages WHERE id=?", arrayOf(id)).use { it.moveToFirst() }

    fun getMsg(id: String): Msg? =
        readableDatabase.rawQuery("SELECT $COLS FROM messages WHERE id=?", arrayOf(id)).use { if (it.moveToFirst()) row(it) else null }

    fun messages(peer: String): List<Msg> =
        readableDatabase.rawQuery("SELECT $COLS FROM messages WHERE peer=? ORDER BY ts, rowid", arrayOf(peer)).use { c ->
            buildList { while (c.moveToNext()) add(row(c)) }
        }

    fun advance(id: String, status: Int) =
        writableDatabase.execSQL("UPDATE messages SET status=? WHERE id=? AND out=1 AND status<?", arrayOf<Any>(status, id, status))

    fun setStatus(id: String, status: Int) =
        writableDatabase.execSQL("UPDATE messages SET status=? WHERE id=?", arrayOf<Any>(status, id))

    fun setWire(id: String, wire: String?) =
        writableDatabase.execSQL("UPDATE messages SET wire=? WHERE id=?", arrayOf<Any?>(wire, id))

    fun setMedia(id: String, path: String) =
        writableDatabase.execSQL("UPDATE messages SET media=? WHERE id=?", arrayOf<Any>(path, id))

    fun pendingWire(): List<Triple<String, String, String>> =
        readableDatabase.rawQuery("SELECT id,peer,wire FROM messages WHERE out=1 AND status=0 AND wire IS NOT NULL ORDER BY ts", null).use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1), c.getString(2))) }
        }

    @Synchronized fun markRead(peer: String): List<String> {
        val ids = readableDatabase.rawQuery("SELECT id FROM messages WHERE peer=? AND out=0 AND status=10 AND kind!='sys'", arrayOf(peer)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        writableDatabase.execSQL("UPDATE messages SET status=11 WHERE peer=? AND out=0 AND status=10", arrayOf(peer))
        return ids
    }

    fun chats(): List<Chat> {
        val sql = """
            SELECT m.peer, COALESCE(c.name, m.peer), c.avatar, m.kind, m.body, m.out, m.status, m.ts,
              (SELECT COUNT(*) FROM messages u WHERE u.peer=m.peer AND u.out=0 AND u.status=10),
              COALESCE(c.pinned,0), COALESCE(c.muted,0), COALESCE(c.archived,0)
            FROM messages m LEFT JOIN contacts c ON c.username=m.peer
            WHERE m.rowid = (SELECT x.rowid FROM messages x WHERE x.peer=m.peer ORDER BY x.ts DESC, x.rowid DESC LIMIT 1)
            ORDER BY COALESCE(c.pinned,0) DESC, m.ts DESC
        """.trimIndent()
        return readableDatabase.rawQuery(sql, null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val last = when (c.getString(3)) {
                        "image" -> "📷 Photo"
                        "voice" -> "🎤 Voice message"
                        "deleted" -> "This message was deleted"
                        else -> c.getString(4)
                    }
                    add(Chat(c.getString(0), c.getString(1), c.getString(2), last, c.getInt(5) == 1, c.getInt(6), c.getLong(7), c.getInt(8),
                        c.getInt(9) == 1, c.getInt(10) == 1, c.getInt(11) == 1))
                }
            }
        }
    }

    private fun row(c: Cursor) = Msg(
        c.getString(0), c.getString(1), c.getInt(2) == 1, c.getString(3), c.getString(4) ?: "",
        c.getString(5), c.getString(6), c.getLong(7), c.getInt(8), c.getString(9), c.getString(10), c.getInt(11) == 1,
    )

    /** "delete for everyone" (or for me when [hardDelete]) */
    fun markDeleted(id: String) {
        getMsg(id)?.media?.let { java.io.File(it).delete() }
        writableDatabase.execSQL(
            "UPDATE messages SET kind='deleted', body='', media=NULL, meta=NULL, reply=NULL, reactions=NULL, wire=NULL WHERE id=?", arrayOf<Any>(id),
        )
    }

    fun deleteMsg(id: String) {
        getMsg(id)?.media?.let { java.io.File(it).delete() }
        writableDatabase.execSQL("DELETE FROM messages WHERE id=?", arrayOf<Any>(id))
    }

    @Synchronized fun setReaction(id: String, user: String, emoji: String) {
        val m = getMsg(id) ?: return
        val j = runCatching { org.json.JSONObject(m.reactions ?: "{}") }.getOrDefault(org.json.JSONObject())
        if (emoji.isBlank()) j.remove(user) else j.put(user, emoji)
        writableDatabase.execSQL("UPDATE messages SET reactions=? WHERE id=?", arrayOf<Any?>(if (j.length() == 0) null else j.toString(), id))
    }

    // ---------------- statuses ----------------
    @Synchronized fun insertStatus(s: Status, expires: Long): Boolean =
        writableDatabase.insertWithOnConflict("statuses", null, ContentValues().apply {
            put("id", s.id); put("owner", s.owner); put("kind", s.kind); put("body", s.body); put("bg", s.bg)
            put("media", s.media); put("meta", s.meta); put("ts", s.ts); put("expires", expires); put("viewed", if (s.viewed) 1 else 0)
        }, SQLiteDatabase.CONFLICT_IGNORE) != -1L

    /** live statuses, oldest first, grouped by owner in the UI */
    fun statuses(): List<Status> {
        writableDatabase.execSQL("DELETE FROM statuses WHERE expires < ?", arrayOf<Any>(System.currentTimeMillis()))
        return readableDatabase.rawQuery("SELECT id,owner,kind,body,bg,media,meta,ts,viewed FROM statuses ORDER BY ts", null).use { c ->
            buildList {
                while (c.moveToNext()) add(Status(c.getString(0), c.getString(1), c.getString(2), c.getString(3) ?: "", c.getLong(4),
                    c.getString(5), c.getString(6), c.getLong(7), c.getInt(8) == 1))
            }
        }
    }

    fun setStatusMedia(id: String, path: String) =
        writableDatabase.execSQL("UPDATE statuses SET media=? WHERE id=?", arrayOf<Any>(path, id))

    fun setStatusViewed(id: String) = writableDatabase.execSQL("UPDATE statuses SET viewed=1 WHERE id=?", arrayOf<Any>(id))

    private fun createViews(db: SQLiteDatabase) =
        db.execSQL("CREATE TABLE IF NOT EXISTS status_views(status TEXT, viewer TEXT, ts INTEGER, PRIMARY KEY(status, viewer))")

    fun addStatusView(id: String, viewer: String, ts: Long) {
        writableDatabase.insertWithOnConflict("status_views", null, ContentValues().apply {
            put("status", id); put("viewer", viewer); put("ts", ts)
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    /** who saw my status, newest first */
    fun statusViews(id: String): List<Pair<String, Long>> =
        readableDatabase.rawQuery("SELECT viewer, ts FROM status_views WHERE status=? ORDER BY ts DESC", arrayOf(id)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to c.getLong(1)) }
        }

    fun getStatus(id: String): Status? = statuses().firstOrNull { it.id == id }

    fun deleteStatus(id: String) = writableDatabase.execSQL("DELETE FROM statuses WHERE id=?", arrayOf<Any>(id))

    // ---------------- calls ----------------
    fun insertCall(c: Call) {
        writableDatabase.insertWithOnConflict("calls", null, ContentValues().apply {
            put("id", c.id); put("peer", c.peer); put("out", if (c.out) 1 else 0); put("video", if (c.video) 1 else 0)
            put("ts", c.ts); put("duration", c.duration); put("result", c.result)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun calls(): List<Call> =
        readableDatabase.rawQuery("SELECT id,peer,out,video,ts,duration,result FROM calls ORDER BY ts DESC LIMIT 300", null).use { c ->
            buildList {
                while (c.moveToNext()) add(Call(c.getString(0), c.getString(1), c.getInt(2) == 1, c.getInt(3) == 1, c.getLong(4), c.getLong(5), c.getString(6)))
            }
        }

    fun clearCalls() = writableDatabase.execSQL("DELETE FROM calls")

    companion object {
        private const val COLS = "id,peer,out,kind,body,media,meta,ts,status,reply,reactions,fwd"
        private const val CCOLS = "username,name,enc,sign,verified,about,avatarV,avatar,blocked,muted,archived,pinned,ephemeral"
    }
}
