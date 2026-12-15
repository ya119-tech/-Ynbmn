package com.example

import android.app.AlarmManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.calendar.ClockHelper
import com.example.core.calendar.ClockSyncMode
import com.example.core.calendar.JalaliDate
import com.example.data.local.BlockStatus
import com.example.data.local.PlanDatabase
import com.example.data.local.SubjectEntity
import com.example.data.preferences.SettingsDataStore
import com.example.data.preferences.UserSettings
import com.example.domain.StudyRepository
import com.example.timer.TimerAlarmReceiver
import com.example.timer.TimerController
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: PlanDatabase
    private lateinit var settingsStore: SettingsDataStore
    private lateinit var repository: StudyRepository
    private lateinit var timerController: TimerController

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PlanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsDataStore(context)
        repository = StudyRepository(db, settingsStore)
        timerController = TimerController(context, db, settingsStore, repository)
    }

    @After
    fun teardown() {
        timerController.stopAlarmSound()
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

    @Test
    fun settings_datastore_persists_clock_sync_mode_and_custom_alarm_sound() = runTest {
        repository.setClockSyncMode(ClockSyncMode.TEHRAN)
        repository.setAlarmSound("content://media/external/audio/media/99", "زنگ اختصاصی من")

        val updated = settingsStore.getSettingsOnce()
        assertEquals(ClockSyncMode.TEHRAN, updated.clockSyncMode)
        assertEquals("content://media/external/audio/media/99", updated.alarmSoundUri)
        assertEquals("زنگ اختصاصی من", updated.alarmSoundTitle)

        // Resetting restores default title and null URI
        repository.setAlarmSound(null, UserSettings.DEFAULT_ALARM_SOUND_TITLE)
        val reset = settingsStore.getSettingsOnce()
        assertNull(reset.alarmSoundUri)
        assertEquals(UserSettings.DEFAULT_ALARM_SOUND_TITLE, reset.alarmSoundTitle)
    }

    @Test
    fun wall_clock_alarm_triggers_prompt_confirms_into_running_timer_and_chains_next_block() = runTest {
        // Silence sound playback under Robolectric MediaPlayer while keeping full logic active
        repository.setSoundEnabled(false)
        repository.setVibrationEnabled(false)
        repository.setClockSyncMode(ClockSyncMode.TEHRAN)

        val today = JalaliDate.plusDaysIso(ClockHelper.currentIsoDate(ClockSyncMode.TEHRAN), 1)
        val subject = SubjectEntity("sub_phy", "فیزیک", 0xFF2563EBL)
        repository.upsertSubject(subject.id, subject.name, subject.colorHex)

        // Block 1: 09:00..10:00, Block 2 (sequential break): 10:00..10:15
        val b1 = repository.addStudyBlock(
            dateIso = today,
            startMinuteOfDay = 9 * 60,
            durationMinutes = 60,
            subject = subject,
            topicTitle = "دینامیک"
        ).getOrThrow()
        val b2 = repository.addQuickBreakBlock(today, 15).getOrThrow()

        val start1Millis = ClockHelper.toEpochMillis(today, 9 * 60, ClockSyncMode.TEHRAN)
        val start2Millis = ClockHelper.toEpochMillis(today, 10 * 60, ClockSyncMode.TEHRAN)

        // 1. Sync scheduled alarms 10 minutes before 09:00 Tehran time -> both AlarmClock alarms scheduled
        timerController.syncScheduledStartAlarms(nowMillis = start1Millis - 10 * 60_000L)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarmManager = Shadows.shadowOf(alarmManager)
        val scheduledStartAlarms = shadowAlarmManager.scheduledAlarms.filter { alarm ->
            val intent = Shadows.shadowOf(alarm.operation).savedIntent
            intent.action == TimerAlarmReceiver.ACTION_BLOCK_START_DUE
        }
        assertEquals(2, scheduledStartAlarms.size)
        assertTrue(scheduledStartAlarms.any { it.triggerAtMs == start1Millis })
        assertTrue(scheduledStartAlarms.any { it.triggerAtMs == start2Millis })

        // 2. When 09:00 arrives, due-check raises pendingStartAlarmBlock (timer does NOT auto-start until user confirms!)
        timerController.checkDueStartAlarms(nowMillis = start1Millis + 1_000L)
        assertEquals(b1.id, timerController.pendingStartAlarmBlock.value?.id)
        assertEquals(BlockStatus.NOT_STARTED, db.studyBlockDao().getBlockById(b1.id)?.status)

        // 3. User confirms ("تأیید و شروع تایمر") -> prompt clears, timer begins counting down b1
        val confirmStartRes = timerController.confirmAndStartBlockFromAlarm(b1.id, nowMillis = start1Millis + 2_000L)
        assertTrue(confirmStartRes.isSuccess)
        assertNull(timerController.pendingStartAlarmBlock.value)
        assertEquals(BlockStatus.IN_PROGRESS, db.studyBlockDao().getBlockById(b1.id)?.status)

        // 4. When b1 timer expires, completedEvent exposes b1 and sequential nextBlock = b2
        val completedDeferred = async { timerController.completedEvents.first() }
        timerController.handleTimerExpired(b1.id, nowMillis = start1Millis + 60 * 60_000L)
        val completedEvent = completedDeferred.await()
        assertEquals(b1.id, completedEvent.block.id)
        assertEquals(BlockStatus.COMPLETED, completedEvent.block.status)
        assertEquals(b2.id, completedEvent.nextBlock?.id)

        // 5. User confirms starting next sequential block (b2) -> b2 immediately enters IN_PROGRESS
        val nextStartRes = timerController.confirmAndStartBlockFromAlarm(b2.id, nowMillis = start1Millis + 60 * 60_000L + 1_000L)
        assertTrue(nextStartRes.isSuccess)
        assertEquals(BlockStatus.IN_PROGRESS, db.studyBlockDao().getBlockById(b2.id)?.status)

        // 6. Snooze test on a third block reschedules start alarm +5 minutes
        val b3 = repository.addStudyBlock(
            dateIso = today,
            startMinuteOfDay = 11 * 60,
            durationMinutes = 45,
            subject = subject,
            topicTitle = "نوسان"
        ).getOrThrow()
        timerController.handleScheduledBlockStartDue(b3.id, nowMillis = ClockHelper.toEpochMillis(today, 11 * 60, ClockSyncMode.TEHRAN))
        // Note: active b2 is IN_PROGRESS, so cancel b2 first then trigger b3 alarm
        timerController.cancelTimer(b2.id)
        val b3Start = ClockHelper.toEpochMillis(today, 11 * 60, ClockSyncMode.TEHRAN)
        timerController.handleScheduledBlockStartDue(b3.id, nowMillis = b3Start)
        assertEquals(b3.id, timerController.pendingStartAlarmBlock.value?.id)

        timerController.snoozeBlockStartAlarm(b3.id, snoozeMinutes = 5, nowMillis = b3Start)
        assertNull(timerController.pendingStartAlarmBlock.value)
        val snoozedAlarm = shadowAlarmManager.scheduledAlarms.firstOrNull { alarm ->
            val intent = Shadows.shadowOf(alarm.operation).savedIntent
            intent.action == TimerAlarmReceiver.ACTION_BLOCK_START_DUE &&
                intent.getStringExtra(TimerAlarmReceiver.EXTRA_BLOCK_ID) == b3.id
        }
        assertEquals(b3Start + 5 * 60_000L, snoozedAlarm?.triggerAtMs)
    }
}

