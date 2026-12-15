package com.example.timer

import android.content.Context
import com.example.core.calendar.ClockHelper
import com.example.data.local.BlockStatus
import com.example.data.local.PlanDatabase
import com.example.data.local.StudyBlockEntity
import com.example.data.preferences.SettingsDataStore
import com.example.domain.StudyRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class TimerCompletedEvent(
    val block: StudyBlockEntity,
    val nextBlock: StudyBlockEntity? = null
)

class TimerController(
    private val context: Context,
    private val database: PlanDatabase,
    private val settingsStore: SettingsDataStore,
    private val repository: StudyRepository
) {
    private val _completedEvents = MutableSharedFlow<TimerCompletedEvent>(extraBufferCapacity = 4)
    val completedEvents: SharedFlow<TimerCompletedEvent> = _completedEvents.asSharedFlow()

    private val _pendingStartAlarmBlock = MutableStateFlow<StudyBlockEntity?>(null)
    val pendingStartAlarmBlock: StateFlow<StudyBlockEntity?> = _pendingStartAlarmBlock.asStateFlow()

    suspend fun startTimer(blockId: String, nowMillis: Long = System.currentTimeMillis()): Result<Long> {
        AlarmSoundManager.stop()
        TimerNotificationHelper.cancelStartAlarmNotification(context, blockId)
        TimerAlarmScheduler.cancelBlockStartAlarm(context, blockId)

        val block = database.studyBlockDao().getBlockById(blockId)
        if (block != null) {
            settingsStore.markStartAlarmAcknowledged(SettingsDataStore.buildStartAlarmKey(block))
        }
        if (_pendingStartAlarmBlock.value?.id == blockId) {
            _pendingStartAlarmBlock.value = null
            settingsStore.setPendingStartAlarm(null)
        }

        val result = repository.startTimerForBlock(blockId, nowMillis)
        result.onSuccess { endEpoch ->
            TimerAlarmScheduler.scheduleAlarm(context, blockId, endEpoch)
            StudyTimerService.startOrUpdate(context, blockId)
            syncScheduledStartAlarms(nowMillis)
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
        AlarmSoundManager.stop()
        TimerAlarmScheduler.cancelAlarm(context, blockId)
        StudyTimerService.stop(context)
        repository.cancelTimerForBlock(blockId)
        syncScheduledStartAlarms()
    }

    suspend fun completeNow(blockId: String, nowMillis: Long = System.currentTimeMillis()) {
        AlarmSoundManager.stop()
        TimerAlarmScheduler.cancelAlarm(context, blockId)
        StudyTimerService.stop(context)
        val completed = repository.markBlockCompleted(blockId, nowMillis)
        if (completed != null) {
            notifyCompletionAndFindNext(completed, nowMillis)
        }
    }

    suspend fun handleTimerExpired(blockId: String, nowMillis: Long = System.currentTimeMillis()) {
        val block = database.studyBlockDao().getBlockById(blockId) ?: return
        if (block.status == BlockStatus.COMPLETED || block.status == BlockStatus.CANCELLED) return
        if (block.pausedRemainingMillis != null) return // Paused timers do not auto-complete

        StudyTimerService.stop(context)
        val completed = repository.markBlockCompleted(blockId, nowMillis)
        if (completed != null) {
            notifyCompletionAndFindNext(completed, nowMillis)
        }
    }

    private suspend fun notifyCompletionAndFindNext(
        completed: StudyBlockEntity,
        nowMillis: Long
    ) {
        val dayBlocks = database.studyBlockDao().getBlocksForDateOnce(completed.dateIso)
        val nextBlock = findNextPendingBlock(dayBlocks, completed)
        val settings = settingsStore.getSettingsOnce()
        TimerNotificationHelper.showFinishedNotification(
            context = context,
            block = completed,
            nextBlock = nextBlock,
            playSound = settings.soundEnabled,
            alarmSoundUri = settings.alarmSoundUri,
            vibrate = settings.vibrationEnabled
        )
        _completedEvents.tryEmit(TimerCompletedEvent(block = completed, nextBlock = nextBlock))
        syncScheduledStartAlarms(nowMillis)
    }

    suspend fun syncScheduledStartAlarms(nowMillis: Long = System.currentTimeMillis()) {
        val settings = settingsStore.getSettingsOnce()
        val todayIso = ClockHelper.currentIsoDate(settings.clockSyncMode, nowMillis)
        val upcomingBlocks = database.studyBlockDao().getAllBlocksOnce()
            .filter { it.dateIso >= todayIso }
        TimerAlarmScheduler.syncScheduledStartAlarms(
            context = context,
            blocks = upcomingBlocks,
            clockSyncMode = settings.clockSyncMode,
            nowMillis = nowMillis
        )
    }

    suspend fun handleScheduledBlockStartDue(blockId: String, nowMillis: Long = System.currentTimeMillis()) {
        val block = database.studyBlockDao().getBlockById(blockId) ?: return
        if (block.status != BlockStatus.NOT_STARTED) return
        // Do not overwrite an already running timer; user will be prompted for next activity on completion
        val activeBlock = database.studyBlockDao().getActiveBlockOnce()
        if (activeBlock != null) return

        val key = SettingsDataStore.buildStartAlarmKey(block)
        settingsStore.markStartAlarmAcknowledged(key)
        settingsStore.setPendingStartAlarm(block.id, nowMillis)
        _pendingStartAlarmBlock.value = block

        val settings = settingsStore.getSettingsOnce()
        TimerNotificationHelper.showBlockStartAlarmNotification(
            context = context,
            block = block,
            playSound = settings.soundEnabled,
            alarmSoundUri = settings.alarmSoundUri,
            vibrate = settings.vibrationEnabled
        )
    }

    suspend fun checkDueStartAlarms(nowMillis: Long = System.currentTimeMillis()) {
        val persistedPendingId = settingsStore.getPendingStartAlarmBlockId()
        if (!persistedPendingId.isNullOrBlank() && _pendingStartAlarmBlock.value == null) {
            val pendingBlock = database.studyBlockDao().getBlockById(persistedPendingId)
            if (pendingBlock != null && pendingBlock.status == BlockStatus.NOT_STARTED) {
                _pendingStartAlarmBlock.value = pendingBlock
                return
            } else {
                settingsStore.setPendingStartAlarm(null)
            }
        }

        if (_pendingStartAlarmBlock.value != null) return
        if (database.studyBlockDao().getActiveBlockOnce() != null) return

        val settings = settingsStore.getSettingsOnce()
        val todayIso = ClockHelper.currentIsoDate(settings.clockSyncMode, nowMillis)
        val todayBlocks = database.studyBlockDao().getBlocksForDateOnce(todayIso)
            .filter { it.status == BlockStatus.NOT_STARTED }
            .sortedWith(compareBy({ it.startMinuteOfDay }, { it.sortOrder }))

        for (block in todayBlocks) {
            val triggerAt = ClockHelper.toEpochMillis(block.dateIso, block.startMinuteOfDay, settings.clockSyncMode)
            val elapsedSinceStart = nowMillis - triggerAt
            if (elapsedSinceStart in 0L..(15 * 60_000L)) {
                val key = SettingsDataStore.buildStartAlarmKey(block)
                if (!settingsStore.isStartAlarmAcknowledged(key)) {
                    handleScheduledBlockStartDue(block.id, nowMillis)
                    break
                }
            }
        }
    }

    suspend fun openStartAlarmPromptIfWaiting(blockId: String) {
        val block = database.studyBlockDao().getBlockById(blockId) ?: return
        if (block.status == BlockStatus.NOT_STARTED) {
            _pendingStartAlarmBlock.value = block
            settingsStore.setPendingStartAlarm(block.id)
        }
    }

    suspend fun confirmAndStartBlockFromAlarm(blockId: String, nowMillis: Long = System.currentTimeMillis()): Result<Long> {
        AlarmSoundManager.stop()
        TimerNotificationHelper.cancelStartAlarmNotification(context, blockId)
        val block = database.studyBlockDao().getBlockById(blockId)
        if (block != null) {
            settingsStore.markStartAlarmAcknowledged(SettingsDataStore.buildStartAlarmKey(block))
        }
        settingsStore.setPendingStartAlarm(null)
        _pendingStartAlarmBlock.value = null
        return startTimer(blockId, nowMillis)
    }

    suspend fun snoozeBlockStartAlarm(blockId: String, snoozeMinutes: Int = 5, nowMillis: Long = System.currentTimeMillis()) {
        AlarmSoundManager.stop()
        TimerNotificationHelper.cancelStartAlarmNotification(context, blockId)
        val block = database.studyBlockDao().getBlockById(blockId)
        if (block != null) {
            settingsStore.markStartAlarmAcknowledged(SettingsDataStore.buildStartAlarmKey(block))
        }
        settingsStore.setPendingStartAlarm(null)
        _pendingStartAlarmBlock.value = null
        TimerAlarmScheduler.scheduleBlockStartAlarm(context, blockId, nowMillis + snoozeMinutes * 60_000L)
    }

    suspend fun dismissStartAlarm(blockId: String) {
        AlarmSoundManager.stop()
        TimerNotificationHelper.cancelStartAlarmNotification(context, blockId)
        val block = database.studyBlockDao().getBlockById(blockId)
        if (block != null) {
            settingsStore.markStartAlarmAcknowledged(SettingsDataStore.buildStartAlarmKey(block))
        }
        settingsStore.setPendingStartAlarm(null)
        if (_pendingStartAlarmBlock.value?.id == blockId) {
            _pendingStartAlarmBlock.value = null
        }
    }

    fun stopAlarmSound() {
        AlarmSoundManager.stop()
    }

    suspend fun restoreAfterBootOrLaunch(nowMillis: Long = System.currentTimeMillis()) {
        syncScheduledStartAlarms(nowMillis)
        checkDueStartAlarms(nowMillis)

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
            return
        }
        val endEpoch = block.actualEndEpochMillis ?: timerState.endEpochMillis ?: return
        if (endEpoch <= nowMillis) {
            handleTimerExpired(block.id, nowMillis)
        } else {
            TimerAlarmScheduler.scheduleAlarm(context, block.id, endEpoch)
            StudyTimerService.startOrUpdate(context, block.id)
        }
    }

    companion object {
        fun findNextPendingBlock(
            dayBlocks: List<StudyBlockEntity>,
            completed: StudyBlockEntity
        ): StudyBlockEntity? {
            val pending = dayBlocks
                .filter { it.id != completed.id && it.status == BlockStatus.NOT_STARTED }
                .sortedWith(compareBy({ it.sortOrder }, { it.startMinuteOfDay }))
            return pending.firstOrNull {
                it.sortOrder > completed.sortOrder || it.startMinuteOfDay >= completed.endMinuteOfDay
            } ?: pending.firstOrNull()
        }
    }
}
