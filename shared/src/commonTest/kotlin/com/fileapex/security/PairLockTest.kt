package com.fileapex.security

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FA-116: the pair lock needs both X25519 and the pair secret. The fixed values were computed with Node's crypto, not with this code. */
class PairLockTest {
    private val keyA = ByteArray(32) { (it + 1).toByte() }
    private val keyB = ByteArray(32) { (it + 101).toByte() }
    private val secret = ByteArray(32) { (it + 201).toByte() }
    private val id = "00112233aabbccdd"
    private val a = "fx-aaa"
    private val b = "fx-bbb"

    private fun root(private: ByteArray = keyA, peer: ByteArray = keyB, pairSecret: ByteArray = secret) =
        PairLock.root(private, E2eePrimitives.x25519PublicKey(peer), a, b, pairSecret)

    @Test
    fun theRootIsTheSameOnBothSidesAndMatchesTheFixedValue() {
        assertEquals("9c72e1024c26809c23ab1afb367433b399c8cbc50f5d3d8f364c8714d8fb962f", root().toHexString())
        assertContentEquals(root(), PairLock.root(keyB, E2eePrimitives.x25519PublicKey(keyA), b, a, secret))
    }

    @Test
    fun aMessageSealedElsewhereOpensHere() {
        val sealed = "v3.$id.AQIDBAUGBwgJCgsMsVWcl75QS3B3KOlqwJdWhZ33OgIQ7zcAF01F8mk="
        assertEquals(id, PairLock.secretIdOf(sealed))
        assertEquals("hello interop", PairLock.open(root(), sealed, from = a, to = b, context = "ctx").decodeToString())
    }

    @Test
    fun theProofMatchesTheFixedValue() {
        val proof = "z/K2mBgOFlGIL+Um7IYMsJNwxs4yET87Qg+icziDxsE="
        assertEquals(proof, PairLock.proof(root(), id, "ACTIVE", from = a, to = b))
        assertTrue(PairLock.proves(root(), id, "ACTIVE", from = a, to = b, proof = proof))
        assertFalse(PairLock.proves(root(), id, "CONFIRMED", from = a, to = b, proof = proof))
        assertFalse(PairLock.proves(root(), id, "ACTIVE", from = b, to = a, proof = proof))
        assertFalse(PairLock.proves(root(), id, "ACTIVE", from = a, to = b, proof = "not base64 !"))
    }

    @Test
    fun neitherHalfAloneOpensAMessage() {
        val sealed = PairLock.seal(root(), id, "text".encodeToByteArray(), a, b, "ctx")
        assertEquals("text", PairLock.open(root(), sealed, a, b, "ctx").decodeToString())
        assertFails { PairLock.open(root(pairSecret = ByteArray(32)), sealed, a, b, "ctx") }
        assertFails { PairLock.open(root(private = ByteArray(32) { 9 }), sealed, a, b, "ctx") }
    }

    @Test
    fun senderRecipientContextAndIdAreBound() {
        val sealed = PairLock.seal(root(), id, "text".encodeToByteArray(), a, b, "ctx")
        assertFails { PairLock.open(root(), sealed, b, a, "ctx") }
        assertFails { PairLock.open(root(), sealed, a, b, "other") }
        assertFails { PairLock.open(root(), sealed.replace(id, "ffffffffffffffff"), a, b, "ctx") }
    }

    @Test
    fun onlyAWellFormedMessageNamesASecret() {
        assertNull(PairLock.secretIdOf("v2.abcd"))
        assertNull(PairLock.secretIdOf("abcd"))
        listOf("v3.", "v3.short.abc", "v3.00112233AABBCCDD.abc", "v3.$id").forEach { assertEquals("", PairLock.secretIdOf(it), it) }
    }

    @Test
    fun theFormatCostsTwentyCharacters() {
        val plain = ByteArray(300)
        val classical = 4 * ((plain.size + 28 + 2) / 3)
        assertEquals(20, PairLock.seal(root(), id, plain, a, b, "").length - classical)
    }

    @Test
    fun newIdsAndSecretsAreRandomAndTheTagFollowsBothKeys() {
        assertNotEquals(PairLock.newId(), PairLock.newId())
        assertTrue(PairLock.isId(PairLock.newId()))
        assertEquals(PairLock.keysTag("k1", "k2"), PairLock.keysTag("k2", "k1"))
        assertNotEquals(PairLock.keysTag("k1", "k2"), PairLock.keysTag("k1", "k3"))
    }
}
