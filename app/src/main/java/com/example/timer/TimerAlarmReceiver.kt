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
        wakeLock.acquire(10_000L)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_TIMER_FINISHED -> {
                        val blockId = intent.getStringExtra(EXTRA_BLOCK_ID)
                        if (!blockId.isNullOrBlank()) {
                            app.timerController.handleTimerExpired(blockId)
                        }
                    }
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED -> {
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
        const val EXTRA_BLOCK_ID = "extra_block_id"
    }
}
