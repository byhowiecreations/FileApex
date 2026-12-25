package com.fileapex.platform

/** For a desktop that can show several notifications at once: each gets its own [DesktopNotificationDelivery]. */
internal class ParallelNotificationSink(private val newDelivery: () -> DesktopNotificationDelivery) : DesktopNotificationSink {
    private val shown = LinkedHashMap<String, DesktopNotificationDelivery>()
    private var disposed = false

    @Synchronized override fun post(id: String, title: String, body: String, keep: Boolean, onOpen: () -> Unit) {
        if (disposed) return
        remove(id)
        while (shown.size >= MAX_SHOWN) remove(shown.keys.first())
        val delivery = newDelivery()
        shown[id] = delivery
        delivery.show(title, body) { clicked ->
            val ended = synchronized(this) { shown.remove(id, delivery) }
            if (ended) {
                delivery.shutdown()
                if (clicked) onOpen()
            }
        }
    }

    @Synchronized override fun remove(id: String) { shown.remove(id)?.shutdown() }

    @Synchronized override fun dispose() {
        disposed = true
        shown.values.forEach { it.shutdown() }
        shown.clear()
    }

    companion object { const val MAX_SHOWN = 8 }
}
