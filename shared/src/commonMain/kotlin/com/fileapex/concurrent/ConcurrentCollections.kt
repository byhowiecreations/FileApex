package com.fileapex.concurrent

/** A map safe for concurrent use; the compound operations run atomically. */
expect class ConcurrentHashMap<K : Any, V : Any>() : MutableMap<K, V> {
    fun putIfAbsent(key: K, value: V): V?
    fun remove(key: K, value: V): Boolean
    fun computeIfAbsent(key: K, build: (K) -> V): V
    fun compute(key: K, remap: (K, V?) -> V?): V?
    fun merge(key: K, value: V, remap: (V, V) -> V?): V?
}

/** A set safe for concurrent use. */
expect fun <T : Any> concurrentSet(): MutableSet<T>
