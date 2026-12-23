package com.fileapex.platform

import platform.UserNotifications.UNNotificationSound
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class IosNotificationContentTest {
    @Test fun aNoteIsIdentifiedByItsNoteIdSoItCanBeRetractedLater() {
        assertEquals("note:abc", noteNotificationIdentifier("abc"))
    }

    @Test fun anAlertIsIdentifiedByItsSourceAndTextSoARepeatReplacesTheFirst() {
        assertEquals(alertNotificationIdentifier("Honor", "Battery low"), alertNotificationIdentifier("Honor", "Battery low"))
        assertTrue(alertNotificationIdentifier("Honor", "Battery low") != alertNotificationIdentifier("Honor", "Battery full"))
    }

    @Test fun theContentCarriesTitleBodyAndASound() {
        val content = notificationContent("Honor", "Hello there", noteId = "n1")
        assertEquals("Honor", content.title)
        assertEquals("Hello there", content.body)
        assertNotNull(content.sound)
        assertEquals("n1", (content.userInfo["noteId"] as? String))
    }

    @Test fun blankTextIsNeverPosted() {
        assertEquals(null, notificationContentOrNull("Honor", "   ", noteId = null))
    }
}
