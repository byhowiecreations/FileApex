@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ByteVar
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.darwin.inet_ntop
import platform.posix.AF_INET
import platform.posix.INET_ADDRSTRLEN
import platform.posix.IFF_LOOPBACK
import platform.posix.IFF_UP
import platform.posix.sockaddr_in

/** Wi-Fi and Ethernet are `en*`; cellular, tunnels, AirDrop, hotspot and bridges are not a LAN this app serves on. */
internal fun isAppleLanDataInterface(name: String): Boolean = name.length > 2 && name.startsWith("en") && name.drop(2).all { it.isDigit() }

private fun ipv4Addresses(accept: (String) -> Boolean): List<String> = memScoped {
    val head = alloc<CPointerVar<ifaddrs>>()
    if (getifaddrs(head.ptr) != 0) return@memScoped emptyList()
    val result = LinkedHashSet<String>()
    try {
        var entry = head.value
        while (entry != null) {
            val info = entry.pointed
            val flags = info.ifa_flags.toInt()
            val address = info.ifa_addr
            if (address != null && address.pointed.sa_family.toInt() == AF_INET && flags and IFF_UP != 0 && flags and IFF_LOOPBACK == 0 && accept(info.ifa_name!!.toKString())) {
                val text = allocArray<ByteVar>(INET_ADDRSTRLEN)
                val inet = address.reinterpret<sockaddr_in>().pointed.sin_addr
                if (inet_ntop(AF_INET, inet.ptr, text, INET_ADDRSTRLEN.toUInt()) != null) {
                    val ip = text.toKString()
                    if (!ip.startsWith("169.254.") && ip != "0.0.0.0") result += ip
                }
            }
            entry = info.ifa_next
        }
    } finally {
        freeifaddrs(head.value)
    }
    result.toList()
}

actual fun localIpv4Addresses(): List<String> = ipv4Addresses { true }

internal fun activeLanIpv4AddressesOnApple(): List<String> = ipv4Addresses(::isAppleLanDataInterface)
