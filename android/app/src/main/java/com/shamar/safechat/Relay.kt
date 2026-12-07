package com.shamar.safechat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/**
 * Connection manager with automatic server switching ("smart VPN" for the app's own traffic).
 *  1. Measures every server in the list and connects to the fastest.
 *  2. Pings the live connection every 15 s. No answer in 8 s -> drop and pick again.
 *  3. Every ~60 s, if the current server is slow (> 600 ms) and another one is
 *     clearly faster, it switches to it.
 * All traffic is HTTPS/WSS on port 443 when the servers are set up as in the README,
 * so it looks like normal web traffic.
 */
class Relay(private val app: App) {

    data class Status(val online: Boolean, val server: String?, val rttMs: Long, val label: String)

    val status = MutableStateFlow(Status(false, null, -1, "Connecting…"))
    val latencies = MutableStateFlow<Map<String, Long>>(emptyMap())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var ws: WebSocket? = null
    @Volatile private var lastPingAt = 0L
    @Volatile private var lastPong = 0L
    private val rtts = ArrayDeque<Long>()

    @Synchronized fun start() {
        if (job?.isActive == true) return
        job = scope.launch { loop() }
    }

    /** reconnect now (e.g. server list changed) */
    @Synchronized fun restart() {
        job?.cancel(); job = null
        ws?.cancel(); ws = null
        start()
    }

    @Synchronized fun stop() {
        job?.cancel(); job = null
        ws?.cancel(); ws = null
        status.value = Status(false, null, -1, "Connecting…")
    }

    fun send(o: JSONObject): Boolean = ws?.send(o.toString()) ?: false

    /** pick the fastest server before login (no socket yet) */
    suspend fun ensureServer(): Boolean {
        if (status.value.server != null) return true
        // a slow first TLS handshake on mobile data can miss the probe timeout:
        // fall back to the last good / first server and let the real request decide
        val best = probeAll().filterValues { it >= 0 }.minByOrNull { it.value }?.key
            ?: app.prefs.lastServer ?: Config.SERVERS.first()
        app.prefs.lastServer = best
        return true
    }

    suspend fun probeAll(): Map<String, Long> {
        val list = Config.SERVERS
        val res = coroutineScope { list.map { s -> async { s to app.api.probe(s) } }.awaitAll().toMap() }
        latencies.value = res
        return res
    }

    private suspend fun loop() {
        var backoff = 1000L
        while (currentCoroutineContext().isActive) {
            val token = app.prefs.token ?: return
            val best = probeAll().filterValues { it >= 0 }.minByOrNull { it.value }?.key
            if (best == null) {
                status.value = Status(false, null, -1, "Waiting for network…")
                delay(backoff); backoff = (backoff * 2).coerceAtMost(30_000); continue
            }
            val started = System.currentTimeMillis()
            val reason = connectAndRun(best, token)
            status.value = Status(false, null, -1, "Reconnecting…")
            if (System.currentTimeMillis() - started > 30_000) backoff = 1000
            if (reason == "switch") continue
            delay(backoff); backoff = (backoff * 2).coerceAtMost(30_000)
        }
    }

    private fun host(base: String) = base.substringAfter("://").substringBefore('/')

    private fun avgRtt(): Long = synchronized(rtts) { if (rtts.isEmpty()) -1 else rtts.sum() / rtts.size }

    private suspend fun connectAndRun(base: String, token: String): String {
        val opened = CompletableDeferred<Boolean>()
        val closed = CompletableDeferred<String>()
        val url = base.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/ws"
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token").build()

        val sock = app.http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                ws = webSocket
                opened.complete(true)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val o = JSONObject(text)
                    if (o.optString("t") == "pong") onPong() else app.repo.onFrame(o)
                } catch (_: Exception) {}
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                if (code == 4001 || code == 4002) app.repo.onSignedOut() // logged in elsewhere / account deleted
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.complete("closed") }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                opened.complete(false); closed.complete("fail")
            }
        })

        if (withTimeoutOrNull(10_000) { opened.await() } != true) { sock.cancel(); ws = null; return "fail" }
        synchronized(rtts) { rtts.clear() }
        app.prefs.lastServer = base
        status.value = Status(true, base, -1, "")

        val monitor = scope.launch {
            var n = 0
            while (isActive) {
                val before = lastPong
                lastPingAt = System.currentTimeMillis()
                sock.send("""{"t":"ping"}""")
                delay(8_000)
                if (lastPong == before) { sock.cancel(); closed.complete("timeout"); break }
                delay(7_000)
                n++
                if (n % 4 == 0) {
                    val avg = avgRtt()
                    if (avg > 600) {
                        val alt = probeAll().filter { it.key != base && it.value >= 0 }.minByOrNull { it.value }
                        if (alt != null && alt.value < avg * 0.6) {
                            sock.close(1000, "switch"); closed.complete("switch"); break
                        }
                    }
                }
            }
        }
        try {
            return closed.await()
        } finally {
            monitor.cancel()
            if (ws === sock) ws = null
        }
    }

    private fun onPong() {
        val now = System.currentTimeMillis()
        val rtt = now - lastPingAt
        lastPong = now
        synchronized(rtts) { rtts.addLast(rtt); if (rtts.size > 5) rtts.removeFirst() }
        val s = status.value
        val avg = avgRtt()
        status.value = s.copy(rttMs = avg)
    }
}
