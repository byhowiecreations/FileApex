package com.fileapex.network

/** What a peer response may cost: control replies are small JSON, so nothing larger is read into memory. */
internal const val MAX_PEER_RESPONSE_BYTES = 32 * 1024 * 1024
internal const val MAX_HEADER_LINE_CHARS = 16 * 1024
internal const val MAX_HEADER_LINES = 256
