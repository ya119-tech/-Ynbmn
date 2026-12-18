package com.example.domain

import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.StudiedTopicLogEntity
import com.example.data.local.StudyBlockEntity
import com.example.data.local.StudyTopicEntity
import com.example.data.local.SubjectEntity
import com.example.data.local.TopicPhase
import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val subjects: List<SubjectEntity>,
    val blocks: List<StudyBlockEntity>,
    val topicLogs: List<StudiedTopicLogEntity>,
    val reviews: List<ReviewScheduleEntity>,
    val studyDayStartMinute: Int = 480,
    val studyTopics: List<StudyTopicEntity> = emptyList(),
    val completedDayDates: Set<String> = emptySet()
)

object JsonBackupSerializer {
    private const val BACKUP_SCHEMA_VERSION = 2

    fun serialize(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("version", BACKUP_SCHEMA_VERSION)
        root.put("exportedAtMillis", System.currentTimeMillis())
        root.put("studyDayStartMinute", payload.studyDayStartMinute)

        val subjectsArr = JSONArray()
        payload.subjects.forEach { s ->
            subjectsArr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("colorHex", s.colorHex)
                put("createdAtMillis", s.createdAtMillis)
            })
        }
        root.put("subjects", subjectsArr)

        val topicsArr = JSONArray()
        payload.studyTopics.forEach { t ->
            topicsArr.put(JSONObject().apply {
                put("id", t.id)
                put("subjectId", t.subjectId ?: JSONObject.NULL)
                put("subjectName", t.subjectName)
                put("subjectColorHex", t.subjectColorHex)
                put("title", t.title)
                put("phase", t.phase)
                put("firstRoundCompletedAtMillis", t.firstRoundCompletedAtMillis ?: JSONObject.NULL)
                put("firstRoundCompletedDateIso", t.firstRoundCompletedDateIso ?: JSONObject.NULL)
                put("reviewOffsetsCsv", t.reviewOffsetsCsv)
                put("createdAtMillis", t.createdAtMillis)
                put("updatedAtMillis", t.updatedAtMillis)
            })
        }
        root.put("studyTopics", topicsArr)

        val completedDaysArr = JSONArray()
        payload.completedDayDates.sorted().forEach { completedDaysArr.put(it) }
        root.put("completedDayDates", completedDaysArr)

        val blocksArr = JSONArray()
        payload.blocks.forEach { b ->
            blocksArr.put(JSONObject().apply {
                put("id", b.id)
                put("dateIso", b.dateIso)
                put("sortOrder", b.sortOrder)
                put("startMinuteOfDay", b.startMinuteOfDay)
                put("durationMinutes", b.durationMinutes)
                put("endMinuteOfDay", b.endMinuteOfDay)
                put("type", b.type.name)
                put("subjectId", b.subjectId ?: JSONObject.NULL)
                put("subjectName", b.subjectName)
                put("subjectColorHex", b.subjectColorHex)
                put("topicTitle", b.topicTitle)
                put("notes", b.notes)
                put("status", b.status.name)
                put("isReviewSession", b.isReviewSession)
                put("reviewScheduleId", b.reviewScheduleId ?: JSONObject.NULL)
                put("reviewStage", b.reviewStage ?: JSONObject.NULL)
                put("qualityRating", b.qualityRating ?: JSONObject.NULL)
                put("completionProgressPercent", b.completionProgressPercent ?: JSONObject.NULL)
                put("actualStartEpochMillis", b.actualStartEpochMillis ?: JSONObject.NULL)
                put("actualEndEpochMillis", b.actualEndEpochMillis ?: JSONObject.NULL)
                put("pausedRemainingMillis", b.pausedRemainingMillis ?: JSONObject.NULL)
                put("updatedAtMillis", b.updatedAtMillis)
                put("topicId", b.topicId ?: JSONObject.NULL)
                put("isContinuation", b.isContinuation)
            })
        }
        root.put("blocks", blocksArr)

        val logsArr = JSONArray()
        payload.topicLogs.forEach { l ->
            logsArr.put(JSONObject().apply {
                put("id", l.id)
                put("blockId", l.blockId)
                put("dateIso", l.dateIso)
                put("subjectId", l.subjectId ?: JSONObject.NULL)
                put("subjectName", l.subjectName)
                put("subjectColorHex", l.subjectColorHex)
                put("topicTitle", l.topicTitle)
                put("durationMinutes", l.durationMinutes)
                put("isReview", l.isReview)
                put("reviewStage", l.reviewStage ?: JSONObject.NULL)
                put("qualityRating", l.qualityRating ?: JSONObject.NULL)
                put("completionProgressPercent", l.completionProgressPercent ?: JSONObject.NULL)
                put("notes", l.notes)
                put("studiedAtMillis", l.studiedAtMillis)
                put("topicId", l.topicId ?: JSONObject.NULL)
            })
        }
        root.put("topicLogs", logsArr)

        val reviewsArr = JSONArray()
        payload.reviews.forEach { r ->
            reviewsArr.put(JSONObject().apply {
                put("id", r.id)
                put("sourceBlockId", r.sourceBlockId)
                put("subjectId", r.subjectId ?: JSONObject.NULL)
                put("subjectName", r.subjectName)
                put("subjectColorHex", r.subjectColorHex)
                put("topicTitle", r.topicTitle)
                put("firstStudyDateIso", r.firstStudyDateIso)
                put("currentStage", r.currentStage)
                put("nextDueDateIso", r.nextDueDateIso ?: JSONObject.NULL)
                put("stage1Status", r.stage1Status)
                put("stage1DateIso", r.stage1DateIso ?: JSONObject.NULL)
                put("stage2Status", r.stage2Status)
                put("stage2DateIso", r.stage2DateIso ?: JSONObject.NULL)
                put("stage3Status", r.stage3Status)
                put("stage3DateIso", r.stage3DateIso ?: JSONObject.NULL)
                put("stage4Status", r.stage4Status)
                put("stage4DateIso", r.stage4DateIso ?: JSONObject.NULL)
                put("stage5Status", r.stage5Status)
                put("stage5DateIso", r.stage5DateIso ?: JSONObject.NULL)
                put("historyLog", r.historyLog)
                put("createdAtMillis", r.createdAtMillis)
                put("updatedAtMillis", r.updatedAtMillis)
                put("topicId", r.topicId ?: JSONObject.NULL)
                put("stageOffsetsCsv", r.stageOffsetsCsv)
                put("anchoredAtMillis", r.anchoredAtMillis ?: JSONObject.NULL)
            })
        }
        root.put("reviews", reviewsArr)

        return root.toString(2)
    }

    fun deserialize(jsonText: String): BackupPayload {
        val root = JSONObject(jsonText)
        val dayStart = root.optInt("studyDayStartMinute", 480)

        val subjects = mutableListOf<SubjectEntity>()
        val subjectsArr = root.optJSONArray("subjects") ?: JSONArray()
        for (i in 0 until subjectsArr.length()) {
            val o = subjectsArr.getJSONObject(i)
            subjects.add(
                SubjectEntity(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    colorHex = o.getLong("colorHex"),
                    createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis())
                )
            )
        }

        val studyTopics = mutableListOf<StudyTopicEntity>()
        val topicsArr = root.optJSONArray("studyTopics") ?: JSONArray()
        for (i in 0 until topicsArr.length()) {
            val o = topicsArr.getJSONObject(i)
            val phaseRaw = o.optString("phase", TopicPhase.FIRST_ROUND_IN_PROGRESS.name)
            val phase = enumValues<TopicPhase>().firstOrNull { it.name == phaseRaw }?.name
                ?: TopicPhase.FIRST_ROUND_IN_PROGRESS.name
            studyTopics.add(
                StudyTopicEntity(
                    id = o.getString("id"),
                    subjectId = o.optNullableString("subjectId"),
                    subjectName = o.getString("subjectName"),
                    subjectColorHex = o.getLong("subjectColorHex"),
                    title = o.getString("title"),
                    phase = phase,
                    firstRoundCompletedAtMillis = o.optNullableLong("firstRoundCompletedAtMillis"),
                    firstRoundCompletedDateIso = o.optNullableString("firstRoundCompletedDateIso"),
                    reviewOffsetsCsv = o.optString("reviewOffsetsCsv", ScheduleEngine.DEFAULT_OFFSETS_CSV),
                    createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                    updatedAtMillis = o.optLong("updatedAtMillis", System.currentTimeMillis())
                )
            )
        }

        val completedDayDates = mutableSetOf<String>()
        val completedDaysArr = root.optJSONArray("completedDayDates") ?: JSONArray()
        for (i in 0 until completedDaysArr.length()) {
            completedDaysArr.optString(i).takeIf { it.isNotBlank() }?.let { completedDayDates.add(it) }
        }

        val blocks = mutableListOf<StudyBlockEntity>()
        val blocksArr = root.optJSONArray("blocks") ?: JSONArray()
        for (i in 0 until blocksArr.length()) {
            val o = blocksArr.getJSONObject(i)
            val statusRaw = o.optString("status", BlockStatus.NOT_STARTED.name)
            val status = enumValues<BlockStatus>().firstOrNull { it.name == statusRaw } ?: BlockStatus.NOT_STARTED
            val typeRaw = o.optString("type", BlockType.STUDY.name)
            val type = enumValues<BlockType>().firstOrNull { it.name == typeRaw } ?: BlockType.STUDY
            blocks.add(
                StudyBlockEntity(
                    id = o.getString("id"),
                    dateIso = o.getString("dateIso"),
                    sortOrder = o.optInt("sortOrder", i),
                    startMinuteOfDay = o.getInt("startMinuteOfDay"),
                    durationMinutes = o.getInt("durationMinutes"),
                    endMinuteOfDay = o.getInt("endMinuteOfDay"),
                    type = type,
                    subjectId = o.optNullableString("subjectId"),
                    subjectName = o.getString("subjectName"),
                    subjectColorHex = o.getLong("subjectColorHex"),
                    topicTitle = o.optString("topicTitle", ""),
                    notes = o.optString("notes", ""),
                    status = status,
                    isReviewSession = o.optBoolean("isReviewSession", false),
                    reviewScheduleId = o.optNullableString("reviewScheduleId"),
                    reviewStage = o.optNullableInt("reviewStage"),
                    qualityRating = o.optNullableInt("qualityRating"),
                    completionProgressPercent = o.optNullableInt("completionProgressPercent"),
                    actualStartEpochMillis = o.optNullableLong("actualStartEpochMillis"),
                    actualEndEpochMillis = o.optNullableLong("actualEndEpochMillis"),
                    pausedRemainingMillis = o.optNullableLong("pausedRemainingMillis"),
                    updatedAtMillis = o.optLong("updatedAtMillis", System.currentTimeMillis()),
                    topicId = o.optNullableString("topicId"),
                    isContinuation = o.optBoolean("isContinuation", false)
                )
            )
        }

        val logs = mutableListOf<StudiedTopicLogEntity>()
        val logsArr = root.optJSONArray("topicLogs") ?: JSONArray()
        for (i in 0 until logsArr.length()) {
            val o = logsArr.getJSONObject(i)
            logs.add(
                StudiedTopicLogEntity(
                    id = o.getString("id"),
                    blockId = o.getString("blockId"),
                    dateIso = o.getString("dateIso"),
                    subjectId = o.optNullableString("subjectId"),
                    subjectName = o.getString("subjectName"),
                    subjectColorHex = o.getLong("subjectColorHex"),
                    topicTitle = o.getString("topicTitle"),
                    durationMinutes = o.getInt("durationMinutes"),
                    isReview = o.optBoolean("isReview", false),
                    reviewStage = o.optNullableInt("reviewStage"),
                    qualityRating = o.optNullableInt("qualityRating"),
                    completionProgressPercent = o.optNullableInt("completionProgressPercent"),
                    notes = o.optString("notes", ""),
                    studiedAtMillis = o.optLong("studiedAtMillis", System.currentTimeMillis()),
                    topicId = o.optNullableString("topicId")
                )
            )
        }

        val reviews = mutableListOf<ReviewScheduleEntity>()
        val reviewsArr = root.optJSONArray("reviews") ?: JSONArray()
        for (i in 0 until reviewsArr.length()) {
            val o = reviewsArr.getJSONObject(i)
            reviews.add(
                ReviewScheduleEntity(
                    id = o.getString("id"),
                    sourceBlockId = o.getString("sourceBlockId"),
                    subjectId = o.optNullableString("subjectId"),
                    subjectName = o.getString("subjectName"),
                    subjectColorHex = o.getLong("subjectColorHex"),
                    topicTitle = o.getString("topicTitle"),
                    firstStudyDateIso = o.getString("firstStudyDateIso"),
                    currentStage = o.optInt("currentStage", 1),
                    nextDueDateIso = o.optNullableString("nextDueDateIso"),
                    stage1Status = o.optString("stage1Status", "PENDING"),
                    stage1DateIso = o.optNullableString("stage1DateIso"),
                    stage2Status = o.optString("stage2Status", "PENDING"),
                    stage2DateIso = o.optNullableString("stage2DateIso"),
                    stage3Status = o.optString("stage3Status", "PENDING"),
                    stage3DateIso = o.optNullableString("stage3DateIso"),
                    stage4Status = o.optString("stage4Status", "PENDING"),
                    stage4DateIso = o.optNullableString("stage4DateIso"),
                    stage5Status = o.optString("stage5Status", "PENDING"),
                    stage5DateIso = o.optNullableString("stage5DateIso"),
                    historyLog = o.optString("historyLog", ""),
                    createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                    updatedAtMillis = o.optLong("updatedAtMillis", System.currentTimeMillis()),
                    topicId = o.optNullableString("topicId"),
                    stageOffsetsCsv = o.optString("stageOffsetsCsv", ScheduleEngine.DEFAULT_OFFSETS_CSV),
                    anchoredAtMillis = o.optNullableLong("anchoredAtMillis")
                )
            )
        }

        return BackupPayload(
            subjects = subjects,
            blocks = blocks,
            topicLogs = logs,
            reviews = reviews,
            studyDayStartMinute = dayStart,
            studyTopics = studyTopics,
            completedDayDates = completedDayDates
        )
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it != "null" && it.isNotBlank() }

    private fun JSONObject.optNullableInt(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key)

    private fun JSONObject.optNullableLong(key: String): Long? =
        if (!has(key) || isNull(key)) null else optLong(key)
}
