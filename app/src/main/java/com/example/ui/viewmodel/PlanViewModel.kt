package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.calendar.ClockHelper
import com.example.core.calendar.ClockSyncMode
import com.example.core.calendar.JalaliDate
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.StudiedTopicLogEntity
import com.example.data.local.StudyBlockEntity
import com.example.data.local.StudyTopicEntity
import com.example.data.local.SubjectEntity
import com.example.data.preferences.PersistedTimerState
import com.example.data.preferences.UserSettings
import com.example.domain.StudyRepository
import com.example.timer.TimerCompletedEvent
import com.example.timer.TimerController
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ActiveTimerUiState(
    val block: StudyBlockEntity,
    val remainingMillis: Long,
    val totalMillis: Long,
    val isPaused: Boolean
)

class PlanViewModel(
    private val repository: StudyRepository,
    private val timerController: TimerController
) : ViewModel() {

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages = _snackbarMessages.asSharedFlow()

    private val _completedEvent = MutableStateFlow<TimerCompletedEvent?>(null)
    val completedEvent: StateFlow<TimerCompletedEvent?> = _completedEvent.asStateFlow()

    val pendingStartAlarmBlock: StateFlow<StudyBlockEntity?> = timerController.pendingStartAlarmBlock
    val readyNextStudyBlock: StateFlow<StudyBlockEntity?> = timerController.readyNextStudyBlock

    private val _selectedHomeDateIso = MutableStateFlow(JalaliDate.todayIso())
    val selectedHomeDateIso: StateFlow<String> = _selectedHomeDateIso.asStateFlow()

    private val _selectedWeekAnchorIso = MutableStateFlow(JalaliDate.todayIso())
    val selectedWeekAnchorIso: StateFlow<String> = _selectedWeekAnchorIso.asStateFlow()

    private val _selectedWeekDayIso = MutableStateFlow(JalaliDate.todayIso())
    val selectedWeekDayIso: StateFlow<String> = _selectedWeekDayIso.asStateFlow()

    val settings: StateFlow<UserSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val completedDayDates: StateFlow<Set<String>> = repository.completedDayDatesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val subjects: StateFlow<List<SubjectEntity>> = repository.observeSubjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTopics: StateFlow<List<StudyTopicEntity>> = repository.observeAllTopics()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val homeBlocks: StateFlow<List<StudyBlockEntity>> = _selectedHomeDateIso
        .flatMapLatest { dateIso -> repository.observeBlocksForDate(dateIso) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeBlock: StateFlow<StudyBlockEntity?> = repository.observeActiveBlock()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allBlocks: StateFlow<List<StudyBlockEntity>> = repository.observeAllBlocks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTopicLogs: StateFlow<List<StudiedTopicLogEntity>> = repository.observeAllLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val todayTopicLogs: StateFlow<List<StudiedTopicLogEntity>> =
        repository.observeLogsForDate(JalaliDate.todayIso())
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allReviews: StateFlow<List<ReviewScheduleEntity>> = repository.observeAllReviews()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val clockTickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(250L)
        }
    }

    val currentClockLabel: StateFlow<String> = combine(
        settings,
        clockTickerFlow
    ) { userSettings, nowMillis ->
        ClockHelper.formatCurrentClock(userSettings.clockSyncMode, nowMillis, includeSeconds = false)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ClockHelper.formatCurrentClock(ClockSyncMode.DEVICE)
    )

    val activeTimerState: StateFlow<ActiveTimerUiState?> = combine(
        activeBlock,
        repository.timerStateFlow,
        clockTickerFlow
    ) { block, persisted, nowMillis ->
        computeTimerUiState(block, persisted, nowMillis)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        viewModelScope.launch {
            timerController.completedEvents.collect { event ->
                _completedEvent.value = event
            }
        }
        viewModelScope.launch {
            timerController.syncScheduledStartAlarms()
            while (true) {
                timerController.checkDueStartAlarms(System.currentTimeMillis())
                delay(2_000L)
            }
        }
    }

    private fun computeTimerUiState(
        block: StudyBlockEntity?,
        persisted: PersistedTimerState,
        nowMillis: Long
    ): ActiveTimerUiState? {
        if (block == null || block.status != BlockStatus.IN_PROGRESS) return null
        val totalMillis = (block.durationMinutes * 60_000L).coerceAtLeast(1000L)
        val pausedRem = block.pausedRemainingMillis ?: if (persisted.isPaused && persisted.blockId == block.id) persisted.pausedRemainingMillis else null
        if (pausedRem != null) {
            return ActiveTimerUiState(
                block = block,
                remainingMillis = pausedRem.coerceAtLeast(0L),
                totalMillis = totalMillis,
                isPaused = true
            )
        }
        val endEpoch = block.actualEndEpochMillis ?: if (persisted.blockId == block.id) persisted.endEpochMillis else null
        val remaining = if (endEpoch != null) (endEpoch - nowMillis).coerceAtLeast(0L) else totalMillis
        if (endEpoch != null && endEpoch <= nowMillis) {
            viewModelScope.launch {
                timerController.handleTimerExpired(block.id)
            }
        }
        return ActiveTimerUiState(
            block = block,
            remainingMillis = remaining,
            totalMillis = totalMillis,
            isPaused = false
        )
    }

    fun openStartAlarmFromNotification(blockId: String) {
        viewModelScope.launch {
            timerController.openStartAlarmPromptIfWaiting(blockId)
        }
    }

    fun confirmStartAlarm(blockId: String) {
        viewModelScope.launch {
            timerController.confirmAndStartBlockFromAlarm(blockId)
                .onFailure { err ->
                    _snackbarMessages.tryEmit(err.message ?: "امکان شروع تایمر وجود ندارد")
                }
        }
    }

    fun snoozeStartAlarm(blockId: String) {
        viewModelScope.launch {
            timerController.snoozeBlockStartAlarm(blockId, 5)
            _snackbarMessages.tryEmit("آلارم ۵ دقیقه به تعویق افتاد.")
        }
    }

    fun dismissStartAlarm(blockId: String) {
        viewModelScope.launch {
            timerController.dismissStartAlarm(blockId)
        }
    }

    fun selectHomeDate(isoDate: String) {
        _selectedHomeDateIso.value = isoDate
    }

    fun selectTodayHome() {
        _selectedHomeDateIso.value = ClockHelper.currentIsoDate(settings.value.clockSyncMode)
    }

    fun selectTomorrowHome() {
        val today = ClockHelper.currentIsoDate(settings.value.clockSyncMode)
        _selectedHomeDateIso.value = JalaliDate.plusDaysIso(today, 1)
    }

    fun shiftWeek(offsetWeeks: Int) {
        val newAnchor = JalaliDate.plusDaysIso(_selectedWeekAnchorIso.value, offsetWeeks * 7)
        _selectedWeekAnchorIso.value = newAnchor
        val weekDates = JalaliDate.weekDatesIso(newAnchor)
        if (_selectedWeekDayIso.value !in weekDates) {
            _selectedWeekDayIso.value = weekDates.first()
        }
    }

    fun selectWeekDay(isoDate: String) {
        _selectedWeekDayIso.value = isoDate
    }

    fun addStudyBlock(
        dateIso: String,
        startMinute: Int,
        durationMinutes: Int,
        subject: SubjectEntity,
        topicTitle: String,
        notes: String,
        existingTopicId: String? = null
    ) {
        viewModelScope.launch {
            repository.addStudyBlock(
                dateIso = dateIso,
                startMinuteOfDay = startMinute,
                durationMinutes = durationMinutes,
                subject = subject,
                topicTitle = topicTitle,
                notes = notes,
                existingTopicId = existingTopicId
            ).onSuccess {
                timerController.syncScheduledStartAlarms()
                _snackbarMessages.tryEmit(
                    if (existingTopicId != null) {
                        "ادامه مبحث «${it.topicTitle}» اضافه و آلارم زمان‌بندی شد."
                    } else {
                        "باکس مطالعه «${it.subjectName}» اضافه و آلارم زمان‌بندی شد."
                    }
                )
            }.onFailure { err ->
                _snackbarMessages.tryEmit(err.message ?: "خطا در افزودن باکس مطالعه")
            }
        }
    }

    fun addQuickBreak(dateIso: String, durationMinutes: Int) {
        viewModelScope.launch {
            repository.addQuickBreakBlock(dateIso, durationMinutes)
                .onSuccess {
                    timerController.syncScheduledStartAlarms()
                    _snackbarMessages.tryEmit("باکس استراحت ${durationMinutes} دقیقه‌ای اضافه شد.")
                }
                .onFailure { err ->
                    _snackbarMessages.tryEmit(err.message ?: "خطا در افزودن باکس استراحت")
                }
        }
    }

    fun updateBlock(
        blockId: String,
        startMinute: Int,
        durationMinutes: Int,
        subject: SubjectEntity?,
        topicTitle: String,
        notes: String,
        existingTopicId: String? = null
    ) {
        viewModelScope.launch {
            repository.updateStudyBlock(
                blockId = blockId,
                newStartMinute = startMinute,
                newDurationMinutes = durationMinutes,
                subject = subject,
                topicTitle = topicTitle,
                notes = notes,
                existingTopicId = existingTopicId
            ).onSuccess {
                timerController.syncScheduledStartAlarms()
                _snackbarMessages.tryEmit("باکس به‌روزرسانی شد و آلارم‌های بعدی تنظیم گردید.")
            }.onFailure { err ->
                _snackbarMessages.tryEmit(err.message ?: "خطا در ویرایش باکس")
            }
        }
    }

    fun reorderBlocks(dateIso: String, newOrder: List<StudyBlockEntity>) {
        viewModelScope.launch {
            repository.reorderBlocks(dateIso, newOrder)
            timerController.syncScheduledStartAlarms()
        }
    }

    fun deleteBlock(blockId: String) {
        viewModelScope.launch {
            if (activeBlock.value?.id == blockId) {
                timerController.cancelTimer(blockId)
            }
            repository.deleteBlock(blockId)
            timerController.syncScheduledStartAlarms()
            _snackbarMessages.tryEmit("باکس حذف شد.")
        }
    }

    fun startTimer(blockId: String) {
        viewModelScope.launch {
            timerController.startTimer(blockId)
                .onFailure { err ->
                    _snackbarMessages.tryEmit(err.message ?: "امکان شروع تایمر وجود ندارد")
                }
        }
    }

    fun pauseTimer(blockId: String) {
        viewModelScope.launch {
            timerController.pauseTimer(blockId)
        }
    }

    fun resumeTimer(blockId: String) {
        viewModelScope.launch {
            timerController.resumeTimer(blockId)
        }
    }

    fun cancelTimer(blockId: String) {
        viewModelScope.launch {
            timerController.cancelTimer(blockId)
            _snackbarMessages.tryEmit("فعالیت لغو شد.")
        }
    }

    fun completeBlockNow(blockId: String) {
        viewModelScope.launch {
            timerController.completeNow(blockId)
        }
    }

    fun dismissCompletedPrompt() {
        viewModelScope.launch {
            val blockId = _completedEvent.value?.block?.id
            if (blockId != null) {
                timerController.dismissFinishAlarm(blockId)
            } else {
                timerController.stopAlarmSound()
            }
            _completedEvent.value = null
        }
    }

    fun saveCompletionFeedback(blockId: String, quality: Int?, progress: Int?, notes: String) {
        viewModelScope.launch {
            timerController.dismissFinishAlarm(blockId)
            repository.saveCompletionFeedback(blockId, quality, progress, notes)
            _completedEvent.value = null
            _snackbarMessages.tryEmit("بازخورد مطالعه با موفقیت ذخیره شد.")
        }
    }

    fun chooseNextAfterCompletion(
        completedBlockId: String,
        quality: Int?,
        progress: Int?,
        notes: String,
        nextBlockId: String
    ) {
        viewModelScope.launch {
            timerController.stopAlarmSound()
            val completedBlock = _completedEvent.value?.block
            if (completedBlock != null && completedBlock.type == BlockType.STUDY) {
                repository.saveCompletionFeedback(completedBlockId, quality, progress, notes)
            }
            _completedEvent.value = null
            val next = timerController.chooseNextAfterCompletion(completedBlockId, nextBlockId)
            if (next != null) {
                _selectedHomeDateIso.value = next.dateIso
                if (next.type == BlockType.BREAK) {
                    _snackbarMessages.tryEmit("زمان ${next.subjectName} آغاز شد.")
                } else {
                    _snackbarMessages.tryEmit("تایمر «${next.subjectName}» آغاز شد.")
                }
            }
        }
    }

    fun finishDayAfterCompletion(
        completedBlockId: String,
        dateIso: String,
        quality: Int?,
        progress: Int?,
        notes: String
    ) {
        viewModelScope.launch {
            timerController.stopAlarmSound()
            val completedBlock = _completedEvent.value?.block
            if (completedBlock != null && completedBlock.type == BlockType.STUDY) {
                repository.saveCompletionFeedback(completedBlockId, quality, progress, notes)
            }
            _completedEvent.value = null
            timerController.finishDayAfterCompletion(completedBlockId, dateIso)
            _snackbarMessages.tryEmit("برنامه امروز با موفقیت به پایان رسید.")
        }
    }

    fun clearReadyNextStudyBlock() {
        timerController.clearReadyNextStudyBlock()
    }

    fun reopenDay(dateIso: String) {
        viewModelScope.launch {
            repository.reopenDay(dateIso)
            timerController.syncScheduledStartAlarms()
            _snackbarMessages.tryEmit("برنامه روز مجدداً باز شد.")
        }
    }

    fun completeFirstRoundForTopic(topicId: String, customOffsets: List<Int>? = null) {
        viewModelScope.launch {
            repository.completeFirstRoundForTopic(
                topicId = topicId,
                customOffsets = customOffsets,
                clockSyncMode = settings.value.clockSyncMode
            ).onSuccess {
                _snackbarMessages.tryEmit("دور اول مطالعه این مبحث تکمیل و برنامه مرور هوشمند زمان‌بندی شد.")
            }.onFailure { err ->
                _snackbarMessages.tryEmit(err.message ?: "خطا در ثبت اتمام دور اول")
            }
        }
    }

    fun updateTopicReviewOffsets(topicId: String, newOffsets: List<Int>) {
        viewModelScope.launch {
            repository.updateTopicReviewOffsets(topicId, newOffsets)
                .onSuccess {
                    _snackbarMessages.tryEmit("بازه‌های مرور مبحث به‌روزرسانی شد.")
                }
                .onFailure { err ->
                    _snackbarMessages.tryEmit(err.message ?: "خطا در ذخیره بازه‌های مرور")
                }
        }
    }

    fun updateReviewOffsets(reviewId: String, newOffsets: List<Int>) {
        viewModelScope.launch {
            repository.updateReviewOffsets(reviewId, newOffsets)
                .onSuccess {
                    _snackbarMessages.tryEmit("فاصله روزهای مرور به‌روزرسانی و تاریخ بعدی محاسبه شد.")
                }
                .onFailure { err ->
                    _snackbarMessages.tryEmit(err.message ?: "خطا در ذخیره بازه‌های مرور")
                }
        }
    }

    fun copyDaySchedule(sourceIso: String, targetIso: String) {
        viewModelScope.launch {
            repository.copyDaySchedule(sourceIso, targetIso)
                .onSuccess { count ->
                    timerController.syncScheduledStartAlarms()
                    _snackbarMessages.tryEmit("$count فعالیت به تاریخ انتخاب‌شده کپی شد.")
                }
                .onFailure { err ->
                    _snackbarMessages.tryEmit(err.message ?: "خطا در کپی برنامه")
                }
        }
    }

    fun moveIncompleteToTomorrow(sourceIso: String) {
        viewModelScope.launch {
            repository.moveIncompleteToTomorrow(sourceIso)
                .onSuccess { count ->
                    timerController.syncScheduledStartAlarms()
                    _snackbarMessages.tryEmit("$count فعالیت انجام‌نشده به فردا منتقل شد.")
                }
                .onFailure { err ->
                    _snackbarMessages.tryEmit(err.message ?: "خطا در انتقال فعالیت‌ها")
                }
        }
    }

    fun addSuggestedReviewToToday(review: ReviewScheduleEntity) {
        viewModelScope.launch {
            val today = ClockHelper.currentIsoDate(settings.value.clockSyncMode)
            repository.addSuggestedReviewToToday(review, today)
                .onSuccess {
                    timerController.syncScheduledStartAlarms()
                    _snackbarMessages.tryEmit("مرور «${review.topicTitle}» به برنامه امروز اضافه شد.")
                }
                .onFailure { err ->
                    _snackbarMessages.tryEmit(err.message ?: "خطا در افزودن مرور")
                }
        }
    }

    fun markReviewStage(reviewId: String, stage: Int, completed: Boolean, note: String = "") {
        viewModelScope.launch {
            repository.markReviewStage(reviewId, stage, completed, note)
            _snackbarMessages.tryEmit(if (completed) "مرور با موفقیت ثبت شد." else "عدم انجام مرور ثبت شد.")
        }
    }

    fun updateReviewTopic(reviewId: String, subjectName: String, topicTitle: String) {
        viewModelScope.launch {
            repository.updateReviewTopic(reviewId, subjectName, topicTitle)
                .onSuccess { _snackbarMessages.tryEmit("مبحث مرور ویرایش شد.") }
                .onFailure { err -> _snackbarMessages.tryEmit(err.message ?: "خطا در ویرایش") }
        }
    }

    fun deleteReview(reviewId: String) {
        viewModelScope.launch {
            repository.deleteReview(reviewId)
            _snackbarMessages.tryEmit("مبحث از فهرست مرورها حذف شد.")
        }
    }

    fun upsertSubject(id: String?, name: String, colorHex: Long) {
        viewModelScope.launch {
            repository.upsertSubject(id, name, colorHex)
                .onSuccess { _snackbarMessages.tryEmit("درس «${it.name}» ذخیره شد.") }
                .onFailure { err -> _snackbarMessages.tryEmit(err.message ?: "خطا در ذخیره درس") }
        }
    }

    fun deleteSubject(id: String) {
        viewModelScope.launch {
            repository.deleteSubject(id)
            _snackbarMessages.tryEmit("درس حذف شد.")
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setStudyDayStartMinute(minute: Int) {
        viewModelScope.launch {
            repository.setStudyDayStartMinute(minute)
            _snackbarMessages.tryEmit("ساعت شروع روز مطالعاتی ذخیره شد.")
        }
    }

    fun setSoundEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setSoundEnabled(enabled) }
    }

    fun setVibrationEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setVibrationEnabled(enabled) }
    }

    fun setClockSyncMode(mode: ClockSyncMode) {
        viewModelScope.launch {
            repository.setClockSyncMode(mode)
            timerController.syncScheduledStartAlarms()
            _snackbarMessages.tryEmit("منبع ساعت به «${mode.label}» تغییر یافت و آلارم‌ها همگام شدند.")
        }
    }

    fun setAlarmSound(uri: String?, title: String) {
        viewModelScope.launch {
            repository.setAlarmSound(uri, title)
            _snackbarMessages.tryEmit("آهنگ آلارم روی «$title» تنظیم شد.")
        }
    }

    suspend fun exportBackupJson(): String = repository.exportBackupJson()

    fun importBackupJson(jsonText: String) {
        viewModelScope.launch {
            repository.importBackupJson(jsonText)
                .onSuccess { count ->
                    timerController.syncScheduledStartAlarms()
                    _snackbarMessages.tryEmit("نسخه پشتیبان با موفقیت بازیابی شد ($count مورد).")
                }
                .onFailure { err ->
                    _snackbarMessages.tryEmit(err.message ?: "خطا در بازیابی نسخه پشتیبان")
                }
        }
    }

    fun showMessage(msg: String) {
        _snackbarMessages.tryEmit(msg)
    }
}
