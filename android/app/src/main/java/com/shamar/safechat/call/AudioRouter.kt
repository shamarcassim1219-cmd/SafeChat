package com.shamar.safechat.call

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Makes a SafeChat call behave like a normal phone call:
 *  - sound comes from the earpiece (top speaker) for voice calls, loudspeaker for video
 *  - a Bluetooth / wired headset is used automatically when connected
 *  - the screen turns off when the phone is held to your ear (proximity sensor)
 *  - other audio (music, videos) pauses during the call
 *  - ringtone + vibration for incoming calls, ring-back tone for outgoing
 */
class AudioRouter(private val ctx: Context) {
    enum class Route { EARPIECE, SPEAKER, BLUETOOTH, WIRED }

    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var focus: AudioFocusRequest? = null
    private var proximity: PowerManager.WakeLock? = null
    private var ringtone: Ringtone? = null
    private var ringback: ToneGenerator? = null
    private var savedMode = AudioManager.MODE_NORMAL
    var route = Route.EARPIECE; private set

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    fun start(video: Boolean) {
        savedMode = am.mode
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).build()
            .also { am.requestAudioFocus(it) }
        setRoute(when {
            hasDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO) || hasBle() -> Route.BLUETOOTH
            hasDevice(AudioDeviceInfo.TYPE_WIRED_HEADSET) || hasDevice(AudioDeviceInfo.TYPE_USB_HEADSET) -> Route.WIRED
            video -> Route.SPEAKER
            else -> Route.EARPIECE
        })
    }

    fun stop() {
        stopRinging(); stopRingback(); proximityOff()
        if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else {
            @Suppress("DEPRECATION") am.isSpeakerphoneOn = false
            @Suppress("DEPRECATION") am.stopBluetoothSco()
        }
        focus?.let { am.abandonAudioFocusRequest(it) }; focus = null
        am.mode = savedMode
    }

    private fun hasDevice(type: Int) = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == type }
    private fun hasBle() = Build.VERSION.SDK_INT >= 31 && hasDevice(AudioDeviceInfo.TYPE_BLE_HEADSET)
    fun headsetConnected() = hasDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO) || hasBle() ||
        hasDevice(AudioDeviceInfo.TYPE_WIRED_HEADSET) || hasDevice(AudioDeviceInfo.TYPE_USB_HEADSET)

    @SuppressLint("MissingPermission")
    fun setRoute(r: Route) {
        route = r
        if (Build.VERSION.SDK_INT >= 31) {
            val want = when (r) {
                Route.SPEAKER -> listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                Route.EARPIECE -> listOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
                Route.BLUETOOTH -> listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
                Route.WIRED -> listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)
            }
            am.availableCommunicationDevices.firstOrNull { it.type in want }?.let { am.setCommunicationDevice(it) }
        } else {
            @Suppress("DEPRECATION")
            when (r) {
                Route.SPEAKER -> { am.stopBluetoothSco(); am.isBluetoothScoOn = false; am.isSpeakerphoneOn = true }
                Route.BLUETOOTH -> { am.isSpeakerphoneOn = false; am.startBluetoothSco(); am.isBluetoothScoOn = true }
                else -> { am.stopBluetoothSco(); am.isBluetoothScoOn = false; am.isSpeakerphoneOn = false }
            }
        }
        if (r == Route.EARPIECE) proximityOn() else proximityOff()
    }

    /** speaker button: speaker <-> earpiece (or headset when one is connected) */
    fun toggleSpeaker() {
        setRoute(if (route == Route.SPEAKER) {
            when {
                hasDevice(AudioDeviceInfo.TYPE_BLUETOOTH_SCO) || hasBle() -> Route.BLUETOOTH
                hasDevice(AudioDeviceInfo.TYPE_WIRED_HEADSET) || hasDevice(AudioDeviceInfo.TYPE_USB_HEADSET) -> Route.WIRED
                else -> Route.EARPIECE
            }
        } else Route.SPEAKER)
    }

    @SuppressLint("WakelockTimeout")
    private fun proximityOn() {
        if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
        if (proximity?.isHeld == true) return
        proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "safechat:proximity").also { it.acquire() }
    }

    private fun proximityOff() {
        proximity?.let { if (it.isHeld) it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
        proximity = null
    }

    // ---- ringing ----
    fun startRinging() {
        if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            ringtone = RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
                play()
            }
        }
        if (am.ringerMode != AudioManager.RINGER_MODE_SILENT) vibrator().vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 1000), 0))
    }

    fun stopRinging() {
        ringtone?.stop(); ringtone = null
        vibrator().cancel()
    }

    fun startRingback() {
        if (ringback == null) ringback = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70) }.getOrNull()
        ringback?.startTone(ToneGenerator.TONE_SUP_RINGTONE)
    }

    fun stopRingback() { ringback?.stopTone(); ringback?.release(); ringback = null }

    fun beepEnd() {
        runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 60).startTone(ToneGenerator.TONE_PROP_PROMPT, 300) }
    }

    private fun vibrator(): Vibrator = if (Build.VERSION.SDK_INT >= 31)
        (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
}
