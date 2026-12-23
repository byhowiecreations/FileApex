package com.fileapex.cloud

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class FirestoreJsonTest {
    @Test
    fun everyFieldKeepsItsFirestoreType() {
        val body = firestoreDocument(mapOf("rootPath" to "", "port" to 8080, "updatedAtEpochMs" to 5L, "hardwareFingerprint" to mapOf("model" to "Mac")))
        val expected = """{"fields":{"rootPath":{"stringValue":""},"port":{"integerValue":"8080"},"updatedAtEpochMs":{"integerValue":"5"},
            "hardwareFingerprint":{"mapValue":{"fields":{"model":{"stringValue":"Mac"}}}}}}"""
        assertEquals(Json.parseToJsonElement(expected), body)
    }

    /** Firestore deletes a field that is named in the mask and absent from the body. */
    @Test
    fun aRemovedFieldIsInTheMaskAndNotInTheBody() {
        val write = CloudDeviceWrite(mapOf("port" to 0))
        assertEquals(setOf("port", "rootPath", "deviceName", "lastKnownIp"), write.updateMask().toSet())
        assertEquals(Json.parseToJsonElement("""{"fields":{"port":{"integerValue":"0"}}}"""), firestoreDocument(write.fields))
    }
}
