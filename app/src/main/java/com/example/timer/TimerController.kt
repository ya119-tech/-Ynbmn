package com.example.timer

import android.content.Context
import com.example.core.calendar.ClockHelper
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    private val completionMutex = Mutex()

    private val _completedEvents = MutableSharedFlow<TimerCompletedEvent>(extraBufferCapacity = 4)
    val completedEvents: SharedFlow<TimerCompletedEvent> = _completedEvents.asSharedFlow()

    private val _pendingStartAlarmBlock = MutableStateFlow<StudyBlockEntity?>(null)
    val pendingStartAlarmBlock: StateFlow<StudyBlockEntity?> = _pendingStartAlarmBlock.asStateFlow()

    private val _readyNextStudyBlock = MutableStateFlow<StudyBlockEntity?>(null)
    val readyNextStudyBlock: StateFlow<StudyBlockEntity?> = _readyNextStudyBlock.asStateFlow()

    suspend fun startTimer(blockId: String, nowMillis: Long = System.currentTimeMillis()): Result<Long> {
        AlarmSoundManager.stop()
        TimerNotificationHelper.cancelStartAlarmNotification(context, blockId)
        TimerAlarmScheduler.cancelBlockStartAlarm(context, blockId)

        val block = database.studyBlockDao().getBlockById(blockId)
        if (block != null) {
            settingsStore.markStartAlarmAcknowledged(SettingsDataStore.buildStartAlarmKey(block))
            settingsStore.reopenDay(block.dateIso)
        }
        if (_pendingStartAlarmBlock.value?.id == blockId) {
            _pendingStartAlarmBlock.value = null
            settingsStore.setPendingStartAlarm(null)
        }
        if (_readyNextStudyBlock.value?.id == blockId) {
            _readyNextStudyBlock.value = null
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
        completionMutex.withLock {
            AlarmSoundManager.stop()
            TimerAlarmScheduler.cancelAlarm(context, blockId)
            StudyTimerService.stop(context)
            val result = repository.markBlockCompletedWithStatus(blockId, nowMillis)
            if (result != null && result.newlyCompleted) {
                notifyCompletionAndFindNext(result.block, nowMillis)
            }
        }
    }

    suspend fun handleTimerExpired(blockId: String, nowMillis: Long = System.currentTimeMillis()) {
        completionMutex.withLock {
            val block = database.studyBlockDao().getBlockById(blockId) ?: return
            if (block.status == BlockStatus.COMPLETED || block.status == BlockStatus.CANCELLED) return
            if (block.pausedRemainingMillis != null) return // Paused timers do not auto-complete

            StudyTimerService.stop(context)
            val result = repository.markBlockCompletedWithStatus(blockId, nowMillis)
            if (result != null && result.newlyCompleted) {
                notifyCompletionAndFindNext(result.block, nowMillis)
            }
        }
    }

    private suspend fun notifyCompletionAndFindNext(
        completed: StudyBlockEntity,
        nowMillis: Long
    ) {
        val dayBlocks = database.studyBlockDao().getBlocksForDateOnce(completed.dateIso)
        val nextBlock = findNextPendingBlock(dayBlocks, completed)
        val settings = settingsStore.getSettingsOnce()
        settingsStore.setPendingFinishedBlockId(completed.id)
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

    /**
     * Stops alarm immediately upon choosing «کار بعدی» and automatically starts
     * the next block's timer (whether BREAK or STUDY).
     */
    suspend fun chooseNextAfterCompletion(
        completedBlockId: String,
        nextBlockId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): StudyBlockEntity? {
        AlarmSoundManager.stop()
        TimerNotificationHelper.cancelFinishedNotification(context, completedBlockId)
        settingsStore.setPendingFinishedBlockId(null)

        val nextBlock = database.studyBlockDao().getBlockById(nextBlockId) ?: return null
        _readyNextStudyBlock.value = null
        startTimer(nextBlock.id, nowMillis)
        return database.studyBlockDao().getBlockById(nextBlockId) ?: nextBlock
    }

    /**
     * Stops alarm immediately upon choosing «اتمام برنامه روز», closes the day cleanly,
     * and cancels any remaining alarms for that day.
     */
    suspend fun finishDayAfterCompletion(
        completedBlockId: String,
        dateIso: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        AlarmSoundManager.stop()
        TimerNotificationHelper.cancelFinishedNotification(context, completedBlockId)
        settingsStore.setPendingFinishedBlockId(null)
        _readyNextStudyBlock.value = null
        repository.completeDay(dateIso)
        syncScheduledStartAlarms(nowMillis)
    }

    suspend fun dismissFinishAlarm(completedBlockId: String) {
        AlarmSoundManager.stop()
        TimerNotificationHelper.cancelFinishedNotification(context, completedBlockId)
        settingsStore.setPendingFinishedBlockId(null)
    }

    fun clearReadyNextStudyBlock() {
        _readyNextStudyBlock.value = null
    }

    suspend fun syncScheduledStartAlarms(nowMillis: Long = System.currentTimeMillis()) {
        val settings = settingsStore.getSettingsOnce()
        val completedDays = settingsStore.getCompletedDayDatesOnce()
        val todayIso = ClockHelper.currentIsoDate(settings.clockSyncMode, nowMillis)
        val allFutureOrToday = database.studyBlockDao().getAllBlocksOnce()
            .filter { it.dateIso >= todayIso }
        allFutureOrToday.forEach { block ->
            if (block.dateIso in completedDays) {
                TimerAlarmScheduler.cancelBlockStartAlarm(context, block.id)
            }
        }
        val upcomingBlocks = allFutureOrToday.filter { it.dateIso !in completedDays }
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
        if (settingsStore.isDayCompleted(block.dateIso)) return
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
            if (pendingBlock != null &&
                pendingBlock.status == BlockStatus.NOT_STARTED &&
                !settingsStore.isDayCompleted(pendingBlock.dateIso)
            ) {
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
        if (settingsStore.isDayCompleted(todayIso)) return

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
        if (block.status == BlockStatus.NOT_STARTED && !settingsStore.isDayCompleted(block.dateIso)) {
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
        /**
         * Finds the next pending block in the same day, strictly ignoring empty time gaps
         * between blocks. Returns null ONLY when no pending blocks remain in that day.
         */
        fun findNextPendingBlock(
            dayBlocks: List<StudyBlockEntity>,
            completed: StudyBlockEntity
        ): StudyBlockEntity? {
            val pending = dayBlocks
                .filter { it.id != completed.id && it.status == BlockStatus.NOT_STARTED }
                .sortedWith(compareBy({ it.startMinuteOfDay }, { it.sortOrder }))
            return pending.firstOrNull {
                it.startMinuteOfDay >= completed.endMinuteOfDay || it.sortOrder > completed.sortOrder
            } ?: pending.firstOrNull()
        }
    }
}
