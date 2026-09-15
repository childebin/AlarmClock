package com.tanb.alarmclock.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.*

class AlarmSoundManager(private val context: Context) {
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null

    /** Written from the caller's thread and read by the fade-in coroutine, hence volatile. */
    @Volatile
    private var isPlaying = false
    private var fadeJob: Job? = null

    fun start(ringtoneUriStr: String = "", vibrate: Boolean = true, fadeIn: Boolean = true) {
        if (isPlaying) return
        isPlaying = true

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, "AlarmClock:AlarmWakeLock"
        ).apply { acquire(10 * 60 * 1000L) }

        if (vibrate) {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val timings = longArrayOf(0, 500, 500, 500, 500, 500, 500, 500, 500, 500)
            vibrator?.vibrate(VibrationEffect.createWaveform(timings, 0))
        }

        val uri = if (ringtoneUriStr.isNotEmpty()) Uri.parse(ringtoneUriStr)
        else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

        val started = startMediaPlayer(uri, fadeIn)
        if (!started && uri != fallbackUri) {
            startMediaPlayer(fallbackUri, fadeIn)
        }
    }

    /** Create and start a MediaPlayer, returning false (without crashing) on failure. */
    private fun startMediaPlayer(uri: Uri, fadeIn: Boolean): Boolean {
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setDataSource(context, uri)
            mp.prepare()
            mp.isLooping = true
            mediaPlayer = mp
            if (fadeIn) {
                mp.setVolume(0.1f, 0.1f)
                mp.start()
                fadeInVolume()
            } else {
                mp.setVolume(1.0f, 1.0f)
                mp.start()
            }
            true
        } catch (e: Exception) {
            // A half-configured MediaPlayer still holds a codec: release it before giving up.
            android.util.Log.e("AlarmSoundManager", "startMediaPlayer failed: $uri", e)
            try { mp.release() } catch (_: Exception) {}
            false
        }
    }

    /** Gradually increase volume from low to max over ~20 seconds */
    private fun fadeInVolume() {
        fadeJob?.cancel()
        fadeJob = CoroutineScope(Dispatchers.Default).launch {
            var vol = 0.1f
            while (vol < 1.0f && isPlaying) {
                delay(1000)
                vol = (vol + 0.05f).coerceAtMost(1.0f)
                try { mediaPlayer?.setVolume(vol, vol) } catch (_: Exception) {}
            }
        }
    }

    fun stop() {
        isPlaying = false
        fadeJob?.cancel()
        fadeJob = null

        mediaPlayer?.let {
            try { it.stop() } catch (_: Exception) {}
            try { it.release() } catch (_: Exception) {}
        }
        mediaPlayer = null

        vibrator?.cancel()
        vibrator = null

        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    companion object {
        /** Play a short preview of a ringtone */
        fun preview(context: Context, ringtoneUriStr: String) {
            val uri = if (ringtoneUriStr.isNotEmpty()) Uri.parse(ringtoneUriStr)
            else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            try {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(context, uri)
                    prepare()
                    setVolume(0.5f, 0.5f)
                    start()
                    setOnCompletionListener {
                        try { stop(); release() } catch (_: Exception) {}
                    }
                }
                // Stop after 3 seconds
                CoroutineScope(Dispatchers.Default).launch {
                    delay(3000)
                    try { if (mp.isPlaying) { mp.stop(); mp.release() } } catch (_: Exception) {}
                }
            } catch (_: Exception) {}
        }
    }
}
