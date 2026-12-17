package com.fileapex.i18n

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

internal object JvmLocaleSupport {
    fun javaLocale(locale: AppLocale): Locale = when (locale) {
        AppLocale.EN -> Locale.ENGLISH
        AppLocale.ES -> Locale.forLanguageTag("es")
        AppLocale.ZH_HANS -> Locale.SIMPLIFIED_CHINESE
    }

        // Captured before [apply] overwrites Locale.getDefault, landing/onboarding must
    // still see the OS language after the user has not picked an app language.
    private val hostLanguageTag: String = Locale.getDefault().toLanguageTag()

    fun apply(locale: AppLocale) {
        Locale.setDefault(javaLocale(locale))
    }

    fun systemTag(): String = hostLanguageTag

    fun dateTime(epochMs: Long, zoneId: String, locale: AppLocale): String {
        val zoned = Instant.ofEpochMilli(epochMs).atZone(ZoneId.of(zoneId))
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
            .withLocale(javaLocale(locale))
            .format(zoned)
    }

    fun date(epochMs: Long, zoneId: String, locale: AppLocale): String {
        val zoned = Instant.ofEpochMilli(epochMs).atZone(ZoneId.of(zoneId))
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(javaLocale(locale))
            .format(zoned)
    }

    fun time(epochMs: Long, zoneId: String, locale: AppLocale): String {
        val zoned = Instant.ofEpochMilli(epochMs).atZone(ZoneId.of(zoneId))
        return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            .withLocale(javaLocale(locale))
            .format(zoned)
    }

    /** Today and yesterday by time, earlier this year by day, older with the year; [compact] drops the time and shortens old dates for grid cells. */
    fun fileModified(epochMs: Long, nowMs: Long, zoneId: String, compact: Boolean, locale: AppLocale): String {
        if (epochMs <= 0L) return ""
        val zone = ZoneId.of(zoneId)
        val stamp = Instant.ofEpochMilli(epochMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val day = stamp.toLocalDate()
        val clock = time(epochMs, zoneId, locale)
        return when {
            day == today -> if (compact) clock else AppI18n.t("file_date_today", clock)
            day == today.minusDays(1) -> if (compact) AppI18n.t("file_date_yesterday_short") else AppI18n.t("file_date_yesterday", clock)
            day.year == today.year -> {
                val monthDay = DateTimeFormatter.ofPattern(AppI18n.t("file_date_month_day_pattern"), javaLocale(locale)).format(stamp)
                if (compact) monthDay else AppI18n.t("file_date_this_year", monthDay, clock)
            }
            compact -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(javaLocale(locale)).format(stamp)
            else -> date(epochMs, zoneId, locale)
        }
    }

    fun number(value: Number, locale: AppLocale): String =
        NumberFormat.getNumberInstance(javaLocale(locale)).format(value)
}
