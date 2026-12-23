package com.fileapex.network

/** Sends each payload as one datagram to [host]:[port]. Blocking: call off the main thread. */
expect fun sendUdp(host: String, port: Int, payloads: List<ByteArray>)
