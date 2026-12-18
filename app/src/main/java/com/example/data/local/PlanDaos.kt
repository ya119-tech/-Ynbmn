package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SubjectDao {
    @Query("SELECT * FROM subjects ORDER BY createdAtMillis ASC")
    fun observeAllSubjects(): Flow<List<SubjectEntity>>

    @Query("SELECT * FROM subjects ORDER BY createdAtMillis ASC")
    suspend fun getAllSubjectsOnce(): List<SubjectEntity>

    @Query("SELECT COUNT(*) FROM subjects")
    suspend fun countSubjects(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubjects(subjects: List<SubjectEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubject(subject: SubjectEntity)

    @Query("DELETE FROM subjects WHERE id = :id")
    suspend fun deleteSubjectById(id: String)
}

@Dao
interface StudyBlockDao {
    @Query("SELECT * FROM study_blocks WHERE dateIso = :dateIso ORDER BY sortOrder ASC, startMinuteOfDay ASC")
    fun observeBlocksForDate(dateIso: String): Flow<List<StudyBlockEntity>>

    @Query("SELECT * FROM study_blocks WHERE dateIso BETWEEN :startIso AND :endIso ORDER BY dateIso ASC, sortOrder ASC, startMinuteOfDay ASC")
    fun observeBlocksInRange(startIso: String, endIso: String): Flow<List<StudyBlockEntity>>

    @Query("SELECT * FROM study_blocks ORDER BY dateIso DESC, sortOrder ASC")
    fun observeAllBlocks(): Flow<List<StudyBlockEntity>>

    @Query("SELECT * FROM study_blocks WHERE dateIso = :dateIso ORDER BY sortOrder ASC, startMinuteOfDay ASC")
    suspend fun getBlocksForDateOnce(dateIso: String): List<StudyBlockEntity>

    @Query("SELECT * FROM study_blocks WHERE dateIso BETWEEN :startIso AND :endIso ORDER BY dateIso ASC, sortOrder ASC")
    suspend fun getBlocksInRangeOnce(startIso: String, endIso: String): List<StudyBlockEntity>

    @Query("SELECT * FROM study_blocks ORDER BY dateIso ASC, sortOrder ASC")
    suspend fun getAllBlocksOnce(): List<StudyBlockEntity>

    @Query("SELECT * FROM study_blocks WHERE id = :id LIMIT 1")
    suspend fun getBlockById(id: String): StudyBlockEntity?

    @Query("SELECT * FROM study_blocks WHERE status = 'IN_PROGRESS' LIMIT 1")
    fun observeActiveBlock(): Flow<StudyBlockEntity?>

    @Query("SELECT * FROM study_blocks WHERE status = 'IN_PROGRESS' LIMIT 1")
    suspend fun getActiveBlockOnce(): StudyBlockEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM study_blocks WHERE dateIso = :dateIso AND reviewScheduleId = :reviewId AND reviewStage = :stage AND status != 'CANCELLED')")
    suspend fun existsReviewBlockForDay(dateIso: String, reviewId: String, stage: Int): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlock(block: StudyBlockEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlocks(blocks: List<StudyBlockEntity>)

    @Update
    suspend fun updateBlock(block: StudyBlockEntity)

    @Query("DELETE FROM study_blocks WHERE id = :id")
    suspend fun deleteBlockById(id: String)

    @Query("DELETE FROM study_blocks")
    suspend fun clearAllBlocks()
}

@Dao
interface StudiedTopicLogDao {
    @Query("SELECT * FROM studied_topic_logs WHERE dateIso = :dateIso ORDER BY studiedAtMillis DESC")
    fun observeLogsForDate(dateIso: String): Flow<List<StudiedTopicLogEntity>>

    @Query("SELECT * FROM studied_topic_logs WHERE dateIso BETWEEN :startIso AND :endIso ORDER BY dateIso DESC, studiedAtMillis DESC")
    fun observeLogsInRange(startIso: String, endIso: String): Flow<List<StudiedTopicLogEntity>>

    @Query("SELECT * FROM studied_topic_logs ORDER BY dateIso DESC, studiedAtMillis DESC")
    fun observeAllLogs(): Flow<List<StudiedTopicLogEntity>>

    @Query("SELECT * FROM studied_topic_logs ORDER BY studiedAtMillis DESC")
    suspend fun getAllLogsOnce(): List<StudiedTopicLogEntity>

    @Query("SELECT * FROM studied_topic_logs WHERE blockId = :blockId LIMIT 1")
    suspend fun getByBlockId(blockId: String): StudiedTopicLogEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLogIgnore(log: StudiedTopicLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLogs(logs: List<StudiedTopicLogEntity>)

    @Query("UPDATE studied_topic_logs SET qualityRating = :quality, completionProgressPercent = :progress, notes = :notes WHERE blockId = :blockId")
    suspend fun updateFeedbackByBlockId(blockId: String, quality: Int?, progress: Int?, notes: String)

    @Query("DELETE FROM studied_topic_logs WHERE blockId = :blockId")
    suspend fun deleteByBlockId(blockId: String)

    @Query("DELETE FROM studied_topic_logs")
    suspend fun clearAllLogs()
}

@Dao
interface ReviewScheduleDao {
    @Query("SELECT * FROM review_schedules ORDER BY CASE WHEN nextDueDateIso IS NULL THEN 1 ELSE 0 END, nextDueDateIso ASC, firstStudyDateIso DESC")
    fun observeAllReviews(): Flow<List<ReviewScheduleEntity>>

    @Query("SELECT * FROM review_schedules ORDER BY firstStudyDateIso DESC")
    suspend fun getAllReviewsOnce(): List<ReviewScheduleEntity>

    @Query("SELECT * FROM review_schedules WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ReviewScheduleEntity?

    @Query("SELECT * FROM review_schedules WHERE sourceBlockId = :blockId LIMIT 1")
    suspend fun getBySourceBlockId(blockId: String): ReviewScheduleEntity?

    @Query("SELECT * FROM review_schedules WHERE topicId = :topicId LIMIT 1")
    suspend fun getByTopicId(topicId: String): ReviewScheduleEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(review: ReviewScheduleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReview(review: ReviewScheduleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReviews(reviews: List<ReviewScheduleEntity>)

    @Query("DELETE FROM review_schedules WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM review_schedules WHERE topicId = :topicId")
    suspend fun deleteByTopicId(topicId: String)

    @Query("DELETE FROM review_schedules")
    suspend fun clearAllReviews()
}

@Dao
interface StudyTopicDao {
    @Query("SELECT * FROM study_topics ORDER BY updatedAtMillis DESC")
    fun observeAllTopics(): Flow<List<StudyTopicEntity>>

    @Query("SELECT * FROM study_topics ORDER BY updatedAtMillis DESC")
    suspend fun getAllTopicsOnce(): List<StudyTopicEntity>

    @Query("SELECT * FROM study_topics WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): StudyTopicEntity?

    @Query("SELECT * FROM study_topics WHERE ((:subjectId IS NULL AND subjectId IS NULL) OR subjectId = :subjectId) AND title = :title LIMIT 1")
    suspend fun findBySubjectAndTitle(subjectId: String?, title: String): StudyTopicEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTopic(topic: StudyTopicEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTopics(topics: List<StudyTopicEntity>)

    @Query("DELETE FROM study_topics WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM study_topics")
    suspend fun clearAllTopics()
}
