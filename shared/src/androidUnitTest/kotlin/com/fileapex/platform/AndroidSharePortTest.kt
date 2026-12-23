package com.fileapex.platform

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.identity.initAndroidLocalIdentity
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.identity.storeLocalSharePort
import java.net.InetSocketAddress
import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidSharePortTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val holders = mutableListOf<ServerSocket>()

    @Before
    fun setUp() {
        initAndroidLocalIdentity(context)
    }

    @After
    fun tearDown() {
        holders.forEach { it.close() }
        holders.clear()
    }

    @Test
    fun defaultsToDefaultSharePortAndPersistsUpdates() {
        assertEquals(LocalIdentity.DEFAULT_SHARE_PORT, loadLocalIdentity().sharePort)

        storeLocalSharePort(24567)

        assertEquals(24567, loadLocalIdentity().sharePort)
    }

    @Test
    fun settleMovesOffOccupiedPortAndPersistsReplacement() {
        val occupied = ServerSocket().apply {
            bind(InetSocketAddress("0.0.0.0", 0))
            holders += this
        }.localPort
        storeLocalSharePort(occupied)

        AndroidSharePort.settle()

        val moved = loadLocalIdentity().sharePort
        assertNotEquals(occupied, moved)
        assertTrue("moved port $moved out of range", moved in SharePortSelection.RANDOM_RANGE)
    }

    @Test
    fun relocateNowMovesOffFailedPortAndPersistsReplacement() {
        val failed = 24568
        storeLocalSharePort(failed)

        assertTrue(AndroidSharePort.relocateNow(failed))

        val moved = loadLocalIdentity().sharePort
        assertNotEquals(failed, moved)
        assertTrue("moved port $moved out of range", moved in SharePortSelection.RANDOM_RANGE)
    }

    @Test
    fun aPortThatCouldNotBeSavedIsReportedInsteadOfLost() {
        val realPrefs = context.getSharedPreferences("fileapex_identity", Context.MODE_PRIVATE)
        initAndroidLocalIdentity(object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "fileapex_identity") NeverSaves(realPrefs) else super.getSharedPreferences(name, mode)
        })

        assertThrows(IllegalStateException::class.java) { storeLocalSharePort(24569) }
    }

    private class NeverSaves(private val real: SharedPreferences) : SharedPreferences by real {
        override fun edit(): SharedPreferences.Editor = FullDiskEditor(real.edit())
    }

    private class FullDiskEditor(private val real: SharedPreferences.Editor) : SharedPreferences.Editor by real {
        override fun putString(key: String, value: String?) = apply { real.putString(key, value) }
        override fun commit(): Boolean = false
    }
}
