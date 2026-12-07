package com.fileapex.presentation

import com.fileapex.domain.transfer.MultiCopyDeviceOption
import com.fileapex.i18n.AppI18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiCopyPickerLayoutTest {
    private fun option(name: String, local: Boolean = false) = MultiCopyDeviceOption(
        deviceId = "id-$name",
        deviceName = name,
        isLocal = local,
        host = "10.0.0.1",
        port = 8080,
        destinationRoot = "/d"
    )

    private fun names(list: List<MultiCopyDeviceOption>) = list.map { it.deviceName }

    @Test
    fun oneColumnKeepsEveryDeviceInOneListWithThisDeviceFirstThenAlphabetical() {
        val columns = MultiCopyPickerLayout.columns(
            listOf(option("Windows"), option("Docker OMV"), option("MacBook Pro", local = true), option("apple")),
            twoColumns = false
        )
        assertEquals(1, columns.size)
        assertEquals(listOf("MacBook Pro", "apple", "Docker OMV", "Windows"), names(columns[0]))
    }

    @Test
    fun twoColumnsAlternateAlphabeticallyAndThisDeviceLeadsTheLeftColumn() {
        val columns = MultiCopyPickerLayout.columns(
            listOf(
                option("Windows"), option("Moto razr fold"), option("Docker OMV"),
                option("MacBook Pro", local = true), option("HONOR Magic8 Pro"), option("Samsung Fold8")
            ),
            twoColumns = true
        )
        assertEquals(2, columns.size)
        assertEquals(listOf("MacBook Pro", "HONOR Magic8 Pro", "Samsung Fold8"), names(columns[0]))
        assertEquals(listOf("Docker OMV", "Moto razr fold", "Windows"), names(columns[1]))
    }

    @Test
    fun columnsDifferByAtMostOneRowAndLoseNoDevice() {
        for (count in 0..9) {
            val options = (0 until count).map { option("Device $it", local = it == 0) }
            val columns = MultiCopyPickerLayout.columns(options, twoColumns = true)
            assertTrue(columns[0].size - columns[1].size in 0..1)
            assertEquals(options.map { it.deviceId }.toSet(), columns.flatten().map { it.deviceId }.toSet())
            assertEquals(count, columns.flatten().size)
        }
    }

    @Test
    fun readingAcrossRowsGivesAlphabeticalOrder() {
        val options = listOf("Delta", "alpha", "Charlie", "Bravo", "Echo").map { option(it) }
        val (left, right) = MultiCopyPickerLayout.columns(options, twoColumns = true)
        assertEquals(listOf("alpha", "Charlie", "Echo"), names(left))
        assertEquals(listOf("Bravo", "Delta"), names(right))
    }

    @Test
    fun confirmButtonIsSingularForOneDeviceAndPluralOtherwise() {
        val one = ExplorerActionCopy.sendToPickerConfirm(1)
        val many = ExplorerActionCopy.sendToPickerConfirm(3)
        val none = ExplorerActionCopy.sendToPickerConfirm(0)
        assertEquals("Send To selected device", one)
        assertEquals("Send To selected devices", many)
        assertEquals(many, none)
        assertNotEquals("send_to_picker_confirm", one)
    }

    @Test
    fun introSaysThisDeviceReceivesADuplicateAndNamesTheDownloadsFolder() {
        val text = AppI18n.t("files_land_in", "~/Downloads/FileApex")
        assertTrue(text, text.contains("This device"))
        assertTrue(text, text.contains("duplicate"))
        assertTrue(text, text.contains("~/Downloads/FileApex"))
    }
}
