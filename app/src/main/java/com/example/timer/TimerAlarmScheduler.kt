package com.example.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.MainActivity
import com.example.core.calendar.ClockHelper
import com.example.core.calendar.ClockSyncMode
import com.example.data.local.BlockStatus
import com.example.data.local.StudyBlockEntity

object TimerAlarmScheduler {

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarmManager.canScheduleExactAlarms()
    }

    fun scheduleAlarm(context: Context, blockId: String, triggerAtMillis: Long) {
        val pendingIntent = buildFinishPendingIntent(context, blockId)
        scheduleExactOrAlarmClock(context, triggerAtMillis, pendingIntent)
    }

    fun cancelAlarm(context: Context, blockId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(buildFinishPendingIntent(context, blockId))
    }

    fun scheduleBlockStartAlarm(context: Context, blockId: String, triggerAtMillis: Long) {
        val pendingIntent = buildStartAlarmPendingIntent(context, blockId)
        scheduleExactOrAlarmClock(context, triggerAtMillis, pendingIntent)
    }

    fun cancelBlockStartAlarm(context: Context, blockId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(buildStartAlarmPendingIntent(context, blockId))
    }

    /**
     * Syncs AlarmManager start alarms with all upcoming NOT_STARTED blocks according to the
     * selected wall-clock timezone (Device Clock or Asia/Tehran).
     */
    fun syncScheduledStartAlarms(
        context: Context,
        blocks: List<StudyBlockEntity>,
        clockSyncMode: ClockSyncMode,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        blocks.forEach { block ->
            if (block.status != BlockStatus.NOT_STARTED) {
                cancelBlockStartAlarm(context, block.id)
            } else {
                val triggerAt = ClockHelper.toEpochMillis(block.dateIso, block.startMinuteOfDay, clockSyncMode)
                if (triggerAt > nowMillis + 1_000L) {
                    scheduleBlockStartAlarm(context, block.id, triggerAt)
                } else {
                    cancelBlockStartAlarm(context, block.id)
                }
            }
        }
    }

    private fun scheduleExactOrAlarmClock(
        context: Context,
        triggerAtMillis: Long,
        operation: PendingIntent
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (canScheduleExactAlarms(context)) {
            try {
                val showIntent = PendingIntent.getActivity(
                    context,
                    9001,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent),
                    operation
                )
                return
            } catch (_: SecurityException) {
                // Fallback below
            } catch (_: Throwable) {
                // Fallback to setExactAndAllowWhileIdle below
            }
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    operation
                )
                return
            } catch (_: SecurityException) {
                // Fallback below
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtMillis,
            operation
        )
    }

    private fun buildFinishPendingIntent(context: Context, blockId: String): PendingIntent {
        val intent = Intent(context, TimerAlarmReceiver::class.java).apply {
            action = TimerAlarmReceiver.ACTION_TIMER_FINISHED
            putExtra(TimerAlarmReceiver.EXTRA_BLOCK_ID, blockId)
        }
        return PendingIntent.getBroadcast(
            context,
            ("finish_$blockId").hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildStartAlarmPendingIntent(context: Context, blockId: String): PendingIntent {
        val intent = Intent(context, TimerAlarmReceiver::class.java).apply {
            action = TimerAlarmReceiver.ACTION_BLOCK_START_DUE
            putExtra(TimerAlarmReceiver.EXTRA_BLOCK_ID, blockId)
        }
        return PendingIntent.getBroadcast(
            context,
            ("start_$blockId").hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
