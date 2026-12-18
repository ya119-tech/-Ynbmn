package com.example.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.example.PlanApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class TimerAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? PlanApplication ?: return
        val pendingResult = goAsync()
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Plan:TimerAlarmWake")
        wakeLock.acquire(15_000L)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val blockId = intent.getStringExtra(EXTRA_BLOCK_ID)
                when (intent.action) {
                    ACTION_TIMER_FINISHED -> {
                        if (!blockId.isNullOrBlank()) {
                            app.timerController.handleTimerExpired(blockId)
                        }
                    }
                    ACTION_NEXT_AFTER_FINISH -> {
                        val nextBlockId = intent.getStringExtra(EXTRA_NEXT_BLOCK_ID)
                        if (!blockId.isNullOrBlank() && !nextBlockId.isNullOrBlank()) {
                            app.timerController.chooseNextAfterCompletion(blockId, nextBlockId)
                        } else {
                            AlarmSoundManager.stop()
                        }
                    }
                    ACTION_FINISH_DAY -> {
                        val dateIso = intent.getStringExtra(EXTRA_DATE_ISO)
                        if (!blockId.isNullOrBlank() && !dateIso.isNullOrBlank()) {
                            app.timerController.finishDayAfterCompletion(blockId, dateIso)
                        } else {
                            AlarmSoundManager.stop()
                        }
                    }
                    ACTION_DISMISS_FINISH_ALARM -> {
                        if (!blockId.isNullOrBlank()) {
                            app.timerController.dismissFinishAlarm(blockId)
                        } else {
                            AlarmSoundManager.stop()
                        }
                    }
                    ACTION_BLOCK_START_DUE -> {
                        if (!blockId.isNullOrBlank()) {
                            app.timerController.handleScheduledBlockStartDue(blockId)
                        }
                    }
                    ACTION_CONFIRM_START_BLOCK -> {
                        if (!blockId.isNullOrBlank()) {
                            app.timerController.confirmAndStartBlockFromAlarm(blockId)
                        }
                    }
                    ACTION_SNOOZE_START_BLOCK -> {
                        if (!blockId.isNullOrBlank()) {
                            app.timerController.snoozeBlockStartAlarm(blockId, 5)
                        }
                    }
                    ACTION_DISMISS_START_ALARM -> {
                        if (!blockId.isNullOrBlank()) {
                            app.timerController.dismissStartAlarm(blockId)
                        } else {
                            AlarmSoundManager.stop()
                        }
                    }
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED -> {
                        app.timerController.restoreAfterBootOrLaunch()
                    }
                }
            } finally {
                if (wakeLock.isHeld) {
                    wakeLock.release()
                }
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_TIMER_FINISHED = "com.example.plan.ACTION_TIMER_FINISHED"
        const val ACTION_NEXT_AFTER_FINISH = "com.example.plan.ACTION_NEXT_AFTER_FINISH"
        const val ACTION_FINISH_DAY = "com.example.plan.ACTION_FINISH_DAY"
        const val ACTION_DISMISS_FINISH_ALARM = "com.example.plan.ACTION_DISMISS_FINISH_ALARM"

        const val ACTION_BLOCK_START_DUE = "com.example.plan.ACTION_BLOCK_START_DUE"
        const val ACTION_CONFIRM_START_BLOCK = "com.example.plan.ACTION_CONFIRM_START_BLOCK"
        const val ACTION_SNOOZE_START_BLOCK = "com.example.plan.ACTION_SNOOZE_START_BLOCK"
        const val ACTION_DISMISS_START_ALARM = "com.example.plan.ACTION_DISMISS_START_ALARM"

        const val EXTRA_BLOCK_ID = "extra_block_id"
        const val EXTRA_NEXT_BLOCK_ID = "extra_next_block_id"
        const val EXTRA_DATE_ISO = "extra_date_iso"
    }
}
