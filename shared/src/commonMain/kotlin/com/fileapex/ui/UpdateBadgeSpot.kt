package com.fileapex.ui

enum class UpdateBadgeSpot { None, SettingsIcon, SystemAppGroup, CheckForUpdatesRow }

/**
 * Where the "update available" badge sits. It starts on the Settings icon, moves to the System & App group once Settings
 * is open and to the Check for Updates row once that group is expanded, and stays on the furthest spot it reached.
 */
class UpdateBadgeTracker {
    private var reached = UpdateBadgeSpot.None

    fun spot(updateAvailable: Boolean, settingsOpen: Boolean, systemAppExpanded: Boolean): UpdateBadgeSpot {
        if (!updateAvailable) {
            reached = UpdateBadgeSpot.None
            return reached
        }
        val now = when {
            settingsOpen && systemAppExpanded -> UpdateBadgeSpot.CheckForUpdatesRow
            settingsOpen -> UpdateBadgeSpot.SystemAppGroup
            else -> UpdateBadgeSpot.SettingsIcon
        }
        if (now.ordinal > reached.ordinal) reached = now
        return reached
    }
}
