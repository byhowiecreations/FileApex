package com.fileapex.data.bulletin

import androidx.test.core.app.ApplicationProvider
import com.fileapex.data.identity.initAndroidLocalIdentity
import com.fileapex.di.PlatformDatabaseTest
import com.fileapex.di.newTestDatabase
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.robolectric.shadows.ShadowBuild

/** A phone posts update packages for other processors too; each stays a post of its own. */
class BulletinUpdatePackageInSetTest : PlatformDatabaseTest() {
    private val dir: File = Files.createTempDirectory("fileapex-update-in-set").toFile()
    private val database = newTestDatabase()

    @After
    fun tearDown() {
        database.close()
        dir.deleteRecursively()
    }

    @Test
    fun anUpdatePackageForAnyProcessorIsNeverPartOfASet() = runBlocking {
        initAndroidLocalIdentity(ApplicationProvider.getApplicationContext())
        ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a", "armeabi-v7a"))
        val repository = BulletinBoardRepository(database)
        val names = listOf("a.txt", "FileApex-v0.25.0-armeabi-v7a.apk", "FileApex-v0.25.0-arm64-v8a.apk", "b.txt")
        val posts = repository.ingestLocalFiles(
            names.map { BulletinPostFile(File(dir, it).apply { writeText(it) }.absolutePath, it) }
        )
        val sets = posts.associate { repository.decodeFileMetadata(it)!!.let { meta -> meta.fileName to BulletinFileSets.of(meta) } }
        names.filter { it.endsWith(".apk") }.forEach { assertNull(it, sets[it]) }
        assertEquals(listOf(2, 2), listOf("a.txt", "b.txt").map { sets[it]?.count })
    }
}
