package com.fileapex.platform

enum class DockProgressStyle(val storageKey: String, val nativeCode: Int) {
    Bar("bar", 0),
    Ring("ring", 1);

    companion object {
        fun fromStorage(key: String?): DockProgressStyle = entries.firstOrNull { it.storageKey == key } ?: Bar
    }
}
