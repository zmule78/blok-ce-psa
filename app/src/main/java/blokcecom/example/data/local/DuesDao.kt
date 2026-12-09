package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Dedicated Room DAO for caching [DuesEntity] records and managing offline
 * dues synchronization state (`SYNCED`, `PENDING_UPLOAD`, `SYNC_ERROR`).
 */
@Dao
interface DuesDao {

    @Query("SELECT * FROM dues WHERE userId = :uid ORDER BY month DESC, localUpdatedAtMillis DESC")
    fun observeDuesForUser(uid: String): Flow<List<DuesEntity>>

    @Query("SELECT * FROM dues WHERE month = :month ORDER BY userId ASC, type ASC")
    fun observeDuesForMonth(month: String): Flow<List<DuesEntity>>

    @Query("SELECT * FROM dues ORDER BY month DESC, localUpdatedAtMillis DESC")
    fun observeAllDues(): Flow<List<DuesEntity>>

    @Query("SELECT * FROM dues WHERE userId = :uid AND syncStatus != 'SYNCED' ORDER BY localUpdatedAtMillis ASC")
    fun observePendingSyncDues(uid: String): Flow<List<DuesEntity>>

    @Query("SELECT COUNT(*) FROM dues WHERE userId = :uid AND syncStatus != 'SYNCED'")
    fun observePendingSyncCount(uid: String): Flow<Int>

    @Query("SELECT * FROM dues WHERE userId = :uid AND syncStatus != 'SYNCED' ORDER BY localUpdatedAtMillis ASC")
    suspend fun getPendingSyncDuesOnce(uid: String): List<DuesEntity>

    @Query("SELECT * FROM dues WHERE id = :id LIMIT 1")
    suspend fun getDuesById(id: String): DuesEntity?

    @Query("SELECT * FROM dues WHERE userId = :uid ORDER BY month DESC")
    suspend fun getDuesForUserOnce(uid: String): List<DuesEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDues(dues: DuesEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDuesList(duesList: List<DuesEntity>)

    @Query("UPDATE dues SET syncStatus = :syncStatus, lastSyncedAtMillis = :syncedAtMillis WHERE id = :id")
    suspend fun updateSyncMetadata(id: String, syncStatus: String, syncedAtMillis: Long)

    @Query("UPDATE dues SET userId = :newUid WHERE userId = :oldUid AND syncStatus != 'SYNCED'")
    suspend fun reassignPendingDuesUserId(oldUid: String, newUid: String)

    @Query("DELETE FROM dues WHERE id = :id")
    suspend fun deleteDuesById(id: String)

    @Query("DELETE FROM dues WHERE userId = :uid AND syncStatus = 'SYNCED'")
    suspend fun clearSyncedUserDues(uid: String)

    @Query("DELETE FROM dues WHERE month = :month AND syncStatus = 'SYNCED'")
    suspend fun clearSyncedMonthDues(month: String)

    @Query("DELETE FROM dues")
    suspend fun clearAllDues()

    @Transaction
    suspend fun replaceUserDuesKeepingPending(uid: String, remoteDues: List<DuesEntity>) {
        val pendingIds = getPendingSyncDuesOnce(uid).map { it.id }.toSet()
        clearSyncedUserDues(uid)
        val nonOverwritingRemote = remoteDues.filter { it.id !in pendingIds }
        if (nonOverwritingRemote.isNotEmpty()) {
            upsertDuesList(nonOverwritingRemote)
        }
    }

    @Transaction
    suspend fun replaceMonthDuesKeepingPending(month: String, remoteDues: List<DuesEntity>) {
        val pendingIds = getPendingIdsForMonthOnce(month).toSet()
        clearSyncedMonthDues(month)
        val nonOverwritingRemote = remoteDues.filter { it.id !in pendingIds }
        if (nonOverwritingRemote.isNotEmpty()) {
            upsertDuesList(nonOverwritingRemote)
        }
    }

    @Query("SELECT id FROM dues WHERE month = :month AND syncStatus != 'SYNCED'")
    suspend fun getPendingIdsForMonthOnce(month: String): List<String>
}
