package com.example.timer

import android.content.Context
import com.example.data.local.BlockStatus
import com.example.data.local.PlanDatabase
import com.example.data.local.StudyBlockEntity
import com.example.data.preferences.SettingsDataStore
import com.example.domain.StudyRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class TimerCompletedEvent(
    val block: StudyBlockEntity
)

class TimerController(
    private val context: Context,
    private val database: PlanDatabase,
    private val settingsStore: SettingsDataStore,
    private val repository: StudyRepository
) {
    private val _completedEvents = MutableSharedFlow<TimerCompletedEvent>(extraBufferCapacity = 4)
    val completedEvents: SharedFlow<TimerCompletedEvent> = _completedEvents.asSharedFlow()

    suspend fun startTimer(blockId: String): Result<Long> {
        val result = repository.startTimerForBlock(blockId)
        result.onSuccess { endEpoch ->
            TimerAlarmScheduler.scheduleAlarm(context, blockId, endEpoch)
            StudyTimerService.startOrUpdate(context, blockId)
        }
        return result
    }

    suspend fun pauseTimer(blockId: String): Result<Long> {
        TimerAlarmScheduler.cancelAlarm(context, blockId)
        val result = repository.pauseTimerForBlock(blockId)
        result.onSuccess {
            StudyTimerService.startOrUpdate(context, blockId)
        }
        return result
    }

    suspend fun resumeTimer(blockId: String): Result<Long> {
        val result = repository.resumeTimerForBlock(blockId)
        result.onSuccess { endEpoch ->
            TimerAlarmScheduler.scheduleAlarm(context, blockId, endEpoch)
            StudyTimerService.startOrUpdate(context, blockId)
        }
        return result
    }

    suspend fun cancelTimer(blockId: String) {
        TimerAlarmScheduler.cancelAlarm(context, blockId)
        StudyTimerService.stop(context)
        repository.cancelTimerForBlock(blockId)
    }

    suspend fun completeNow(blockId: String) {
        TimerAlarmScheduler.cancelAlarm(context, blockId)
        StudyTimerService.stop(context)
        val completed = repository.markBlockCompleted(blockId)
        if (completed != null) {
            val settings = settingsStore.getSettingsOnce()
            TimerNotificationHelper.showFinishedNotification(
                context = context,
                block = completed,
                playSound = settings.soundEnabled,
                vibrate = settings.vibrationEnabled
            )
            _completedEvents.tryEmit(TimerCompletedEvent(completed))
        }
    }

    suspend fun handleTimerExpired(blockId: String) {
        val block = database.studyBlockDao().getBlockById(blockId) ?: return
        if (block.status == BlockStatus.COMPLETED || block.status == BlockStatus.CANCELLED) return
        if (block.pausedRemainingMillis != null) return // Paused timers do not auto-complete

        StudyTimerService.stop(context)
        val completed = repository.markBlockCompleted(blockId)
        if (completed != null) {
            val settings = settingsStore.getSettingsOnce()
            TimerNotificationHelper.showFinishedNotification(
                context = context,
                block = completed,
                playSound = settings.soundEnabled,
                vibrate = settings.vibrationEnabled
            )
            _completedEvents.tryEmit(TimerCompletedEvent(completed))
        }
    }

    suspend fun restoreAfterBootOrLaunch() {
        val timerState = settingsStore.getTimerStateOnce()
        val blockId = timerState.blockId ?: database.studyBlockDao().getActiveBlockOnce()?.id ?: return
        val block = database.studyBlockDao().getBlockById(blockId) ?: run {
            settingsStore.clearTimerState()
            return
        }
        if (block.status != BlockStatus.IN_PROGRESS) {
            settingsStore.clearTimerState()
            return
        }
        if (block.pausedRemainingMillis != null || timerState.isPaused) {
            // Keep paused state ready
            return
        }
        val endEpoch = block.actualEndEpochMillis ?: timerState.endEpochMillis ?: return
        val now = System.currentTimeMillis()
        if (endEpoch <= now) {
            handleTimerExpired(block.id)
        } else {
            TimerAlarmScheduler.scheduleAlarm(context, block.id, endEpoch)
            StudyTimerService.startOrUpdate(context, block.id)
        }
    }
}
