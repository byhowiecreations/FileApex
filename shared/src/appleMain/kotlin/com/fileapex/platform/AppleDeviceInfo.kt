@file:OptIn(ExperimentalForeignApi::class)

package com.fileapex.platform

import com.fileapex.data.identity.LocalIdentity
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.ULongVar
import platform.Foundation.NSProcessInfo
import platform.darwin.HOST_VM_INFO64
import platform.darwin.HOST_VM_INFO64_COUNT
import platform.darwin.KERN_SUCCESS
import platform.darwin.host_statistics64
import platform.darwin.mach_host_self
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.vm_page_size
import platform.darwin.vm_statistics64_data_t
import kotlinx.cinterop.reinterpret
import platform.darwin.sysctlbyname

internal object AppleDeviceInfo {
    /** The hardware identifier, such as `iPhone16,1`; on the simulator the model it stands in for, else the host CPU name. */
    val model: String by lazy {
        NSProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] as? String
            ?: sysctlString("hw.machine").ifBlank { "Apple device" }
    }

    val isSimulator: Boolean get() = NSProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] != null

    /** Simulators on one Mac share its ports, so a second one is started with FILEAPEX_SHARE_PORT; a real device ignores it. */
    fun sharePort(environment: Map<out Any?, *>): Int =
        (environment["FILEAPEX_SHARE_PORT"] as? String)?.toIntOrNull()
            ?.takeIf { it in 1024..65000 && environment["SIMULATOR_MODEL_IDENTIFIER"] != null }
            ?: LocalIdentity.DEFAULT_SHARE_PORT

    val osVersion: String get() = NSProcessInfo.processInfo.operatingSystemVersionString

    val kernelVersion: String get() = sysctlString("kern.osrelease")

    val architecture: String get() = sysctlString("hw.machine").ifBlank { "arm64" }

    val totalCores: Int get() = NSProcessInfo.processInfo.processorCount.toInt()

    val activeCores: Int get() = NSProcessInfo.processInfo.activeProcessorCount.toInt()

    fun physicalMemoryBytes(): Long = NSProcessInfo.processInfo.physicalMemory.toLong()

    /** Bytes the system could hand out without evicting anything important: free, inactive and speculative pages. */
    fun availableMemoryBytes(): Long? = memScoped {
        val stats = alloc<vm_statistics64_data_t>()
        val count = alloc<mach_msg_type_number_tVar>()
        count.value = HOST_VM_INFO64_COUNT.convert()
        val status = host_statistics64(mach_host_self(), HOST_VM_INFO64, stats.ptr.reinterpret(), count.ptr)
        if (status != KERN_SUCCESS) return null
        val pages = stats.free_count.toLong() + stats.inactive_count.toLong() + stats.speculative_count.toLong()
        (pages * vm_page_size.toLong()).coerceAtMost(physicalMemoryBytes())
    }

    private fun sysctlString(name: String): String = memScoped {
        val size = alloc<ULongVar>()
        if (sysctlbyname(name, null, size.ptr, null, 0.convert()) != 0 || size.value == 0uL) return ""
        val buffer = allocArray<kotlinx.cinterop.ByteVar>(size.value.toInt())
        if (sysctlbyname(name, buffer, size.ptr, null, 0.convert()) != 0) return ""
        buffer.toKString()
    }
}
