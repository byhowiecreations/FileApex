package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which first-run explanations the user has already seen. The welcome tutorial survives a reset. */
class OnboardingSettings(private val store: SettingsKvStore) {
    private val postPairFlow = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_POST_PAIR_SETUP_DISMISSED, false))
    private val themesHintFlow = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_OTHER_THEMES_HINT_SHOWN, false))
    private val welcomeFlow = MutableStateFlow(store.getBoolean(BaseAppSettings.KEY_WELCOME_TUTORIAL_SHOWN, false))

    val postPairSetupBannerDismissed: StateFlow<Boolean> = postPairFlow.asStateFlow()
    val otherThemesHintShown: StateFlow<Boolean> = themesHintFlow.asStateFlow()
    val welcomeTutorialShown: StateFlow<Boolean> = welcomeFlow.asStateFlow()

    fun setPostPairSetupBannerDismissed(dismissed: Boolean) {
        postPairFlow.value = dismissed
        store.putBoolean(BaseAppSettings.KEY_POST_PAIR_SETUP_DISMISSED, dismissed)
    }

    fun setOtherThemesHintShown(shown: Boolean) {
        themesHintFlow.value = shown
        store.putBoolean(BaseAppSettings.KEY_OTHER_THEMES_HINT_SHOWN, shown)
    }

    fun setWelcomeTutorialShown(shown: Boolean) {
        welcomeFlow.value = shown
        store.putBoolean(BaseAppSettings.KEY_WELCOME_TUTORIAL_SHOWN, shown)
    }

    /** Read before the store is cleared, so [restoreAfterClear] can write it back. */
    fun welcomeTutorialWasShown(): Boolean = welcomeFlow.value || store.getBoolean(BaseAppSettings.KEY_WELCOME_TUTORIAL_SHOWN, false)

    fun restoreAfterClear(welcomeTutorialWasShown: Boolean) {
        if (welcomeTutorialWasShown) store.putBoolean(BaseAppSettings.KEY_WELCOME_TUTORIAL_SHOWN, true)
        postPairFlow.value = false
        themesHintFlow.value = false
        welcomeFlow.value = welcomeTutorialWasShown
    }
}
