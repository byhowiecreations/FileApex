package com.fileapex.i18n

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Texts that point at a button or state a default have to match the app, in every language. */
class TextsNameWhatExistsTest {
    private fun strings(language: String): Map<String, String> =
        Regex("""<string name="([^"]+)">(.*?)</string>""").findAll(File("src/commonMain/composeResources/files/i18n/$language.xml").readText())
            .associate { it.groupValues[1] to it.groupValues[2] }

    @Test
    fun theTourNamesTheDownloadLinkButtonAsItIsLabelled() {
        for (language in listOf("en", "es", "zh-rCN")) {
            val all = strings(language)
            val button = all.getValue("share_download_link")
            assertTrue("$language: ${all["tutorial_get_app_body_android"]}", button in all.getValue("tutorial_get_app_body_android"))
        }
    }

    /** UpdateCheckStore starts with the check on. */
    @Test
    fun theUpdatePageStatesTheRealDefault() {
        val wrong = mapOf("en" to "Default is off", "es" to "Desactivado por defecto", "zh-rCN" to "默认关闭")
        assertEquals(emptyList<String>(), wrong.filter { (language, text) -> text in strings(language).getValue("check_updates_desc") }.keys.toList())
    }

    /** A camera app no longer opens a pairing code; only the scanner inside FileApex reads it. */
    @Test
    fun noPairingTextSendsTheUserToTheCameraApp() {
        val camera = mapOf("en" to "camera", "es" to "cámara", "zh-rCN" to "相机")
        val wrong = camera.flatMap { (language, word) ->
            listOf("scan_qr_pairing_hint", "pairing_not_fileapex").filter { word in strings(language).getValue(it).lowercase() }.map { "$language $it" }
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
