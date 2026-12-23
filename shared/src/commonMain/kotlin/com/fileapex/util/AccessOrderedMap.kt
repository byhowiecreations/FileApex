package com.fileapex.util

/**
 * A map that keeps its entries from least to most recently used: a read or a write moves the entry to the end. Past
 * [maxEntries] the eldest entry goes. Not thread safe; callers hold their own lock.
 */
class AccessOrderedMap<K, V>(private val maxEntries: Int = Int.MAX_VALUE) : MutableMap<K, V> {
    private val inner = LinkedHashMap<K, V>()

    override val size: Int get() = inner.size
    override val keys: MutableSet<K> get() = inner.keys
    override val values: MutableCollection<V> get() = inner.values
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = inner.entries

    override fun isEmpty(): Boolean = inner.isEmpty()
    override fun containsKey(key: K): Boolean = inner.containsKey(key)
    override fun containsValue(value: V): Boolean = inner.containsValue(value)

    override fun get(key: K): V? {
        val value = inner.remove(key) ?: return null
        inner[key] = value
        return value
    }

    override fun put(key: K, value: V): V? {
        val previous = inner.remove(key)
        inner[key] = value
        if (inner.size > maxEntries) {
            val eldest = inner.entries.iterator()
            eldest.next()
            eldest.remove()
        }
        return previous
    }

    override fun putAll(from: Map<out K, V>) {
        from.forEach { (key, value) -> put(key, value) }
    }

    override fun remove(key: K): V? = inner.remove(key)

    override fun clear() = inner.clear()

    override fun equals(other: Any?): Boolean = inner == other
    override fun hashCode(): Int = inner.hashCode()
    override fun toString(): String = inner.toString()
}
