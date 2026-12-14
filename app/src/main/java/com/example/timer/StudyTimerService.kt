package com.example.timer

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.PlanApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class StudyTimerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext as? PlanApplication ?: return START_NOT_STICKY
        val action = intent?.action
        val blockId = intent?.getStringExtra(EXTRA_BLOCK_ID)

        when (action) {
            ACTION_START_OR_UPDATE -> {
                if (!blockId.isNullOrBlank()) {
                    serviceScope.launch {
                        val block = app.database.studyBlockDao().getBlockById(blockId)
                        if (block == null) {
                            stopForegroundAndSelf()
                            return@launch
                        }
                        val notif = TimerNotificationHelper.buildOngoingNotification(
                            context = this@StudyTimerService,
                            block = block,
                            endEpochMillis = block.actualEndEpochMillis,
                            pausedRemainingMillis = block.pausedRemainingMillis
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            startForeground(
                                TimerNotificationHelper.NOTIFICATION_ID_ONGOING,
                                notif,
                                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                            )
                        } else {
                            startForeground(TimerNotificationHelper.NOTIFICATION_ID_ONGOING, notif)
                        }
                    }
                }
            }
            ACTION_PAUSE -> {
                if (!blockId.isNullOrBlank()) {
                    serviceScope.launch {
                        app.timerController.pauseTimer(blockId)
                    }
                }
            }
            ACTION_RESUME -> {
                if (!blockId.isNullOrBlank()) {
                    serviceScope.launch {
                        app.timerController.resumeTimer(blockId)
                    }
                }
            }
            ACTION_CANCEL -> {
                if (!blockId.isNullOrBlank()) {
                    serviceScope.launch {
                        app.timerController.cancelTimer(blockId)
                    }
                }
            }
            ACTION_STOP -> {
                stopForegroundAndSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun stopForegroundAndSelf() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        const val ACTION_START_OR_UPDATE = "com.example.plan.TIMER_START_OR_UPDATE"
        const val ACTION_PAUSE = "com.example.plan.TIMER_PAUSE"
        const val ACTION_RESUME = "com.example.plan.TIMER_RESUME"
        const val ACTION_CANCEL = "com.example.plan.TIMER_CANCEL"
        const val ACTION_STOP = "com.example.plan.TIMER_STOP"
        const val EXTRA_BLOCK_ID = "extra_block_id"

        fun startOrUpdate(context: Context, blockId: String) {
            val intent = Intent(context, StudyTimerService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_BLOCK_ID, blockId)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // On some background restrictions, AlarmManager still preserves exact completion
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, StudyTimerService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
