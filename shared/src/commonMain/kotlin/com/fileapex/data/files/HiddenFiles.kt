package com.fileapex.data.files

/**
 * Matches Finder-default behavior: names starting with '.' are hidden.
 */
fun isHiddenDotName(name: String): Boolean = name.startsWith('.')

/** Hidden in a listing: a dot name on every platform, or the hidden attribute Windows keeps apart from the name. */
fun isHiddenEntry(name: String, dosHidden: Boolean): Boolean = isHiddenDotName(name) || dosHidden
