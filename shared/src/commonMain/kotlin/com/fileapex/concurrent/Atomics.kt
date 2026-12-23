package com.fileapex.concurrent

expect class AtomicInteger(initialValue: Int) {
    constructor()
    fun get(): Int
    fun set(newValue: Int)
    fun incrementAndGet(): Int
    fun decrementAndGet(): Int
    fun addAndGet(delta: Int): Int
    fun getAndIncrement(): Int
    fun getAndSet(newValue: Int): Int
    fun compareAndSet(expected: Int, newValue: Int): Boolean
}

expect class AtomicLong(initialValue: Long) {
    constructor()
    fun get(): Long
    fun set(newValue: Long)
    fun incrementAndGet(): Long
    fun decrementAndGet(): Long
    fun addAndGet(delta: Long): Long
    fun getAndIncrement(): Long
    fun getAndSet(newValue: Long): Long
    fun compareAndSet(expected: Long, newValue: Long): Boolean
}

expect class AtomicBoolean(initialValue: Boolean) {
    constructor()
    fun get(): Boolean
    fun set(newValue: Boolean)
    fun getAndSet(newValue: Boolean): Boolean
    fun compareAndSet(expected: Boolean, newValue: Boolean): Boolean
}

expect class AtomicReference<V>(initialValue: V) {
    fun get(): V
    fun set(newValue: V)
    fun getAndSet(newValue: V): V
    fun compareAndSet(expected: V, newValue: V): Boolean
}

inline fun AtomicInteger.updateAndGet(update: (Int) -> Int): Int {
    while (true) {
        val current = get()
        val next = update(current)
        if (compareAndSet(current, next)) return next
    }
}

inline fun AtomicLong.updateAndGet(update: (Long) -> Long): Long {
    while (true) {
        val current = get()
        val next = update(current)
        if (compareAndSet(current, next)) return next
    }
}

inline fun <V> AtomicReference<V>.updateAndGet(update: (V) -> V): V {
    while (true) {
        val current = get()
        val next = update(current)
        if (compareAndSet(current, next)) return next
    }
}
