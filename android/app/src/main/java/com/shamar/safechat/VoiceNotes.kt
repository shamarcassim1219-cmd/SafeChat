package com.shamar.safechat

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** records AAC voice notes (.m4a, small: ~4 KB per second) */
class VoiceRecorder(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    fun start(): Boolean = try {
        val f = File(ctx.cacheDir, "rec_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(24000)
        r.setAudioEncodingBitRate(32000)
        r.setOutputFile(f.path)
        r.prepare(); r.start()
        rec = r; file = f; startedAt = System.currentTimeMillis()
        true
    } catch (e: Exception) { cancel(); false }

    val elapsedMs get() = if (rec != null) System.currentTimeMillis() - startedAt else 0L

    /** returns the file and its length, or null if it was too short */
    fun stop(): Pair<File, Long>? {
        val r = rec ?: return null
        val dur = elapsedMs
        rec = null
        return try {
            r.stop(); r.release()
            val f = file!!
            if (dur < 700) { f.delete(); null } else f to dur
        } catch (e: Exception) { file?.delete(); null }
    }

    fun cancel() {
        runCatching { rec?.stop() }; runCatching { rec?.release() }
        rec = null; file?.delete(); file = null
    }
}

/** plays one voice note at a time */
object VoicePlayer {
    val playing = MutableStateFlow<String?>(null)
    val progress = MutableStateFlow(0f)
    private var mp: MediaPlayer? = null
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun toggle(id: String, path: String) {
        if (playing.value == id) { stop(); return }
        stop()
        try {
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                setDataSource(path); prepare(); start()
                setOnCompletionListener { stop() }
            }
            playing.value = id
            job = scope.launch {
                while (isActive) {
                    mp?.let { progress.value = it.currentPosition.toFloat() / it.duration.coerceAtLeast(1) }
                    delay(100)
                }
            }
        } catch (e: Exception) { stop() }
    }

    fun stop() {
        job?.cancel(); job = null
        runCatching { mp?.release() }; mp = null
        playing.value = null; progress.value = 0f
    }
}

fun durText(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }
