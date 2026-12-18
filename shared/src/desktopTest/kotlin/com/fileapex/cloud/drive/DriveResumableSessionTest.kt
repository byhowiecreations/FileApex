package com.fileapex.cloud.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class DriveResumableSessionTest {
    private val size = 10L * 1024 * 1024

    @Test
    fun aProbeWithNoRangeMeansNothingArrivedYet() {
        assertEquals(DriveResumableSession.Probe.Resume(0), DriveResumableSession.interpretProbe(308, null, size))
    }

    @Test
    fun aProbeRangeResumesAfterTheLastByteDriveHolds() {
        assertEquals(
            DriveResumableSession.Probe.Resume(2_097_152),
            DriveResumableSession.interpretProbe(308, "bytes=0-2097151", size)
        )
    }

    @Test
    fun aFinishedUploadIsReportedAsComplete() {
        assertEquals(DriveResumableSession.Probe.Complete, DriveResumableSession.interpretProbe(200, null, size))
        assertEquals(DriveResumableSession.Probe.Complete, DriveResumableSession.interpretProbe(201, null, size))
    }

    @Test
    fun aGoneSessionIsExpired() {
        assertEquals(DriveResumableSession.Probe.Expired, DriveResumableSession.interpretProbe(404, null, size))
        assertEquals(DriveResumableSession.Probe.Expired, DriveResumableSession.interpretProbe(410, null, size))
    }

    @Test
    fun serverTroubleOrThrottlingIsRetriedNotTreatedAsExpiry() {
        assertEquals(DriveResumableSession.Probe.Retry, DriveResumableSession.interpretProbe(503, null, size))
        assertEquals(DriveResumableSession.Probe.Retry, DriveResumableSession.interpretProbe(429, null, size))
    }

    @Test
    fun anOffsetBeyondTheFileSizeIsNotTrusted() {
        assertEquals(DriveResumableSession.Probe.Resume(0), DriveResumableSession.interpretProbe(308, "bytes=0-${size * 2}", size))
    }

    @Test
    fun nextOffsetReadsTheRangeHeaderAndFallsBack() {
        assertEquals(1024L, DriveResumableSession.nextOffset("bytes=0-1023", fallback = 5))
        assertEquals(5L, DriveResumableSession.nextOffset(null, fallback = 5))
        assertEquals(5L, DriveResumableSession.nextOffset("garbage", fallback = 5))
    }

    @Test
    fun onlyClientErrorsOtherThanTimeoutAndThrottleEndAJob() {
        assertEquals(true, DriveResumableSession.isFatalStatus(403))
        assertEquals(true, DriveResumableSession.isFatalStatus(400))
        assertEquals(false, DriveResumableSession.isFatalStatus(429))
        assertEquals(false, DriveResumableSession.isFatalStatus(408))
        assertEquals(false, DriveResumableSession.isFatalStatus(503))
    }
}
