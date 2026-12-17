package com.fileapex.ui.explorer

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExplorerKeyMapTest {
    private fun mac(key: Key, cmd: Boolean = false, ctrl: Boolean = false, shift: Boolean = false) =
        ExplorerKeyMap.resolve(key, ctrl = ctrl, meta = cmd, shift = shift, isMac = true)

    private fun pc(key: Key, ctrl: Boolean = false, shift: Boolean = false) =
        ExplorerKeyMap.resolve(key, ctrl = ctrl, meta = false, shift = shift, isMac = false)

    @Test fun theShortcutKeyIsCommandOnMacAndControlElsewhere() {
        assertEquals(ExplorerKeyCommand.Copy, mac(Key.C, cmd = true))
        assertNull(mac(Key.C, ctrl = true))
        assertEquals(ExplorerKeyCommand.Copy, pc(Key.C, ctrl = true))
        assertEquals(ExplorerKeyCommand.Cut, pc(Key.X, ctrl = true))
        assertEquals(ExplorerKeyCommand.Paste, mac(Key.V, cmd = true))
        assertEquals(ExplorerKeyCommand.SelectAll, pc(Key.A, ctrl = true))
        assertEquals(ExplorerKeyCommand.NewFolder, mac(Key.N, cmd = true, shift = true))
        assertNull(pc(Key.N, ctrl = true))
    }

    @Test fun plainKeysDeleteRenameOpenAndGoUp() {
        assertEquals(ExplorerKeyCommand.Delete, pc(Key.Delete))
        assertEquals(ExplorerKeyCommand.Delete, mac(Key.Backspace, cmd = true))
        assertEquals(ExplorerKeyCommand.Rename, pc(Key.F2))
        assertEquals(ExplorerKeyCommand.Open, pc(Key.Enter))
        assertEquals(ExplorerKeyCommand.Up, pc(Key.Backspace))
        assertNull(pc(Key.Q))
    }
}
