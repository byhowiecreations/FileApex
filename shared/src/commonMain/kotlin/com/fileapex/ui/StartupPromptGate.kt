package com.fileapex.ui

/**
 * Prevents background dialogs (critical notice consent) from stacking on top
 * of the first-run welcome tutorial or while a Leave Cluster wipe is settling.
 */
object StartupPromptGate {
    const val showStartupDialogs: Boolean = false

    fun isCriticalNoticePending(choiceMade: Boolean): Boolean = !choiceMade

    fun canShowCriticalNoticeConsent(
        welcomeTutorialShown: Boolean,
        choiceMade: Boolean,
        wiping: Boolean,
        wipeOutcomePending: Boolean
    ): Boolean =
        showStartupDialogs &&
            welcomeTutorialShown &&
            !wiping &&
            !wipeOutcomePending &&
            isCriticalNoticePending(choiceMade = choiceMade)
}
