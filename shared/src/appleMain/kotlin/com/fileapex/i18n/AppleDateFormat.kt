package com.fileapex.i18n

import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.timeZoneWithName

/** Locale aware formatting through Foundation, with the same output shape as the JVM formatter. */
internal object AppleDateFormat {
    private fun date(epochMs: Long): NSDate = NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0)

    private fun zone(zoneId: String): NSTimeZone = NSTimeZone.timeZoneWithName(zoneId) ?: NSTimeZone.localTimeZone

    private fun formatter(zoneId: String, locale: AppLocale, dateStyle: ULong, timeStyle: ULong) = NSDateFormatter().apply {
        this.locale = NSLocale(locale.tag)
        timeZone = zone(zoneId)
        this.dateStyle = dateStyle
        this.timeStyle = timeStyle
    }

    private fun pattern(zoneId: String, locale: AppLocale, pattern: String) = NSDateFormatter().apply {
        this.locale = NSLocale(locale.tag)
        timeZone = zone(zoneId)
        dateFormat = pattern
    }

    fun dateTime(epochMs: Long, zoneId: String, locale: AppLocale): String =
        formatter(zoneId, locale, NSDateFormatterMediumStyle, NSDateFormatterShortStyle).stringFromDate(date(epochMs))

    fun date(epochMs: Long, zoneId: String, locale: AppLocale): String =
        formatter(zoneId, locale, NSDateFormatterMediumStyle, NSDateFormatterNoStyle).stringFromDate(date(epochMs))

    fun time(epochMs: Long, zoneId: String, locale: AppLocale): String =
        formatter(zoneId, locale, NSDateFormatterNoStyle, NSDateFormatterShortStyle).stringFromDate(date(epochMs))

    fun isoDay(epochMs: Long, zoneId: String): String =
        pattern(zoneId, AppLocale.EN, "yyyy-MM-dd").stringFromDate(date(epochMs))

    fun isoOffsetDateTime(epochMs: Long, zoneId: String): String =
        pattern(zoneId, AppLocale.EN, "yyyy-MM-dd'T'HH:mm:ssXXX").stringFromDate(date(epochMs))

    fun clock(epochMs: Long, zoneId: String): String = pattern(zoneId, AppLocale.EN, "HH:mm:ss.SSS").stringFromDate(date(epochMs))

    fun fileModified(epochMs: Long, nowMs: Long, zoneId: String, compact: Boolean, locale: AppLocale): String {
        if (epochMs <= 0L) return ""
        val calendar = NSCalendar.currentCalendar.apply { timeZone = zone(zoneId) }
        val units = NSCalendarUnitYear or NSCalendarUnitMonth or NSCalendarUnitDay
        val stamp = calendar.components(units, date(epochMs))
        val today = calendar.components(units, date(nowMs))
        val yesterday = calendar.components(units, date(nowMs - 86_400_000L))
        fun same(a: platform.Foundation.NSDateComponents, b: platform.Foundation.NSDateComponents) =
            a.year == b.year && a.month == b.month && a.day == b.day
        val clock = time(epochMs, zoneId, locale)
        return when {
            same(stamp, today) -> if (compact) clock else AppI18n.t("file_date_today", clock)
            same(stamp, yesterday) -> if (compact) AppI18n.t("file_date_yesterday_short") else AppI18n.t("file_date_yesterday", clock)
            stamp.year == today.year -> {
                val monthDay = pattern(zoneId, locale, AppI18n.t("file_date_month_day_pattern")).stringFromDate(date(epochMs))
                if (compact) monthDay else AppI18n.t("file_date_this_year", monthDay, clock)
            }
            compact -> formatter(zoneId, locale, NSDateFormatterShortStyle, NSDateFormatterNoStyle).stringFromDate(date(epochMs))
            else -> date(epochMs, zoneId, locale)
        }
    }

    fun number(value: Number, locale: AppLocale): String {
        val formatter = NSNumberFormatter().apply {
            numberStyle = NSNumberFormatterDecimalStyle
            this.locale = NSLocale(locale.tag)
        }
        return formatter.stringFromNumber(NSNumber(value.toDouble())) ?: value.toString()
    }
}
