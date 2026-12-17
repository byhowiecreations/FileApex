package com.fileapex.i18n

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** File rows show when an item changed: today and yesterday by time, this year by day, older with the year. */
class FileModifiedLabelTest {
    private val zone = "America/New_York"
    private val now = at(2026, 12, 12, 15, 0)
    private var before = AppLocale.EN

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int, zoneId: String = zone): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.of(zoneId)).toInstant().toEpochMilli()

    private fun time(epochMs: Long) = formatLocalizedTime(epochMs, zone)

    @Before fun english() {
        before = AppI18n.locale
        AppI18n.setLocale(AppLocale.EN)
    }

    @After fun restore() = AppI18n.setLocale(before)

    @Test fun earlierTodayShowsTodayAndTheTime() {
        val stamp = at(2026, 12, 12, 0, 5)
        assertEquals("Today ${time(stamp)}", formatFileModified(stamp, now, zone, compact = false))
        assertEquals(time(stamp), formatFileModified(stamp, now, zone, compact = true))
    }

    @Test fun yesterdayShowsYesterdayAndTheTimeAndStopsAtItsMidnight() {
        val lateYesterday = at(2026, 12, 11, 23, 59)
        assertEquals("Yesterday ${time(lateYesterday)}", formatFileModified(lateYesterday, now, zone, compact = false))
        assertEquals("Yesterday", formatFileModified(lateYesterday, now, zone, compact = true))
        val twoDaysAgo = at(2026, 12, 10, 23, 59)
        assertEquals("Dec 10, ${time(twoDaysAgo)}", formatFileModified(twoDaysAgo, now, zone, compact = false))
    }

    @Test fun thisYearShowsTheDayWithoutTheYear() {
        val stamp = at(2026, 3, 3, 9, 15)
        assertEquals("Mar 3, ${time(stamp)}", formatFileModified(stamp, now, zone, compact = false))
        assertEquals("Mar 3", formatFileModified(stamp, now, zone, compact = true))
    }

    @Test fun olderYearsShowTheFullDate() {
        val stamp = at(2025, 12, 3, 9, 15)
        assertEquals(formatLocalizedDate(stamp, zone), formatFileModified(stamp, now, zone, compact = false))
        assertEquals("Dec 3, 2025", formatLocalizedDate(stamp, zone))
        assertEquals("12/3/25", formatFileModified(stamp, now, zone, compact = true))
    }

    @Test fun theDayIsJudgedInTheGivenZone() {
        val tokyoMorning = at(2026, 12, 13, 1, 0, zoneId = "Asia/Tokyo")
        assertEquals("Today ${time(tokyoMorning)}", formatFileModified(tokyoMorning, now, zone, compact = false))
        val tokyoNow = at(2026, 12, 13, 5, 0, zoneId = "Asia/Tokyo")
        assertEquals(
            "Today ${formatLocalizedTime(tokyoMorning, "Asia/Tokyo")}",
            formatFileModified(tokyoMorning, tokyoNow, "Asia/Tokyo", compact = false)
        )
    }

    @Test fun anUnknownTimeShowsNothing() {
        assertEquals("", formatFileModified(0L, now, zone, compact = false))
        assertEquals("", formatFileModified(-1L, now, zone, compact = true))
    }

    @Test fun otherLanguagesUseTheirOwnWordsAndDayOrder() {
        AppI18n.setLocale(AppLocale.ES)
        val today = at(2026, 12, 12, 10, 0)
        assertEquals("Hoy ${time(today)}", formatFileModified(today, now, zone, compact = false))
        assertEquals("3 mar", formatFileModified(at(2026, 3, 3, 9, 15), now, zone, compact = true))
        AppI18n.setLocale(AppLocale.ZH_HANS)
        assertEquals("3月3日", formatFileModified(at(2026, 3, 3, 9, 15), now, zone, compact = true))
    }
}
