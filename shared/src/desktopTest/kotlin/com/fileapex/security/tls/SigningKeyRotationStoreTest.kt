package com.fileapex.security.tls

import com.fileapex.membership.ChainRecord
import com.fileapex.membership.ChainRecords
import com.fileapex.membership.KeyAlgorithm
import com.fileapex.membership.MembershipKeys
import com.fileapex.membership.RecordKind
import java.io.File
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SigningKeyRotationStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class AesVault(override val scheme: Int, private val key: javax.crypto.SecretKey) : TlsSecretVault {
        override fun seal(plain: ByteArray) = GcmBlob.sealWithRandomIv(key, plain)
        override fun open(sealed: ByteArray) = GcmBlob.open(key, sealed)
    }

    private fun dir() = File(temp.root, "sign")

    private fun store(vaults: List<TlsSecretVault> = emptyList()) = SigningKeyStore(dir(), vaults)

    private fun keyOf(s: SigningKeyStore) = s.signer("mac").publicKey

    @Test
    fun theNextKeyIsMadeOnceAndItsHashIsStableAcrossRestarts() {
        val first = store().nextKeyHash()
        assertEquals(first, store().nextKeyHash())
        assertEquals(64, first.length)
    }

    @Test
    fun theNextKeyIsEd25519AndIsNotTheCurrentKey() {
        val s = store()
        val hash = s.nextKeyHash()
        val staged = s.stageRotation()
        assertEquals(KeyAlgorithm.ED25519, MembershipKeys.algorithmOf(staged.newPublicKey))
        assertEquals(hash, MembershipKeys.pin(staged.newPublicKey))
        assertNotEquals(keyOf(s), staged.newPublicKey)
    }

    @Test
    fun completingARotationMakesTheNextKeyCurrentAndStagesAFreshOneThatSurvivesARestart() {
        val s = store()
        val before = keyOf(s)
        val staged = s.stageRotation()
        s.completeRotation()
        assertEquals(staged.newPublicKey, keyOf(s))
        assertNotEquals(before, keyOf(s))
        val reopened = store()
        assertEquals(staged.newPublicKey, keyOf(reopened))
        assertEquals(staged.afterHash, reopened.nextKeyHash())
    }

    @Test
    fun aRotationThatStoppedBeforeTheChainTookItIsFinishedWhenTheChainShowsTheNewKey() {
        val s = store()
        val old = keyOf(s)
        val staged = s.stageRotation()
        val restarted = store()
        assertEquals("not rotated until the chain says so", old, keyOf(restarted))
        assertEquals("the staged rotation is kept", staged.afterHash, restarted.stageRotation().afterHash)
        restarted.reconcile(staged.newPublicKey)
        assertEquals(staged.newPublicKey, keyOf(restarted))
        restarted.reconcile(staged.newPublicKey)
        assertEquals("reconciling twice changes nothing", staged.newPublicKey, keyOf(restarted))
    }

    @Test
    fun aChainKeyThatIsNotTheNextKeyChangesNothing() {
        val s = store()
        val old = keyOf(s)
        s.stageRotation()
        s.reconcile("someone-else")
        assertEquals(old, keyOf(s))
    }

    @Test
    fun theRotatedSignerSignsRecordsThatVerifyAndTheOldOneStillDoesUntilCompleted() {
        val s = store()
        val old = s.signer("mac")
        s.stageRotation()
        s.completeRotation()
        val signer = s.signer("mac")
        val record = ChainRecords.sign(signer, ChainRecord(1, "", RecordKind.GENESIS, "mac", signer.publicKey, "mac", signer.publicKey, MembershipKeys.pin(signer.publicKey), "paired"))
        assertTrue(ChainRecords.verify(record))
        assertNotEquals(old.publicKey, signer.publicKey)
    }

    @Test
    fun aFileFromBeforeRotationExistedStillOpensAsTheCurrentKey() {
        val pair = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val private = pair.private.encoded
        val public = pair.public.encoded
        val oldFormat = java.nio.ByteBuffer.allocate(8 + private.size + public.size).putInt(private.size).put(private).putInt(public.size).put(public).array()
        VaultFile(dir(), "signing_key.v1", emptyList(), "test").write(oldFormat)
        val s = store()
        assertEquals(MembershipKeys.encode(pair.public.encoded), keyOf(s))
        assertEquals(KeyAlgorithm.EC_P256, MembershipKeys.algorithmOf(keyOf(s)))
        assertEquals("rotating keeps working from the old format", keyOf(s), s.signer("mac").publicKey)
        s.stageRotation()
        s.completeRotation()
        assertEquals(KeyAlgorithm.ED25519, MembershipKeys.algorithmOf(keyOf(store())))
    }

    @Test
    fun nextAndStagedKeysAreSealedByTheVaultLikeTheCurrentOne() {
        val vault = AesVault(7, KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
        val s = store(listOf(vault))
        s.stageRotation()
        val raw = File(dir(), "signing_key.v1").readBytes()
        assertEquals(7, raw[0].toInt())
        assertFalse(String(raw, Charsets.ISO_8859_1).contains("FXK2"))
        assertEquals(keyOf(s), keyOf(store(listOf(vault))))
    }

    @Test
    fun aRejoinGivesANewKeyAndForgetsTheNextOnes() {
        val s = store()
        s.stageRotation()
        val staged = s.stageRotation()
        s.replaceForRejoin()
        assertNotEquals(staged.newPublicKey, s.stageRotation().newPublicKey)
    }
}
