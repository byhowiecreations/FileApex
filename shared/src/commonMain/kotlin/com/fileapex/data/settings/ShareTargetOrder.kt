package com.fileapex.data.settings

/** What the Android share sheet and launcher shortcuts list (devices and the Bulletin Board), and the order, when the owner chose them. */
object ShareTargetOrder {
    /** Stands for the Bulletin Board among the device ids of an order; also its Android shortcut id. */
    const val BULLETIN_BOARD = "share-bulletin-board"

    /** [custom] null means automatic: [ranked] as it is. Otherwise only the chosen entries still in [ranked], in the chosen order. */
    fun <T> arrange(custom: List<String>?, ranked: List<T>, id: (T) -> String): List<T> {
        if (custom == null) return ranked
        return custom.mapNotNull { chosen -> ranked.firstOrNull { id(it) == chosen } }
    }

    fun moveTo(order: List<String>, fromIndex: Int, toIndex: Int): List<String> {
        if (fromIndex !in order.indices || toIndex !in order.indices || fromIndex == toIndex) return order
        return order.toMutableList().also { it.add(toIndex, it.removeAt(fromIndex)) }
    }

    fun include(order: List<String>, id: String): List<String> = if (id in order) order else order + id

    fun exclude(order: List<String>, id: String): List<String> = order - id
}
