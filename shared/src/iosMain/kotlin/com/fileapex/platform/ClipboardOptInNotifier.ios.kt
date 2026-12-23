package com.fileapex.platform

import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n

private const val CLIPBOARD_OPT_IN_ID = "clipboard-opt-in"

actual fun notifyClipboardOptInRequested(senderDeviceName: String) {
    if (FileApexServices.settings.clipboard.optInPromptShown.value) return
    if (FileApexServices.settings.clipboard.sharingEnabled.value) return
    val message = notificationContentOrNull(
        AppI18n.t("clipboard_opt_in_notification_title"),
        AppI18n.t("clipboard_opt_in_notification_text", senderDeviceName),
        noteId = null
    ) ?: return
    IosNotifications.post(CLIPBOARD_OPT_IN_ID, message)
}
