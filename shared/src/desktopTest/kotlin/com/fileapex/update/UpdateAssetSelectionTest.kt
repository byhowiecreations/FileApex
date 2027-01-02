package com.fileapex.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateAssetSelectionTest {
    private fun asset(name: String) = GitHubReleaseAsset(name, "https://example.invalid/$name", 10L)

    private val release = listOf(
        asset("FileApex-v0.16.3b.apk"),
        asset("FileApex-v0.16.3b-play.apk"),
        asset("FileApex-v0.16.3b-Intel.dmg"),
        asset("FileApex-v0.16.3b-Silicon.dmg"),
        asset("FileApex-v0.16.3b.exe"),
    )

    @Test
    fun macPicksTheDmgForItsOwnChip() {
        assertEquals("FileApex-v0.16.3b-Silicon.dmg", macAssetFor(release, wantsSilicon = true)?.name)
        assertEquals("FileApex-v0.16.3b-Intel.dmg", macAssetFor(release, wantsSilicon = false)?.name)
    }

    @Test
    fun macNeverFallsBackToTheOtherChipsDmg() {
        val siliconOnly = release.filterNot { it.name.contains("Intel") }
        assertNull(macAssetFor(siliconOnly, wantsSilicon = false))
        assertTrue(macAssetFor(siliconOnly, wantsSilicon = true) != null)
    }

    @Test
    fun runningBuildAheadOfTheReleasePageIsNotAnUpdate() {
        assertTrue(isInstalledVersionStrictlyNewer("0.16.3b", "v0.16.3a"))
        assertTrue(!isRemoteVersionNewer("0.16.3b", "v0.16.3a"))
        assertTrue(!isInstalledVersionStrictlyNewer("0.16.3b", "v0.16.3b"))
    }

    // The file list of the 0.24.10 release, where the watch APK is listed before the phone APK.
    private val published = listOf(
        asset("FileApex-v0.24.10-armeabi-v7a.apk"),
        asset("FileApex-v0.24.10-watch.apk"),
        asset("FileApex-v0.24.10.apk"),
        asset("FileApex-v0.24.10.exe"),
        asset("fileapex-signed.xpi"),
    )

    private val renamed = listOf(
        asset("FileApex-v0.25.0-armeabi-v7a.apk"),
        asset("FileApex-v0.25.0-watch.apk"),
        asset("FileApex-v0.25.0-arm64-v8a.apk"),
    )

    private val phone64 = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
    private val phone32 = listOf("armeabi-v7a", "armeabi")

    private fun orders(assets: List<GitHubReleaseAsset>) =
        assets.indices.map { assets.drop(it) + assets.take(it) }.flatMap { listOf(it, it.reversed()) }

    @Test
    fun androidNeverPicksTheWatchApkInAnyOrder() {
        for (order in orders(published)) {
            assertEquals("FileApex-v0.24.10.apk", androidAssetFor(order, phone64)?.name)
            assertEquals("FileApex-v0.24.10-armeabi-v7a.apk", androidAssetFor(order, phone32)?.name)
        }
    }

    @Test
    fun androidPicksTheApkForItsOwnProcessor() {
        for (order in orders(renamed)) {
            assertEquals("FileApex-v0.25.0-arm64-v8a.apk", androidAssetFor(order, phone64)?.name)
            assertEquals("FileApex-v0.25.0-armeabi-v7a.apk", androidAssetFor(order, phone32)?.name)
        }
    }

    @Test
    fun androidPicksNothingWhenNoApkSuitsThePhone() {
        val watchOnly = listOf(asset("FileApex-v0.25.0-watch.apk"))
        assertNull(androidAssetFor(watchOnly, phone64))
        assertNull(androidAssetFor(watchOnly, phone32))
        assertNull(androidAssetFor(listOf(asset("FileApex-v0.25.0-arm64-v8a.apk")), phone32))
        assertNull(androidAssetFor(listOf(asset("FileApex-v0.24.10.apk")), phone32))
        assertNull(androidAssetFor(renamed, listOf("x86", "x86_64")))
        assertNull(androidAssetFor(renamed, emptyList()))
    }

    @Test
    fun androidIgnoresDebugAndStoreApks() {
        val others = listOf(
            asset("FileApex-v0.25.0-debug.apk"),
            asset("FileApex-v0.25.0-play.apk"),
            asset("FileApex-v0.25.0-fdroid.apk"),
            asset("FileApex-v0.25.0-debug-armeabi-v7a.apk"),
        )
        assertNull(androidAssetFor(others, phone64))
        assertNull(androidAssetFor(others, phone32))
    }

    /** Installed 0.24.10 phones keep their rule: the first name with arm64-v8a in it wins. */
    @Test
    fun theInstalledRuleFindsTheRenamedApk() {
        for (order in orders(renamed)) {
            val apks = order.filter { it.name.endsWith(".apk") && !it.name.contains("debug") }
            val old = apks.firstOrNull { "arm64v8a" in it.name.lowercase() || "arm64-v8a" in it.name.lowercase() }
            assertEquals("FileApex-v0.25.0-arm64-v8a.apk", old?.name)
        }
    }
}
