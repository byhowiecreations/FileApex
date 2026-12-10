package com.fileapex.security

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The device id stays when the E2EE key rotates; a new key that was not rotated into still gives a new id. */
class IdentityRotationBindingTest {
    private fun key(seed: Int) = Base64.getEncoder().encodeToString(ByteArray(32) { (it + seed).toByte() })

    private val original = key(1)
    private val rotated = key(2)
    private val id = IdentityBinding.deriveDeviceId(original)

    @Test
    fun theAdvertisedHashFollowsTheIdNotTheCurrentKey() {
        assertEquals(IdentityBinding.keyHash(original), IdentityBinding.hashFor(id, rotated))
        assertEquals(IdentityBinding.keyHash(original), IdentityBinding.hashFor(id, original))
    }

    @Test
    fun aRotatedKeyKeepsTheStoredIdWithoutRememberingOrPersistingAnything() {
        var persisted: String? = null
        val remembered = mutableListOf<String>()
        val resolved = LocalIdentityBinding.resolve(
            id, { "unused" }, { persisted = it }, { remembered += it },
            keptAcrossRotation = { KeptIdentity.encode(id, rotated) }
        ) { rotated }
        assertEquals(id, resolved)
        assertNull(persisted)
        assertTrue(remembered.isEmpty())
    }

    @Test
    fun aMarkerForAnotherKeyIsIgnoredSoAWipedDeviceGetsANewId() {
        val fresh = key(9)
        val resolved = LocalIdentityBinding.resolve(
            id, { "unused" }, {}, {}, keptAcrossRotation = { KeptIdentity.encode(id, rotated) }
        ) { fresh }
        assertEquals(IdentityBinding.deriveDeviceId(fresh), resolved)
    }

    @Test
    fun aMarkerForAnotherIdIsIgnored() {
        val other = IdentityBinding.deriveDeviceId(key(5))
        val resolved = LocalIdentityBinding.resolve(
            id, { "unused" }, {}, {}, keptAcrossRotation = { KeptIdentity.encode(other, rotated) }
        ) { rotated }
        assertEquals(IdentityBinding.deriveDeviceId(rotated), resolved)
    }

    @Test
    fun theMarkerRoundTripsAndAGarbledOneMatchesNothing() {
        assertTrue(KeptIdentity.matches(KeptIdentity.encode(id, rotated), id, rotated))
        assertTrue(!KeptIdentity.matches("garbage", id, rotated))
        assertTrue(!KeptIdentity.matches(null, id, rotated))
        assertTrue(!KeptIdentity.matches(KeptIdentity.encode(id, rotated), id, key(7)))
    }
}
