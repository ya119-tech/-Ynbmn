package com.example.domain

import com.example.core.calendar.JalaliDate
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.ReviewStageStatus
import com.example.data.local.StudyBlockEntity

/**
 * Pure domain engine for schedule conflict detection, smart ripple shifting,
 * drag-and-drop reflowing, and 1-3-7-40-90 day spaced repetition calculations.
 */
object ScheduleEngine {

    val REVIEW_STAGE_OFFSETS = listOf(1, 3, 7, 40, 90)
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
            // Look for an earlier gap starting from defaultDayStartMinute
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
        block: StudyBlockEntity
    ): ReviewScheduleEntity {
        val firstIso = block.dateIso
        val stage1Due = JalaliDate.plusDaysIso(firstIso, REVIEW_STAGE_OFFSETS[0])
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
            historyLog = "مطالعه اولیه در ${JalaliDate.fromIso(firstIso).formatMedium()}"
        )
    }

    /**
     * Marks the given stage (1..5) as COMPLETED or MISSED, records the date relative to
     * firstStudyDateIso, and advances currentStage & nextDueDateIso to the next pending stage.
     */
    fun updateReviewStage(
        schedule: ReviewScheduleEntity,
        stage: Int,
        completed: Boolean,
        actionDateIso: String = JalaliDate.todayIso(),
        note: String = ""
    ): ReviewScheduleEntity {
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
            JalaliDate.plusDaysIso(schedule.firstStudyDateIso, REVIEW_STAGE_OFFSETS[nextIndex])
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

    fun stageDueDateIso(firstStudyDateIso: String, stage: Int): String {
        val offset = REVIEW_STAGE_OFFSETS.getOrElse(stage - 1) { 1 }
        return JalaliDate.plusDaysIso(firstStudyDateIso, offset)
    }
}
