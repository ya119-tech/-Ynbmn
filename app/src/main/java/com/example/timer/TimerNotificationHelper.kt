package com.example.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.calendar.formatCountdownMillis
import com.example.core.calendar.formatMinuteOfDay
import com.example.core.calendar.toPersianDigits
import com.example.data.local.BlockType
import com.example.data.local.StudyBlockEntity

object TimerNotificationHelper {
    const val CHANNEL_ONGOING = "plan_timer_ongoing"
    const val CHANNEL_FINISHED = "plan_timer_finished_v2"
    const val CHANNEL_SCHEDULE_ALARM = "plan_schedule_alarm_v2"

    const val NOTIFICATION_ID_ONGOING = 4001
    const val NOTIFICATION_ID_FINISHED_BASE = 4100
    const val NOTIFICATION_ID_START_ALARM_BASE = 4500

    const val EXTRA_COMPLETED_BLOCK_ID = "extra_completed_block_id"
    const val EXTRA_NEXT_BLOCK_ID = "extra_next_block_id"
    const val EXTRA_START_ALARM_BLOCK_ID = "extra_start_alarm_block_id"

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

            // Channel sound is muted so AlarmSoundManager plays the user's selected custom alarm sound dynamically.
            val finished = NotificationChannel(
                CHANNEL_FINISHED,
                "هشدار پایان باکس مطالعه",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "اعلان و صفحه تمام‌صفحه پایان باکس مطالعه یا استراحت"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 350, 200, 450, 200, 450)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
            }

            val scheduleAlarm = NotificationChannel(
                CHANNEL_SCHEDULE_ALARM,
                "آلارم زمان شروع فعالیت‌ها",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "هشدار سر ساعت برای شروع برنامه‌های روزانه"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 450, 220, 450, 220, 450)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
            }

            nm.createNotificationChannel(ongoing)
            nm.createNotificationChannel(finished)
            nm.createNotificationChannel(scheduleAlarm)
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

    fun showBlockStartAlarmNotification(
        context: Context,
        block: StudyBlockEntity,
        playSound: Boolean,
        alarmSoundUri: String?,
        vibrate: Boolean
    ) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val openAppIntent = PendingIntent.getActivity(
            context,
            ("open_start_" + block.id).hashCode(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_START_ALARM_BLOCK_ID, block.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val confirmStartIntent = PendingIntent.getBroadcast(
            context,
            ("confirm_start_" + block.id).hashCode(),
            Intent(context, TimerAlarmReceiver::class.java).apply {
                action = TimerAlarmReceiver.ACTION_CONFIRM_START_BLOCK
                putExtra(TimerAlarmReceiver.EXTRA_BLOCK_ID, block.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = PendingIntent.getBroadcast(
            context,
            ("snooze_start_" + block.id).hashCode(),
            Intent(context, TimerAlarmReceiver::class.java).apply {
                action = TimerAlarmReceiver.ACTION_SNOOZE_START_BLOCK
                putExtra(TimerAlarmReceiver.EXTRA_BLOCK_ID, block.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = PendingIntent.getBroadcast(
            context,
            ("dismiss_start_" + block.id).hashCode(),
            Intent(context, TimerAlarmReceiver::class.java).apply {
                action = TimerAlarmReceiver.ACTION_DISMISS_START_ALARM
                putExtra(TimerAlarmReceiver.EXTRA_BLOCK_ID, block.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val timeRange = "${formatMinuteOfDay(block.startMinuteOfDay)} تا ${formatMinuteOfDay(block.endMinuteOfDay)}"
        val title = if (block.type == BlockType.BREAK) {
            "⏰ وقت ${block.subjectName} ($timeRange)"
        } else {
            "⏰ الان وقت مطالعه «${block.subjectName}» است"
        }
        val body = if (block.type == BlockType.BREAK) {
            "زمان استراحت ${block.durationMinutes.toPersianDigits()} دقیقه‌ای فرا رسید. برای شروع تایمر تأیید کنید."
        } else {
            "مبحث: ${block.topicTitle} ($timeRange) • برای شنیدن آلارم و شروع تایمر روی «تأیید و شروع» بزنید."
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_SCHEDULE_ALARM)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setDeleteIntent(dismissIntent)
            .setContentIntent(openAppIntent)
            .addAction(0, "تأیید و شروع تایمر", confirmStartIntent)
            .addAction(0, "۵ دقیقه بعد", snoozeIntent)

        if (playSound) {
            AlarmSoundManager.playAlarm(
                context = context,
                customUriString = alarmSoundUri,
                looping = true,
                autoStopMs = AlarmSoundManager.DEFAULT_ALARM_DURATION_MS
            )
        }
        if (vibrate) {
            triggerCompletionVibration(context)
        }

        nm.notify(startAlarmNotifId(block.id), builder.build())
    }

    fun cancelStartAlarmNotification(context: Context, blockId: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(startAlarmNotifId(blockId))
    }

    fun showFinishedNotification(
        context: Context,
        block: StudyBlockEntity,
        nextBlock: StudyBlockEntity?,
        playSound: Boolean,
        alarmSoundUri: String?,
        vibrate: Boolean
    ) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val alarmActivityIntent = Intent(context, AlarmFinishedActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_COMPLETED_BLOCK_ID, block.id)
            if (nextBlock != null) {
                putExtra(EXTRA_NEXT_BLOCK_ID, nextBlock.id)
            }
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            ("finished_screen_" + block.id).hashCode(),
            alarmActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = PendingIntent.getBroadcast(
            context,
            ("dismiss_finish_" + block.id).hashCode(),
            Intent(context, TimerAlarmReceiver::class.java).apply {
                action = TimerAlarmReceiver.ACTION_DISMISS_FINISH_ALARM
                putExtra(TimerAlarmReceiver.EXTRA_BLOCK_ID, block.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (block.type == BlockType.BREAK) {
            "زمان استراحت به پایان رسید"
        } else {
            "زمان مطالعه به پایان رسید"
        }
        val baseBody = if (block.type == BlockType.BREAK) {
            "${block.subjectName} به پایان رسید."
        } else {
            "${block.subjectName} — ${block.topicTitle} (${block.durationMinutes.toPersianDigits()} دقیقه) به پایان رسید."
        }
        val body = if (nextBlock != null) {
            val nextLabel = if (nextBlock.type == BlockType.BREAK) {
                nextBlock.subjectName
            } else {
                "${nextBlock.subjectName} (${nextBlock.topicTitle})"
            }
            "$baseBody\nکار بعدی: $nextLabel (${formatMinuteOfDay(nextBlock.startMinuteOfDay)})"
        } else {
            "$baseBody\nآخرین باکس امروز به پایان رسید."
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_FINISHED)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setDeleteIntent(dismissIntent)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)

        if (nextBlock != null) {
            val nextPendingIntent = PendingIntent.getBroadcast(
                context,
                ("next_after_finish_" + block.id).hashCode(),
                Intent(context, TimerAlarmReceiver::class.java).apply {
                    action = TimerAlarmReceiver.ACTION_NEXT_AFTER_FINISH
                    putExtra(TimerAlarmReceiver.EXTRA_BLOCK_ID, block.id)
                    putExtra(TimerAlarmReceiver.EXTRA_NEXT_BLOCK_ID, nextBlock.id)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "کار بعدی", nextPendingIntent)
        } else {
            val finishDayPendingIntent = PendingIntent.getBroadcast(
                context,
                ("finish_day_" + block.id).hashCode(),
                Intent(context, TimerAlarmReceiver::class.java).apply {
                    action = TimerAlarmReceiver.ACTION_FINISH_DAY
                    putExtra(TimerAlarmReceiver.EXTRA_BLOCK_ID, block.id)
                    putExtra(TimerAlarmReceiver.EXTRA_DATE_ISO, block.dateIso)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "اتمام برنامه روز", finishDayPendingIntent)
        }

        if (playSound) {
            // Loop continuously until the user chooses «کار بعدی» or «اتمام برنامه روز».
            AlarmSoundManager.playAlarm(
                context = context,
                customUriString = alarmSoundUri,
                looping = true,
                autoStopMs = null
            )
        }
        if (vibrate) {
            triggerCompletionVibration(context)
        }

        nm.notify(finishedNotifId(block.id), builder.build())
    }

    fun cancelFinishedNotification(context: Context, blockId: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(finishedNotifId(blockId))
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

    private fun startAlarmNotifId(blockId: String): Int =
        NOTIFICATION_ID_START_ALARM_BASE + (blockId.hashCode() and 0x0FFF)

    private fun finishedNotifId(blockId: String): Int =
        NOTIFICATION_ID_FINISHED_BASE + (blockId.hashCode() and 0x0FFF)
}
