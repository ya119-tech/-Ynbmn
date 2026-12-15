package com.example.core.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

enum class ClockSyncMode(val label: String) {
    DEVICE("ساعت گوشی"),
    TEHRAN("ساعت رسمی تهران")
}

object ClockHelper {
    private val tehranZone: ZoneId = ZoneId.of("Asia/Tehran")

    fun zoneId(mode: ClockSyncMode): ZoneId = when (mode) {
        ClockSyncMode.DEVICE -> ZoneId.systemDefault()
        ClockSyncMode.TEHRAN -> tehranZone
    }

    fun currentZonedDateTime(
        mode: ClockSyncMode,
        nowMillis: Long = System.currentTimeMillis()
    ): ZonedDateTime = Instant.ofEpochMilli(nowMillis).atZone(zoneId(mode))

    fun currentIsoDate(
        mode: ClockSyncMode,
        nowMillis: Long = System.currentTimeMillis()
    ): String = currentZonedDateTime(mode, nowMillis).toLocalDate().toString()

    fun currentMinuteOfDay(
        mode: ClockSyncMode,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        val t = currentZonedDateTime(mode, nowMillis).toLocalTime()
        return t.hour * 60 + t.minute
    }

    fun formatCurrentClock(
        mode: ClockSyncMode,
        nowMillis: Long = System.currentTimeMillis(),
        includeSeconds: Boolean = false
    ): String {
        val t = currentZonedDateTime(mode, nowMillis).toLocalTime()
        val base = if (includeSeconds) {
            "%02d:%02d:%02d".format(t.hour, t.minute, t.second)
        } else {
            "%02d:%02d".format(t.hour, t.minute)
        }
        return base.toPersianDigits()
    }

    fun toEpochMillis(dateIso: String, minuteOfDay: Int, mode: ClockSyncMode): Long {
        val safeMinute = minuteOfDay.coerceIn(0, 1439)
        val date = LocalDate.parse(dateIso)
        val time = LocalTime.of(safeMinute / 60, safeMinute % 60)
        return date.atTime(time).atZone(zoneId(mode)).toInstant().toEpochMilli()
    }
}

/**
 * Pure Kotlin Iranian Solar Hijri (Jalali / Shamsi) calendar utility.
 * Supports accurate bidirectional conversion with Gregorian LocalDate,
 * Iranian leap-year computation, Saturday-to-Friday week calculation,
 * and Persian numeral formatting.
 */
data class JalaliDate(
    val year: Int,
    val month: Int,
    val day: Int
) : Comparable<JalaliDate> {

    override fun compareTo(other: JalaliDate): Int =
        compareValuesBy(this, other, JalaliDate::year, JalaliDate::month, JalaliDate::day)

    fun toIsoGregorian(): String = toLocalDate().toString()

    fun toLocalDate(): LocalDate {
        val (gy, gm, gd) = jalaliToGregorian(year, month, day)
        return LocalDate.of(gy, gm, gd)
    }

    fun plusDays(days: Int): JalaliDate = fromLocalDate(toLocalDate().plusDays(days.toLong()))

    fun plusMonths(months: Int): JalaliDate {
        var totalMonths = (year * 12) + (month - 1) + months
        val newYear = Math.floorDiv(totalMonths, 12)
        val newMonth = Math.floorMod(totalMonths, 12) + 1
        val maxDay = daysInMonth(newYear, newMonth)
        return JalaliDate(newYear, newMonth, day.coerceAtMost(maxDay))
    }

    /**
     * Returns 0 for شنبه (Saturday) through 6 for جمعه (Friday).
     */
    fun persianDayOfWeekIndex(): Int = persianWeekdayIndex(toLocalDate())

    fun weekdayName(): String = WEEKDAY_NAMES[persianDayOfWeekIndex()]

    fun weekdayShortName(): String = WEEKDAY_SHORT_NAMES[persianDayOfWeekIndex()]

    fun monthName(): String = MONTH_NAMES[month - 1]

    fun formatFull(): String =
        "${weekdayName()} ${day.toPersianDigits()} ${monthName()} ${year.toPersianDigits()}"

    fun formatMedium(): String =
        "${day.toPersianDigits()} ${monthName()} ${year.toPersianDigits()}"

    fun formatShort(): String =
        "${day.toPersianDigits()} ${monthName()}"

    fun formatNumeric(): String =
        "${year.toPersianDigits()}/${month.toString().padStart(2, '0').toPersianDigits()}/${day.toString().padStart(2, '0').toPersianDigits()}"

    companion object {
        val MONTH_NAMES = listOf(
            "فروردین", "اردیبهشت", "خرداد",
            "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر",
            "دی", "بهمن", "اسفند"
        )

        val WEEKDAY_NAMES = listOf(
            "شنبه",
            "یکشنبه",
            "دوشنبه",
            "سه‌شنبه",
            "چهارشنبه",
            "پنجشنبه",
            "جمعه"
        )

        val WEEKDAY_SHORT_NAMES = listOf(
            "ش", "ی", "د", "س", "چ", "پ", "ج"
        )

        fun today(): JalaliDate = fromLocalDate(LocalDate.now())

        fun todayIso(): String = LocalDate.now().toString()

        fun fromIso(isoDate: String): JalaliDate = fromLocalDate(LocalDate.parse(isoDate))

        fun fromEpochMillis(epochMillis: Long): JalaliDate {
            val localDate = Instant.ofEpochMilli(epochMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
            return fromLocalDate(localDate)
        }

        fun fromLocalDate(date: LocalDate): JalaliDate {
            val (jy, jm, jd) = gregorianToJalali(date.year, date.monthValue, date.dayOfMonth)
            return JalaliDate(jy, jm, jd)
        }

        fun persianWeekdayIndex(date: LocalDate): Int {
            // java.time.DayOfWeek: MON=1..FRI=5, SAT=6, SUN=7
            return when (date.dayOfWeek.value) {
                6 -> 0 // شنبه
                7 -> 1 // یکشنبه
                1 -> 2 // دوشنبه
                2 -> 3 // سه‌شنبه
                3 -> 4 // چهارشنبه
                4 -> 5 // پنجشنبه
                5 -> 6 // جمعه
                else -> 0
            }
        }

        fun startOfPersianWeek(date: LocalDate): LocalDate {
            val idx = persianWeekdayIndex(date)
            return date.minusDays(idx.toLong())
        }

        fun weekDatesIso(anchorIso: String): List<String> {
            val start = startOfPersianWeek(LocalDate.parse(anchorIso))
            return (0..6).map { start.plusDays(it.toLong()).toString() }
        }

        fun daysBetweenIso(startIso: String, endIso: String): Long {
            val start = LocalDate.parse(startIso)
            val end = LocalDate.parse(endIso)
            return ChronoUnit.DAYS.between(start, end)
        }

        fun plusDaysIso(isoDate: String, days: Int): String =
            LocalDate.parse(isoDate).plusDays(days.toLong()).toString()

        fun isLeapJalaliYear(jy: Int): Boolean {
            // Accurate Iranian 33-year cycle leap rule (valid across 1200..1500+ SH)
            val mod = Math.floorMod(jy, 33)
            return mod == 1 || mod == 5 || mod == 9 || mod == 13 || mod == 17 || mod == 22 || mod == 26 || mod == 30
        }

        fun daysInMonth(jy: Int, jm: Int): Int = when {
            jm <= 6 -> 31
            jm <= 11 -> 30
            isLeapJalaliYear(jy) -> 30
            else -> 29
        }

        fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
            val gDaysInMonth = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
            val gy2 = if (gm > 2) gy + 1 else gy
            var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) +
                ((gy2 + 399) / 400) + gd + gDaysInMonth[gm - 1]
            var jy = -1595 + 33 * (days / 12053)
            days %= 12053
            jy += 4 * (days / 1461)
            days %= 1461
            if (days > 365) {
                jy += (days - 1) / 365
                days = (days - 1) % 365
            }
            val jm: Int
            val jd: Int
            if (days < 186) {
                jm = 1 + days / 31
                jd = 1 + days % 31
            } else {
                jm = 7 + (days - 186) / 30
                jd = 1 + (days - 186) % 30
            }
            return Triple(jy, jm, jd)
        }

        fun jalaliToGregorian(jy: Int, jm: Int, jd: Int): Triple<Int, Int, Int> {
            val jyAdj = jy + 1595
            var days = -355668 + (365 * jyAdj) + ((jyAdj / 33) * 8) + (((jyAdj % 33) + 3) / 4) + jd +
                if (jm < 7) (jm - 1) * 31 else ((jm - 7) * 30) + 186
            var gy = 400 * (days / 146097)
            days %= 146097
            if (days > 36524) {
                gy += 100 * (--days / 36524)
                days %= 36524
                if (days >= 365) days++
            }
            gy += 4 * (days / 1461)
            days %= 1461
            if (days > 365) {
                gy += (days - 1) / 365
                days = (days - 1) % 365
            }
            var gd = days + 1
            val isLeapG = (gy % 4 == 0 && gy % 100 != 0) || (gy % 400 == 0)
            val salA = intArrayOf(0, 31, if (isLeapG) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
            var gm = 0
            while (gm < 13 && gd > salA[gm]) {
                gd -= salA[gm]
                gm++
            }
            return Triple(gy, gm, gd)
        }
    }
}

private val PERSIAN_DIGITS = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')

fun Int.toPersianDigits(): String = this.toString().toPersianDigits()

fun Long.toPersianDigits(): String = this.toString().toPersianDigits()

fun String.toPersianDigits(): String = buildString(length) {
    for (ch in this@toPersianDigits) {
        if (ch in '0'..'9') {
            append(PERSIAN_DIGITS[ch - '0'])
        } else {
            append(ch)
        }
    }
}

fun formatMinuteOfDay(minuteOfDay: Int): String {
    val safe = ((minuteOfDay % 1440) + 1440) % 1440
    val h = (safe / 60).toString().padStart(2, '0')
    val m = (safe % 60).toString().padStart(2, '0')
    return "$h:$m".toPersianDigits()
}

fun formatDurationMinutes(minutes: Int): String {
    if (minutes <= 0) return "۰ دقیقه"
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "${h.toPersianDigits()} ساعت و ${m.toPersianDigits()} دقیقه"
        h > 0 -> "${h.toPersianDigits()} ساعت"
        else -> "${m.toPersianDigits()} دقیقه"
    }
}

fun formatCountdownMillis(remainingMillis: Long): String {
    val totalSec = (remainingMillis.coerceAtLeast(0L) + 999L) / 1000L
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    val raw = if (hours > 0) {
        "%02d:%02d:%02d".format(hours, mins, secs)
    } else {
        "%02d:%02d".format(mins, secs)
    }
    return raw.toPersianDigits()
}
