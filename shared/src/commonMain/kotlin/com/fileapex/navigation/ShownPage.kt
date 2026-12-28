package com.fileapex.navigation

import com.fileapex.presentation.BrowseTarget
import com.fileapex.ui.HomeTab

/** The page on screen, named the same by the phone and the wide layout, so a layout change is not taken for leaving it. */
data class ShownPage(val tab: HomeTab, val deviceId: String?) {
    companion object {
        fun wide(tab: HomeTab, target: BrowseTarget?): ShownPage =
            ShownPage(tab, target?.deviceId.takeIf { tab == HomeTab.Devices })

        fun phone(route: AppRoute): ShownPage {
            val target = (route as? AppRoute.Explorer)?.target
            val tab = when {
                route == AppRoute.Settings -> HomeTab.Settings
                target is BrowseTarget.Local -> HomeTab.Files
                else -> HomeTab.Devices
            }
            return wide(tab, target)
        }
    }
}
