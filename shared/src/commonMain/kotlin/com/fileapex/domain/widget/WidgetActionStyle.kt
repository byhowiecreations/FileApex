package com.fileapex.domain.widget

/** The colour a widget tile and its icon take, one per kind of action so a row of tiles reads at a glance. */
enum class WidgetAccent(val argb: Long) {
    SEND(0xFF2DD4BF),
    CLIPBOARD(0xFFA78BFA),
    BOARD(0xFFFBBF24),
    BROWSE(0xFF60A5FA),
    BATTERY(0xFF4ADE80),
    ALERT(0xFFFB7185),
    LINK(0xFF22D3EE)
}

fun WidgetActionTarget.accent(): WidgetAccent = when (this) {
    WidgetActionTarget.SEND_LAST_PHOTO,
    WidgetActionTarget.SEND_LAST_SCREENSHOT,
    WidgetActionTarget.SEND_LAST_VIDEO,
    WidgetActionTarget.SEND_LAST_DOWNLOAD,
    WidgetActionTarget.SEND_FILE -> WidgetAccent.SEND
    WidgetActionTarget.SEND_CLIPBOARD,
    WidgetActionTarget.PULL_CLIPBOARD -> WidgetAccent.CLIPBOARD
    WidgetActionTarget.POST_TO_BOARD,
    WidgetActionTarget.OPEN_BULLETIN -> WidgetAccent.BOARD
    WidgetActionTarget.BROWSE_DEVICE,
    WidgetActionTarget.OPEN_LOCAL_FILES -> WidgetAccent.BROWSE
    WidgetActionTarget.CHECK_BATTERY,
    WidgetActionTarget.BACKUP_NOW -> WidgetAccent.BATTERY
    WidgetActionTarget.RING_PHONE,
    WidgetActionTarget.OPEN_FRIENDS -> WidgetAccent.ALERT
    WidgetActionTarget.SHARE_AS_LINK,
    WidgetActionTarget.TOGGLE_QUEUE_PAUSE -> WidgetAccent.LINK
}
