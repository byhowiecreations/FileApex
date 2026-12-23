package com.fileapex.platform

/**
 * Caps for extracting a zip that may come from a peer. Sizes are counted on the bytes actually written, because
 * the sizes in a zip header are attacker controlled. The ratio is checked per entry once it has produced
 * [ratioCheckFromBytes], so small repetitive text files are not mistaken for bombs.
 */
internal data class ZipExtractLimits(
    val maxEntries: Int = 20_000,
    val maxTotalBytes: Long = 4L shl 30,
    val maxEntryBytes: Long = 4L shl 30,
    val maxRatio: Int = 200,
    val ratioCheckFromBytes: Long = 1L shl 20
) {
    companion object {
        /** Free space that extraction never uses up, so a large archive cannot fill the device. */
        const val FREE_SPACE_RESERVE_BYTES: Long = 64L shl 20
    }
}
