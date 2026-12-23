package com.fileapex.util

import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.AppleDateFormat
import platform.Foundation.NSTimeZone
import platform.Foundation.localTimeZone

actual internal fun formatEpochMsToLocal(epochMs: Long, zoneId: String): String = AppleDateFormat.isoOffsetDateTime(epochMs, zoneId)

actual internal fun localizeNoteListStamp(epochMs: Long, zoneId: String): NoteListStamp = NoteListStamp(
    dayKey = AppleDateFormat.isoDay(epochMs, zoneId),
    dateHeader = AppleDateFormat.date(epochMs, zoneId, AppI18n.locale),
    timeLabel = AppleDateFormat.time(epochMs, zoneId, AppI18n.locale)
)

actual fun systemZoneId(): String = NSTimeZone.localTimeZone.name

actual fun formatClockTime(epochMs: Long): String = AppleDateFormat.clock(epochMs, systemZoneId())
