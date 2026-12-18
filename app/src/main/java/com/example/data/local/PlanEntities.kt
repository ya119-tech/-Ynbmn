package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

enum class BlockType(val labelFa: String) {
    STUDY("مطالعه"),
    BREAK("استراحت")
}

enum class BlockStatus(val labelFa: String) {
    NOT_STARTED("انجام نشده"),
    IN_PROGRESS("در حال انجام"),
    COMPLETED("تکمیل شده"),
    CANCELLED("انجام نشده به علت لغو")
}

enum class ReviewStageStatus(val labelFa: String) {
    PENDING("در انتظار"),
    COMPLETED("انجام شده"),
    MISSED("انجام نشده")
}

enum class TopicPhase(val labelFa: String) {
    FIRST_ROUND_IN_PROGRESS("در حال مطالعه دور اول"),
    FIRST_ROUND_COMPLETED("اتمام دور اول"),
    IN_REVIEW("مرحله مرور")
}

class PlanTypeConverters {
    @TypeConverter
    fun fromBlockType(value: BlockType): String = value.name

    @TypeConverter
    fun toBlockType(raw: String): BlockType =
        enumValues<BlockType>().firstOrNull { it.name == raw } ?: BlockType.STUDY

    @TypeConverter
    fun fromBlockStatus(value: BlockStatus): String = value.name

    @TypeConverter
    fun toBlockStatus(raw: String): BlockStatus =
        enumValues<BlockStatus>().firstOrNull { it.name == raw } ?: BlockStatus.NOT_STARTED

    @TypeConverter
    fun fromTopicPhase(value: TopicPhase): String = value.name

    @TypeConverter
    fun toTopicPhase(raw: String): TopicPhase =
        enumValues<TopicPhase>().firstOrNull { it.name == raw } ?: TopicPhase.FIRST_ROUND_IN_PROGRESS
}

@Entity(tableName = "subjects")
data class SubjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val colorHex: Long,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "study_topics",
    indices = [
        Index(value = ["subjectId"]),
        Index(value = ["phase"])
    ]
)
data class StudyTopicEntity(
    @PrimaryKey val id: String,
    val subjectId: String?,
    val subjectName: String,
    val subjectColorHex: Long,
    val title: String,
    val phase: String = TopicPhase.FIRST_ROUND_IN_PROGRESS.name,
    val firstRoundCompletedAtMillis: Long? = null,
    val firstRoundCompletedDateIso: String? = null,
    val reviewOffsetsCsv: String = "1,3,7,40,90",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "study_blocks",
    indices = [
        Index(value = ["dateIso", "sortOrder"]),
        Index(value = ["reviewScheduleId"])
    ]
)
data class StudyBlockEntity(
    @PrimaryKey val id: String,
    val dateIso: String,
    val sortOrder: Int,
    val startMinuteOfDay: Int,
    val durationMinutes: Int,
    val endMinuteOfDay: Int,
    val type: BlockType,
    val subjectId: String?,
    val subjectName: String,
    val subjectColorHex: Long,
    val topicTitle: String,
    val notes: String = "",
    val status: BlockStatus = BlockStatus.NOT_STARTED,
    val isReviewSession: Boolean = false,
    val reviewScheduleId: String? = null,
    val reviewStage: Int? = null,
    val qualityRating: Int? = null,
    val completionProgressPercent: Int? = null,
    val actualStartEpochMillis: Long? = null,
    val actualEndEpochMillis: Long? = null,
    val pausedRemainingMillis: Long? = null,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val topicId: String? = null,
    val isContinuation: Boolean = false
)

@Entity(
    tableName = "studied_topic_logs",
    indices = [
        Index(value = ["dateIso"]),
        Index(value = ["blockId"], unique = true)
    ]
)
data class StudiedTopicLogEntity(
    @PrimaryKey val id: String,
    val blockId: String,
    val dateIso: String,
    val subjectId: String?,
    val subjectName: String,
    val subjectColorHex: Long,
    val topicTitle: String,
    val durationMinutes: Int,
    val isReview: Boolean = false,
    val reviewStage: Int? = null,
    val qualityRating: Int? = null,
    val completionProgressPercent: Int? = null,
    val notes: String = "",
    val studiedAtMillis: Long = System.currentTimeMillis(),
    val topicId: String? = null
)

@Entity(
    tableName = "review_schedules",
    indices = [
        Index(value = ["nextDueDateIso"]),
        Index(value = ["sourceBlockId"], unique = true)
    ]
)
data class ReviewScheduleEntity(
    @PrimaryKey val id: String,
    val sourceBlockId: String,
    val subjectId: String?,
    val subjectName: String,
    val subjectColorHex: Long,
    val topicTitle: String,
    val firstStudyDateIso: String,
    val currentStage: Int = 1, // 1..5, 6 means all stages processed
    val nextDueDateIso: String?,
    val stage1Status: String = ReviewStageStatus.PENDING.name,
    val stage1DateIso: String? = null,
    val stage2Status: String = ReviewStageStatus.PENDING.name,
    val stage2DateIso: String? = null,
    val stage3Status: String = ReviewStageStatus.PENDING.name,
    val stage3DateIso: String? = null,
    val stage4Status: String = ReviewStageStatus.PENDING.name,
    val stage4DateIso: String? = null,
    val stage5Status: String = ReviewStageStatus.PENDING.name,
    val stage5DateIso: String? = null,
    val historyLog: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val topicId: String? = null,
    val stageOffsetsCsv: String = "1,3,7,40,90",
    val anchoredAtMillis: Long? = null
)
