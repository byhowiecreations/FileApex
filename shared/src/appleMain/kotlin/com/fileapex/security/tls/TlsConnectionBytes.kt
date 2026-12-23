@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.security.tls

import com.fileapex.applecrypto.FATlsConnection
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned

/** The number of bytes read into [buffer], 0 at the end of the stream, -1 on failure or timeout. */
internal fun FATlsConnection.receiveInto(buffer: ByteArray, timeoutMs: Int): Int =
    buffer.usePinned { receiveInto(it.addressOf(0), buffer.size, timeoutMs) }

internal fun FATlsConnection.sendBytes(bytes: ByteArray, offset: Int, length: Int): Boolean =
    length == 0 || bytes.usePinned { sendBytes(it.addressOf(offset), length) }
