package com.fileapex.domain.clipboard

enum class ClipboardShareMode {
    /** The default: the companion, whichever device that is when the copy is made. */
    COMPANION,
    ALL,
    SPECIFIC;

    companion object {
        fun fromStorage(raw: String): ClipboardShareMode {
            val cleaned = raw.trim()
            return entries.firstOrNull { it.name.equals(cleaned, ignoreCase = true) } ?: COMPANION
        }
    }
}
