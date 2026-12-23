package com.fileapex.i18n

import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages

actual fun systemLanguageTag(): String = (NSLocale.preferredLanguages.firstOrNull() as? String) ?: "en"

/** Every formatter takes the app locale explicitly, so there is no process default to switch. */
actual fun applyPlatformLocale(locale: AppLocale) {}

actual fun formatLocalizedDateTime(epochMs: Long, zoneId: String): String = AppleDateFormat.dateTime(epochMs, zoneId, AppI18n.locale)

actual fun formatLocalizedDate(epochMs: Long, zoneId: String): String = AppleDateFormat.date(epochMs, zoneId, AppI18n.locale)

actual fun formatLocalizedTime(epochMs: Long, zoneId: String): String = AppleDateFormat.time(epochMs, zoneId, AppI18n.locale)

actual fun formatFileModified(epochMs: Long, nowMs: Long, zoneId: String, compact: Boolean): String =
    AppleDateFormat.fileModified(epochMs, nowMs, zoneId, compact, AppI18n.locale)

actual fun formatLocalizedNumber(value: Number): String = AppleDateFormat.number(value, AppI18n.locale)

actual internal fun onAppLocaleChanged() {}
