package com.fileapex.platform

/** True where the Drop Files settings page shows: every desktop (tray menu style), not Android. */
expect fun dropFilesSettingsSupported(): Boolean

/** True where a file drag in another app can open Drop Files: the Mac so far. */
expect fun dropFilesDragOpenSupported(): Boolean
