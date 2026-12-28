package com.fileapex.wear

internal object WatchNames {
    const val FALLBACK = "Watch"
    private const val MAX_CHARS = 40

    /** The name a watch reports for itself, as one short line. */
    fun clean(name: String): String =
        name.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").take(MAX_CHARS).trim().ifEmpty { FALLBACK }
}
