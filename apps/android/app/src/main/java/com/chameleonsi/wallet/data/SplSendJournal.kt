package com.chameleonsi.wallet.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

/**
 * remains070: durable SPL chunked-send journal.
 * The full plan (every chunk, its legs) is persisted
 * BEFORE the first broadcast; each chunk's signed
 * transaction + signature + lastValidBlockHeight are
 * persisted BEFORE that chunk broadcasts. Process
 * death therefore never loses what was sent, what may
 * still land, or what remains — resume re-checks the
 * signature, rebroadcasts the identical signed tx
 * while valid (idempotent), and re-signs only after
 * expiry proof (block height past lastValid).
 * No signed tx at rest: Ed25519 deterministic, resume re-derives and asserts signature.
 */
@Entity(
    tableName = "spl_send_journal",
    primaryKeys = ["sendId", "chunkIndex"],
)
data class SplSendJournalEntity(
    val sendId: String,
    val chunkIndex: Int,
    val chunkCount: Int,
    val owner: String,
    val mint: String,
    val symbol: String,
    val decimals: Int,
    val tokenProgram: String,
    val recipient: String,
    val recipientAta: String,
    val totalRaw: String,
    val chunkRaw: String,
    /** sourceAddress:rawAmount,... */
    val legs: String,
    val createAta: Boolean,
    val signature: String?,
    val blockhash: String?,
    val lastValidBlockHeight: Long,
    /** PLANNED/BROADCAST/CONFIRMED/FAILED/UNCONFIRMED */
    val state: String,
    val usdPrice: String?,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Dao
interface SplSendJournalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<SplSendJournalEntity>)

    @Update
    suspend fun update(row: SplSendJournalEntity)

    @Query(
        "SELECT * FROM spl_send_journal WHERE owner = :owner " +
            "AND state != 'CONFIRMED' ORDER BY createdAtMillis, chunkIndex",
    )
    suspend fun incompleteForOwner(
        owner: String,
    ): List<SplSendJournalEntity>

    @Query(
        "SELECT * FROM spl_send_journal WHERE sendId = :sendId " +
            "ORDER BY chunkIndex",
    )
    suspend fun bySendId(sendId: String): List<SplSendJournalEntity>

    @Query("DELETE FROM spl_send_journal WHERE sendId = :sendId")
    suspend fun deleteSend(sendId: String)
}

object SplJournalPolicy {
    const val PLANNED = "PLANNED"
    const val BROADCAST = "BROADCAST"
    const val CONFIRMED = "CONFIRMED"
    const val FAILED = "FAILED"
    const val UNCONFIRMED = "UNCONFIRMED"

    /**
     * What resume may do with one chunk. Pure.
     * [signatureOutcome] is Confirmed/FailedOnChain/
     * Processed/NotFound/TimedOut or null (never sent).
     */
    enum class ResumeAction {
        MARK_CONFIRMED, MARK_FAILED, REBROADCAST_SAME,
        RESIGN_EXPIRED, SIGN_NEW, WAIT_UNCONFIRMED,
    }

    fun resumeAction(
        state: String,
        signatureOutcome: String?,
        blockHeight: Long,
        lastValidBlockHeight: Long,
    ): ResumeAction = when {
        state == CONFIRMED -> ResumeAction.MARK_CONFIRMED
        signatureOutcome == "Confirmed" ->
            ResumeAction.MARK_CONFIRMED
        signatureOutcome == "FailedOnChain" ->
            ResumeAction.MARK_FAILED
        state == PLANNED -> ResumeAction.SIGN_NEW
        signatureOutcome == "Processed" ->
            ResumeAction.WAIT_UNCONFIRMED
        // Expiry proof: NotFound AND height past LVBH.
        signatureOutcome == "NotFound" &&
            lastValidBlockHeight > 0 &&
            blockHeight > lastValidBlockHeight ->
            ResumeAction.RESIGN_EXPIRED
        else -> ResumeAction.REBROADCAST_SAME
    }
}
