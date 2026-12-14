package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLinuxSwingLookAndFeelTest {
    private val metal = "javax.swing.plaf.metal.MetalLookAndFeel"

    @Test
    fun linuxPinsSwingToMetalSoTheGtkLookAndFeelNeverAsksForTheGnomeShellVersion() {
        val props = HashMap<String, String>()
        DesktopJvmStartup.pinLinuxSwingLookAndFeel(isLinux = true, read = props::get, write = props::put)
        assertEquals(metal, props["swing.defaultlaf"])
        assertEquals(metal, props["swing.systemlaf"])
    }

    @Test
    fun aLookAndFeelTheUserChoseIsKept() {
        val props = hashMapOf("swing.defaultlaf" to "com.example.Custom")
        DesktopJvmStartup.pinLinuxSwingLookAndFeel(isLinux = true, read = props::get, write = props::put)
        assertEquals("com.example.Custom", props["swing.defaultlaf"])
        assertEquals(metal, props["swing.systemlaf"])
    }

    @Test
    fun otherSystemsAreLeftAlone() {
        val props = HashMap<String, String>()
        DesktopJvmStartup.pinLinuxSwingLookAndFeel(isLinux = false, read = props::get, write = props::put)
        assertTrue(props.isEmpty())
    }
}
