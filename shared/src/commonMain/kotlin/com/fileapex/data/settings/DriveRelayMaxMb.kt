package com.fileapex.data.settings

/**
 * Max bytes for one Google Drive Relay send, a single file, or a selected group at once.
 */
enum class DriveRelayMaxMb(val megabytes: Int) {
    Five(5),
    TwentyFive(25),
    Fifty(50),
    Hundred(100),
    TwoFifty(250),
    FiveHundred(500),
    OneGb(1024),
    TwoGb(2048),
    FiveGb(5120);

    val bytes: Long get() = megabytes * 1024L * 1024L

    /** Whole gigabytes for the choices from 1024 MB up, null for the megabyte choices. */
    val gigabytes: Int? get() = if (megabytes >= 1024 && megabytes % 1024 == 0) megabytes / 1024 else null

    val label: String get() = gigabytes?.let { "$it GB" } ?: "$megabytes MB"

    fun exceeds(sizeBytes: Long): Boolean = sizeBytes > bytes

    fun exceeds(sizeBytesList: List<Long>): Boolean {
        val sizes = sizeBytesList.map { it.coerceAtLeast(0L) }
        return sizes.any { exceeds(it) } || exceeds(sizes.sum())
    }

    companion object {
        val DEFAULT: DriveRelayMaxMb = Fifty

        fun fromStorage(megabytes: Int): DriveRelayMaxMb =
            entries.firstOrNull { it.megabytes == megabytes } ?: DEFAULT
    }
}
