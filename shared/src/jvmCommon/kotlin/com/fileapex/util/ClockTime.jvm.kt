package com.fileapex.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

actual fun formatClockTime(epochMs: Long): String = clockFormat.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
