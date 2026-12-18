package com.example.timer

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AlarmSoundManager {
    const val DEFAULT_ALARM_DURATION_MS = 180_000L // 3 minutes

    private val lock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private var fallbackRingtone: Ringtone? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var autoStopRunnable: Runnable? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    fun resolveAlarmUri(context: Context, customUriString: String?): Uri? {
        if (!customUriString.isNullOrBlank()) {
            val parsed = runCatching { Uri.parse(customUriString) }.getOrNull()
            if (parsed != null) return parsed
        }
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
    }

    fun playAlarm(
        context: Context,
        customUriString: String?,
        looping: Boolean = true,
        autoStopMs: Long? = DEFAULT_ALARM_DURATION_MS
    ) {
        val primaryUri = resolveAlarmUri(context, customUriString) ?: return
        val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        synchronized(lock) {
            stopInternal()
            val started = tryStartMediaPlayer(context.applicationContext, primaryUri, looping)
                || (fallbackUri != null && fallbackUri != primaryUri && tryStartMediaPlayer(context.applicationContext, fallbackUri, looping))
            if (started) {
                _isPlaying.value = true
                if (autoStopMs != null && autoStopMs > 0L) {
                    val stopper = Runnable {
                        synchronized(lock) {
                            stopInternal()
                        }
                    }
                    autoStopRunnable = stopper
                    mainHandler.postDelayed(stopper, autoStopMs)
                }
            } else {
                // Final fallback via Ringtone API
                runCatching {
                    val ringtone = RingtoneManager.getRingtone(context.applicationContext, fallbackUri ?: primaryUri)
                    if (ringtone != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            ringtone.isLooping = looping
                        }
                        ringtone.play()
                        fallbackRingtone = ringtone
                        _isPlaying.value = true
                    }
                }
            }
        }
    }

    fun previewSound(context: Context, customUriString: String?) {
        playAlarm(
            context = context,
            customUriString = customUriString,
            looping = false,
            autoStopMs = 8_000L
        )
    }

    fun stop() {
        synchronized(lock) {
            stopInternal()
        }
    }

    private fun tryStartMediaPlayer(context: Context, uri: Uri, looping: Boolean): Boolean {
        return try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context, uri)
                isLooping = looping
                setOnCompletionListener {
                    if (!looping) {
                        synchronized(lock) {
                            stopInternal()
                        }
                    }
                }
                prepare()
                start()
            }
            mediaPlayer = player
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun stopInternal() {
        autoStopRunnable?.let { mainHandler.removeCallbacks(it) }
        autoStopRunnable = null
        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.release() }
        }
        mediaPlayer = null
        fallbackRingtone?.let { ringtone ->
            runCatching {
                if (ringtone.isPlaying) {
                    ringtone.stop()
                }
            }
        }
        fallbackRingtone = null
        _isPlaying.value = false
    }
}
