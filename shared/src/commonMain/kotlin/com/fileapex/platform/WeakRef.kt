package com.fileapex.platform

/** A reference that does not keep [value] alive. */
expect class WeakRef<T : Any>(value: T) {
    fun get(): T?
}
