package com.fileapex.di

import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.RoomTlsPinStore
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.device.LocalDeviceRef
import com.fileapex.domain.clipboard.ClipboardCrypto
import com.fileapex.membership.ChainApplier
import com.fileapex.membership.PairSecretAgreement
import com.fileapex.membership.PairSecretBook

/** One of two paired devices in a test: its own database, chain, X25519 key and pair secrets. */
internal class PairSide(val id: String, val peerId: String, private val clock: () -> Long) {
    val db: FileApexDatabase = newTestDatabase()
    val seed = ChainSeed(db, selfId = id)
    val applier = ChainApplier(id, RoomChainEffects(RoomTlsPinStore(db.tlsPinDao()), db.membershipDao(), now = clock), clock)
    val repo = DeviceRepository(db.deviceDao(), { LocalDeviceRef(id, emptySet()) }, pins = RoomTlsPinStore(db.tlsPinDao()))
    var keys = ClipboardCrypto.generateKeyPair()
    var peerKey = ""
    val book = PairSecretBook(db.pairSecretDao(), clock)
    var agreement = newAgreement()

    fun newAgreement() = PairSecretAgreement(id, db.pairSecretDao(), book, ownKeys = { keys }, peerKey = { if (seed.log.view().state.member(it)?.active == true) peerKey else "" }, now = clock)

    suspend fun start() {
        seed.start()
        seed.admit(peerId)
    }

    suspend fun rows() = db.pairSecretDao().of(peerId)
    suspend fun current() = rows().first { it.retiredAtEpochMs == 0L }
    suspend fun seal(text: String, context: String = "c") = book.seal(text.encodeToByteArray(), id, peerId, context)
    suspend fun open(sealed: String, context: String = "c") = book.open(sealed, peerId, id, context).decodeToString()
    suspend fun remove() { seed.remove(peerId, project = false); applier.apply(seed.log.view()) }
}

internal suspend fun agree(from: PairSide, to: PairSide) = from.agreement.agree(to.id) { to.agreement.handle(from.id, it) }
