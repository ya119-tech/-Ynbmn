package com.example

import com.example.cloud.GoogleAuthHelper
import com.example.core.calendar.ClockHelper
import com.example.core.calendar.ClockSyncMode
import com.example.core.calendar.JalaliDate
import com.example.core.calendar.toPersianDigits
import com.example.data.local.BlockStatus
import com.example.data.local.BlockType
import com.example.data.local.StudyBlockEntity
import com.example.domain.ScheduleEngine
import com.example.timer.AlarmSoundManager
import com.example.timer.TimerController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ExampleUnitTest {

    @Test
    fun alarm_default_duration_is_three_minutes() {
        assertEquals(3 * 60_000L, AlarmSoundManager.DEFAULT_ALARM_DURATION_MS)
    }

    @Test
    fun jalali_conversion_and_leap_year_are_accurate() {
        // 1405-01-01 = 2026-03-21
        val nowruz1405 = JalaliDate.fromLocalDate(LocalDate.of(2026, 3, 21))
        assertEquals(JalaliDate(1405, 1, 1), nowruz1405)
        assertEquals("2026-03-21", nowruz1405.toIsoGregorian())

        // 1403 was an Iranian leap year (Esfand had 30 days -> 2025-03-20)
        assertTrue(JalaliDate.isLeapJalaliYear(1403))
        assertEquals(30, JalaliDate.daysInMonth(1403, 12))
        val esfand30 = JalaliDate(1403, 12, 30)
        assertEquals(LocalDate.of(2025, 3, 20), esfand30.toLocalDate())
        assertEquals(JalaliDate(1404, 1, 1), esfand30.plusDays(1))
    }

    @Test
    fun persian_week_starts_saturday_and_ends_friday() {
        // 2026-12-14 is Monday -> Saturday was 2026-12-12, Friday is 2026-12-18
        val week = JalaliDate.weekDatesIso("2026-12-14")
        assertEquals(7, week.size)
        assertEquals("2026-12-12", week.first())
        assertEquals("2026-12-18", week.last())
        assertEquals(0, JalaliDate.fromIso(week.first()).persianDayOfWeekIndex())
        assertEquals(6, JalaliDate.fromIso(week.last()).persianDayOfWeekIndex())
        assertEquals("۱۲۳۴", 1234.toPersianDigits())
    }

    @Test
    fun spaced_repetition_calculates_1_3_7_40_90_from_first_study_date() {
        val block = StudyBlockEntity(
            id = "blk1",
            dateIso = "2026-02-20", // 1404-12-01 (crosses Esfand -> Farvardin -> Ordibehesht!)
            sortOrder = 0,
            startMinuteOfDay = 480,
            durationMinutes = 60,
            endMinuteOfDay = 540,
            type = BlockType.STUDY,
            subjectId = "sub_bio",
            subjectName = "زیست",
            subjectColorHex = 0xFF000000L,
            topicTitle = "گفتار اول",
            status = BlockStatus.COMPLETED
        )
        var schedule = ScheduleEngine.createInitialReviewSchedule("rev1", block)
        assertEquals(1, schedule.currentStage)
        assertEquals("2026-02-21", schedule.nextDueDateIso) // +1 day

        schedule = ScheduleEngine.updateReviewStage(schedule, 1, completed = true, actionDateIso = "2026-02-22")
        assertEquals(2, schedule.currentStage)
        assertEquals("2026-02-23", schedule.nextDueDateIso) // +3 days from 2026-02-20, NOT from 02-22!

        schedule = ScheduleEngine.updateReviewStage(schedule, 2, completed = true, actionDateIso = "2026-02-23")
        assertEquals(3, schedule.currentStage)
        assertEquals("2026-02-27", schedule.nextDueDateIso) // +7 days from 2026-02-20

        schedule = ScheduleEngine.updateReviewStage(schedule, 3, completed = true, actionDateIso = "2026-02-27")
        assertEquals(4, schedule.currentStage)
        assertEquals("2026-04-01", schedule.nextDueDateIso) // +40 days from 2026-02-20

        schedule = ScheduleEngine.updateReviewStage(schedule, 4, completed = true, actionDateIso = "2026-04-01")
        assertEquals(5, schedule.currentStage)
        assertEquals("2026-05-21", schedule.nextDueDateIso) // +90 days from 2026-02-20

        schedule = ScheduleEngine.updateReviewStage(schedule, 5, completed = true, actionDateIso = "2026-05-21")
        assertEquals(6, schedule.currentStage)
        assertNull(schedule.nextDueDateIso)
    }

    @Test
    fun overlap_and_ripple_shifting_work_correctly() {
        val b1 = StudyBlockEntity(
            id = "b1", dateIso = "2026-12-14", sortOrder = 0,
            startMinuteOfDay = 480, durationMinutes = 60, endMinuteOfDay = 540,
            type = BlockType.STUDY, subjectId = "s1", subjectName = "شیمی",
            subjectColorHex = 1L, topicTitle = "اتم"
        )
        val b2 = StudyBlockEntity(
            id = "b2", dateIso = "2026-12-14", sortOrder = 1,
            startMinuteOfDay = 540, durationMinutes = 15, endMinuteOfDay = 555,
            type = BlockType.BREAK, subjectId = null, subjectName = "استراحت ۱۵ دقیقه‌ای",
            subjectColorHex = 2L, topicTitle = ""
        )

        assertTrue(ScheduleEngine.hasOverlap(listOf(b1, b2), 500, 560))
        assertFalse(ScheduleEngine.hasOverlap(listOf(b1, b2), 555, 615))

        // Expand b1 from 60 to 90 minutes -> b2 should shift by +30 min (570..585)
        val rippled = ScheduleEngine.updateBlockAndRippleSubsequent(listOf(b1, b2), "b1", 480, 90)
        assertEquals(570, rippled[0].endMinuteOfDay)
        assertEquals(570, rippled[1].startMinuteOfDay)
        assertEquals(585, rippled[1].endMinuteOfDay)
    }

    @Test
    fun clock_helper_syncs_tehran_and_device_wall_clock_accurately() {
        // 2026-12-14 10:30:00 UTC = 14:00:00 in Asia/Tehran (+03:30)
        val millis = Instant.parse("2026-12-14T10:30:00Z").toEpochMilli()
        assertEquals("2026-12-14", ClockHelper.currentIsoDate(ClockSyncMode.TEHRAN, millis))
        assertEquals(14 * 60, ClockHelper.currentMinuteOfDay(ClockSyncMode.TEHRAN, millis))
        assertEquals("۱۴:۰۰", ClockHelper.formatCurrentClock(ClockSyncMode.TEHRAN, millis))
        assertEquals(millis, ClockHelper.toEpochMillis("2026-12-14", 14 * 60, ClockSyncMode.TEHRAN))
        assertEquals(ZoneId.systemDefault(), ClockHelper.zoneId(ClockSyncMode.DEVICE))
    }

    @Test
    fun google_auth_error_formatter_strips_html_403_and_explains_vpn_and_offline_backup() {
        val rawHtmlError = Exception(
            """
            <meta name="viewport" content="initial-scale=1">
            <title>Error 403 (Forbidden)!!1</title>
            <p><b>403.</b> <ins>That's an error.</ins>
            <p>Your client does not have permission to get URL <code>/identitytoolkit/v3/relyingparty/verifyAssertion</code> from this server.
            """.trimIndent()
        )
        val formatted = GoogleAuthHelper.formatGoogleAuthError(rawHtmlError)
        assertFalse(formatted.contains("<title>"))
        assertFalse(formatted.contains("<p>"))
        assertFalse(formatted.contains("verifyAssertion"))
        assertTrue(formatted.contains("۴۰۳"))
        assertTrue(formatted.contains("VPN"))
        assertTrue(formatted.contains("آفلاین"))

        val noCredFormatted = GoogleAuthHelper.formatGoogleAuthError(Exception("NoCredentialException: No credentials available"))
        assertTrue(noCredFormatted.contains("حساب گوگل"))
    }

    @Test
    fun find_next_pending_block_returns_sequential_not_started_block() {
        val completed = StudyBlockEntity(
            id = "b1", dateIso = "2026-12-14", sortOrder = 0,
            startMinuteOfDay = 480, durationMinutes = 60, endMinuteOfDay = 540,
            type = BlockType.STUDY, subjectId = "s1", subjectName = "ریاضی",
            subjectColorHex = 1L, topicTitle = "تابع", status = BlockStatus.COMPLETED
        )
        val cancelled = StudyBlockEntity(
            id = "b2", dateIso = "2026-12-14", sortOrder = 1,
            startMinuteOfDay = 540, durationMinutes = 15, endMinuteOfDay = 555,
            type = BlockType.BREAK, subjectId = null, subjectName = "استراحت",
            subjectColorHex = 2L, topicTitle = "", status = BlockStatus.CANCELLED
        )
        val nextBreak = StudyBlockEntity(
            id = "b3", dateIso = "2026-12-14", sortOrder = 2,
            startMinuteOfDay = 555, durationMinutes = 15, endMinuteOfDay = 570,
            type = BlockType.BREAK, subjectId = null, subjectName = "استراحت",
            subjectColorHex = 2L, topicTitle = "", status = BlockStatus.NOT_STARTED
        )
        val nextStudy = StudyBlockEntity(
            id = "b4", dateIso = "2026-12-14", sortOrder = 3,
            startMinuteOfDay = 570, durationMinutes = 60, endMinuteOfDay = 630,
            type = BlockType.STUDY, subjectId = "s2", subjectName = "فیزیک",
            subjectColorHex = 3L, topicTitle = "سینماتیک", status = BlockStatus.NOT_STARTED
        )

        val picked = TimerController.findNextPendingBlock(listOf(completed, cancelled, nextBreak, nextStudy), completed)
        assertEquals("b3", picked?.id)
    }
}

