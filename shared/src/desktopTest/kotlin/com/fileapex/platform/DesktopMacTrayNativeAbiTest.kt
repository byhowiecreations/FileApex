package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopMacTrayNativeAbiTest {

    /**
     * JNA passes Java true as -1 while a Swift Bool parameter expects exactly 1, so whether Swift reads it as true
     * depends on how the compiler wrote that function. A drag watch switched on as -1 read as off once a log line was
     * removed. Flags cross into Swift as Int32, 0 or 1.
     */
    @Test
    fun noNativeCallTakesABoolean() {
        val booleanCalls = FileApexTrayNative::class.java.methods
            .filter { m -> m.parameterTypes.any { it == Boolean::class.javaPrimitiveType || it == Boolean::class.javaObjectType } }
            .map { it.name }
            .sorted()
        assertEquals(emptyList<String>(), booleanCalls)
    }
}
