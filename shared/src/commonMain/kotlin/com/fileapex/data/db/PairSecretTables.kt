package com.fileapex.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import com.fileapex.membership.MemberState

enum class PairSecretState {
    /** Made here and offered; the peer has not shown that it holds it. Read with, never sealed with. */
    PENDING,

    /** Both devices hold it; the peer has not shown that it uses it yet. */
    ACTIVE,

    /** Both devices use it: nothing older is sent to or taken from the peer. */
    CONFIRMED
}

/** One secret this device shares with a member. [root] and [offer] are sealed on disk. Rows of a device that is not an active member are deleted with its removal ([MemberStore.refreshMembers]). */
@Entity(tableName = "pair_secrets", primaryKeys = ["deviceId", "secretId"])
data class PairSecretEntity(
    val deviceId: String,
    val secretId: String,
    /** The root of the pair lock ([com.fileapex.security.PairLock]), base64. */
    val root: String,
    /** The random secret itself, held only by the device that made it and only until the peer has it. */
    val offer: String,
    /** The X25519 keys the root was made with ([com.fileapex.security.PairLock.keysTag]). */
    val keysTag: String,
    val state: String,
    val createdAtEpochMs: Long,
    @ColumnInfo(defaultValue = "0") val confirmedAtEpochMs: Long = 0L,
    /** When a newer secret took over, 0 while current; a retired one only opens what was sealed with it before. */
    @ColumnInfo(defaultValue = "0") val retiredAtEpochMs: Long = 0L
)

@Dao
interface PairSecretDao {
    /** Newest first. */
    @Query("SELECT * FROM pair_secrets WHERE deviceId = :deviceId ORDER BY createdAtEpochMs DESC")
    suspend fun of(deviceId: String): List<PairSecretEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: PairSecretEntity)

    @Query("SELECT state FROM members WHERE deviceId = :deviceId")
    suspend fun memberState(deviceId: String): String?

    @Query("UPDATE pair_secrets SET retiredAtEpochMs = :at WHERE deviceId = :deviceId AND secretId != :keepId AND retiredAtEpochMs = 0")
    suspend fun retireOthers(deviceId: String, keepId: String, at: Long)

    @Query("UPDATE pair_secrets SET retiredAtEpochMs = :at WHERE deviceId = :deviceId AND state = 'PENDING' AND retiredAtEpochMs = 0")
    suspend fun retirePending(deviceId: String, at: Long)

    @Query("UPDATE pair_secrets SET state = 'CONFIRMED', offer = '', confirmedAtEpochMs = :at WHERE deviceId = :deviceId AND secretId = :secretId AND state != 'CONFIRMED'")
    suspend fun markConfirmed(deviceId: String, secretId: String, at: Long)

    /** False when the device is not an active member (any more): then nothing is stored. A pending secret leaves the one in use alone. */
    @Transaction
    suspend fun add(row: PairSecretEntity, now: Long): Boolean {
        if (memberState(row.deviceId) != MemberState.ACTIVE.name) return false
        if (row.state == PairSecretState.PENDING.name) retirePending(row.deviceId, now) else retireOthers(row.deviceId, row.secretId, now)
        insert(row)
        return true
    }

    @Transaction
    suspend fun confirm(deviceId: String, secretId: String, now: Long) {
        markConfirmed(deviceId, secretId, now)
        retireOthers(deviceId, secretId, now)
    }

    @Query("DELETE FROM pair_secrets WHERE retiredAtEpochMs > 0 AND retiredAtEpochMs < :before")
    suspend fun deleteRetiredBefore(before: Long)

    @Query("DELETE FROM pair_secrets")
    suspend fun deleteAll()
}
