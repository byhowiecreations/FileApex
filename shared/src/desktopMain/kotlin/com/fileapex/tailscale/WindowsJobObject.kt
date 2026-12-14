package com.fileapex.tailscale

import com.fileapex.platform.DesktopPlatformPaths
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary

/**
 * Puts the tailnet helper into a job that Windows closes when this process ends, however it ends, so the helper can
 * never outlive the app. The handle is kept open for the life of the process. Closing the helper's stdin is the same
 * rule for the other platforms.
 */
internal object WindowsJobObject {
    private const val JOB_OBJECT_EXTENDED_LIMIT_INFORMATION = 9
    private const val KILL_ON_JOB_CLOSE = 0x2000
    private const val PROCESS_SET_QUOTA_AND_TERMINATE = 0x0100 or 0x0001

    @Volatile private var job: Pointer? = null

    fun adopt(pid: Long, windows: Boolean = DesktopPlatformPaths.isWindows()): Boolean {
        if (!windows) return false
        return try {
            val kernel = Native.load("kernel32", Kernel32::class.java)
            val handle = job ?: synchronized(this) { job ?: create(kernel).also { job = it } } ?: return false
            val process = kernel.OpenProcess(PROCESS_SET_QUOTA_AND_TERMINATE, false, pid.toInt()) ?: return false
            try {
                kernel.AssignProcessToJobObject(handle, process)
            } finally {
                kernel.CloseHandle(process)
            }
        } catch (error: LinkageError) {
            false
        } catch (error: RuntimeException) {
            System.err.println("WindowsJobObject: not adopted :: ${error::class.simpleName}")
            false
        }
    }

    private fun create(kernel: Kernel32): Pointer? {
        val handle = kernel.CreateJobObjectW(null, null) ?: return null
        val limits = ExtendedLimits()
        limits.limitFlags = KILL_ON_JOB_CLOSE
        limits.write()
        if (!kernel.SetInformationJobObject(handle, JOB_OBJECT_EXTENDED_LIMIT_INFORMATION, limits.pointer, limits.size())) {
            kernel.CloseHandle(handle)
            return null
        }
        return handle
    }

    @Structure.FieldOrder(
        "perProcessUserTimeLimit", "perJobUserTimeLimit", "limitFlags", "minimumWorkingSetSize", "maximumWorkingSetSize",
        "activeProcessLimit", "affinity", "priorityClass", "schedulingClass",
        "readOps", "writeOps", "otherOps", "readBytes", "writeBytes", "otherBytes",
        "processMemoryLimit", "jobMemoryLimit", "peakProcessMemoryUsed", "peakJobMemoryUsed"
    )
    class ExtendedLimits : Structure() {
        @JvmField var perProcessUserTimeLimit: Long = 0
        @JvmField var perJobUserTimeLimit: Long = 0
        @JvmField var limitFlags: Int = 0
        @JvmField var minimumWorkingSetSize: Long = 0
        @JvmField var maximumWorkingSetSize: Long = 0
        @JvmField var activeProcessLimit: Int = 0
        @JvmField var affinity: Long = 0
        @JvmField var priorityClass: Int = 0
        @JvmField var schedulingClass: Int = 0
        @JvmField var readOps: Long = 0
        @JvmField var writeOps: Long = 0
        @JvmField var otherOps: Long = 0
        @JvmField var readBytes: Long = 0
        @JvmField var writeBytes: Long = 0
        @JvmField var otherBytes: Long = 0
        @JvmField var processMemoryLimit: Long = 0
        @JvmField var jobMemoryLimit: Long = 0
        @JvmField var peakProcessMemoryUsed: Long = 0
        @JvmField var peakJobMemoryUsed: Long = 0
    }

    private interface Kernel32 : StdCallLibrary {
        fun CreateJobObjectW(attributes: Pointer?, name: Pointer?): Pointer?
        fun SetInformationJobObject(job: Pointer, infoClass: Int, info: Pointer, length: Int): Boolean
        fun AssignProcessToJobObject(job: Pointer, process: Pointer): Boolean
        fun OpenProcess(access: Int, inherit: Boolean, pid: Int): Pointer?
        fun CloseHandle(handle: Pointer): Boolean
    }
}
