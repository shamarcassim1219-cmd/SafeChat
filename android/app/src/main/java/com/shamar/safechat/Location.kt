package com.shamar.safechat

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** current position from the phone's GPS / network (no Google services needed) */
object Locate {
    fun allowed(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun current(ctx: Context): Location? {
        if (!allowed(ctx)) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 60_000) return last
        val fresh = withTimeoutOrNull(12_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val p = providers.firstOrNull { it != LocationManager.PASSIVE_PROVIDER } ?: return@suspendCancellableCoroutine cont.resume(null)
                if (Build.VERSION.SDK_INT >= 30) {
                    val cancel = android.os.CancellationSignal()
                    cont.invokeOnCancellation { cancel.cancel() }
                    lm.getCurrentLocation(p, cancel, ContextCompat.getMainExecutor(ctx)) { if (cont.isActive) cont.resume(it) }
                } else {
                    val l = object : android.location.LocationListener {
                        override fun onLocationChanged(loc: Location) { lm.removeUpdates(this); if (cont.isActive) cont.resume(loc) }
                        @Deprecated("old api") override fun onStatusChanged(p0: String?, p1: Int, p2: android.os.Bundle?) {}
                        override fun onProviderEnabled(p0: String) {}
                        override fun onProviderDisabled(p0: String) {}
                    }
                    cont.invokeOnCancellation { lm.removeUpdates(l) }
                    @Suppress("DEPRECATION") lm.requestSingleUpdate(p, l, android.os.Looper.getMainLooper())
                }
            }
        }
        return fresh ?: last
    }
}

/** keeps sending your position to the chats you shared live location with, until the time runs out */
class LiveLocationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val n = NotificationCompat.Builder(this, Notifier.CH_CONN)
                .setSmallIcon(R.drawable.ic_stat).setContentTitle("Sharing live location").setOngoing(true)
                .setContentIntent(App.get().notifier.openIntent(null)).build()
            ServiceCompat.startForeground(this, 7, n, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        if (loop == null) loop = scope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                active.entries.removeIf { it.value.second <= now }
                if (active.isEmpty()) break
                Locate.current(this@LiveLocationService)?.let { loc ->
                    for ((id, v) in active) App.get().repo.liveUpdate(id, v.first, loc.latitude, loc.longitude)
                }
                delay(30_000)
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { loop?.cancel(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        /** message id -> (peer, until) */
        val active = ConcurrentHashMap<String, Pair<String, Long>>()

        fun start(ctx: Context, id: String, peer: String, until: Long) {
            active[id] = peer to until
            try { ContextCompat.startForegroundService(ctx, Intent(ctx, LiveLocationService::class.java)) } catch (_: Exception) { }
        }

        fun stop(ctx: Context, id: String) {
            active.remove(id)
            if (active.isEmpty()) ctx.stopService(Intent(ctx, LiveLocationService::class.java))
        }
    }
}
