package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.Payment

object DuesSyncStatus {
    const val SYNCED = "SYNCED"
    const val PENDING_UPLOAD = "PENDING_UPLOAD"
    const val SYNC_ERROR = "SYNC_ERROR"
}

/**
 * Room entity caching community dues (Iuran & Hidmat) records locally with
 * explicit offline synchronization metadata for Room <-> Cloud Firestore sync.
 */
@Entity(
    tableName = "dues",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["month"]),
        Index(value = ["month", "status"]),
        Index(value = ["syncStatus"])
    ]
)
data class DuesEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val month: String,
    val type: String,
    val amount: Long,
    val status: String,
    val dateLabel: String,
    val method: String,
    val note: String,
    val receiptImageUrl: String = "",
    val receiptOcrText: String = "",
    val syncStatus: String = DuesSyncStatus.SYNCED,
    val lastSyncedAtMillis: Long = 0L,
    val localUpdatedAtMillis: Long = System.currentTimeMillis()
) {
    fun toDomain(): Payment = Payment(
        id = id,
        userId = userId,
        month = month,
        type = type,
        amount = amount,
        status = status,
        dateLabel = dateLabel,
        method = method,
        note = note,
        receiptImageUrl = receiptImageUrl,
        receiptOcrText = receiptOcrText,
        offlineQueued = syncStatus != DuesSyncStatus.SYNCED
    )
}

fun Payment.toDuesEntity(
    syncStatus: String = if (offlineQueued) DuesSyncStatus.PENDING_UPLOAD else DuesSyncStatus.SYNCED,
    lastSyncedAtMillis: Long = if (syncStatus == DuesSyncStatus.SYNCED) System.currentTimeMillis() else 0L
): DuesEntity = DuesEntity(
    id = id.ifBlank { "${userId}_${month}_${type}" },
    userId = userId,
    month = month,
    type = type,
    amount = amount,
    status = status,
    dateLabel = dateLabel,
    method = method,
    note = note,
    receiptImageUrl = receiptImageUrl,
    receiptOcrText = receiptOcrText,
    syncStatus = syncStatus,
    lastSyncedAtMillis = lastSyncedAtMillis,
    localUpdatedAtMillis = System.currentTimeMillis()
)

fun PaymentEntity.toDuesEntity(
    syncStatus: String = DuesSyncStatus.SYNCED,
    lastSyncedAtMillis: Long = System.currentTimeMillis()
): DuesEntity = DuesEntity(
    id = id,
    userId = userId,
    month = month,
    type = type,
    amount = amount,
    status = status,
    dateLabel = dateLabel,
    method = method,
    note = note,
    receiptImageUrl = receiptImageUrl,
    receiptOcrText = receiptOcrText,
    syncStatus = syncStatus,
    lastSyncedAtMillis = lastSyncedAtMillis,
    localUpdatedAtMillis = System.currentTimeMillis()
)

fun PendingPaymentEntity.toDuesEntity(): DuesEntity = DuesEntity(
    id = id,
    userId = userId,
    month = month,
    type = type,
    amount = amount,
    status = "pending",
    dateLabel = dateLabel,
    method = method,
    note = note,
    receiptImageUrl = receiptImageUrl,
    receiptOcrText = receiptOcrText,
    syncStatus = DuesSyncStatus.PENDING_UPLOAD,
    lastSyncedAtMillis = 0L,
    localUpdatedAtMillis = queuedAtMillis
)
