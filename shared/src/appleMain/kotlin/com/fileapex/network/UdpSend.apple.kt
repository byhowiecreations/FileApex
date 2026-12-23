package com.fileapex.network

import com.fileapex.network.loopback.sendUdpDatagrams

actual fun sendUdp(host: String, port: Int, payloads: List<ByteArray>) = sendUdpDatagrams(host, port, payloads)
