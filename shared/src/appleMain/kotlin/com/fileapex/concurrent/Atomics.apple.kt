package com.fileapex.concurrent

import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicLong as NativeAtomicLong
import kotlin.concurrent.AtomicReference as NativeAtomicReference

actual class AtomicInteger actual constructor(initialValue: Int) {
    actual constructor() : this(0)

    private val cell = AtomicInt(initialValue)

    actual fun get(): Int = cell.value
    actual fun set(newValue: Int) { cell.value = newValue }
    actual fun incrementAndGet(): Int = cell.incrementAndGet()
    actual fun decrementAndGet(): Int = cell.decrementAndGet()
    actual fun addAndGet(delta: Int): Int = cell.addAndGet(delta)
    actual fun getAndIncrement(): Int = cell.getAndIncrement()
    actual fun getAndSet(newValue: Int): Int {
        while (true) {
            val current = cell.value
            if (cell.compareAndSet(current, newValue)) return current
        }
    }
    actual fun compareAndSet(expected: Int, newValue: Int): Boolean = cell.compareAndSet(expected, newValue)
}

actual class AtomicLong actual constructor(initialValue: Long) {
    actual constructor() : this(0L)

    private val cell = NativeAtomicLong(initialValue)

    actual fun get(): Long = cell.value
    actual fun set(newValue: Long) { cell.value = newValue }
    actual fun incrementAndGet(): Long = cell.incrementAndGet()
    actual fun decrementAndGet(): Long = cell.decrementAndGet()
    actual fun addAndGet(delta: Long): Long = cell.addAndGet(delta)
    actual fun getAndIncrement(): Long = cell.getAndIncrement()
    actual fun getAndSet(newValue: Long): Long {
        while (true) {
            val current = cell.value
            if (cell.compareAndSet(current, newValue)) return current
        }
    }
    actual fun compareAndSet(expected: Long, newValue: Long): Boolean = cell.compareAndSet(expected, newValue)
}

actual class AtomicBoolean actual constructor(initialValue: Boolean) {
    actual constructor() : this(false)

    private val cell = AtomicInt(if (initialValue) 1 else 0)

    actual fun get(): Boolean = cell.value != 0
    actual fun set(newValue: Boolean) { cell.value = if (newValue) 1 else 0 }
    actual fun getAndSet(newValue: Boolean): Boolean {
        val next = if (newValue) 1 else 0
        while (true) {
            val current = cell.value
            if (cell.compareAndSet(current, next)) return current != 0
        }
    }
    actual fun compareAndSet(expected: Boolean, newValue: Boolean): Boolean =
        cell.compareAndSet(if (expected) 1 else 0, if (newValue) 1 else 0)
}

actual class AtomicReference<V> actual constructor(initialValue: V) {
    private val cell = NativeAtomicReference(initialValue)

    actual fun get(): V = cell.value
    actual fun set(newValue: V) { cell.value = newValue }
    actual fun getAndSet(newValue: V): V {
        while (true) {
            val current = cell.value
            if (cell.compareAndSet(current, newValue)) return current
        }
    }
    actual fun compareAndSet(expected: V, newValue: V): Boolean = cell.compareAndSet(expected, newValue)
}
