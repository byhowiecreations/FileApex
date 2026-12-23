package com.fileapex.concurrent

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.Dispatchers

@OptIn(ExperimentalCoroutinesApi::class)
actual fun boundedDispatcher(name: String, threads: Int, keepAliveSeconds: Long): CoroutineDispatcher =
    Dispatchers.IO.limitedParallelism(threads)
