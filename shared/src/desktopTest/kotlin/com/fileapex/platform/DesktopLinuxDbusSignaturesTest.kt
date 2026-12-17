package com.fileapex.platform

import org.freedesktop.dbus.Marshalling
import org.junit.Assert.assertEquals
import org.junit.Test

/** dbus-java only finds out at call time that a type cannot be exported; these resolve every signature the host will ask for without a bus. */
class DesktopLinuxDbusSignaturesTest {
    private fun returns(type: Class<*>, name: String): List<String> =
        Marshalling.getDBusType(type.methods.single { it.name == name }.genericReturnType).toList()

    private fun arguments(type: Class<*>, name: String): String =
        Marshalling.getDBusType(type.methods.single { it.name == name }.genericParameterTypes)

    @Test
    fun theIconIsAnArrayOfWidthHeightAndBytes() {
        assertEquals(listOf("a(iiay)"), returns(StatusNotifierItemApi::class.java, "iconPixmap"))
        assertEquals(listOf("o"), returns(StatusNotifierItemApi::class.java, "menu"))
    }

    @Test
    fun theWatcherRegistersByName() {
        assertEquals("s", arguments(StatusNotifierWatcherApi::class.java, "RegisterStatusNotifierItem"))
    }
}
