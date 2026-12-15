package com.example.domain

import androidx.room.withTransaction
import com.example.core.calendar.JalaliDate
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.PlanDatabase
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.StudiedTopicLogEntity
import com.example.data.local.StudyBlockEntity
import com.example.data.local.SubjectEntity
import com.example.data.preferences.PersistedTimerState
import com.example.data.preferences.SettingsDataStore
import com.example.data.preferences.UserSettings
import com.example.ui.theme.BreakAccentHex
import com.example.ui.theme.SubjectPalette
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class StudyRepository(
    private val database: PlanDatabase,
    private val settingsStore: SettingsDataStore
) {
    private val subjectDao = database.subjectDao()
    private val blockDao = database.studyBlockDao()
    private val topicLogDao = database.studiedTopicLogDao()
    private val reviewDao = database.reviewScheduleDao()

    val settingsFlow: Flow<UserSettings> = settingsStore.settingsFlow
    val timerStateFlow: Flow<PersistedTimerState> = settingsStore.timerStateFlow

    fun observeSubjects(): Flow<List<SubjectEntity>> = subjectDao.observeAllSubjects()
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
        reviewStage: Int? = null
    ): Result<StudyBlockEntity> {
        val cleanTopic = topicTitle.trim()
        if (cleanTopic.isEmpty()) {
            return Result.failure(IllegalArgumentException("لطفاً مبحث مورد مطالعه را وارد کنید."))
        }
        if (durationMinutes !in 45..120) {
            return Result.failure(IllegalArgumentException("مدت باکس مطالعه باید بین ۴۵ تا ۱۲۰ دقیقه باشد."))
        }
        val endMinute = startMinuteOfDay + durationMinutes
        if (startMinuteOfDay < 0 || endMinute > 1440) {
            return Result.failure(IllegalArgumentException("بازه زمانی انتخاب‌شده از انتهای روز عبور می‌کند."))
        }

        val existing = blockDao.getBlocksForDateOnce(dateIso)
        if (ScheduleEngine.hasOverlap(existing, startMinuteOfDay, endMinute)) {
            return Result.failure(IllegalArgumentException("این ساعت با باکس دیگری در همین روز تداخل دارد."))
        }

        val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val block = StudyBlockEntity(
            id = UUID.randomUUID().toString(),
            dateIso = dateIso,
            sortOrder = nextOrder,
            startMinuteOfDay = startMinuteOfDay,
            durationMinutes = durationMinutes,
            endMinuteOfDay = endMinute,
            type = BlockType.STUDY,
            subjectId = subject.id,
            subjectName = subject.name,
            subjectColorHex = subject.colorHex,
            topicTitle = cleanTopic,
            notes = notes.trim(),
            status = BlockStatus.NOT_STARTED,
            isReviewSession = isReviewSession,
            reviewScheduleId = reviewScheduleId,
            reviewStage = reviewStage
        )
        blockDao.upsertBlock(block)
        return Result.success(block)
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
        return Result.success(block)
    }

    suspend fun addSuggestedReviewToToday(review: ReviewScheduleEntity, todayIso: String = JalaliDate.todayIso()): Result<StudyBlockEntity> {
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
            reviewStage = stage
        )
        blockDao.upsertBlock(block)
        return Result.success(block)
    }

    suspend fun updateStudyBlock(
        blockId: String,
        newStartMinute: Int,
        newDurationMinutes: Int,
        subject: SubjectEntity?,
        topicTitle: String,
        notes: String
    ): Result<Unit> {
        val existing = blockDao.getBlockById(blockId)
            ?: return Result.failure(IllegalArgumentException("باکس مورد نظر یافت نشد."))

        if (existing.type == BlockType.STUDY) {
            if (topicTitle.trim().isEmpty()) {
                return Result.failure(IllegalArgumentException("عنوان مبحث نمی‌تواند خالی باشد."))
            }
            if (newDurationMinutes !in 45..120) {
                return Result.failure(IllegalArgumentException("مدت مطالعه باید بین ۴۵ تا ۱۲۰ دقیقه باشد."))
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

        val updatedTarget = existing.copy(
            subjectId = subject?.id ?: existing.subjectId,
            subjectName = subject?.name ?: existing.subjectName,
            subjectColorHex = subject?.colorHex ?: existing.subjectColorHex,
            topicTitle = if (existing.type == BlockType.STUDY) topicTitle.trim() else existing.topicTitle,
            notes = notes.trim(),
            updatedAtMillis = System.currentTimeMillis()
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
                    updatedAtMillis = System.currentTimeMillis()
                )
                workingTarget.add(cloned)
                toInsert.add(cloned)
            }
        }
        if (toInsert.isNotEmpty()) {
            blockDao.upsertBlocks(toInsert)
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
        }
        return Result.success(movedList.size)
    }

    suspend fun startTimerForBlock(blockId: String, nowMillis: Long = System.currentTimeMillis()): Result<Long> {
        val block = blockDao.getBlockById(blockId)
            ?: return Result.failure(IllegalArgumentException("باکس یافت نشد."))

        // Ensure no other block remains stuck IN_PROGRESS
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
    ): StudyBlockEntity? {
        return database.withTransaction {
            val block = blockDao.getBlockById(blockId) ?: return@withTransaction null
            val alreadyCompleted = block.status == BlockStatus.COMPLETED
            val completedBlock = block.copy(
                status = BlockStatus.COMPLETED,
                actualEndEpochMillis = block.actualEndEpochMillis ?: completedAtMillis,
                pausedRemainingMillis = null,
                updatedAtMillis = completedAtMillis
            )
            blockDao.upsertBlock(completedBlock)

            val timer = settingsStore.getTimerStateOnce()
            if (timer.blockId == blockId) {
                settingsStore.clearTimerState()
            }

            if (block.type == BlockType.STUDY && !alreadyCompleted) {
                // 1. Automatically record in StudiedTopicLogEntity (deduplicated by blockId)
                val logEntry = StudiedTopicLogEntity(
                    id = UUID.randomUUID().toString(),
                    blockId = block.id,
                    dateIso = block.dateIso,
                    subjectId = block.subjectId,
                    subjectName = block.subjectName,
                    subjectColorHex = block.subjectColorHex,
                    topicTitle = block.topicTitle,
                    durationMinutes = block.durationMinutes,
                    isReview = block.isReviewSession,
                    reviewStage = block.reviewStage,
                    qualityRating = block.qualityRating,
                    completionProgressPercent = block.completionProgressPercent,
                    notes = block.notes,
                    studiedAtMillis = completedAtMillis
                )
                topicLogDao.insertLogIgnore(logEntry)

                // 2. Spaced repetition integration
                if (block.isReviewSession && block.reviewScheduleId != null && block.reviewStage != null) {
                    val schedule = reviewDao.getById(block.reviewScheduleId)
                    if (schedule != null) {
                        val updatedSchedule = ScheduleEngine.updateReviewStage(
                            schedule = schedule,
                            stage = block.reviewStage,
                            completed = true,
                            actionDateIso = block.dateIso,
                            note = block.notes
                        )
                        reviewDao.upsertReview(updatedSchedule)
                    }
                } else if (!block.isReviewSession) {
                    // New initial study -> create independent 1-3-7-40-90 cycle (unique per sourceBlockId)
                    val newSchedule = ScheduleEngine.createInitialReviewSchedule(
                        id = UUID.randomUUID().toString(),
                        block = completedBlock
                    )
                    reviewDao.insertIgnore(newSchedule)
                }
            }
            completedBlock
        }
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
        return Result.success(Unit)
    }

    suspend fun deleteReview(reviewId: String) {
        reviewDao.deleteById(reviewId)
    }

    suspend fun exportBackupPayload(): BackupPayload {
        val settings = settingsStore.getSettingsOnce()
        return BackupPayload(
            subjects = subjectDao.getAllSubjectsOnce(),
            blocks = blockDao.getAllBlocksOnce(),
            topicLogs = topicLogDao.getAllLogsOnce(),
            reviews = reviewDao.getAllReviewsOnce(),
            studyDayStartMinute = settings.studyDayStartMinute
        )
    }

    suspend fun exportBackupJson(): String = JsonBackupSerializer.serialize(exportBackupPayload())

    suspend fun restoreBackupPayload(payload: BackupPayload): Result<Int> {
        return try {
            database.withTransaction {
                blockDao.clearAllBlocks()
                topicLogDao.clearAllLogs()
                reviewDao.clearAllReviews()
                if (payload.subjects.isNotEmpty()) {
                    subjectDao.insertSubjects(payload.subjects)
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
            ensureDefaultSubjects()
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

    suspend fun setThemeMode(mode: com.example.ui.theme.ThemeMode) = settingsStore.setThemeMode(mode)
    suspend fun setStudyDayStartMinute(minute: Int) = settingsStore.setStudyDayStartMinute(minute)
    suspend fun setSoundEnabled(enabled: Boolean) = settingsStore.setSoundEnabled(enabled)
    suspend fun setVibrationEnabled(enabled: Boolean) = settingsStore.setVibrationEnabled(enabled)
    suspend fun setLastCloudSyncMillis(ts: Long) = settingsStore.setLastCloudSyncMillis(ts)
    suspend fun setClockSyncMode(mode: com.example.core.calendar.ClockSyncMode) = settingsStore.setClockSyncMode(mode)
    suspend fun setAlarmSound(uri: String?, title: String) = settingsStore.setAlarmSound(uri, title)
}
