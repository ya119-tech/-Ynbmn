package com.example.domain

import com.example.core.calendar.JalaliDate
import com.example.core.calendar.toPersianDigits
import com.example.data.local.BlockStatus
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.ReviewStageStatus
import com.example.data.local.StudyBlockEntity
import com.example.data.local.StudyTopicEntity

/**
 * Pure domain engine for schedule conflict detection, smart ripple shifting,
 * drag-and-drop reflowing, and configurable spaced repetition calculations.
 */
object ScheduleEngine {

    val REVIEW_STAGE_OFFSETS = listOf(1, 3, 7, 40, 90)
    const val DEFAULT_OFFSETS_CSV = "1,3,7,40,90"

    val REVIEW_STAGE_LABELS = listOf(
        "مرور اول (۱ روز بعد)",
        "مرور دوم (۳ روز بعد)",
        "مرور سوم (۷ روز بعد)",
        "مرور چهارم (۴۰ روز بعد)",
        "مرور پنجم (۹۰ روز بعد)"
    )

    fun stageShortLabel(stage: Int): String = when (stage) {
        1 -> "مرور اول"
        2 -> "مرور دوم"
        3 -> "مرور سوم"
        4 -> "مرور چهارم"
        5 -> "مرور پنجم"
        else -> "تکمیل شده"
    }

    fun stageLabelWithOffset(stage: Int, offsetDays: Int): String =
        "${stageShortLabel(stage)} (${offsetDays.toPersianDigits()} روز بعد)"

    fun parseOffsetsCsv(csv: String?): List<Int> {
        if (csv.isNullOrBlank()) return REVIEW_STAGE_OFFSETS
        val parsed = csv.split(',', '،', ';', '-', ' ')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it >= 1 }
            .take(5)
        if (parsed.isEmpty()) return REVIEW_STAGE_OFFSETS
        val result = parsed.toMutableList()
        while (result.size < 5) {
            result.add(REVIEW_STAGE_OFFSETS[result.size])
        }
        return result
    }

    fun formatOffsetsCsv(offsets: List<Int>): String {
        val normalized = (0 until 5).map { idx ->
            offsets.getOrElse(idx) { REVIEW_STAGE_OFFSETS[idx] }.coerceIn(1, 3650)
        }
        return normalized.joinToString(",")
    }

    fun hasOverlap(
        existingBlocks: List<StudyBlockEntity>,
        startMinute: Int,
        endMinute: Int,
        excludeBlockId: String? = null
    ): Boolean {
        if (endMinute <= startMinute) return true
        return existingBlocks
            .asSequence()
            .filter { it.id != excludeBlockId && it.status != BlockStatus.CANCELLED }
            .any { existing ->
                startMinute < existing.endMinuteOfDay && endMinute > existing.startMinuteOfDay
            }
    }

    fun findNextAvailableStart(
        existingBlocks: List<StudyBlockEntity>,
        defaultDayStartMinute: Int,
        durationMinutes: Int
    ): Int {
        val active = existingBlocks
            .filter { it.status != BlockStatus.CANCELLED }
            .sortedBy { it.startMinuteOfDay }
        if (active.isEmpty()) return defaultDayStartMinute.coerceIn(0, 1440 - durationMinutes)

        val lastEnd = active.maxOf { it.endMinuteOfDay }
        return if (lastEnd + durationMinutes <= 1440) {
            lastEnd
        } else {
            var cursor = defaultDayStartMinute
            for (block in active) {
                if (cursor + durationMinutes <= block.startMinuteOfDay) {
                    return cursor
                }
                if (block.endMinuteOfDay > cursor) {
                    cursor = block.endMinuteOfDay
                }
            }
            (1440 - durationMinutes).coerceAtLeast(0)
        }
    }

    /**
     * When a block's duration or start time is updated, adjusts the block and smartly ripples
     * subsequent blocks forward/backward so they stay contiguous without overlapping.
     */
    fun updateBlockAndRippleSubsequent(
        blocks: List<StudyBlockEntity>,
        targetId: String,
        newStartMinute: Int,
        newDurationMinutes: Int
    ): List<StudyBlockEntity> {
        val sorted = blocks.sortedWith(compareBy({ it.sortOrder }, { it.startMinuteOfDay }))
        val index = sorted.indexOfFirst { it.id == targetId }
        if (index == -1) return sorted

        val mutable = sorted.toMutableList()
        val oldBlock = mutable[index]
        val clampedStart = newStartMinute.coerceIn(0, 1440 - newDurationMinutes)
        val newEnd = (clampedStart + newDurationMinutes).coerceAtMost(1440)
        val delta = newEnd - oldBlock.endMinuteOfDay

        mutable[index] = oldBlock.copy(
            startMinuteOfDay = clampedStart,
            durationMinutes = newEnd - clampedStart,
            endMinuteOfDay = newEnd,
            updatedAtMillis = System.currentTimeMillis()
        )

        if (delta != 0) {
            var previousEnd = newEnd
            for (i in (index + 1) until mutable.size) {
                val curr = mutable[i]
                if (curr.status == BlockStatus.IN_PROGRESS || curr.status == BlockStatus.COMPLETED) {
                    previousEnd = maxOf(previousEnd, curr.endMinuteOfDay)
                    continue
                }
                val shiftedStart = (curr.startMinuteOfDay + delta).coerceAtLeast(previousEnd)
                val maxStart = (1440 - curr.durationMinutes).coerceAtLeast(0)
                val finalStart = shiftedStart.coerceAtMost(maxStart)
                val finalEnd = (finalStart + curr.durationMinutes).coerceAtMost(1440)
                mutable[i] = curr.copy(
                    startMinuteOfDay = finalStart,
                    endMinuteOfDay = finalEnd,
                    updatedAtMillis = System.currentTimeMillis()
                )
                previousEnd = finalEnd
            }
        }
        return mutable
    }

    /**
     * Reorders blocks (e.g., via Drag & Drop) and recalculates contiguous start/end times
     * starting from the earliest block's start time (or dayStartMinute).
     */
    fun reorderAndReflowBlocks(
        reorderedBlocks: List<StudyBlockEntity>,
        dayStartMinute: Int
    ): List<StudyBlockEntity> {
        if (reorderedBlocks.isEmpty()) return emptyList()
        var cursor = reorderedBlocks.minOfOrNull { it.startMinuteOfDay } ?: dayStartMinute
        return reorderedBlocks.mapIndexed { idx, block ->
            val maxStart = (1440 - block.durationMinutes).coerceAtLeast(0)
            val start = cursor.coerceIn(0, maxStart)
            val end = (start + block.durationMinutes).coerceAtMost(1440)
            cursor = end
            block.copy(
                sortOrder = idx,
                startMinuteOfDay = start,
                endMinuteOfDay = end,
                updatedAtMillis = System.currentTimeMillis()
            )
        }
    }

    fun createInitialReviewSchedule(
        id: String,
        block: StudyBlockEntity,
        offsetsCsv: String = DEFAULT_OFFSETS_CSV
    ): ReviewScheduleEntity {
        val offsets = parseOffsetsCsv(offsetsCsv)
        val firstIso = block.dateIso
        val stage1Due = JalaliDate.plusDaysIso(firstIso, offsets[0])
        return ReviewScheduleEntity(
            id = id,
            sourceBlockId = block.id,
            subjectId = block.subjectId,
            subjectName = block.subjectName,
            subjectColorHex = block.subjectColorHex,
            topicTitle = block.topicTitle,
            firstStudyDateIso = firstIso,
            currentStage = 1,
            nextDueDateIso = stage1Due,
            historyLog = "مطالعه اولیه در ${JalaliDate.fromIso(firstIso).formatMedium()}",
            topicId = block.topicId,
            stageOffsetsCsv = formatOffsetsCsv(offsets),
            anchoredAtMillis = block.actualEndEpochMillis ?: block.updatedAtMillis
        )
    }

    /**
     * Creates a spaced-repetition review schedule strictly anchored to the exact moment
     * the user completed the first study round of the topic (NOT its first session date).
     */
    fun createReviewScheduleFromTopicCompletion(
        id: String,
        topic: StudyTopicEntity,
        sourceBlockId: String,
        completedDateIso: String,
        completedAtMillis: Long
    ): ReviewScheduleEntity {
        val offsets = parseOffsetsCsv(topic.reviewOffsetsCsv)
        val normalizedCsv = formatOffsetsCsv(offsets)
        val stage1Due = JalaliDate.plusDaysIso(completedDateIso, offsets[0])
        return ReviewScheduleEntity(
            id = id,
            sourceBlockId = sourceBlockId,
            subjectId = topic.subjectId,
            subjectName = topic.subjectName,
            subjectColorHex = topic.subjectColorHex,
            topicTitle = topic.title,
            firstStudyDateIso = completedDateIso,
            currentStage = 1,
            nextDueDateIso = stage1Due,
            historyLog = "اتمام دور اول در ${JalaliDate.fromIso(completedDateIso).formatMedium()}",
            createdAtMillis = completedAtMillis,
            updatedAtMillis = completedAtMillis,
            topicId = topic.id,
            stageOffsetsCsv = normalizedCsv,
            anchoredAtMillis = completedAtMillis
        )
    }

    fun recalculateReviewScheduleOffsets(
        schedule: ReviewScheduleEntity,
        newOffsets: List<Int>
    ): ReviewScheduleEntity {
        val normalizedCsv = formatOffsetsCsv(newOffsets)
        val offsets = parseOffsetsCsv(normalizedCsv)
        val statuses = listOf(
            schedule.stage1Status,
            schedule.stage2Status,
            schedule.stage3Status,
            schedule.stage4Status,
            schedule.stage5Status
        )
        val nextIndex = statuses.indexOfFirst { it == ReviewStageStatus.PENDING.name }
        val nextDueIso = if (nextIndex == -1) {
            null
        } else {
            JalaliDate.plusDaysIso(schedule.firstStudyDateIso, offsets[nextIndex])
        }
        return schedule.copy(
            stageOffsetsCsv = normalizedCsv,
            nextDueDateIso = nextDueIso,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    /**
     * Marks the given stage (1..5) as COMPLETED or MISSED, records the date relative to
     * firstStudyDateIso (round-1 completion anchor), and advances currentStage & nextDueDateIso.
     */
    fun updateReviewStage(
        schedule: ReviewScheduleEntity,
        stage: Int,
        completed: Boolean,
        actionDateIso: String = JalaliDate.todayIso(),
        note: String = ""
    ): ReviewScheduleEntity {
        val offsets = parseOffsetsCsv(schedule.stageOffsetsCsv)
        val statusStr = if (completed) ReviewStageStatus.COMPLETED.name else ReviewStageStatus.MISSED.name
        val jalaliAction = JalaliDate.fromIso(actionDateIso).formatMedium()
        val entryText = buildString {
            append(stageShortLabel(stage))
            append(": ")
            append(if (completed) "انجام شد" else "انجام نشد")
            append(" (")
            append(jalaliAction)
            append(")")
            if (note.isNotBlank()) {
                append(" - ")
                append(note)
            }
        }
        val newHistory = if (schedule.historyLog.isBlank()) entryText else "${schedule.historyLog}\n$entryText"

        var s1 = schedule.stage1Status
        var d1 = schedule.stage1DateIso
        var s2 = schedule.stage2Status
        var d2 = schedule.stage2DateIso
        var s3 = schedule.stage3Status
        var d3 = schedule.stage3DateIso
        var s4 = schedule.stage4Status
        var d4 = schedule.stage4DateIso
        var s5 = schedule.stage5Status
        var d5 = schedule.stage5DateIso

        when (stage) {
            1 -> { s1 = statusStr; d1 = actionDateIso }
            2 -> { s2 = statusStr; d2 = actionDateIso }
            3 -> { s3 = statusStr; d3 = actionDateIso }
            4 -> { s4 = statusStr; d4 = actionDateIso }
            5 -> { s5 = statusStr; d5 = actionDateIso }
        }

        val statuses = listOf(s1, s2, s3, s4, s5)
        val nextIndex = statuses.indexOfFirst { it == ReviewStageStatus.PENDING.name }
        val nextStage = if (nextIndex == -1) 6 else nextIndex + 1
        val nextDueIso = if (nextIndex == -1) {
            null
        } else {
            JalaliDate.plusDaysIso(schedule.firstStudyDateIso, offsets[nextIndex])
        }

        return schedule.copy(
            currentStage = nextStage,
            nextDueDateIso = nextDueIso,
            stage1Status = s1, stage1DateIso = d1,
            stage2Status = s2, stage2DateIso = d2,
            stage3Status = s3, stage3DateIso = d3,
            stage4Status = s4, stage4DateIso = d4,
            stage5Status = s5, stage5DateIso = d5,
            historyLog = newHistory,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    fun stageDueDateIso(
        anchorDateIso: String,
        stage: Int,
        offsetsCsv: String = DEFAULT_OFFSETS_CSV
    ): String {
        val offsets = parseOffsetsCsv(offsetsCsv)
        val offset = offsets.getOrElse(stage - 1) { 1 }
        return JalaliDate.plusDaysIso(anchorDateIso, offset)
    }
}
