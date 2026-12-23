package com.fileapex.data.settings

/** The devices the Android share sheet and launcher shortcuts list, and their order, when the owner chose them. */
object ShareTargetOrder {
    /** [custom] null means automatic: [ranked] as it is. Otherwise only the chosen devices still in [ranked], in the chosen order. */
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
