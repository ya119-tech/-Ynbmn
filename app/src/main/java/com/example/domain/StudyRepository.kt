package com.example.domain

import androidx.room.withTransaction
import com.example.core.calendar.ClockHelper
import com.example.core.calendar.ClockSyncMode
import com.example.core.calendar.JalaliDate
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.PlanDatabase
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.ReviewStageStatus
import com.example.data.local.StudiedTopicLogEntity
import com.example.data.local.StudyBlockEntity
import com.example.data.local.StudyTopicEntity
import com.example.data.local.SubjectEntity
import com.example.data.local.TopicPhase
import com.example.data.preferences.PersistedTimerState
import com.example.data.preferences.SettingsDataStore
import com.example.data.preferences.UserSettings
import com.example.ui.theme.BreakAccentHex
import com.example.ui.theme.SubjectPalette
import kotlinx.coroutines.flow.Flow
import java.util.UUID

data class BlockCompletionResult(
    val block: StudyBlockEntity,
    val newlyCompleted: Boolean
)

class StudyRepository(
    private val database: PlanDatabase,
    private val settingsStore: SettingsDataStore
) {
    private val subjectDao = database.subjectDao()
    private val topicDao = database.studyTopicDao()
    private val blockDao = database.studyBlockDao()
    private val topicLogDao = database.studiedTopicLogDao()
    private val reviewDao = database.reviewScheduleDao()

    val settingsFlow: Flow<UserSettings> = settingsStore.settingsFlow
    val timerStateFlow: Flow<PersistedTimerState> = settingsStore.timerStateFlow
    val completedDayDatesFlow: Flow<Set<String>> = settingsStore.completedDayDatesFlow

    fun observeSubjects(): Flow<List<SubjectEntity>> = subjectDao.observeAllSubjects()
    fun observeAllTopics(): Flow<List<StudyTopicEntity>> = topicDao.observeAllTopics()
    fun observeBlocksForDate(dateIso: String): Flow<List<StudyBlockEntity>> = blockDao.observeBlocksForDate(dateIso)
    fun observeBlocksInRange(startIso: String, endIso: String): Flow<List<StudyBlockEntity>> =
        blockDao.observeBlocksInRange(startIso, endIso)
    fun observeAllBlocks(): Flow<List<StudyBlockEntity>> = blockDao.observeAllBlocks()
    fun observeActiveBlock(): Flow<StudyBlockEntity?> = blockDao.observeActiveBlock()

    fun observeLogsForDate(dateIso: String): Flow<List<StudiedTopicLogEntity>> = topicLogDao.observeLogsForDate(dateIso)
    fun observeLogsInRange(startIso: String, endIso: String): Flow<List<StudiedTopicLogEntity>> =
        topicLogDao.observeLogsInRange(startIso, endIso)
    fun observeAllLogs(): Flow<List<StudiedTopicLogEntity>> = topicLogDao.observeAllLogs()

    fun observeAllReviews(): Flow<List<ReviewScheduleEntity>> = reviewDao.observeAllReviews()

    suspend fun ensureDefaultSubjects() {
        if (subjectDao.countSubjects() == 0) {
            val defaults = listOf(
                SubjectEntity(id = "sub_bio", name = "زیست‌شناسی", colorHex = SubjectPalette[0]),
                SubjectEntity(id = "sub_chem", name = "شیمی", colorHex = SubjectPalette[1]),
                SubjectEntity(id = "sub_phys", name = "فیزیک", colorHex = SubjectPalette[2]),
                SubjectEntity(id = "sub_math", name = "ریاضی", colorHex = SubjectPalette[3]),
                SubjectEntity(id = "sub_lit", name = "ادبیات فارسی", colorHex = SubjectPalette[4]),
                SubjectEntity(id = "sub_eng", name = "زبان انگلیسی", colorHex = SubjectPalette[5]),
            )
            subjectDao.insertSubjects(defaults)
        }
    }

    /**
     * Backfills StudyTopicEntity rows for legacy v1 records or imported v1 backups
     * that do not yet have topicId linked. Idempotent and lossless.
     */
    suspend fun ensureLegacyTopicsBackfilled() {
        database.withTransaction {
            val existingTopics = topicDao.getAllTopicsOnce().toMutableList()
            val blocks = blockDao.getAllBlocksOnce()
            val logs = topicLogDao.getAllLogsOnce()
            val reviews = reviewDao.getAllReviewsOnce()

            fun findMatchingTopic(subjectId: String?, subjectName: String, title: String): StudyTopicEntity? {
                val clean = title.trim()
                return existingTopics.firstOrNull {
                    it.title.equals(clean, ignoreCase = false) &&
                        ((subjectId != null && it.subjectId == subjectId) || it.subjectName == subjectName)
                }
            }

            // 1. Backfill from existing review schedules first
            reviews.forEach { rev ->
                if (rev.topicId == null) {
                    val matched = findMatchingTopic(rev.subjectId, rev.subjectName, rev.topicTitle)
                    val topic = matched ?: StudyTopicEntity(
                        id = UUID.randomUUID().toString(),
                        subjectId = rev.subjectId,
                        subjectName = rev.subjectName,
                        subjectColorHex = rev.subjectColorHex,
                        title = rev.topicTitle.trim(),
                        phase = if (rev.currentStage > 1 || hasAnyProcessedStage(rev)) {
                            TopicPhase.IN_REVIEW.name
                        } else {
                            TopicPhase.FIRST_ROUND_COMPLETED.name
                        },
                        firstRoundCompletedAtMillis = rev.anchoredAtMillis ?: rev.createdAtMillis,
                        firstRoundCompletedDateIso = rev.firstStudyDateIso,
                        reviewOffsetsCsv = rev.stageOffsetsCsv,
                        createdAtMillis = rev.createdAtMillis,
                        updatedAtMillis = rev.updatedAtMillis
                    ).also {
                        existingTopics.add(it)
                        topicDao.upsertTopic(it)
                    }
                    reviewDao.upsertReview(rev.copy(topicId = topic.id))
                }
            }

            // 2. Backfill from study blocks
            blocks.filter { it.type == BlockType.STUDY && it.topicTitle.isNotBlank() && it.topicId == null }
                .forEach { block ->
                    val matched = findMatchingTopic(block.subjectId, block.subjectName, block.topicTitle)
                    val topic = matched ?: StudyTopicEntity(
                        id = UUID.randomUUID().toString(),
                        subjectId = block.subjectId,
                        subjectName = block.subjectName,
                        subjectColorHex = block.subjectColorHex,
                        title = block.topicTitle.trim(),
                        phase = TopicPhase.FIRST_ROUND_IN_PROGRESS.name,
                        createdAtMillis = block.updatedAtMillis,
                        updatedAtMillis = block.updatedAtMillis
                    ).also {
                        existingTopics.add(it)
                        topicDao.upsertTopic(it)
                    }
                    blockDao.upsertBlock(block.copy(topicId = topic.id))
                }

            // 3. Backfill from topic logs
            logs.filter { it.topicTitle.isNotBlank() && it.topicId == null }
                .forEach { log ->
                    val matched = findMatchingTopic(log.subjectId, log.subjectName, log.topicTitle)
                    val topic = matched ?: StudyTopicEntity(
                        id = UUID.randomUUID().toString(),
                        subjectId = log.subjectId,
                        subjectName = log.subjectName,
                        subjectColorHex = log.subjectColorHex,
                        title = log.topicTitle.trim(),
                        phase = if (log.isReview) TopicPhase.IN_REVIEW.name else TopicPhase.FIRST_ROUND_IN_PROGRESS.name,
                        createdAtMillis = log.studiedAtMillis,
                        updatedAtMillis = log.studiedAtMillis
                    ).also {
                        existingTopics.add(it)
                        topicDao.upsertTopic(it)
                    }
                    topicLogDao.upsertLogs(listOf(log.copy(topicId = topic.id)))
                }
        }
    }

    suspend fun upsertSubject(id: String?, name: String, colorHex: Long): Result<SubjectEntity> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("نام درس نمی‌تواند خالی باشد."))
        }
        val entity = SubjectEntity(
            id = id ?: UUID.randomUUID().toString(),
            name = trimmed,
            colorHex = colorHex
        )
        subjectDao.upsertSubject(entity)
        return Result.success(entity)
    }

    suspend fun deleteSubject(id: String) {
        subjectDao.deleteSubjectById(id)
    }

    suspend fun addStudyBlock(
        dateIso: String,
        startMinuteOfDay: Int,
        durationMinutes: Int,
        subject: SubjectEntity,
        topicTitle: String,
        notes: String = "",
        isReviewSession: Boolean = false,
        reviewScheduleId: String? = null,
        reviewStage: Int? = null,
        existingTopicId: String? = null
    ): Result<StudyBlockEntity> {
        val cleanTopicInput = topicTitle.trim()
        if (existingTopicId == null && cleanTopicInput.isEmpty()) {
            return Result.failure(IllegalArgumentException("لطفاً مبحث مورد مطالعه را وارد کنید."))
        }
        if (durationMinutes !in MIN_STUDY_MINUTES..MAX_STUDY_MINUTES) {
            return Result.failure(
                IllegalArgumentException("مدت باکس مطالعه باید بین ۱ تا ۲۴۰ دقیقه باشد.")
            )
        }
        val endMinute = startMinuteOfDay + durationMinutes
        if (startMinuteOfDay < 0 || endMinute > 1440) {
            return Result.failure(IllegalArgumentException("بازه زمانی انتخاب‌شده از انتهای روز عبور می‌کند."))
        }

        val existing = blockDao.getBlocksForDateOnce(dateIso)
        if (ScheduleEngine.hasOverlap(existing, startMinuteOfDay, endMinute)) {
            return Result.failure(IllegalArgumentException("این ساعت با باکس دیگری در همین روز تداخل دارد."))
        }

        val now = System.currentTimeMillis()
        val (resolvedTopic, isContinuation) = resolveOrCreateTopic(
            existingTopicId = existingTopicId,
            subject = subject,
            cleanTopicTitle = cleanTopicInput,
            nowMillis = now
        )

        val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val block = StudyBlockEntity(
            id = UUID.randomUUID().toString(),
            dateIso = dateIso,
            sortOrder = nextOrder,
            startMinuteOfDay = startMinuteOfDay,
            durationMinutes = durationMinutes,
            endMinuteOfDay = endMinute,
            type = BlockType.STUDY,
            subjectId = resolvedTopic.subjectId ?: subject.id,
            subjectName = resolvedTopic.subjectName,
            subjectColorHex = resolvedTopic.subjectColorHex,
            topicTitle = resolvedTopic.title,
            notes = notes.trim(),
            status = BlockStatus.NOT_STARTED,
            isReviewSession = isReviewSession,
            reviewScheduleId = reviewScheduleId,
            reviewStage = reviewStage,
            topicId = resolvedTopic.id,
            isContinuation = isContinuation,
            updatedAtMillis = now
        )
        blockDao.upsertBlock(block)
        settingsStore.reopenDay(dateIso)
        return Result.success(block)
    }

    private suspend fun resolveOrCreateTopic(
        existingTopicId: String?,
        subject: SubjectEntity,
        cleanTopicTitle: String,
        nowMillis: Long
    ): Pair<StudyTopicEntity, Boolean> {
        if (!existingTopicId.isNullOrBlank()) {
            val found = topicDao.getById(existingTopicId)
            if (found != null) {
                val updated = found.copy(updatedAtMillis = nowMillis)
                topicDao.upsertTopic(updated)
                return updated to true
            }
        }

        val existingByTitle = topicDao.findBySubjectAndTitle(subject.id, cleanTopicTitle)
        if (existingByTitle != null) {
            val hasPriorBlocks = blockDao.getAllBlocksOnce().any { it.topicId == existingByTitle.id }
            val updated = existingByTitle.copy(updatedAtMillis = nowMillis)
            topicDao.upsertTopic(updated)
            return updated to hasPriorBlocks
        }

        val created = StudyTopicEntity(
            id = UUID.randomUUID().toString(),
            subjectId = subject.id,
            subjectName = subject.name,
            subjectColorHex = subject.colorHex,
            title = cleanTopicTitle,
            phase = TopicPhase.FIRST_ROUND_IN_PROGRESS.name,
            createdAtMillis = nowMillis,
            updatedAtMillis = nowMillis
        )
        topicDao.upsertTopic(created)
        return created to false
    }

    suspend fun addQuickBreakBlock(dateIso: String, durationMinutes: Int): Result<StudyBlockEntity> {
        val settings = settingsStore.getSettingsOnce()
        val existing = blockDao.getBlocksForDateOnce(dateIso)
        val start = ScheduleEngine.findNextAvailableStart(existing, settings.studyDayStartMinute, durationMinutes)
        val end = start + durationMinutes
        if (ScheduleEngine.hasOverlap(existing, start, end)) {
            return Result.failure(IllegalArgumentException("فضای خالی برای افزودن استراحت در این روز باقی نمانده است."))
        }
        val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val label = if (durationMinutes == 15) "استراحت ۱۵ دقیقه‌ای" else "استراحت ۲۰ دقیقه‌ای"
        val block = StudyBlockEntity(
            id = UUID.randomUUID().toString(),
            dateIso = dateIso,
            sortOrder = nextOrder,
            startMinuteOfDay = start,
            durationMinutes = durationMinutes,
            endMinuteOfDay = end,
            type = BlockType.BREAK,
            subjectId = null,
            subjectName = label,
            subjectColorHex = BreakAccentHex,
            topicTitle = "تجدید قوا و استراحت کوتاه",
            notes = "",
            status = BlockStatus.NOT_STARTED
        )
        blockDao.upsertBlock(block)
        settingsStore.reopenDay(dateIso)
        return Result.success(block)
    }

    suspend fun addSuggestedReviewToToday(
        review: ReviewScheduleEntity,
        todayIso: String = JalaliDate.todayIso()
    ): Result<StudyBlockEntity> {
        val stage = review.currentStage
        if (stage > 5) {
            return Result.failure(IllegalStateException("تمام مراحل مرور این مبحث تکمیل شده است."))
        }
        if (blockDao.existsReviewBlockForDay(todayIso, review.id, stage)) {
            return Result.failure(IllegalStateException("این مرحله از مرور قبلاً در برنامه امروز ثبت شده است."))
        }
        val settings = settingsStore.getSettingsOnce()
        val existing = blockDao.getBlocksForDateOnce(todayIso)
        val duration = 45
        val start = ScheduleEngine.findNextAvailableStart(existing, settings.studyDayStartMinute, duration)
        val end = start + duration
        if (ScheduleEngine.hasOverlap(existing, start, end)) {
            return Result.failure(IllegalArgumentException("در برنامه امروز فضای خالی بدون تداخل یافت نشد."))
        }
        val now = System.currentTimeMillis()
        val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val block = StudyBlockEntity(
            id = UUID.randomUUID().toString(),
            dateIso = todayIso,
            sortOrder = nextOrder,
            startMinuteOfDay = start,
            durationMinutes = duration,
            endMinuteOfDay = end,
            type = BlockType.STUDY,
            subjectId = review.subjectId,
            subjectName = review.subjectName,
            subjectColorHex = review.subjectColorHex,
            topicTitle = review.topicTitle,
            notes = "${ScheduleEngine.stageShortLabel(stage)} (مرور هوشمند)",
            status = BlockStatus.NOT_STARTED,
            isReviewSession = true,
            reviewScheduleId = review.id,
            reviewStage = stage,
            topicId = review.topicId,
            isContinuation = false,
            updatedAtMillis = now
        )
        blockDao.upsertBlock(block)
        if (!review.topicId.isNullOrBlank()) {
            val topic = topicDao.getById(review.topicId)
            if (topic != null && topic.phase == TopicPhase.FIRST_ROUND_COMPLETED.name) {
                topicDao.upsertTopic(
                    topic.copy(
                        phase = TopicPhase.IN_REVIEW.name,
                        updatedAtMillis = now
                    )
                )
            }
        }
        settingsStore.reopenDay(todayIso)
        return Result.success(block)
    }

    suspend fun updateStudyBlock(
        blockId: String,
        newStartMinute: Int,
        newDurationMinutes: Int,
        subject: SubjectEntity?,
        topicTitle: String,
        notes: String,
        existingTopicId: String? = null
    ): Result<Unit> {
        val existing = blockDao.getBlockById(blockId)
            ?: return Result.failure(IllegalArgumentException("باکس مورد نظر یافت نشد."))

        val cleanTitle = topicTitle.trim()
        if (existing.type == BlockType.STUDY) {
            if (existingTopicId == null && cleanTitle.isEmpty()) {
                return Result.failure(IllegalArgumentException("عنوان مبحث نمی‌تواند خالی باشد."))
            }
            if (newDurationMinutes !in MIN_STUDY_MINUTES..MAX_STUDY_MINUTES) {
                return Result.failure(IllegalArgumentException("مدت مطالعه باید بین ۱ تا ۲۴۰ دقیقه باشد."))
            }
        }
        val newEnd = newStartMinute + newDurationMinutes
        if (newStartMinute < 0 || newEnd > 1440) {
            return Result.failure(IllegalArgumentException("بازه زمانی انتخاب‌شده نامعتبر است."))
        }

        val dayBlocks = blockDao.getBlocksForDateOnce(existing.dateIso)
        val priorBlocks = dayBlocks.filter {
            it.id != blockId && it.sortOrder < existing.sortOrder && it.status != BlockStatus.CANCELLED
        }
        if (ScheduleEngine.hasOverlap(priorBlocks, newStartMinute, newEnd, excludeBlockId = blockId)) {
            return Result.failure(IllegalArgumentException("ساعت شروع با باکس‌های قبلی تداخل دارد."))
        }

        val now = System.currentTimeMillis()
        var resolvedSubjectId = subject?.id ?: existing.subjectId
        var resolvedSubjectName = subject?.name ?: existing.subjectName
        var resolvedColorHex = subject?.colorHex ?: existing.subjectColorHex
        var resolvedTopicTitle = if (existing.type == BlockType.STUDY) cleanTitle else existing.topicTitle
        var resolvedTopicId = existing.topicId
        var resolvedContinuation = existing.isContinuation

        if (existing.type == BlockType.STUDY) {
            if (!existingTopicId.isNullOrBlank()) {
                val chosenTopic = topicDao.getById(existingTopicId)
                if (chosenTopic != null) {
                    resolvedTopicId = chosenTopic.id
                    resolvedSubjectId = chosenTopic.subjectId ?: resolvedSubjectId
                    resolvedSubjectName = chosenTopic.subjectName
                    resolvedColorHex = chosenTopic.subjectColorHex
                    resolvedTopicTitle = chosenTopic.title
                    resolvedContinuation = true
                }
            } else if (existing.topicId == null || existing.topicTitle != cleanTitle || (subject != null && existing.subjectId != subject.id)) {
                val effectiveSubject = subject ?: SubjectEntity(
                    id = resolvedSubjectId ?: UUID.randomUUID().toString(),
                    name = resolvedSubjectName,
                    colorHex = resolvedColorHex
                )
                val (topic, isCont) = resolveOrCreateTopic(
                    existingTopicId = null,
                    subject = effectiveSubject,
                    cleanTopicTitle = cleanTitle,
                    nowMillis = now
                )
                resolvedTopicId = topic.id
                resolvedContinuation = isCont
            }
        }

        val updatedTarget = existing.copy(
            subjectId = resolvedSubjectId,
            subjectName = resolvedSubjectName,
            subjectColorHex = resolvedColorHex,
            topicTitle = resolvedTopicTitle,
            notes = notes.trim(),
            topicId = resolvedTopicId,
            isContinuation = resolvedContinuation,
            updatedAtMillis = now
        )
        val replacedList = dayBlocks.map { if (it.id == blockId) updatedTarget else it }
        val rippled = ScheduleEngine.updateBlockAndRippleSubsequent(
            blocks = replacedList,
            targetId = blockId,
            newStartMinute = newStartMinute,
            newDurationMinutes = newDurationMinutes
        )
        blockDao.upsertBlocks(rippled)
        return Result.success(Unit)
    }

    suspend fun reorderBlocks(dateIso: String, orderedBlocks: List<StudyBlockEntity>) {
        val settings = settingsStore.getSettingsOnce()
        val reflowed = ScheduleEngine.reorderAndReflowBlocks(orderedBlocks, settings.studyDayStartMinute)
        blockDao.upsertBlocks(reflowed)
    }

    suspend fun deleteBlock(blockId: String) {
        val timer = settingsStore.getTimerStateOnce()
        if (timer.blockId == blockId) {
            settingsStore.clearTimerState()
        }
        blockDao.deleteBlockById(blockId)
    }

    suspend fun copyDaySchedule(sourceIso: String, targetIso: String): Result<Int> {
        if (sourceIso == targetIso) {
            return Result.failure(IllegalArgumentException("روز مبدا و مقصد نمی‌توانند یکسان باشند."))
        }
        val sourceBlocks = blockDao.getBlocksForDateOnce(sourceIso)
        if (sourceBlocks.isEmpty()) {
            return Result.failure(IllegalArgumentException("در روز مبدا هیچ فعالیتی ثبت نشده است."))
        }
        val existingTarget = blockDao.getBlocksForDateOnce(targetIso)
        val settings = settingsStore.getSettingsOnce()
        var nextOrder = (existingTarget.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val workingTarget = existingTarget.toMutableList()
        val toInsert = mutableListOf<StudyBlockEntity>()

        for (src in sourceBlocks) {
            val candidateStart = if (!ScheduleEngine.hasOverlap(workingTarget, src.startMinuteOfDay, src.endMinuteOfDay)) {
                src.startMinuteOfDay
            } else {
                ScheduleEngine.findNextAvailableStart(workingTarget, settings.studyDayStartMinute, src.durationMinutes)
            }
            val candidateEnd = candidateStart + src.durationMinutes
            if (candidateEnd <= 1440 && !ScheduleEngine.hasOverlap(workingTarget, candidateStart, candidateEnd)) {
                val cloned = src.copy(
                    id = UUID.randomUUID().toString(),
                    dateIso = targetIso,
                    sortOrder = nextOrder++,
                    startMinuteOfDay = candidateStart,
                    endMinuteOfDay = candidateEnd,
                    status = BlockStatus.NOT_STARTED,
                    qualityRating = null,
                    completionProgressPercent = null,
                    actualStartEpochMillis = null,
                    actualEndEpochMillis = null,
                    pausedRemainingMillis = null,
                    isContinuation = src.topicId != null,
                    updatedAtMillis = System.currentTimeMillis()
                )
                workingTarget.add(cloned)
                toInsert.add(cloned)
            }
        }
        if (toInsert.isNotEmpty()) {
            blockDao.upsertBlocks(toInsert)
            settingsStore.reopenDay(targetIso)
        }
        return Result.success(toInsert.size)
    }

    suspend fun moveIncompleteToTomorrow(sourceIso: String): Result<Int> {
        val targetIso = JalaliDate.plusDaysIso(sourceIso, 1)
        val sourceBlocks = blockDao.getBlocksForDateOnce(sourceIso)
        val incomplete = sourceBlocks.filter {
            it.status == BlockStatus.NOT_STARTED || it.status == BlockStatus.CANCELLED
        }
        if (incomplete.isEmpty()) {
            return Result.failure(IllegalArgumentException("فعالیت انجام‌نشده‌ای برای انتقال وجود ندارد."))
        }
        val settings = settingsStore.getSettingsOnce()
        val workingTarget = blockDao.getBlocksForDateOnce(targetIso).toMutableList()
        var nextOrder = (workingTarget.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val movedList = mutableListOf<StudyBlockEntity>()

        for (item in incomplete) {
            val start = if (!ScheduleEngine.hasOverlap(workingTarget, item.startMinuteOfDay, item.endMinuteOfDay)) {
                item.startMinuteOfDay
            } else {
                ScheduleEngine.findNextAvailableStart(workingTarget, settings.studyDayStartMinute, item.durationMinutes)
            }
            val end = start + item.durationMinutes
            if (end <= 1440 && !ScheduleEngine.hasOverlap(workingTarget, start, end)) {
                val moved = item.copy(
                    dateIso = targetIso,
                    sortOrder = nextOrder++,
                    startMinuteOfDay = start,
                    endMinuteOfDay = end,
                    status = BlockStatus.NOT_STARTED,
                    pausedRemainingMillis = null,
                    updatedAtMillis = System.currentTimeMillis()
                )
                workingTarget.add(moved)
                movedList.add(moved)
            }
        }
        if (movedList.isNotEmpty()) {
            blockDao.upsertBlocks(movedList)
            settingsStore.reopenDay(targetIso)
        }
        return Result.success(movedList.size)
    }

    suspend fun startTimerForBlock(blockId: String, nowMillis: Long = System.currentTimeMillis()): Result<Long> {
        val block = blockDao.getBlockById(blockId)
            ?: return Result.failure(IllegalArgumentException("باکس یافت نشد."))

        val currentlyActive = blockDao.getActiveBlockOnce()
        if (currentlyActive != null && currentlyActive.id != blockId) {
            return Result.failure(IllegalStateException("در حال حاضر تایمر «${currentlyActive.subjectName}» فعال است. ابتدا آن را متوقف یا تکمیل کنید."))
        }

        val durationMillis = block.pausedRemainingMillis ?: (block.durationMinutes * 60_000L)
        val endEpoch = nowMillis + durationMillis
        val updated = block.copy(
            status = BlockStatus.IN_PROGRESS,
            actualStartEpochMillis = block.actualStartEpochMillis ?: nowMillis,
            actualEndEpochMillis = endEpoch,
            pausedRemainingMillis = null,
            updatedAtMillis = nowMillis
        )
        blockDao.upsertBlock(updated)
        settingsStore.saveRunningTimer(blockId, endEpoch)
        return Result.success(endEpoch)
    }

    suspend fun pauseTimerForBlock(blockId: String, nowMillis: Long = System.currentTimeMillis()): Result<Long> {
        val block = blockDao.getBlockById(blockId)
            ?: return Result.failure(IllegalArgumentException("باکس یافت نشد."))
        val timer = settingsStore.getTimerStateOnce()
        val endEpoch = block.actualEndEpochMillis ?: timer.endEpochMillis ?: nowMillis
        val remaining = (endEpoch - nowMillis).coerceAtLeast(1000L)

        val updated = block.copy(
            status = BlockStatus.IN_PROGRESS,
            pausedRemainingMillis = remaining,
            actualEndEpochMillis = null,
            updatedAtMillis = nowMillis
        )
        blockDao.upsertBlock(updated)
        settingsStore.savePausedTimer(blockId, remaining)
        return Result.success(remaining)
    }

    suspend fun resumeTimerForBlock(blockId: String, nowMillis: Long = System.currentTimeMillis()): Result<Long> {
        val block = blockDao.getBlockById(blockId)
            ?: return Result.failure(IllegalArgumentException("باکس یافت نشد."))
        val timer = settingsStore.getTimerStateOnce()
        val remaining = block.pausedRemainingMillis ?: timer.pausedRemainingMillis
            ?: (block.durationMinutes * 60_000L)
        val newEnd = nowMillis + remaining

        val updated = block.copy(
            status = BlockStatus.IN_PROGRESS,
            pausedRemainingMillis = null,
            actualEndEpochMillis = newEnd,
            updatedAtMillis = nowMillis
        )
        blockDao.upsertBlock(updated)
        settingsStore.saveRunningTimer(blockId, newEnd)
        return Result.success(newEnd)
    }

    suspend fun cancelTimerForBlock(blockId: String, nowMillis: Long = System.currentTimeMillis()) {
        val block = blockDao.getBlockById(blockId) ?: return
        blockDao.upsertBlock(
            block.copy(
                status = BlockStatus.CANCELLED,
                pausedRemainingMillis = null,
                actualEndEpochMillis = null,
                updatedAtMillis = nowMillis
            )
        )
        val timer = settingsStore.getTimerStateOnce()
        if (timer.blockId == blockId) {
            settingsStore.clearTimerState()
        }
    }

    suspend fun markBlockCompleted(
        blockId: String,
        completedAtMillis: Long = System.currentTimeMillis()
    ): StudyBlockEntity? = markBlockCompletedWithStatus(blockId, completedAtMillis)?.block

    suspend fun markBlockCompletedWithStatus(
        blockId: String,
        completedAtMillis: Long = System.currentTimeMillis()
    ): BlockCompletionResult? {
        return database.withTransaction {
            val block = blockDao.getBlockById(blockId) ?: return@withTransaction null
            val alreadyCompleted = block.status == BlockStatus.COMPLETED

            if (alreadyCompleted) {
                val timer = settingsStore.getTimerStateOnce()
                if (timer.blockId == blockId) {
                    settingsStore.clearTimerState()
                }
                return@withTransaction BlockCompletionResult(block = block, newlyCompleted = false)
            }

            var resolvedTopicId = block.topicId
            if (block.type == BlockType.STUDY && resolvedTopicId.isNullOrBlank() && block.topicTitle.isNotBlank()) {
                val existingTopic = topicDao.findBySubjectAndTitle(block.subjectId, block.topicTitle.trim())
                val topic = existingTopic ?: StudyTopicEntity(
                    id = UUID.randomUUID().toString(),
                    subjectId = block.subjectId,
                    subjectName = block.subjectName,
                    subjectColorHex = block.subjectColorHex,
                    title = block.topicTitle.trim(),
                    phase = if (block.isReviewSession) TopicPhase.IN_REVIEW.name else TopicPhase.FIRST_ROUND_IN_PROGRESS.name,
                    createdAtMillis = completedAtMillis,
                    updatedAtMillis = completedAtMillis
                ).also { topicDao.upsertTopic(it) }
                resolvedTopicId = topic.id
            }

            val completedBlock = block.copy(
                status = BlockStatus.COMPLETED,
                actualEndEpochMillis = block.actualEndEpochMillis ?: completedAtMillis,
                pausedRemainingMillis = null,
                topicId = resolvedTopicId,
                updatedAtMillis = completedAtMillis
            )
            blockDao.upsertBlock(completedBlock)

            val timer = settingsStore.getTimerStateOnce()
            if (timer.blockId == blockId) {
                settingsStore.clearTimerState()
            }

            if (completedBlock.type == BlockType.STUDY) {
                // 1. Automatically record in StudiedTopicLogEntity (deduplicated by blockId)
                val logEntry = StudiedTopicLogEntity(
                    id = UUID.randomUUID().toString(),
                    blockId = completedBlock.id,
                    dateIso = completedBlock.dateIso,
                    subjectId = completedBlock.subjectId,
                    subjectName = completedBlock.subjectName,
                    subjectColorHex = completedBlock.subjectColorHex,
                    topicTitle = completedBlock.topicTitle,
                    durationMinutes = completedBlock.durationMinutes,
                    isReview = completedBlock.isReviewSession,
                    reviewStage = completedBlock.reviewStage,
                    qualityRating = completedBlock.qualityRating,
                    completionProgressPercent = completedBlock.completionProgressPercent,
                    notes = completedBlock.notes,
                    studiedAtMillis = completedAtMillis,
                    topicId = resolvedTopicId
                )
                topicLogDao.insertLogIgnore(logEntry)

                // 2. Spaced repetition integration:
                // Only advance review stages if this IS a review session.
                // NEVER auto-create a review schedule while the topic is still in Round 1!
                if (completedBlock.isReviewSession && completedBlock.reviewScheduleId != null && completedBlock.reviewStage != null) {
                    val schedule = reviewDao.getById(completedBlock.reviewScheduleId)
                    if (schedule != null) {
                        val updatedSchedule = ScheduleEngine.updateReviewStage(
                            schedule = schedule,
                            stage = completedBlock.reviewStage,
                            completed = true,
                            actionDateIso = completedBlock.dateIso,
                            note = completedBlock.notes
                        )
                        reviewDao.upsertReview(updatedSchedule)
                    }
                    val linkedTopicId = resolvedTopicId ?: schedule?.topicId
                    if (!linkedTopicId.isNullOrBlank()) {
                        topicDao.getById(linkedTopicId)?.let { t ->
                            if (t.phase != TopicPhase.IN_REVIEW.name) {
                                topicDao.upsertTopic(
                                    t.copy(phase = TopicPhase.IN_REVIEW.name, updatedAtMillis = completedAtMillis)
                                )
                            }
                        }
                    }
                } else if (!resolvedTopicId.isNullOrBlank()) {
                    topicDao.getById(resolvedTopicId)?.let { t ->
                        topicDao.upsertTopic(t.copy(updatedAtMillis = completedAtMillis))
                    }
                }
            }
            BlockCompletionResult(block = completedBlock, newlyCompleted = true)
        }
    }

    /**
     * Explicitly marks Round 1 of a topic as finished, recording exact completion date/time
     * and creating/anchoring its customizable spaced repetition schedule strictly from that date.
     */
    suspend fun completeFirstRoundForTopic(
        topicId: String,
        customOffsets: List<Int>? = null,
        nowMillis: Long = System.currentTimeMillis(),
        clockSyncMode: ClockSyncMode = ClockSyncMode.DEVICE
    ): Result<ReviewScheduleEntity> {
        return database.withTransaction {
            val topic = topicDao.getById(topicId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("مبحث مورد نظر یافت نشد."))

            val completedDateIso = ClockHelper.currentIsoDate(clockSyncMode, nowMillis)
            val offsetsCsv = if (customOffsets != null) {
                ScheduleEngine.formatOffsetsCsv(customOffsets)
            } else {
                ScheduleEngine.formatOffsetsCsv(ScheduleEngine.parseOffsetsCsv(topic.reviewOffsetsCsv))
            }

            val existingSchedule = reviewDao.getByTopicId(topic.id)
            val alreadyStartedReviews = existingSchedule != null && hasAnyProcessedStage(existingSchedule)
            val nextPhase = if (alreadyStartedReviews) {
                TopicPhase.IN_REVIEW.name
            } else {
                TopicPhase.FIRST_ROUND_COMPLETED.name
            }

            val updatedTopic = topic.copy(
                phase = nextPhase,
                firstRoundCompletedAtMillis = nowMillis,
                firstRoundCompletedDateIso = completedDateIso,
                reviewOffsetsCsv = offsetsCsv,
                updatedAtMillis = nowMillis
            )
            topicDao.upsertTopic(updatedTopic)

            val allTopicBlocks = blockDao.getAllBlocksOnce()
                .filter { it.topicId == topic.id && !it.isReviewSession && it.status == BlockStatus.COMPLETED }
                .sortedByDescending { it.actualEndEpochMillis ?: it.updatedAtMillis }
            val sourceBlockId = allTopicBlocks.firstOrNull()?.id ?: "topic_${topic.id}"

            val schedule = if (existingSchedule != null) {
                val parsedOffsets = ScheduleEngine.parseOffsetsCsv(offsetsCsv)
                ScheduleEngine.recalculateReviewScheduleOffsets(
                    schedule = existingSchedule.copy(
                        firstStudyDateIso = completedDateIso,
                        anchoredAtMillis = nowMillis,
                        updatedAtMillis = nowMillis
                    ),
                    newOffsets = parsedOffsets
                )
            } else {
                ScheduleEngine.createReviewScheduleFromTopicCompletion(
                    id = UUID.randomUUID().toString(),
                    topic = updatedTopic,
                    sourceBlockId = sourceBlockId,
                    completedDateIso = completedDateIso,
                    completedAtMillis = nowMillis
                )
            }
            reviewDao.upsertReview(schedule)
            Result.success(schedule)
        }
    }

    suspend fun updateTopicReviewOffsets(topicId: String, newOffsets: List<Int>): Result<Unit> {
        return database.withTransaction {
            val topic = topicDao.getById(topicId)
                ?: return@withTransaction Result.failure(IllegalArgumentException("مبحث یافت نشد."))
            val offsetsCsv = ScheduleEngine.formatOffsetsCsv(newOffsets)
            topicDao.upsertTopic(
                topic.copy(
                    reviewOffsetsCsv = offsetsCsv,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            val existingSchedule = reviewDao.getByTopicId(topicId)
            if (existingSchedule != null) {
                val updatedSchedule = ScheduleEngine.recalculateReviewScheduleOffsets(
                    schedule = existingSchedule,
                    newOffsets = ScheduleEngine.parseOffsetsCsv(offsetsCsv)
                )
                reviewDao.upsertReview(updatedSchedule)
            }
            Result.success(Unit)
        }
    }

    suspend fun updateReviewOffsets(reviewId: String, newOffsets: List<Int>): Result<Unit> {
        val existing = reviewDao.getById(reviewId)
            ?: return Result.failure(IllegalArgumentException("برنامه مرور یافت نشد."))
        val updated = ScheduleEngine.recalculateReviewScheduleOffsets(existing, newOffsets)
        reviewDao.upsertReview(updated)
        if (!existing.topicId.isNullOrBlank()) {
            topicDao.getById(existing.topicId)?.let { topic ->
                topicDao.upsertTopic(
                    topic.copy(
                        reviewOffsetsCsv = updated.stageOffsetsCsv,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }
        return Result.success(Unit)
    }

    private fun hasAnyProcessedStage(rev: ReviewScheduleEntity): Boolean {
        return listOf(
            rev.stage1Status,
            rev.stage2Status,
            rev.stage3Status,
            rev.stage4Status,
            rev.stage5Status
        ).any { it != ReviewStageStatus.PENDING.name }
    }

    suspend fun saveCompletionFeedback(
        blockId: String,
        qualityRating: Int?,
        progressPercent: Int?,
        notes: String
    ) {
        val block = blockDao.getBlockById(blockId) ?: return
        blockDao.upsertBlock(
            block.copy(
                qualityRating = qualityRating,
                completionProgressPercent = progressPercent,
                notes = notes.trim(),
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        topicLogDao.updateFeedbackByBlockId(
            blockId = blockId,
            quality = qualityRating,
            progress = progressPercent,
            notes = notes.trim()
        )
    }

    suspend fun markReviewStage(
        reviewId: String,
        stage: Int,
        completed: Boolean,
        note: String = ""
    ) {
        val existing = reviewDao.getById(reviewId) ?: return
        val updated = ScheduleEngine.updateReviewStage(
            schedule = existing,
            stage = stage,
            completed = completed,
            actionDateIso = JalaliDate.todayIso(),
            note = note
        )
        reviewDao.upsertReview(updated)
        if (!existing.topicId.isNullOrBlank()) {
            topicDao.getById(existing.topicId)?.let { topic ->
                if (topic.phase == TopicPhase.FIRST_ROUND_COMPLETED.name) {
                    topicDao.upsertTopic(
                        topic.copy(
                            phase = TopicPhase.IN_REVIEW.name,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
    }

    suspend fun updateReviewTopic(reviewId: String, subjectName: String, topicTitle: String): Result<Unit> {
        val cleanTopic = topicTitle.trim()
        val cleanSubject = subjectName.trim()
        if (cleanTopic.isEmpty() || cleanSubject.isEmpty()) {
            return Result.failure(IllegalArgumentException("نام درس و مبحث نمی‌تواند خالی باشد."))
        }
        val existing = reviewDao.getById(reviewId)
            ?: return Result.failure(IllegalArgumentException("مورد مرور یافت نشد."))
        reviewDao.upsertReview(
            existing.copy(
                subjectName = cleanSubject,
                topicTitle = cleanTopic,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        if (!existing.topicId.isNullOrBlank()) {
            topicDao.getById(existing.topicId)?.let { topic ->
                topicDao.upsertTopic(
                    topic.copy(
                        subjectName = cleanSubject,
                        title = cleanTopic,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }
        return Result.success(Unit)
    }

    suspend fun deleteReview(reviewId: String) {
        reviewDao.deleteById(reviewId)
    }

    suspend fun completeDay(dateIso: String) {
        settingsStore.markDayCompleted(dateIso)
    }

    suspend fun reopenDay(dateIso: String) {
        settingsStore.reopenDay(dateIso)
    }

    suspend fun isDayCompleted(dateIso: String): Boolean =
        settingsStore.isDayCompleted(dateIso)

    suspend fun getCompletedDayDatesOnce(): Set<String> =
        settingsStore.getCompletedDayDatesOnce()

    suspend fun exportBackupPayload(): BackupPayload {
        val settings = settingsStore.getSettingsOnce()
        return BackupPayload(
            subjects = subjectDao.getAllSubjectsOnce(),
            blocks = blockDao.getAllBlocksOnce(),
            topicLogs = topicLogDao.getAllLogsOnce(),
            reviews = reviewDao.getAllReviewsOnce(),
            studyDayStartMinute = settings.studyDayStartMinute,
            studyTopics = topicDao.getAllTopicsOnce(),
            completedDayDates = settingsStore.getCompletedDayDatesOnce()
        )
    }

    suspend fun exportBackupJson(): String = JsonBackupSerializer.serialize(exportBackupPayload())

    suspend fun restoreBackupPayload(payload: BackupPayload): Result<Int> {
        return try {
            database.withTransaction {
                blockDao.clearAllBlocks()
                topicLogDao.clearAllLogs()
                reviewDao.clearAllReviews()
                topicDao.clearAllTopics()
                if (payload.subjects.isNotEmpty()) {
                    subjectDao.insertSubjects(payload.subjects)
                }
                if (payload.studyTopics.isNotEmpty()) {
                    topicDao.upsertTopics(payload.studyTopics)
                }
                if (payload.blocks.isNotEmpty()) {
                    blockDao.upsertBlocks(payload.blocks)
                }
                if (payload.topicLogs.isNotEmpty()) {
                    topicLogDao.upsertLogs(payload.topicLogs)
                }
                if (payload.reviews.isNotEmpty()) {
                    reviewDao.upsertReviews(payload.reviews)
                }
            }
            settingsStore.setStudyDayStartMinute(payload.studyDayStartMinute)
            settingsStore.setCompletedDayDates(payload.completedDayDates)
            ensureDefaultSubjects()
            ensureLegacyTopicsBackfilled()
            Result.success(payload.blocks.size + payload.reviews.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importBackupJson(jsonText: String): Result<Int> {
        return try {
            val payload = JsonBackupSerializer.deserialize(jsonText)
            restoreBackupPayload(payload)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("فایل پشتیبان معتبر نیست: ${e.localizedMessage}"))
        }
    }

    suspend fun getBlocksForDateOnce(dateIso: String): List<StudyBlockEntity> =
        blockDao.getBlocksForDateOnce(dateIso)

    suspend fun getAllBlocksOnce(): List<StudyBlockEntity> =
        blockDao.getAllBlocksOnce()

    suspend fun getAllTopicsOnce(): List<StudyTopicEntity> =
        topicDao.getAllTopicsOnce()

    suspend fun getTopicById(topicId: String): StudyTopicEntity? =
        topicDao.getById(topicId)

    suspend fun setThemeMode(mode: com.example.ui.theme.ThemeMode) = settingsStore.setThemeMode(mode)
    suspend fun setStudyDayStartMinute(minute: Int) = settingsStore.setStudyDayStartMinute(minute)
    suspend fun setSoundEnabled(enabled: Boolean) = settingsStore.setSoundEnabled(enabled)
    suspend fun setVibrationEnabled(enabled: Boolean) = settingsStore.setVibrationEnabled(enabled)
    suspend fun setLastCloudSyncMillis(ts: Long) = settingsStore.setLastCloudSyncMillis(ts)
    suspend fun setClockSyncMode(mode: ClockSyncMode) = settingsStore.setClockSyncMode(mode)
    suspend fun setAlarmSound(uri: String?, title: String) = settingsStore.setAlarmSound(uri, title)

    companion object {
        const val MIN_STUDY_MINUTES = 1
        const val MAX_STUDY_MINUTES = 240
    }
}
