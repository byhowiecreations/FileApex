package com.fileapex.concurrent

import kotlinx.coroutines.CoroutineDispatcher

/** A dispatcher backed by at most [threads] daemon threads named [name]-N that exit after [keepAliveSeconds] idle. */
expect fun boundedDispatcher(name: String, threads: Int, keepAliveSeconds: Long): CoroutineDispatcher
