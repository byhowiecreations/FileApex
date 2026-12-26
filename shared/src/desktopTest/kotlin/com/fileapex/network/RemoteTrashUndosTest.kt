package com.fileapex.network

import com.fileapex.platform.TrashUndo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Only the device that deleted something can take it back, once, and not for long. */
class RemoteTrashUndosTest {
    private var clock = 1_000L
    private val undos = RemoteTrashUndos { clock }
    private val undo = TrashUndo { }

    @Test fun theDeviceThatDeletedTakesItBackOnce() {
        val token = undos.keep("phone", undo)
        assertNull(undos.take("tablet", token))
        assertSame(undo, undos.take("phone", token))
        assertNull(undos.take("phone", token))
        assertNull(undos.take("phone", "guess"))
        assertNotEquals(undos.keep("phone", undo), undos.keep("phone", undo))
    }

    @Test fun itIsForgottenAfterAWhile() {
        val token = undos.keep("phone", undo)
        clock += RemoteTrashUndos.KEPT_MS + 1
        assertNull(undos.take("phone", token))
    }

    @Test fun aLongListOfDeletesStaysBounded() {
        val tokens = List(RemoteTrashUndos.MOST + 10) { undos.keep("phone", undo) }
        assertEquals(RemoteTrashUndos.MOST, tokens.count { undos.take("phone", it) != null })
    }
}
