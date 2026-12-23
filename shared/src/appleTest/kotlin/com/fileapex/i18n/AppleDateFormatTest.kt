package com.fileapex.i18n

import com.fileapex.util.TimeUtils
import com.fileapex.util.formatClockTime
import com.fileapex.util.systemZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppleDateFormatTest {
    private val zone = "UTC"
    private val noon = 1_700_000_000_000L + 0 // 2023-11-14T22:13:20Z

    @Test fun isoFormsAreStable() {
        assertEquals("2023-11-14T22:13:20+00:00", com.fileapex.util.formatEpochMsToLocal(noon, zone).replace("Z", "+00:00"))
        assertEquals("2023-11-14", AppleDateFormat.isoDay(noon, zone))
        assertEquals("2023-11-14", TimeUtils.noteListStamp(noon, zone).dayKey)
        assertEquals("22:13:20.000", AppleDateFormat.clock(noon, zone))
    }

    @Test fun zoneShiftsTheDay() {
        assertEquals("2023-11-15", AppleDateFormat.isoDay(noon, "Asia/Tokyo"))
    }

    @Test fun fileModifiedPicksTodayYesterdayAndYear() {
        val today = AppleDateFormat.fileModified(noon, noon + 60_000, zone, compact = true, locale = AppLocale.EN)
        assertEquals(AppleDateFormat.time(noon, zone, AppLocale.EN), today)
        val yesterday = AppleDateFormat.fileModified(noon, noon + 86_400_000L, zone, compact = true, locale = AppLocale.EN)
        assertEquals(AppI18n.t("file_date_yesterday_short"), yesterday)
        assertEquals("", AppleDateFormat.fileModified(0L, noon, zone, compact = false, locale = AppLocale.EN))
        val older = AppleDateFormat.fileModified(noon, noon + 400L * 86_400_000L, zone, compact = false, locale = AppLocale.EN)
        assertTrue(older.contains("2023"), older)
    }

    @Test fun numbersFollowTheLocale() {
        assertEquals("1,234", AppleDateFormat.number(1234, AppLocale.EN))
        assertTrue(systemZoneId().isNotBlank())
        assertEquals(12, formatClockTime(noon).length)
    }
}
