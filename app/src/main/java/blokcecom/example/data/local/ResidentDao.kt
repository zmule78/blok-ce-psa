package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Dedicated Room DAO for caching [ResidentEntity] records locally.
 */
@Dao
interface ResidentDao {

    @Query("SELECT * FROM residents WHERE userId = :uid LIMIT 1")
    fun observeResident(uid: String): Flow<ResidentEntity?>

    @Query("SELECT * FROM residents ORDER BY house ASC, name ASC")
    fun observeAllResidents(): Flow<List<ResidentEntity>>

    @Query("SELECT * FROM residents WHERE userId = :uid LIMIT 1")
    suspend fun getResidentById(uid: String): ResidentEntity?

    @Query("SELECT * FROM residents ORDER BY house ASC, name ASC")
    suspend fun getAllResidentsOnce(): List<ResidentEntity>

    @Query("SELECT COUNT(*) FROM residents")
    suspend fun getResidentsCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResident(resident: ResidentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResidents(residents: List<ResidentEntity>)

    @Query("DELETE FROM residents WHERE userId = :uid")
    suspend fun deleteResidentById(uid: String)

    @Query("DELETE FROM residents")
    suspend fun clearResidents()

    @Transaction
    suspend fun replaceAllResidents(residents: List<ResidentEntity>) {
        clearResidents()
        if (residents.isNotEmpty()) {
            upsertResidents(residents)
        }
    }
}
