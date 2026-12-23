package com.fileapex.concurrent

import java.util.concurrent.ConcurrentHashMap as JavaConcurrentHashMap

actual class ConcurrentHashMap<K : Any, V : Any> private constructor(private val map: JavaConcurrentHashMap<K, V>) : MutableMap<K, V> by map {
    actual constructor() : this(JavaConcurrentHashMap())

    actual fun putIfAbsent(key: K, value: V): V? = map.putIfAbsent(key, value)

    actual override fun remove(key: K, value: V): Boolean = map.remove(key, value)

    actual fun computeIfAbsent(key: K, build: (K) -> V): V = map.computeIfAbsent(key, build)

    actual fun compute(key: K, remap: (K, V?) -> V?): V? = map.compute(key, remap)

    actual fun merge(key: K, value: V, remap: (V, V) -> V?): V? = map.merge(key, value, remap)

    override fun equals(other: Any?): Boolean = map == other

    override fun hashCode(): Int = map.hashCode()

    override fun toString(): String = map.toString()
}

actual fun <T : Any> concurrentSet(): MutableSet<T> = JavaConcurrentHashMap.newKeySet()
