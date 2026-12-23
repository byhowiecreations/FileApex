package com.fileapex.concurrent

actual class ConcurrentHashMap<K : Any, V : Any> actual constructor() : MutableMap<K, V> {
    private val lock = Lock()
    private val map = HashMap<K, V>()

    override val size: Int get() = lock.withLock { map.size }
    override fun isEmpty(): Boolean = lock.withLock { map.isEmpty() }
    override fun containsKey(key: K): Boolean = lock.withLock { map.containsKey(key) }
    override fun containsValue(value: V): Boolean = lock.withLock { map.containsValue(value) }
    override fun get(key: K): V? = lock.withLock { map[key] }
    override fun put(key: K, value: V): V? = lock.withLock { map.put(key, value) }
    override fun putAll(from: Map<out K, V>) = lock.withLock { map.putAll(from) }
    override fun remove(key: K): V? = lock.withLock { map.remove(key) }
    override fun clear() = lock.withLock { map.clear() }

    actual fun putIfAbsent(key: K, value: V): V? = lock.withLock { map[key] ?: run { map[key] = value; null } }

    actual fun remove(key: K, value: V): Boolean = lock.withLock {
        if (map[key] == value) { map.remove(key); true } else false
    }

    actual fun computeIfAbsent(key: K, build: (K) -> V): V = lock.withLock { map[key] ?: build(key).also { map[key] = it } }

    actual fun compute(key: K, remap: (K, V?) -> V?): V? = lock.withLock {
        val next = remap(key, map[key])
        if (next == null) map.remove(key) else map[key] = next
        next
    }

    actual fun merge(key: K, value: V, remap: (V, V) -> V?): V? = lock.withLock {
        val old = map[key]
        val next = if (old == null) value else remap(old, value)
        if (next == null) map.remove(key) else map[key] = next
        next
    }

    private fun snapshot(): List<Map.Entry<K, V>> = lock.withLock { map.entries.map { SnapshotEntry(it.key, it.value) } }

    override val keys: MutableSet<K> get() = object : AbstractMutableSet<K>() {
        override val size: Int get() = this@ConcurrentHashMap.size
        override fun add(element: K): Boolean = throw UnsupportedOperationException()
        override fun contains(element: K): Boolean = containsKey(element)
        override fun remove(element: K): Boolean = lock.withLock { map.remove(element) != null }
        override fun iterator(): MutableIterator<K> = removingIterator(snapshot()) { it.key }
    }

    override val values: MutableCollection<V> get() = object : AbstractMutableCollection<V>() {
        override val size: Int get() = this@ConcurrentHashMap.size
        override fun add(element: V): Boolean = throw UnsupportedOperationException()
        override fun iterator(): MutableIterator<V> = removingIterator(snapshot()) { it.value }
    }

    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
        override val size: Int get() = this@ConcurrentHashMap.size
        override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = throw UnsupportedOperationException()
        override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> =
            removingIterator(snapshot()) { SnapshotEntry(it.key, it.value) }
    }

    private fun <T> removingIterator(source: List<Map.Entry<K, V>>, view: (Map.Entry<K, V>) -> T): MutableIterator<T> {
        val inner = source.iterator()
        var last: Map.Entry<K, V>? = null
        return object : MutableIterator<T> {
            override fun hasNext() = inner.hasNext()
            override fun next(): T = inner.next().also { last = it }.let(view)
            override fun remove() {
                val entry = checkNotNull(last) { "next() has not been called" }
                lock.withLock { if (map[entry.key] == entry.value) map.remove(entry.key) }
                last = null
            }
        }
    }

    private class SnapshotEntry<K, V>(override val key: K, override var value: V) : MutableMap.MutableEntry<K, V> {
        override fun setValue(newValue: V): V = throw UnsupportedOperationException()
        override fun equals(other: Any?): Boolean = other is Map.Entry<*, *> && other.key == key && other.value == value
        override fun hashCode(): Int = key.hashCode() xor value.hashCode()
        override fun toString(): String = "$key=$value"
    }

    override fun equals(other: Any?): Boolean = lock.withLock { map == other }
    override fun hashCode(): Int = lock.withLock { map.hashCode() }
    override fun toString(): String = lock.withLock { map.toString() }
}

actual fun <T : Any> concurrentSet(): MutableSet<T> = ConcurrentSet()

private class ConcurrentSet<T : Any> : AbstractMutableSet<T>() {
    private val map = ConcurrentHashMap<T, Boolean>()

    override val size: Int get() = map.size
    override fun add(element: T): Boolean = map.putIfAbsent(element, true) == null
    override fun contains(element: T): Boolean = map.containsKey(element)
    override fun remove(element: T): Boolean = map.remove(element) != null
    override fun clear() = map.clear()
    override fun iterator(): MutableIterator<T> = map.keys.iterator()
}
