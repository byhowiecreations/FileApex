package com.fileapex.i18n

import com.fileapex.io.File
import com.fileapex.io.exists
import com.fileapex.io.readText
import platform.Foundation.NSBundle

/** The Compose resources sit in the app bundle under compose-resources, with the same relative path the other platforms use. */
actual internal fun readI18nXml(locale: AppLocale): String {
    val relative = i18nResourcePath(locale)
    val root = NSBundle.mainBundle.resourcePath ?: error("no app resources")
    val file = File(File(root, "compose-resources"), relative)
    check(file.exists()) { "Missing $relative in the app bundle" }
    return file.readText()
}
