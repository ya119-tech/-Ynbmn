package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.calendar.JalaliDate
import com.example.data.local.BlockStatus
import com.example.data.local.PlanDatabase
import com.example.data.local.SubjectEntity
import com.example.data.preferences.SettingsDataStore
import com.example.domain.StudyRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: PlanDatabase
    private lateinit var repository: StudyRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PlanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = StudyRepository(db, SettingsDataStore(context))
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun app_name_and_firebase_config_are_set() {
        assertEquals("Plan", context.getString(R.string.app_name))
        assertTrue(context.getString(R.string.firestore_database_id).isNotBlank())
    }

    @Test
    fun completing_study_block_logs_topic_and_schedules_reviews_while_break_does_not() = runTest {
        val today = JalaliDate.todayIso()
        val subject = SubjectEntity("s1", "زیست‌شناسی", 0xFF0F766EL)
        repository.upsertSubject(subject.id, subject.name, subject.colorHex)

        val studyRes = repository.addStudyBlock(
            dateIso = today,
            startMinuteOfDay = 480,
            durationMinutes = 60,
            subject = subject,
            topicTitle = "گفتار اول فصل دوم"
        )
        assertTrue(studyRes.isSuccess)
        val studyBlock = studyRes.getOrThrow()

        // Overlapping block must fail
        val overlapRes = repository.addStudyBlock(
            dateIso = today,
            startMinuteOfDay = 500,
            durationMinutes = 45,
            subject = subject,
            topicTitle = "گفتار دوم"
        )
        assertTrue(overlapRes.isFailure)

        // 1-click break block succeeds after 540
        val breakRes = repository.addQuickBreakBlock(today, 15)
        assertTrue(breakRes.isSuccess)
        val breakBlock = breakRes.getOrThrow()
        assertEquals(540, breakBlock.startMinuteOfDay)

        // Complete break block -> NO topic log and NO review schedule
        repository.markBlockCompleted(breakBlock.id)
        assertEquals(0, db.studiedTopicLogDao().getAllLogsOnce().size)
        assertEquals(0, db.reviewScheduleDao().getAllReviewsOnce().size)

        // Complete study block -> auto topic log + 1-3-7-40-90 review schedule
        repository.markBlockCompleted(studyBlock.id)
        val logs = db.studiedTopicLogDao().observeLogsForDate(today).first()
        assertEquals(1, logs.size)
        assertEquals("گفتار اول فصل دوم", logs.first().topicTitle)

        val reviews = db.reviewScheduleDao().getAllReviewsOnce()
        assertEquals(1, reviews.size)
        val review = reviews.first()
        assertEquals(1, review.currentStage)
        assertEquals(JalaliDate.plusDaysIso(today, 1), review.nextDueDateIso)

        // Adding suggested review to today marks it as a review session and avoids duplicate
        val revBlockRes = repository.addSuggestedReviewToToday(review, today)
        assertTrue(revBlockRes.isSuccess)
        val revBlock = revBlockRes.getOrThrow()
        assertTrue(revBlock.isReviewSession)
        assertEquals(1, revBlock.reviewStage)

        val dupRevRes = repository.addSuggestedReviewToToday(review, today)
        assertTrue(dupRevRes.isFailure)

        // Completing the review block updates stage 1 -> stage 2 without creating a new initial study schedule
        repository.markBlockCompleted(revBlock.id)
        val updatedReviews = db.reviewScheduleDao().getAllReviewsOnce()
        assertEquals(1, updatedReviews.size)
        assertEquals(2, updatedReviews.first().currentStage)
        assertEquals(JalaliDate.plusDaysIso(today, 3), updatedReviews.first().nextDueDateIso)
        assertEquals(BlockStatus.COMPLETED, db.studyBlockDao().getBlockById(revBlock.id)?.status)

        // Full JSON backup export & restore roundtrip
        val json = repository.exportBackupJson()
        db.studyBlockDao().clearAllBlocks()
        assertEquals(0, db.studyBlockDao().getAllBlocksOnce().size)
        val importRes = repository.importBackupJson(json)
        assertTrue(importRes.isSuccess)
        assertEquals(3, db.studyBlockDao().getAllBlocksOnce().size)
    }
}
