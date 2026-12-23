package com.fileapex.security.tls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TlsPinFormatTest {
    @Test fun theCommonPinFormatEqualsThePinOfTheJvmKey() {
        val identity = TlsIdentityFactory.generate()
        assertEquals(identity.pin, TlsPinFormat.ofSpki(identity.certificate.publicKey.encoded))
        assertEquals(64, identity.pin.length)
    }

    @Test fun pinsCompareIgnoringCaseAndNeverMatchOtherPins() {
        val pin = TlsPinFormat.ofSpki(ByteArray(91) { it.toByte() })
        assertTrue(TlsPinFormat.matches(pin, pin.uppercase()))
        assertFalse(TlsPinFormat.matches(pin, TlsPinFormat.ofSpki(ByteArray(91))))
        assertFalse(TlsPinFormat.matches(pin, pin.dropLast(1)))
        assertEquals(pin.take(8), TlsPinFormat.forLog(pin))
    }
}
