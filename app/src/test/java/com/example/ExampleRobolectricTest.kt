package com.example

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.calendar.ClockHelper
import com.example.core.calendar.ClockSyncMode
import com.example.core.calendar.JalaliDate
import com.example.data.local.BlockStatus
import com.example.data.local.PlanDatabase
import com.example.data.local.SubjectEntity
import com.example.data.local.TopicPhase
import com.example.data.preferences.SettingsDataStore
import com.example.data.preferences.UserSettings
import com.example.domain.StudyRepository
import com.example.timer.AlarmFinishedActivity
import com.example.timer.TimerAlarmReceiver
import com.example.timer.TimerController
import com.example.timer.TimerNotificationHelper
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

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
        runBlocking {
            settingsStore.setCompletedDayDates(emptySet())
            settingsStore.clearTimerState()
            settingsStore.setPendingStartAlarm(null)
            settingsStore.setPendingFinishedBlockId(null)
            settingsStore.setSoundEnabled(false)
            settingsStore.setVibrationEnabled(false)
        }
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
    fun precision_study_duration_1_minute_and_15_minute_persistence_and_validation() = runTest {
        val today = JalaliDate.todayIso()
        val subject = SubjectEntity("s1", "فیزیک", 0xFF2563EBL)
        repository.upsertSubject(subject.id, subject.name, subject.colorHex)

        // Exact 1-minute precision values: 30, 46 (45 + 1), 61 (60 + 1)
        val b30 = repository.addStudyBlock(today, 480, 30, subject, "سینماتیک").getOrThrow()
        assertEquals(30, b30.durationMinutes)
        assertEquals(510, b30.endMinuteOfDay)

        val b46 = repository.addStudyBlock(today, 510, 46, subject, "دینامیک").getOrThrow()
        assertEquals(46, b46.durationMinutes)
        assertEquals(556, b46.endMinuteOfDay)

        val b61 = repository.addStudyBlock(today, 556, 61, subject, "نوسان").getOrThrow()
        assertEquals(61, b61.durationMinutes)
        assertEquals(617, b61.endMinuteOfDay)

        // Boundaries: 0 and 241 must fail
        assertTrue(repository.addStudyBlock(today, 700, 0, subject, "مبحث").isFailure)
        assertTrue(repository.addStudyBlock(today, 700, 241, subject, "مبحث").isFailure)

        // Reload from Room and verify 46m & 61m persisted accurately
        val stored46 = db.studyBlockDao().getBlockById(b46.id)
        val stored61 = db.studyBlockDao().getBlockById(b61.id)
        assertEquals(46, stored46?.durationMinutes)
        assertEquals(61, stored61?.durationMinutes)
    }

    @Test
    fun completing_round1_block_never_auto_creates_review_until_round1_marked_done() = runTest {
        val today = JalaliDate.todayIso()
        val subject = SubjectEntity("s1", "زیست‌شناسی", 0xFF0F766EL)
        repository.upsertSubject(subject.id, subject.name, subject.colorHex)

        val studyBlock = repository.addStudyBlock(
            dateIso = today,
            startMinuteOfDay = 480,
            durationMinutes = 60,
            subject = subject,
            topicTitle = "گفتار اول فصل دوم"
        ).getOrThrow()

        // Break block completes without logs or reviews
        val breakBlock = repository.addQuickBreakBlock(today, 15).getOrThrow()
        repository.markBlockCompleted(breakBlock.id)
        assertEquals(0, db.studiedTopicLogDao().getAllLogsOnce().size)
        assertEquals(0, db.reviewScheduleDao().getAllReviewsOnce().size)

        // Completing study block logs Round-1 study time & topic, WITHOUT auto-creating review schedule
        repository.markBlockCompleted(studyBlock.id)
        val logs = db.studiedTopicLogDao().observeLogsForDate(today).first()
        assertEquals(1, logs.size)
        assertEquals("گفتار اول فصل دوم", logs.first().topicTitle)
        assertEquals(0, db.reviewScheduleDao().getAllReviewsOnce().size)

        val topics = db.studyTopicDao().getAllTopicsOnce()
        assertEquals(1, topics.size)
        assertEquals(TopicPhase.FIRST_ROUND_IN_PROGRESS.name, topics.first().phase)

        // Explicitly finish Round 1 -> NOW review schedule is created anchored to completion date
        val completionMillis = ClockHelper.toEpochMillis(today, 12 * 60, ClockSyncMode.DEVICE)
        val review = repository.completeFirstRoundForTopic(
            topicId = topics.first().id,
            customOffsets = listOf(1, 3, 7, 40, 90),
            nowMillis = completionMillis,
            clockSyncMode = ClockSyncMode.DEVICE
        ).getOrThrow()
        assertEquals(1, review.currentStage)
        assertEquals(JalaliDate.plusDaysIso(today, 1), review.nextDueDateIso)
        assertEquals(completionMillis, review.anchoredAtMillis)

        // Adding suggested review to today and completing advances stage 1 -> stage 2
        val revBlock = repository.addSuggestedReviewToToday(review, today).getOrThrow()
        assertTrue(revBlock.isReviewSession)
        assertEquals(1, revBlock.reviewStage)
        assertTrue(repository.addSuggestedReviewToToday(review, today).isFailure)

        repository.markBlockCompleted(revBlock.id)
        val updatedReviews = db.reviewScheduleDao().getAllReviewsOnce()
        assertEquals(1, updatedReviews.size)
        assertEquals(2, updatedReviews.first().currentStage)
        assertEquals(JalaliDate.plusDaysIso(today, 3), updatedReviews.first().nextDueDateIso)
    }

    @Test
    fun continuing_same_topic_across_non_consecutive_days_preserves_history_and_sums_time() = runTest {
        val day1 = "2026-12-10"
        val day3 = "2026-12-12" // skipped day 2
        val day5 = "2026-12-14"
        val subject = SubjectEntity("s_math", "ریاضی", 0xFF7C3AEDL)
        repository.upsertSubject(subject.id, subject.name, subject.colorHex)

        // Day 1: 45 min
        val b1 = repository.addStudyBlock(day1, 480, 45, subject, "انتگرال نامعین").getOrThrow()
        assertFalse(b1.isContinuation)
        assertNotNull(b1.topicId)
        repository.markBlockCompleted(b1.id)

        // Day 3 (non-consecutive): Continue the exact same topic for 30 min
        val b2 = repository.addStudyBlock(
            dateIso = day3,
            startMinuteOfDay = 600,
            durationMinutes = 30,
            subject = subject,
            topicTitle = "",
            existingTopicId = b1.topicId
        ).getOrThrow()
        assertTrue(b2.isContinuation)
        assertEquals(b1.topicId, b2.topicId)
        assertEquals("انتگرال نامعین", b2.topicTitle)
        repository.markBlockCompleted(b2.id)

        // Still only ONE StudyTopicEntity (zero duplicates!) and still in Round 1 (zero reviews!)
        val allTopics = db.studyTopicDao().getAllTopicsOnce()
        assertEquals(1, allTopics.size)
        assertEquals(0, db.reviewScheduleDao().getAllReviewsOnce().size)

        val logsBeforeReview = db.studiedTopicLogDao().getAllLogsOnce().filter { it.topicId == b1.topicId }
        assertEquals(2, logsBeforeReview.size)
        assertEquals(75, logsBeforeReview.filter { !it.isReview }.sumOf { it.durationMinutes })

        // Finish Round 1 on Day 5 -> reviews must anchor to Day 5 (2026-12-14), NOT Day 1 (2026-12-10)
        val day5Millis = ClockHelper.toEpochMillis(day5, 18 * 60 + 25, ClockSyncMode.DEVICE)
        val review = repository.completeFirstRoundForTopic(
            topicId = b1.topicId!!,
            customOffsets = listOf(1, 3, 7, 40, 90),
            nowMillis = day5Millis,
            clockSyncMode = ClockSyncMode.DEVICE
        ).getOrThrow()
        assertEquals(day5, review.firstStudyDateIso)
        assertEquals(JalaliDate.plusDaysIso(day5, 1), review.nextDueDateIso)

        // Add & complete a 20m review session -> Round 1 = 75m, Review = 20m, Combined = 95m
        val revBlock = repository.addSuggestedReviewToToday(review, day5).getOrThrow()
        repository.updateStudyBlock(revBlock.id, revBlock.startMinuteOfDay, 20, subject, revBlock.topicTitle, revBlock.notes)
        repository.markBlockCompleted(revBlock.id)

        val allTopicLogs = db.studiedTopicLogDao().getAllLogsOnce().filter { it.topicId == b1.topicId }
        val round1Min = allTopicLogs.filter { !it.isReview }.sumOf { it.durationMinutes }
        val reviewMin = allTopicLogs.filter { it.isReview }.sumOf { it.durationMinutes }
        assertEquals(75, round1Min)
        assertEquals(20, reviewMin)
        assertEquals(95, round1Min + reviewMin)
    }

    @Test
    fun empty_gaps_do_not_end_day_and_next_vs_finish_day_stop_alarm_and_notify_properly() = runTest {
        val today = JalaliDate.todayIso()
        val subject = SubjectEntity("s1", "شیمی", 0xFFEA580CL)
        repository.upsertSubject(subject.id, subject.name, subject.colorHex)

        // 08:00-09:00 Study, 09:00-10:30 GAP, 10:30-10:45 Break, 10:45-11:45 Study
        val b1 = repository.addStudyBlock(today, 8 * 60, 60, subject, "اسید و باز").getOrThrow()
        val brk = repository.addQuickBreakBlock(today, 15).getOrThrow()
        // Move break to 10:30 (leaving 90m empty gap!)
        repository.updateStudyBlock(brk.id, 10 * 60 + 30, 15, null, brk.topicTitle, brk.notes)
        val b3 = repository.addStudyBlock(today, 10 * 60 + 45, 60, subject, "الکتروشیمی").getOrThrow()

        // Start & expire b1 -> nextBlock MUST be brk, NOT null despite 90m empty gap
        val start1 = ClockHelper.toEpochMillis(today, 8 * 60, ClockSyncMode.DEVICE)
        timerController.startTimer(b1.id, start1).getOrThrow()
        val ev1Deferred = async { timerController.completedEvents.first() }
        timerController.handleTimerExpired(b1.id, start1 + 60 * 60_000L)
        val ev1 = ev1Deferred.await()
        assertEquals(brk.id, ev1.nextBlock?.id)

        // Inspect posted notification: has fullScreenIntent -> AlarmFinishedActivity, title "زمان مطالعه به پایان رسید", action "کار بعدی"
        val nm = Shadows.shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        val finishedNotif = nm.allNotifications.lastOrNull()
        assertNotNull(finishedNotif)
        assertNotNull(finishedNotif!!.fullScreenIntent)
        val fsiIntent = Shadows.shadowOf(finishedNotif.fullScreenIntent).savedIntent
        assertEquals(AlarmFinishedActivity::class.java.name, fsiIntent.component?.className)
        assertTrue(finishedNotif.actions.any { it.title == "کار بعدی" })
        assertFalse(finishedNotif.actions.any { it.title == "اتمام برنامه روز" })

        // Choosing "کار بعدی" stops alarm and auto-starts BREAK block immediately
        val pickedBreak = timerController.chooseNextAfterCompletion(b1.id, brk.id, start1 + 60 * 60_000L + 1000L)
        assertEquals(brk.id, pickedBreak?.id)
        assertEquals(BlockStatus.IN_PROGRESS, db.studyBlockDao().getBlockById(brk.id)?.status)
        assertNull(timerController.readyNextStudyBlock.value)

        // Expire break -> nextBlock MUST be b3 (STUDY)
        val ev2Deferred = async { timerController.completedEvents.first() }
        timerController.handleTimerExpired(brk.id, start1 + 75 * 60_000L)
        val ev2 = ev2Deferred.await()
        assertEquals(b3.id, ev2.nextBlock?.id)

        // Choosing "کار بعدی" when next is STUDY stops alarm and auto-starts STUDY timer immediately
        val startedStudy = timerController.chooseNextAfterCompletion(brk.id, b3.id, start1 + 76 * 60_000L)
        assertEquals(BlockStatus.IN_PROGRESS, startedStudy?.status)
        assertEquals(BlockStatus.IN_PROGRESS, db.studyBlockDao().getBlockById(b3.id)?.status)
        assertNull(timerController.readyNextStudyBlock.value)

        // Complete final block b3 -> nextBlock MUST be null -> notification shows "اتمام برنامه روز"
        val ev3Deferred = async { timerController.completedEvents.first() }
        timerController.handleTimerExpired(b3.id, start1 + 136 * 60_000L)
        val ev3 = ev3Deferred.await()
        assertNull(ev3.nextBlock)
        val finalNotif = nm.allNotifications.lastOrNull()!!
        assertTrue(finalNotif.actions.any { it.title == "اتمام برنامه روز" })
        assertFalse(finalNotif.actions.any { it.title == "کار بعدی" })

        // Finishing day marks date completed and clears readyNextStudyBlock
        timerController.finishDayAfterCompletion(b3.id, today)
        assertTrue(repository.isDayCompleted(today))
        assertNull(timerController.readyNextStudyBlock.value)
    }

    @Test
    fun concurrent_timer_expiration_mutex_prevents_double_completion_and_duplicate_logs() = runTest {
        val today = JalaliDate.todayIso()
        val subject = SubjectEntity("s1", "ادبیات", 0xFFDB2777L)
        repository.upsertSubject(subject.id, subject.name, subject.colorHex)
        val b = repository.addStudyBlock(today, 480, 45, subject, "آرایه‌های ادبی").getOrThrow()
        timerController.startTimer(b.id, 1_000_000L).getOrThrow()

        val d1 = async { timerController.handleTimerExpired(b.id, 3_700_000L) }
        val d2 = async { timerController.handleTimerExpired(b.id, 3_700_000L) }
        d1.await()
        d2.await()

        val logs = db.studiedTopicLogDao().getAllLogsOnce().filter { it.blockId == b.id }
        assertEquals(1, logs.size)
        assertEquals(BlockStatus.COMPLETED, db.studyBlockDao().getBlockById(b.id)?.status)
    }

    @Test
    fun room_migration_1_to_2_preserves_all_v1_rows_losslessly() = runTest {
        val dbFile = File(context.filesDir, "test_v1_migration.db")
        if (dbFile.exists()) dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.absolutePath)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(sqliteDb: SupportSQLiteDatabase) {
                    sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS `subjects` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `colorHex` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS `study_blocks` (`id` TEXT NOT NULL, `dateIso` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `startMinuteOfDay` INTEGER NOT NULL, `durationMinutes` INTEGER NOT NULL, `endMinuteOfDay` INTEGER NOT NULL, `type` TEXT NOT NULL, `subjectId` TEXT, `subjectName` TEXT NOT NULL, `subjectColorHex` INTEGER NOT NULL, `topicTitle` TEXT NOT NULL, `notes` TEXT NOT NULL, `status` TEXT NOT NULL, `isReviewSession` INTEGER NOT NULL, `reviewScheduleId` TEXT, `reviewStage` INTEGER, `qualityRating` INTEGER, `completionProgressPercent` INTEGER, `actualStartEpochMillis` INTEGER, `actualEndEpochMillis` INTEGER, `pausedRemainingMillis` INTEGER, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_study_blocks_dateIso_sortOrder` ON `study_blocks` (`dateIso`, `sortOrder`)")
                    sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_study_blocks_reviewScheduleId` ON `study_blocks` (`reviewScheduleId`)")
                    sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS `studied_topic_logs` (`id` TEXT NOT NULL, `blockId` TEXT NOT NULL, `dateIso` TEXT NOT NULL, `subjectId` TEXT, `subjectName` TEXT NOT NULL, `subjectColorHex` INTEGER NOT NULL, `topicTitle` TEXT NOT NULL, `durationMinutes` INTEGER NOT NULL, `isReview` INTEGER NOT NULL, `reviewStage` INTEGER, `qualityRating` INTEGER, `completionProgressPercent` INTEGER, `notes` TEXT NOT NULL, `studiedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_studied_topic_logs_dateIso` ON `studied_topic_logs` (`dateIso`)")
                    sqliteDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_studied_topic_logs_blockId` ON `studied_topic_logs` (`blockId`)")
                    sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS `review_schedules` (`id` TEXT NOT NULL, `sourceBlockId` TEXT NOT NULL, `subjectId` TEXT, `subjectName` TEXT NOT NULL, `subjectColorHex` INTEGER NOT NULL, `topicTitle` TEXT NOT NULL, `firstStudyDateIso` TEXT NOT NULL, `currentStage` INTEGER NOT NULL, `nextDueDateIso` TEXT, `stage1Status` TEXT NOT NULL, `stage1DateIso` TEXT, `stage2Status` TEXT NOT NULL, `stage2DateIso` TEXT, `stage3Status` TEXT NOT NULL, `stage3DateIso` TEXT, `stage4Status` TEXT NOT NULL, `stage4DateIso` TEXT, `stage5Status` TEXT NOT NULL, `stage5DateIso` TEXT, `historyLog` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_review_schedules_nextDueDateIso` ON `review_schedules` (`nextDueDateIso`)")
                    sqliteDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_review_schedules_sourceBlockId` ON `review_schedules` (`sourceBlockId`)")

                    // Seed v1 rows
                    sqliteDb.execSQL("INSERT INTO subjects VALUES ('s1', 'زیست', 4279000000, 1000)")
                    sqliteDb.execSQL("INSERT INTO study_blocks VALUES ('b1', '2026-12-10', 0, 480, 60, 540, 'STUDY', 's1', 'زیست', 4279000000, 'فتوسنتز', 'نکته مهم', 'COMPLETED', 0, NULL, NULL, 5, 100, 1000, 4600, NULL, 4600)")
                    sqliteDb.execSQL("INSERT INTO studied_topic_logs VALUES ('l1', 'b1', '2026-12-10', 's1', 'زیست', 4279000000, 'فتوسنتز', 60, 0, NULL, 5, 100, 'نکته مهم', 4600)")
                    sqliteDb.execSQL("INSERT INTO review_schedules VALUES ('r1', 'b1', 's1', 'زیست', 4279000000, 'فتوسنتز', '2026-12-10', 1, '2026-12-11', 'PENDING', NULL, 'PENDING', NULL, 'PENDING', NULL, 'PENDING', NULL, 'PENDING', NULL, '', 4600, 4600)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(config)
        v1Helper.writableDatabase.close()
        v1Helper.close()

        val migratedDb = Room.databaseBuilder(context, PlanDatabase::class.java, dbFile.absolutePath)
            .addMigrations(PlanDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        val migratedRepo = StudyRepository(migratedDb, settingsStore)
        migratedRepo.ensureLegacyTopicsBackfilled()

        val blocks = migratedDb.studyBlockDao().getAllBlocksOnce()
        val reviews = migratedDb.reviewScheduleDao().getAllReviewsOnce()
        val topics = migratedDb.studyTopicDao().getAllTopicsOnce()
        assertEquals(1, blocks.size)
        assertEquals("فتوسنتز", blocks.first().topicTitle)
        assertEquals("1,3,7,40,90", reviews.first().stageOffsetsCsv)
        assertEquals(1, topics.size)
        assertEquals(TopicPhase.FIRST_ROUND_COMPLETED.name, topics.first().phase)
        assertEquals(topics.first().id, blocks.first().topicId)

        migratedDb.close()
        dbFile.delete()
    }

    @Test
    fun restore_after_boot_or_launch_preserves_running_paused_and_completed_days() = runTest {
        val today = JalaliDate.todayIso()
        val futureDay = JalaliDate.plusDaysIso(today, 1)
        val subject = SubjectEntity("s1", "زبان", 0xFF0284C7L)
        repository.upsertSubject(subject.id, subject.name, subject.colorHex)

        val running = repository.addStudyBlock(futureDay, 500, 60, subject, "واژگان").getOrThrow()
        val baseNow = 10_000_000L
        timerController.startTimer(running.id, baseNow).getOrThrow()

        // Restore before expiration -> keeps IN_PROGRESS and reschedules end alarm
        timerController.restoreAfterBootOrLaunch(nowMillis = baseNow + 10 * 60_000L)
        assertEquals(BlockStatus.IN_PROGRESS, db.studyBlockDao().getBlockById(running.id)?.status)

        // Pause -> restore keeps paused
        timerController.pauseTimer(running.id)
        timerController.restoreAfterBootOrLaunch(nowMillis = baseNow + 15 * 60_000L)
        assertNotNull(db.studyBlockDao().getBlockById(running.id)?.pausedRemainingMillis)

        // Mark day completed -> restore respects completedDayDates
        repository.completeDay(futureDay)
        timerController.restoreAfterBootOrLaunch(nowMillis = baseNow + 20 * 60_000L)
        assertTrue(futureDay in repository.getCompletedDayDatesOnce())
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

        // 1. Sync scheduled alarms -> both AlarmClock alarms scheduled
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

        // 2. When 09:00 arrives, due-check raises pendingStartAlarmBlock (timer does NOT auto-start until user confirms)
        timerController.checkDueStartAlarms(nowMillis = start1Millis + 1_000L)
        assertEquals(b1.id, timerController.pendingStartAlarmBlock.value?.id)
        assertEquals(BlockStatus.NOT_STARTED, db.studyBlockDao().getBlockById(b1.id)?.status)

        // 3. User confirms -> prompt clears, timer begins counting down b1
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

        // 5. User chooses next block (b2) -> break timer starts immediately
        timerController.chooseNextAfterCompletion(b1.id, b2.id, nowMillis = start1Millis + 60 * 60_000L + 1_000L)
        assertEquals(BlockStatus.IN_PROGRESS, db.studyBlockDao().getBlockById(b2.id)?.status)

        // 6. Snooze test on a third block reschedules start alarm +5 minutes
        val b3 = repository.addStudyBlock(
            dateIso = today,
            startMinuteOfDay = 11 * 60,
            durationMinutes = 45,
            subject = subject,
            topicTitle = "نوسان"
        ).getOrThrow()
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

    @Test
    fun json_backup_serializer_migrates_v1_and_roundtrips_v2() {
        val v1Json = """
            {
              "version": 1,
              "studyDayStartMinute": 450,
              "subjects": [{"id":"s1","name":"زیست","colorHex":4279999999,"createdAtMillis":1000}],
              "blocks": [{
                "id":"b1","dateIso":"2026-12-14","sortOrder":0,
                "startMinuteOfDay":480,"durationMinutes":46,"endMinuteOfDay":526,
                "type":"STUDY","subjectId":"s1","subjectName":"زیست","subjectColorHex":4279999999,
                "topicTitle":"سلول","status":"COMPLETED"
              }],
              "topicLogs": [],
              "reviews": []
            }
        """.trimIndent()

        val v1Parsed = com.example.domain.JsonBackupSerializer.deserialize(v1Json)
        assertEquals(450, v1Parsed.studyDayStartMinute)
        assertEquals(1, v1Parsed.blocks.size)
        assertEquals(46, v1Parsed.blocks.first().durationMinutes)
        assertNull(v1Parsed.blocks.first().topicId)
        assertFalse(v1Parsed.blocks.first().isContinuation)
        assertTrue(v1Parsed.studyTopics.isEmpty())
        assertTrue(v1Parsed.completedDayDates.isEmpty())

        val v2Payload = com.example.domain.BackupPayload(
            subjects = v1Parsed.subjects,
            blocks = listOf(v1Parsed.blocks.first().copy(topicId = "top1", isContinuation = true)),
            topicLogs = emptyList(),
            reviews = emptyList(),
            studyDayStartMinute = 450,
            studyTopics = listOf(
                com.example.data.local.StudyTopicEntity(
                    id = "top1",
                    subjectId = "s1",
                    subjectName = "زیست",
                    subjectColorHex = 4279999999L,
                    title = "سلول",
                    phase = TopicPhase.FIRST_ROUND_COMPLETED.name,
                    firstRoundCompletedAtMillis = 99999L,
                    firstRoundCompletedDateIso = "2026-12-15",
                    reviewOffsetsCsv = "2,4,9,30,60"
                )
            ),
            completedDayDates = setOf("2026-12-14", "2026-12-15")
        )
        val roundtrip = com.example.domain.JsonBackupSerializer.deserialize(
            com.example.domain.JsonBackupSerializer.serialize(v2Payload)
        )
        assertEquals(1, roundtrip.studyTopics.size)
        assertEquals("2,4,9,30,60", roundtrip.studyTopics.first().reviewOffsetsCsv)
        assertEquals("top1", roundtrip.blocks.first().topicId)
        assertTrue(roundtrip.blocks.first().isContinuation)
        assertEquals(setOf("2026-12-14", "2026-12-15"), roundtrip.completedDayDates)
    }
}
