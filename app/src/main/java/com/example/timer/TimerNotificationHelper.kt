package com.example.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.calendar.formatCountdownMillis
import com.example.data.local.BlockType
import com.example.data.local.StudyBlockEntity

object TimerNotificationHelper {
    const val CHANNEL_ONGOING = "plan_timer_ongoing"
    const val CHANNEL_FINISHED = "plan_timer_finished"

    const val NOTIFICATION_ID_ONGOING = 4001
    const val NOTIFICATION_ID_FINISHED_BASE = 4100

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val ongoing = NotificationChannel(
                CHANNEL_ONGOING,
                "تایمر فعال مطالعه",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "نمایش زمان باقی‌مانده فعالیت در حال انجام"
                setShowBadge(false)
            }

            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            val finished = NotificationChannel(
                CHANNEL_FINISHED,
                "هشدار پایان فعالیت",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "اعلان و زنگ پایان مطالعه یا استراحت"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 350, 200, 450, 200, 450)
                setSound(
                    soundUri,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }

            nm.createNotificationChannel(ongoing)
            nm.createNotificationChannel(finished)
        }
    }

    fun buildOngoingNotification(
        context: Context,
        block: StudyBlockEntity,
        endEpochMillis: Long?,
        pausedRemainingMillis: Long?
    ): Notification {
        ensureChannels(context)
        val openAppIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isPaused = pausedRemainingMillis != null || endEpochMillis == null
        val toggleActionIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, StudyTimerService::class.java).apply {
                action = if (isPaused) StudyTimerService.ACTION_RESUME else StudyTimerService.ACTION_PAUSE
                putExtra(StudyTimerService.EXTRA_BLOCK_ID, block.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = PendingIntent.getService(
            context,
            2,
            Intent(context, StudyTimerService::class.java).apply {
                action = StudyTimerService.ACTION_CANCEL
                putExtra(StudyTimerService.EXTRA_BLOCK_ID, block.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (block.type == BlockType.BREAK) {
            "در حال ${block.subjectName}"
        } else {
            "مطالعه ${block.subjectName}"
        }
        val contentText = if (isPaused) {
            "متوقف‌شده • باقی‌مانده: ${formatCountdownMillis(pausedRemainingMillis ?: 0L)}"
        } else {
            block.topicTitle.ifBlank { "در حال اجرا" }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                if (isPaused) "ادامه" else "توقف موقت",
                toggleActionIntent
            )
            .addAction(0, "لغو", cancelIntent)

        if (!isPaused && endEpochMillis != null) {
            builder.setWhen(endEpochMillis)
            builder.setShowWhen(true)
            builder.setUsesChronometer(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                builder.setChronometerCountDown(true)
            }
        } else {
            builder.setShowWhen(false)
        }

        return builder.build()
    }

    fun showFinishedNotification(
        context: Context,
        block: StudyBlockEntity,
        playSound: Boolean,
        vibrate: Boolean
    ) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val openAppIntent = PendingIntent.getActivity(
            context,
            block.id.hashCode(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_COMPLETED_BLOCK_ID, block.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (block.type == BlockType.BREAK) {
            "پایان ${block.subjectName}"
        } else {
            "باکس مطالعه تکمیل شد!"
        }
        val body = if (block.type == BlockType.BREAK) {
            "زمان استراحت به پایان رسید. آماده ادامه مطالعه هستی!"
        } else {
            "${block.subjectName} — ${block.topicTitle} در آرشیو و سیستم مرور هوشمند ثبت شد."
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_FINISHED)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)

        if (playSound) {
            playCompletionTone(context)
        }
        if (vibrate) {
            triggerCompletionVibration(context)
        }

        val notifId = NOTIFICATION_ID_FINISHED_BASE + (block.id.hashCode() and 0x0FFF)
        nm.notify(notifId, builder.build())
    }

    fun playCompletionTone(context: Context) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val ringtone = RingtoneManager.getRingtone(context, uri)
            if (ringtone != null) {
                ringtone.play()
            }
        } catch (_: Exception) {
            // Fallback silently if device restricts ringtone playback
        }
    }

    fun triggerCompletionVibration(context: Context) {
        try {
            val pattern = longArrayOf(0, 320, 180, 420, 180, 420)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(pattern, -1)
                }
            }
        } catch (_: Exception) {
        }
    }

    const val EXTRA_COMPLETED_BLOCK_ID = "extra_completed_block_id"
}
