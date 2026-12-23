package com.fileapex.platform

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

@OptIn(ExperimentalNativeApi::class)
actual class WeakRef<T : Any> actual constructor(value: T) {
    private val reference = WeakReference(value)

    actual fun get(): T? = reference.get()
}
