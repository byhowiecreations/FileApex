package com.fileapex.platform

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopDriveKindsTest {
    private fun info(protocol: String, location: String, solid: String) =
        "   Protocol:                  $protocol\n   Device Location:           $location\n   Removable Media:           Fixed\n   Solid State:               $solid\n"

    @Test
    fun macReadsTheProtocolTheLocationAndWhetherTheDiskIsSolidState() {
        assertEquals(DriveDetails(DriveKind.Nvme, false), DesktopDriveKinds.mac(info("Apple Fabric", "Internal", "Yes")))
        assertEquals(DriveDetails(DriveKind.Nvme, false), DesktopDriveKinds.mac(info("PCI-Express", "Internal", "Yes")))
        assertEquals(DriveDetails(DriveKind.Ssd, false), DesktopDriveKinds.mac(info("SATA", "Internal", "Yes")))
        assertEquals(DriveDetails(DriveKind.Hdd, false), DesktopDriveKinds.mac(info("SATA", "Internal", "No")))
        assertEquals(DriveDetails(DriveKind.Unknown, true), DesktopDriveKinds.mac(info("USB", "External", "Info not available")))
    }

    @Test
    fun macWithoutAnyAnswerKeepsTheScannersGuess() {
        assertEquals(DriveDetails(DriveKind.Unknown, null), DesktopDriveKinds.mac(""))
    }

    @Test
    fun linuxTakesTheWholeDiskOutOfAPartitionName() {
        assertEquals("sda", DesktopDriveKinds.linuxParentDisk("/dev/sda1"))
        assertEquals("nvme0n1", DesktopDriveKinds.linuxParentDisk("/dev/nvme0n1p2"))
        assertEquals("mmcblk0", DesktopDriveKinds.linuxParentDisk("/dev/mmcblk0p1"))
        assertEquals("vdb", DesktopDriveKinds.linuxParentDisk("/dev/vdb"))
        assertNull(DesktopDriveKinds.linuxParentDisk("tmpfs"))
    }

    @Test
    fun linuxCallsNvmeByNameAndSeparatesSsdFromHddByTheRotationFlag() {
        assertEquals(DriveKind.Nvme, DesktopDriveKinds.linux("nvme0n1", "0").kind)
        assertEquals(DriveKind.Ssd, DesktopDriveKinds.linux("sda", "0").kind)
        assertEquals(DriveKind.Hdd, DesktopDriveKinds.linux("sdb", "1").kind)
        assertEquals(DriveKind.Unknown, DesktopDriveKinds.linux("sdc", null).kind)
    }

    @Test
    fun windowsMapsEachDriveLetterToItsPhysicalDisk() {
        val found = DesktopDriveKinds.windows(listOf("C|SSD|NVMe", "d|HDD|SATA", "E|Unspecified|USB", "", "garbage"))
        assertEquals(DriveDetails(DriveKind.Nvme, null), found["C:"])
        assertEquals(DriveDetails(DriveKind.Hdd, null), found["D:"])
        assertEquals(DriveDetails(DriveKind.Unknown, true), found["E:"])
        assertEquals(3, found.size)
    }

    private fun candidate(path: String) = VolumeCandidate(path, path)

    @Test
    fun aDriveIsLookedUpOnceAndNewOnesAreLookedUpAlone() {
        val asked = mutableListOf<List<String>>()
        val cache = DriveKindCache(Executors.newSingleThreadExecutor(), waitMillis = 2000) { list ->
            asked += list.map { it.path }
            list.associate { it.path to DriveDetails(DriveKind.Ssd, null) }
        }
        assertEquals(DriveKind.Ssd, cache.detailsOf(listOf(candidate("/a")))["/a"]?.kind)
        cache.detailsOf(listOf(candidate("/a")))
        cache.detailsOf(listOf(candidate("/a"), candidate("/b")))
        assertEquals(listOf(listOf("/a"), listOf("/b")), asked)
    }

    @Test
    fun aDriveThatWasUnpluggedIsLookedUpAgainWhenItComesBack() {
        val calls = AtomicInteger()
        val cache = DriveKindCache(Executors.newSingleThreadExecutor(), waitMillis = 2000) { list ->
            calls.incrementAndGet()
            list.associate { it.path to DriveDetails(DriveKind.Hdd, null) }
        }
        cache.detailsOf(listOf(candidate("/a")))
        cache.detailsOf(emptyList())
        cache.detailsOf(listOf(candidate("/a")))
        assertEquals(2, calls.get())
    }

    @Test
    fun aSlowLookupDoesNotHoldTheCallerAndShowsUpOnTheNextCall() {
        val gate = CountDownLatch(1)
        val cache = DriveKindCache(Executors.newSingleThreadExecutor(), waitMillis = 50) { list ->
            gate.await()
            list.associate { it.path to DriveDetails(DriveKind.Nvme, null) }
        }
        assertNull(cache.detailsOf(listOf(candidate("/a")))["/a"])
        gate.countDown()
        repeat(100) { if (cache.detailsOf(listOf(candidate("/a")))["/a"] == null) Thread.sleep(20) }
        assertEquals(DriveKind.Nvme, cache.detailsOf(listOf(candidate("/a")))["/a"]?.kind)
    }
}
