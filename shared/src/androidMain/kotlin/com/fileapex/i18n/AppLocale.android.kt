package com.fileapex.i18n

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import com.fileapex.data.settings.androidAppContextOrNull
import com.fileapex.di.FileApexServices
import com.fileapex.platform.AndroidNotificationChannels
import com.fileapex.platform.DirectShareShortcutCoordinator
import com.fileapex.platform.ShareServerPendingStart
import com.fileapex.util.cancellableCatching

actual fun systemLanguageTag(): String {
    val configLocale = android.content.res.Resources.getSystem().configuration.locales[0]
    return configLocale?.toLanguageTag() ?: JvmLocaleSupport.systemTag()
}

actual fun applyPlatformLocale(locale: AppLocale) {
    JvmLocaleSupport.apply(locale)
    val context = androidAppContextOrNull() ?: return
    val javaLocale = JvmLocaleSupport.javaLocale(locale)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val localeManager = context.getSystemService(android.app.LocaleManager::class.java)
        localeManager?.applicationLocales = LocaleList(javaLocale)
    } else {
        val resources = context.resources
        val config = Configuration(resources.configuration)
        config.setLocales(LocaleList(javaLocale))
        context.createConfigurationContext(config)
        cancellableCatching("AppLocale applyPlatformLocale") {
            val method = resources.javaClass.getMethod(
                "updateConfiguration",
                Configuration::class.java,
                android.util.DisplayMetrics::class.java
            )
            method.invoke(resources, config, resources.displayMetrics)
        }
    }
}

internal actual fun onAppLocaleChanged() {
    val context = androidAppContextOrNull() ?: return
    AndroidNotificationChannels.refreshLocalized(context)
    ShareServerPendingStart.refreshLocalized(context)
    LocaleChromeRefresh.fire()
    if (FileApexServices.isDatabaseReady()) {
        DirectShareShortcutCoordinator.refreshFromPeerDiscovery()
        com.fileapex.update.AppUpdateCoordinator.republishPendingNotificationIfNeeded()
    }
}

actual fun formatLocalizedDateTime(epochMs: Long, zoneId: String): String =
    JvmLocaleSupport.dateTime(epochMs, zoneId, AppI18n.locale)

actual fun formatLocalizedDate(epochMs: Long, zoneId: String): String =
    JvmLocaleSupport.date(epochMs, zoneId, AppI18n.locale)

actual fun formatLocalizedTime(epochMs: Long, zoneId: String): String =
    JvmLocaleSupport.time(epochMs, zoneId, AppI18n.locale)

actual fun formatFileModified(epochMs: Long, nowMs: Long, zoneId: String, compact: Boolean): String =
    JvmLocaleSupport.fileModified(epochMs, nowMs, zoneId, compact, AppI18n.locale)

actual fun formatLocalizedNumber(value: Number): String =
    JvmLocaleSupport.number(value, AppI18n.locale)

fun Context.withAppLocale(locale: AppLocale): Context =
    createConfigurationContext(localeOverride(locale))

/** Only the language. A copy of the whole configuration would freeze density and size on the screen the app started on. */
internal fun localeOverride(locale: AppLocale): Configuration = Configuration().apply {
    fontScale = 0f
    setLocales(LocaleList(JvmLocaleSupport.javaLocale(locale)))
}
