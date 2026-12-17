package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Language, theme, icon style per theme, the carousel fallback and favorite, and the bulletin board look. */
class AppearanceSettings(private val store: SettingsKvStore, existingInstall: Boolean) {
    private val themeStyles = ThemeStyleStore(store)

    init {
        themeStyles.decideDefaultTheme(existingInstall)
    }

    private val languageFlow = MutableStateFlow(store.getString(BaseAppSettings.KEY_APP_LANGUAGE, ""))
    private val themeFlow = MutableStateFlow(
        AppTheme.fromStorage(store.getString(BaseAppSettings.KEY_APP_THEME, AppTheme.DEFAULT.name))
    )
    private val iconStyleFlow = MutableStateFlow(themeStyles.iconStyleFor(themeFlow.value))
    private val boardStyleFlow = MutableStateFlow(
        BulletinBoardStyle.fromStorage(
            store.getString(BaseAppSettings.KEY_BULLETIN_BOARD_STYLE, BulletinBoardStyle.DEFAULT_STYLE.storageKey)
        )
    )

    val language: StateFlow<String> = languageFlow.asStateFlow()
    val theme: StateFlow<AppTheme> = themeFlow.asStateFlow()
    val iconStyle: StateFlow<ThemeIconStyle> = iconStyleFlow.asStateFlow()
    val bulletinBoardStyle: StateFlow<BulletinBoardStyle> = boardStyleFlow.asStateFlow()
    val carouselFallbackTheme: StateFlow<AppTheme> = themeStyles.fallbackTheme
    val carouselFavoriteDevice: StateFlow<String> = themeStyles.favoriteDevice

    fun setLanguage(tag: String) {
        store.putString(BaseAppSettings.KEY_APP_LANGUAGE, tag)
        languageFlow.value = tag
    }

    fun setTheme(theme: AppTheme) {
        themeStyles.themeChosen(themeFlow.value, theme)
        store.putString(BaseAppSettings.KEY_APP_THEME, theme.name)
        themeFlow.value = theme
        iconStyleFlow.value = themeStyles.iconStyleFor(theme)
    }

    fun iconStyleFor(theme: AppTheme): ThemeIconStyle = themeStyles.iconStyleFor(theme)

    fun setIconStyle(theme: AppTheme, style: ThemeIconStyle) {
        themeStyles.setIconStyle(theme, style)
        iconStyleFlow.value = themeStyles.iconStyleFor(themeFlow.value)
    }

    fun setCarouselFavoriteDevice(deviceId: String) = themeStyles.setFavoriteDevice(deviceId)

    fun markThemeDefaultDecided() = themeStyles.markDefaultDecided()

    fun setBulletinBoardStyle(style: BulletinBoardStyle) {
        store.putString(BaseAppSettings.KEY_BULLETIN_BOARD_STYLE, style.storageKey)
        boardStyleFlow.value = style
    }

    fun forgetInMemory() {
        languageFlow.value = ""
        themeFlow.value = AppTheme.DEFAULT
        themeStyles.reset()
        iconStyleFlow.value = themeStyles.iconStyleFor(AppTheme.DEFAULT)
        boardStyleFlow.value = BulletinBoardStyle.DEFAULT
    }
}
