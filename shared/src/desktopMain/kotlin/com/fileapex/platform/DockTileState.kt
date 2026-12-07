package com.fileapex.platform

enum class DockFocusCategory { Critical, Update }

/** Remembers which critical notice and update offer the person already saw by bringing the app to the front. */
class DockFocusAcknowledgement {
    private val acknowledged = mutableMapOf<DockFocusCategory, String>()

    @Synchronized
    fun onFocus(criticalToken: String?, updateToken: String?) {
        remember(DockFocusCategory.Critical, criticalToken)
        remember(DockFocusCategory.Update, updateToken)
    }

    @Synchronized
    fun isPending(category: DockFocusCategory, token: String?): Boolean =
        token != null && acknowledged[category] != token

    private fun remember(category: DockFocusCategory, token: String?) {
        if (token == null) acknowledged.remove(category) else acknowledged[category] = token
    }
}

data class DockTileInputs(
    val transferActive: Boolean,
    val transferProgress: Float,
    val transferEnabled: Boolean,
    val criticalToken: String?,
    val criticalEnabled: Boolean,
    val updateToken: String?,
    val updateEnabled: Boolean,
    val bulletinUnread: Int,
    val bulletinEnabled: Boolean,
    val style: DockProgressStyle
)

/** What the Dock icon shows: a transfer indicator when [progress] is set and one badge count per pending category. */
data class DockTileState(val progress: Float?, val style: DockProgressStyle, val badgeCount: Int) {
    companion object {
        val Empty = DockTileState(null, DockProgressStyle.Bar, 0)

        fun of(inputs: DockTileInputs, acknowledgement: DockFocusAcknowledgement): DockTileState {
            val progress = if (inputs.transferActive && inputs.transferEnabled) {
                inputs.transferProgress.takeUnless { it.isNaN() }?.coerceIn(0f, 1f) ?: 0f
            } else {
                null
            }
            val badge = listOf(
                inputs.criticalEnabled && acknowledgement.isPending(DockFocusCategory.Critical, inputs.criticalToken),
                inputs.updateEnabled && acknowledgement.isPending(DockFocusCategory.Update, inputs.updateToken),
                inputs.bulletinEnabled && inputs.bulletinUnread > 0
            ).count { it }
            return DockTileState(progress, inputs.style, badge)
        }
    }
}
