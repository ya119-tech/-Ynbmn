package com.example.cloud

import android.content.Context
import android.os.Build
import androidx.annotation.Keep
import com.example.R
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.ReviewScheduleEntity
import com.example.data.local.StudiedTopicLogEntity
import com.example.data.local.StudyBlockEntity
import com.example.data.local.SubjectEntity
import com.example.domain.BackupPayload
import com.example.domain.StudyRepository
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

@Keep
@IgnoreExtraProperties
data class CloudSyncMeta(
    val userId: String = "",
    val studyDayStartMinute: Long = 480L,
    val deviceLabel: String = "",
    val blocksCount: Long = 0L,
    val reviewsCount: Long = 0L,
    val logsCount: Long = 0L,
    val updatedAt: Timestamp? = null
)

data class CloudSyncResult(
    val syncedBlocks: Int,
    val syncedReviews: Int,
    val syncedLogs: Int
)

class CloudSyncRepository(
    private val db: FirebaseFirestore,
    private val localRepository: StudyRepository,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context, localRepository: StudyRepository) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        localRepository = localRepository
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("برای پشتیبان‌گیری ابری ابتدا وارد حساب گوگل شوید.")
    }

    fun observeSyncMeta(userId: String): Flow<CloudSyncMeta?> = flow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank() || uid != userId) {
            emit(null)
            return@flow
        }
        val docRef = db.collection("users").document(userId)
            .collection("sync_meta").document("settings")
        emitAll(
            docRef.snapshots().map { snapshot ->
                if (!snapshot.exists()) {
                    null
                } else {
                    CloudSyncMeta(
                        userId = snapshot.getString("userId") ?: userId,
                        studyDayStartMinute = snapshot.getLong("studyDayStartMinute") ?: 480L,
                        deviceLabel = snapshot.getString("deviceLabel") ?: "",
                        blocksCount = snapshot.getLong("blocksCount") ?: 0L,
                        reviewsCount = snapshot.getLong("reviewsCount") ?: 0L,
                        logsCount = snapshot.getLong("logsCount") ?: 0L,
                        updatedAt = snapshot.getTimestamp(
                            "updatedAt",
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    )
                }
            }
        )
    }

    suspend fun backupToCloud(): Result<CloudSyncResult> {
        var currentPath = "users/unknown"
        return try {
            val uid = requireUserId()
            val payload = localRepository.exportBackupPayload()
            val userDoc = db.collection("users").document(uid)

            // Fetch existing IDs so creates vs updates preserve immutable createdAt
            currentPath = "users/$uid/subjects"
            val existingSubjectIds = userDoc.collection("subjects").get().awaitTask().documents.map { it.id }.toSet()
            currentPath = "users/$uid/blocks"
            val existingBlockIds = userDoc.collection("blocks").get().awaitTask().documents.map { it.id }.toSet()
            currentPath = "users/$uid/topic_logs"
            val existingLogIds = userDoc.collection("topic_logs").get().awaitTask().documents.map { it.id }.toSet()
            currentPath = "users/$uid/reviews"
            val existingReviewIds = userDoc.collection("reviews").get().awaitTask().documents.map { it.id }.toSet()
            currentPath = "users/$uid/sync_meta/settings"
            val metaExists = userDoc.collection("sync_meta").document("settings").get().awaitTask().exists()

            val operations = mutableListOf<Pair<Boolean, Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>>>>()

            payload.subjects.forEach { s ->
                val ref = userDoc.collection("subjects").document(s.id)
                if (s.id in existingSubjectIds) {
                    operations.add(
                        false to (ref to mapOf(
                            "name" to s.name.take(100),
                            "colorHex" to s.colorHex,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ))
                    )
                } else {
                    operations.add(
                        true to (ref to mapOf(
                            "userId" to uid,
                            "name" to s.name.take(100),
                            "colorHex" to s.colorHex,
                            "clientCreatedAtMillis" to s.createdAtMillis,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        ))
                    )
                }
            }

            payload.blocks.forEach { b ->
                val ref = userDoc.collection("blocks").document(b.id)
                val baseMap = mutableMapOf<String, Any?>(
                    "dateIso" to b.dateIso,
                    "sortOrder" to b.sortOrder.coerceIn(0, 500),
                    "startMinuteOfDay" to b.startMinuteOfDay.coerceIn(0, 1439),
                    "durationMinutes" to b.durationMinutes.coerceIn(1, 720),
                    "endMinuteOfDay" to b.endMinuteOfDay.coerceIn(1, 1440),
                    "type" to b.type.name,
                    "subjectId" to b.subjectId?.take(128),
                    "subjectName" to b.subjectName.take(120).ifBlank { "مطالعه" },
                    "subjectColorHex" to b.subjectColorHex,
                    "topicTitle" to b.topicTitle.take(250),
                    "notes" to b.notes.take(1500),
                    "status" to b.status.name,
                    "reviewSession" to b.isReviewSession,
                    "reviewScheduleId" to b.reviewScheduleId?.take(128),
                    "reviewStage" to b.reviewStage?.coerceIn(1, 5),
                    "qualityRating" to b.qualityRating?.coerceIn(1, 5),
                    "completionProgressPercent" to b.completionProgressPercent?.coerceIn(0, 100),
                    "updatedAtMillis" to b.updatedAtMillis,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (b.id in existingBlockIds) {
                    val clean = baseMap.filterValues { it != null } as Map<String, Any>
                    operations.add(false to (ref to clean))
                } else {
                    baseMap["userId"] = uid
                    baseMap["createdAt"] = FieldValue.serverTimestamp()
                    val clean = baseMap.filterValues { it != null } as Map<String, Any>
                    operations.add(true to (ref to clean))
                }
            }

            payload.topicLogs.forEach { l ->
                val ref = userDoc.collection("topic_logs").document(l.id)
                if (l.id in existingLogIds) {
                    val clean = mapOf<String, Any?>(
                        "subjectId" to l.subjectId?.take(128),
                        "subjectName" to l.subjectName.take(120).ifBlank { "مطالعه" },
                        "subjectColorHex" to l.subjectColorHex,
                        "topicTitle" to l.topicTitle.take(250).ifBlank { "مبحث" },
                        "durationMinutes" to l.durationMinutes.coerceIn(1, 720),
                        "qualityRating" to l.qualityRating?.coerceIn(1, 5),
                        "completionProgressPercent" to l.completionProgressPercent?.coerceIn(0, 100),
                        "notes" to l.notes.take(1500),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null } as Map<String, Any>
                    operations.add(false to (ref to clean))
                } else {
                    val clean = mapOf<String, Any?>(
                        "userId" to uid,
                        "blockId" to l.blockId.take(128),
                        "dateIso" to l.dateIso,
                        "subjectId" to l.subjectId?.take(128),
                        "subjectName" to l.subjectName.take(120).ifBlank { "مطالعه" },
                        "subjectColorHex" to l.subjectColorHex,
                        "topicTitle" to l.topicTitle.take(250).ifBlank { "مبحث" },
                        "durationMinutes" to l.durationMinutes.coerceIn(1, 720),
                        "reviewLog" to l.isReview,
                        "reviewStage" to l.reviewStage?.coerceIn(1, 5),
                        "qualityRating" to l.qualityRating?.coerceIn(1, 5),
                        "completionProgressPercent" to l.completionProgressPercent?.coerceIn(0, 100),
                        "notes" to l.notes.take(1500),
                        "studiedAtMillis" to l.studiedAtMillis,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null } as Map<String, Any>
                    operations.add(true to (ref to clean))
                }
            }

            payload.reviews.forEach { r ->
                val ref = userDoc.collection("reviews").document(r.id)
                val mutableFields = mutableMapOf<String, Any?>(
                    "subjectId" to r.subjectId?.take(128),
                    "subjectName" to r.subjectName.take(120).ifBlank { "مطالعه" },
                    "subjectColorHex" to r.subjectColorHex,
                    "topicTitle" to r.topicTitle.take(250).ifBlank { "مبحث" },
                    "currentStage" to r.currentStage.coerceIn(1, 6),
                    "nextDueDateIso" to r.nextDueDateIso,
                    "stage1Status" to r.stage1Status,
                    "stage1DateIso" to r.stage1DateIso,
                    "stage2Status" to r.stage2Status,
                    "stage2DateIso" to r.stage2DateIso,
                    "stage3Status" to r.stage3Status,
                    "stage3DateIso" to r.stage3DateIso,
                    "stage4Status" to r.stage4Status,
                    "stage4DateIso" to r.stage4DateIso,
                    "stage5Status" to r.stage5Status,
                    "stage5DateIso" to r.stage5DateIso,
                    "historyLog" to r.historyLog.take(4000),
                    "updatedAtMillis" to r.updatedAtMillis,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (r.id in existingReviewIds) {
                    val clean = mutableFields.filterValues { it != null } as Map<String, Any>
                    operations.add(false to (ref to clean))
                } else {
                    mutableFields["userId"] = uid
                    mutableFields["sourceBlockId"] = r.sourceBlockId.take(128)
                    mutableFields["firstStudyDateIso"] = r.firstStudyDateIso
                    mutableFields["clientCreatedAtMillis"] = r.createdAtMillis
                    mutableFields["createdAt"] = FieldValue.serverTimestamp()
                    val clean = mutableFields.filterValues { it != null } as Map<String, Any>
                    operations.add(true to (ref to clean))
                }
            }

            val metaRef = userDoc.collection("sync_meta").document("settings")
            val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80).ifBlank { "Android" }
            if (metaExists) {
                operations.add(
                    false to (metaRef to mapOf(
                        "studyDayStartMinute" to payload.studyDayStartMinute.coerceIn(0, 1439),
                        "deviceLabel" to deviceName,
                        "blocksCount" to payload.blocks.size,
                        "reviewsCount" to payload.reviews.size,
                        "logsCount" to payload.topicLogs.size,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ))
                )
            } else {
                operations.add(
                    true to (metaRef to mapOf(
                        "userId" to uid,
                        "studyDayStartMinute" to payload.studyDayStartMinute.coerceIn(0, 1439),
                        "deviceLabel" to deviceName,
                        "blocksCount" to payload.blocks.size,
                        "reviewsCount" to payload.reviews.size,
                        "logsCount" to payload.topicLogs.size,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ))
                )
            }

            // Execute in batches of 400
            operations.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { (isCreate, pair) ->
                    val (ref, data) = pair
                    if (isCreate) batch.set(ref, data) else batch.update(ref, data)
                }
                batch.commit().awaitTask()
            }

            localRepository.setLastCloudSyncMillis(System.currentTimeMillis())
            Result.success(
                CloudSyncResult(
                    syncedBlocks = payload.blocks.size,
                    syncedReviews = payload.reviews.size,
                    syncedLogs = payload.topicLogs.size
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    suspend fun restoreFromCloud(): Result<CloudSyncResult> {
        var currentPath = "users/unknown"
        return try {
            val uid = requireUserId()
            val userDoc = db.collection("users").document(uid)

            currentPath = "users/$uid/subjects"
            val subjectDocs = userDoc.collection("subjects").get().awaitTask().documents
            val subjects = subjectDocs.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                SubjectEntity(
                    id = doc.id,
                    name = data["name"] as? String ?: return@mapNotNull null,
                    colorHex = (data["colorHex"] as? Number)?.toLong() ?: 0xFF0F766EL,
                    createdAtMillis = (data["clientCreatedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis()
                )
            }

            currentPath = "users/$uid/blocks"
            val blockDocs = userDoc.collection("blocks").get().awaitTask().documents
            val blocks = blockDocs.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                val typeRaw = data["type"] as? String ?: BlockType.STUDY.name
                val statusRaw = data["status"] as? String ?: BlockStatus.NOT_STARTED.name
                StudyBlockEntity(
                    id = doc.id,
                    dateIso = data["dateIso"] as? String ?: return@mapNotNull null,
                    sortOrder = (data["sortOrder"] as? Number)?.toInt() ?: 0,
                    startMinuteOfDay = (data["startMinuteOfDay"] as? Number)?.toInt() ?: 480,
                    durationMinutes = (data["durationMinutes"] as? Number)?.toInt() ?: 45,
                    endMinuteOfDay = (data["endMinuteOfDay"] as? Number)?.toInt() ?: 525,
                    type = enumValues<BlockType>().firstOrNull { it.name == typeRaw } ?: BlockType.STUDY,
                    subjectId = data["subjectId"] as? String,
                    subjectName = data["subjectName"] as? String ?: "مطالعه",
                    subjectColorHex = (data["subjectColorHex"] as? Number)?.toLong() ?: 0xFF0F766EL,
                    topicTitle = data["topicTitle"] as? String ?: "",
                    notes = data["notes"] as? String ?: "",
                    status = enumValues<BlockStatus>().firstOrNull { it.name == statusRaw } ?: BlockStatus.NOT_STARTED,
                    isReviewSession = data["reviewSession"] as? Boolean ?: false,
                    reviewScheduleId = data["reviewScheduleId"] as? String,
                    reviewStage = (data["reviewStage"] as? Number)?.toInt(),
                    qualityRating = (data["qualityRating"] as? Number)?.toInt(),
                    completionProgressPercent = (data["completionProgressPercent"] as? Number)?.toInt(),
                    updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis()
                )
            }

            currentPath = "users/$uid/topic_logs"
            val logDocs = userDoc.collection("topic_logs").get().awaitTask().documents
            val logs = logDocs.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                StudiedTopicLogEntity(
                    id = doc.id,
                    blockId = data["blockId"] as? String ?: return@mapNotNull null,
                    dateIso = data["dateIso"] as? String ?: return@mapNotNull null,
                    subjectId = data["subjectId"] as? String,
                    subjectName = data["subjectName"] as? String ?: "مطالعه",
                    subjectColorHex = (data["subjectColorHex"] as? Number)?.toLong() ?: 0xFF0F766EL,
                    topicTitle = data["topicTitle"] as? String ?: "مبحث",
                    durationMinutes = (data["durationMinutes"] as? Number)?.toInt() ?: 45,
                    isReview = data["reviewLog"] as? Boolean ?: false,
                    reviewStage = (data["reviewStage"] as? Number)?.toInt(),
                    qualityRating = (data["qualityRating"] as? Number)?.toInt(),
                    completionProgressPercent = (data["completionProgressPercent"] as? Number)?.toInt(),
                    notes = data["notes"] as? String ?: "",
                    studiedAtMillis = (data["studiedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis()
                )
            }

            currentPath = "users/$uid/reviews"
            val reviewDocs = userDoc.collection("reviews").get().awaitTask().documents
            val reviews = reviewDocs.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                ReviewScheduleEntity(
                    id = doc.id,
                    sourceBlockId = data["sourceBlockId"] as? String ?: return@mapNotNull null,
                    subjectId = data["subjectId"] as? String,
                    subjectName = data["subjectName"] as? String ?: "مطالعه",
                    subjectColorHex = (data["subjectColorHex"] as? Number)?.toLong() ?: 0xFF0F766EL,
                    topicTitle = data["topicTitle"] as? String ?: "مبحث",
                    firstStudyDateIso = data["firstStudyDateIso"] as? String ?: return@mapNotNull null,
                    currentStage = (data["currentStage"] as? Number)?.toInt() ?: 1,
                    nextDueDateIso = data["nextDueDateIso"] as? String,
                    stage1Status = data["stage1Status"] as? String ?: "PENDING",
                    stage1DateIso = data["stage1DateIso"] as? String,
                    stage2Status = data["stage2Status"] as? String ?: "PENDING",
                    stage2DateIso = data["stage2DateIso"] as? String,
                    stage3Status = data["stage3Status"] as? String ?: "PENDING",
                    stage3DateIso = data["stage3DateIso"] as? String,
                    stage4Status = data["stage4Status"] as? String ?: "PENDING",
                    stage4DateIso = data["stage4DateIso"] as? String,
                    stage5Status = data["stage5Status"] as? String ?: "PENDING",
                    stage5DateIso = data["stage5DateIso"] as? String,
                    historyLog = data["historyLog"] as? String ?: "",
                    createdAtMillis = (data["clientCreatedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis()
                )
            }

            currentPath = "users/$uid/sync_meta/settings"
            val metaDoc = userDoc.collection("sync_meta").document("settings").get().awaitTask()
            val dayStart = (metaDoc.get("studyDayStartMinute") as? Number)?.toInt() ?: 480

            if (subjects.isEmpty() && blocks.isEmpty() && reviews.isEmpty() && logs.isEmpty()) {
                return Result.failure(IllegalStateException("هنوز هیچ نسخه پشتیبانی در فضای ابری ذخیره نشده است."))
            }

            val restoreRes = localRepository.restoreBackupPayload(
                BackupPayload(
                    subjects = subjects,
                    blocks = blocks,
                    topicLogs = logs,
                    reviews = reviews,
                    studyDayStartMinute = dayStart
                )
            )
            restoreRes.getOrThrow()
            localRepository.setLastCloudSyncMillis(System.currentTimeMillis())

            Result.success(
                CloudSyncResult(
                    syncedBlocks = blocks.size,
                    syncedReviews = reviews.size,
                    syncedLogs = logs.size
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, currentPath)
            Result.failure(e)
        }
    }
}
