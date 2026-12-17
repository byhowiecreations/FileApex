package com.fileapex.i18n

import com.fileapex.di.FileApexServices

fun applyStoredAppLanguage() {
    AppI18n.ensureLoaded()
    val stored = AppLocale.fromStorage(FileApexServices.settings.appearance.language.value)
    if (stored != null) {
        AppI18n.setLocale(stored)
    } else {
        AppI18n.setLocale(detectedPromptLocale())
    }
}

fun persistAppLanguage(locale: AppLocale) {
    FileApexServices.settings.appearance.setLanguage(locale.tag)
    AppI18n.setLocale(locale)
}

fun needsLanguagePrompt(): Boolean {
    if (FileApexServices.settings.appearance.language.value.isNotBlank()) return false
    val detected = AppLocale.fromSystemTag(systemLanguageTag())
    return detected == AppLocale.ES || detected == AppLocale.ZH_HANS
}

fun detectedPromptLocale(): AppLocale {
    return AppLocale.fromSystemTag(systemLanguageTag()) ?: AppLocale.EN
}

fun defaultLanguageIfNoPrompt() {
    if (FileApexServices.settings.appearance.language.value.isNotBlank()) return
    persistAppLanguage(AppI18n.locale)
}
