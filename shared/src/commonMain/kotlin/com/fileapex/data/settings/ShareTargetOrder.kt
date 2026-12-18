package com.fileapex.data.settings

/** The devices the Android share sheet and launcher shortcuts list, and their order, when the owner chose them. */
object ShareTargetOrder {
    /** [custom] null means automatic: [ranked] as it is. Otherwise only the chosen devices still in [ranked], in the chosen order. */
    fun <T> arrange(custom: List<String>?, ranked: List<T>, id: (T) -> String): List<T> {
        if (custom == null) return ranked
        return custom.mapNotNull { chosen -> ranked.firstOrNull { id(it) == chosen } }
    }

    fun move(order: List<String>, id: String, delta: Int): List<String> {
        val from = order.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in order.indices) return order
        return order.toMutableList().also { it.add(to, it.removeAt(from)) }
    }

    fun include(order: List<String>, id: String): List<String> = if (id in order) order else order + id

    fun exclude(order: List<String>, id: String): List<String> = order - id
}
