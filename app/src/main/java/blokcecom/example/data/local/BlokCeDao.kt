package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface BlokCeDao {
    @Query("SELECT * FROM system_settings WHERE id = 'config' LIMIT 1")
    fun observeSettings(): Flow<SystemSettingsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: SystemSettingsEntity)

    @Query("SELECT * FROM residents WHERE userId = :uid LIMIT 1")
    fun observeResident(uid: String): Flow<ResidentEntity?>

    @Query("SELECT * FROM residents WHERE userId = :uid LIMIT 1")
    suspend fun getResidentOnce(uid: String): ResidentEntity?

    @Query("SELECT * FROM residents ORDER BY house ASC, name ASC")
    fun observeAllResidents(): Flow<List<ResidentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResident(resident: ResidentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResidents(residents: List<ResidentEntity>)

    @Query("DELETE FROM residents")
    suspend fun clearResidents()

    @Transaction
    suspend fun replaceAllResidents(residents: List<ResidentEntity>) {
        clearResidents()
        upsertResidents(residents)
    }

    @Query("SELECT * FROM payments WHERE userId = :uid ORDER BY month DESC")
    fun observeUserPayments(uid: String): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments WHERE userId = :uid ORDER BY month DESC")
    suspend fun getUserPaymentsOnce(uid: String): List<PaymentEntity>

    @Query("SELECT * FROM payments ORDER BY month DESC")
    fun observeAllPayments(): Flow<List<PaymentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPayments(payments: List<PaymentEntity>)

    @Query("DELETE FROM payments WHERE id = :id")
    suspend fun deletePaymentById(id: String)

    @Query("DELETE FROM payments WHERE userId = :uid")
    suspend fun clearUserPayments(uid: String)

    @Query("DELETE FROM payments")
    suspend fun clearAllPayments()

    @Transaction
    suspend fun replaceUserPayments(uid: String, payments: List<PaymentEntity>) {
        clearUserPayments(uid)
        upsertPayments(payments)
    }

    @Query("DELETE FROM payments WHERE month = :month")
    suspend fun clearMonthPayments(month: String)

    @Transaction
    suspend fun replaceMonthPayments(month: String, payments: List<PaymentEntity>) {
        clearMonthPayments(month)
        upsertPayments(payments)
    }

    @Transaction
    suspend fun replaceAllPayments(payments: List<PaymentEntity>) {
        clearAllPayments()
        upsertPayments(payments)
    }

    @Query("SELECT * FROM announcements ORDER BY createdAtMillis DESC")
    fun observeAnnouncements(): Flow<List<AnnouncementEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnnouncements(items: List<AnnouncementEntity>)

    @Query("DELETE FROM announcements")
    suspend fun clearAnnouncements()

    @Transaction
    suspend fun replaceAnnouncements(items: List<AnnouncementEntity>) {
        clearAnnouncements()
        upsertAnnouncements(items)
    }

    @Query("SELECT * FROM monthly_summaries WHERE month = :month LIMIT 1")
    fun observeMonthlySummary(month: String): Flow<MonthlySummaryEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMonthlySummary(summary: MonthlySummaryEntity)

    @Query("SELECT * FROM pending_payments WHERE userId = :uid ORDER BY queuedAtMillis DESC")
    fun observePendingPayments(uid: String): Flow<List<PendingPaymentEntity>>

    @Query("SELECT * FROM pending_payments WHERE userId = :uid ORDER BY queuedAtMillis ASC")
    suspend fun getPendingPaymentsOnce(uid: String): List<PendingPaymentEntity>

    @Query("SELECT COUNT(*) FROM pending_payments WHERE userId = :uid")
    suspend fun getPendingPaymentsCountOnce(uid: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingPayment(item: PendingPaymentEntity)

    @Query("DELETE FROM pending_payments WHERE id = :id")
    suspend fun deletePendingPayment(id: String)

    @Query("DELETE FROM residents")
    suspend fun clearAllResidentsCache()

    @Query("DELETE FROM payments")
    suspend fun clearAllPaymentsCache()

    @Query("SELECT * FROM dana_live_events ORDER BY receivedAtMillis DESC LIMIT 50")
    fun observeDanaLiveEvents(): Flow<List<DanaLiveEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDanaLiveEvent(event: DanaLiveEventEntity): Long

    @Query("UPDATE dana_live_events SET status = :status, matchedSummary = :matchedSummary WHERE id = :id")
    suspend fun updateDanaLiveEventStatus(id: Long, status: String, matchedSummary: String)

    @Query("DELETE FROM dana_live_events")
    suspend fun clearDanaLiveEvents()

    @Query("SELECT * FROM managed_accounts ORDER BY active DESC, house ASC, name ASC")
    fun observeAllManagedAccounts(): Flow<List<ManagedAccountEntity>>

    @Query("SELECT * FROM managed_accounts WHERE accountId = :accountId LIMIT 1")
    fun observeManagedAccount(accountId: String): Flow<ManagedAccountEntity?>

    @Query("SELECT * FROM managed_accounts WHERE boundGoogleUid = :uid LIMIT 1")
    fun observeManagedAccountByBoundUid(uid: String): Flow<ManagedAccountEntity?>

    @Query("SELECT * FROM managed_accounts WHERE accountId = :accountId LIMIT 1")
    suspend fun getManagedAccountById(accountId: String): ManagedAccountEntity?

    @Query("SELECT * FROM managed_accounts WHERE LOWER(username) = LOWER(:username) LIMIT 1")
    suspend fun getManagedAccountByUsername(username: String): ManagedAccountEntity?

    @Query("SELECT * FROM managed_accounts WHERE boundGoogleUid = :uid LIMIT 1")
    suspend fun getManagedAccountByBoundUid(uid: String): ManagedAccountEntity?

    @Query("SELECT * FROM managed_accounts WHERE LOWER(registeredEmail) = LOWER(:email) LIMIT 1")
    suspend fun getManagedAccountByEmail(email: String): ManagedAccountEntity?

    @Query("SELECT COUNT(*) FROM managed_accounts")
    suspend fun getManagedAccountCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertManagedAccount(account: ManagedAccountEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertManagedAccounts(accounts: List<ManagedAccountEntity>)

    @Query("DELETE FROM managed_accounts WHERE accountId = :accountId")
    suspend fun deleteManagedAccountById(accountId: String)

    @Query("DELETE FROM managed_accounts")
    suspend fun clearManagedAccounts()

    @Transaction
    suspend fun replaceAllManagedAccounts(accounts: List<ManagedAccountEntity>) {
        clearManagedAccounts()
        upsertManagedAccounts(accounts)
    }

    @Query("UPDATE pending_payments SET userId = :newUid WHERE userId = :oldUid")
    suspend fun reassignPendingPaymentUserId(oldUid: String, newUid: String)

    @Query("SELECT * FROM managed_accounts WHERE pendingProfileSync = 1")
    suspend fun getPendingProfileSyncManagedAccounts(): List<ManagedAccountEntity>

    @Query("UPDATE managed_accounts SET pendingProfileSync = 0 WHERE accountId = :accountId")
    suspend fun markManagedAccountProfileSynced(accountId: String)

    @Query("SELECT * FROM finance_entries ORDER BY month DESC, createdAtMillis DESC")
    fun observeFinanceEntries(): Flow<List<FinanceEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFinanceEntries(entries: List<FinanceEntryEntity>)

    @Query("DELETE FROM finance_entries")
    suspend fun clearFinanceEntries()

    @Transaction
    suspend fun replaceAllFinanceEntries(entries: List<FinanceEntryEntity>) {
        clearFinanceEntries()
        upsertFinanceEntries(entries)
    }

    @Query("SELECT * FROM budget_plans ORDER BY month DESC, createdAtMillis DESC")
    fun observeBudgetPlans(): Flow<List<BudgetPlanEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBudgetPlans(plans: List<BudgetPlanEntity>)

    @Query("DELETE FROM budget_plans")
    suspend fun clearBudgetPlans()

    @Transaction
    suspend fun replaceAllBudgetPlans(plans: List<BudgetPlanEntity>) {
        clearBudgetPlans()
        upsertBudgetPlans(plans)
    }

    @Query("SELECT * FROM global_kas_summary WHERE id = 'kas_summary' LIMIT 1")
    fun observeGlobalKasSummary(): Flow<GlobalKasSummaryEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGlobalKasSummary(summary: GlobalKasSummaryEntity)
}
