package com.fileapex.ui.dnd

/** The band at the top of the window where a dropped file is sent to the companion instead of being dropped on a folder. */
object FlickZone {
    const val HEIGHT_DP = 96
    const val APPROACH_HEIGHT_DP = 180

    fun contains(y: Float, density: Float): Boolean = y >= 0f && y <= HEIGHT_DP * density

    /** 0 outside the approach band, ramping smoothly to 1 inside the commit zone. */
    fun proximity(y: Float, density: Float): Float {
        if (y < 0f || density <= 0f) return 0f
        val zonePx = HEIGHT_DP * density
        val approachPx = APPROACH_HEIGHT_DP * density
        if (y <= zonePx) return 1f
        if (y >= approachPx) return 0f
        return ((approachPx - y) / (approachPx - zonePx)).coerceIn(0f, 1f)
    }
}
