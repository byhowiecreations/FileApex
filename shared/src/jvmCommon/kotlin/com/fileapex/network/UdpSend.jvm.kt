package com.fileapex.network

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

actual fun sendUdp(host: String, port: Int, payloads: List<ByteArray>) {
    DatagramSocket().use { socket ->
        val address = InetAddress.getByName(host)
        for (payload in payloads) socket.send(DatagramPacket(payload, payload.size, address, port))
    }
}
