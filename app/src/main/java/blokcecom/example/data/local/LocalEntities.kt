package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.Announcement
import com.example.data.model.BudgetPlan
import com.example.data.model.FinanceEntry
import com.example.data.model.GlobalKasSummary
import com.example.data.model.ManagedAccount
import com.example.data.model.MonthlySummary
import com.example.data.model.Payment
import com.example.data.model.Resident
import com.example.data.model.SystemSettings

@Entity(tableName = "system_settings")
data class SystemSettingsEntity(
    @PrimaryKey val id: String = "config",
    val blokName: String,
    val subtitle: String,
    val danaNumber: String,
    val danaAccountName: String,
    val customQrisData: String,
    val iuranAmount: Long,
    val hidmatAmount: Long,
    val reminderEnabled: Boolean,
    val reminderTitle: String,
    val reminderMessage: String,
    val pushBlastId: Long,
    val pushTargetUserId: String,
    val kasSystemTitle: String = "Sistem Kas Blok CE PSA",
    val kasSystemNote: String = "",
    val kasSystemUpdatedBy: String = "",
    val kasSystemUpdatedLabel: String = "",
    val deadlineReminderEnabled: Boolean = true,
    val deadlineReminderDay: Int = 10,
    val tariffEffectiveMonth: String = "",
    val previousIuranAmount: Long = 0L,
    val previousHidmatAmount: Long = 0L,
    val syncedAtMillis: Long = System.currentTimeMillis()
) {
    fun toDomain() = SystemSettings(
        id = id,
        blokName = blokName,
        subtitle = subtitle,
        danaNumber = danaNumber,
        danaAccountName = danaAccountName,
        customQrisData = customQrisData,
        iuranAmount = iuranAmount,
        hidmatAmount = hidmatAmount,
        reminderEnabled = reminderEnabled,
        reminderTitle = reminderTitle,
        reminderMessage = reminderMessage,
        pushBlastId = pushBlastId,
        pushTargetUserId = pushTargetUserId,
        kasSystemTitle = kasSystemTitle,
        kasSystemNote = kasSystemNote,
        kasSystemUpdatedBy = kasSystemUpdatedBy,
        kasSystemUpdatedLabel = kasSystemUpdatedLabel,
        deadlineReminderEnabled = deadlineReminderEnabled,
        deadlineReminderDay = deadlineReminderDay,
        tariffEffectiveMonth = tariffEffectiveMonth,
        previousIuranAmount = previousIuranAmount,
        previousHidmatAmount = previousHidmatAmount
    )
}

fun SystemSettings.toEntity() = SystemSettingsEntity(
    id = id.ifBlank { "config" },
    blokName = blokName,
    subtitle = subtitle,
    danaNumber = danaNumber,
    danaAccountName = danaAccountName,
    customQrisData = customQrisData,
    iuranAmount = iuranAmount,
    hidmatAmount = hidmatAmount,
    reminderEnabled = reminderEnabled,
    reminderTitle = reminderTitle,
    reminderMessage = reminderMessage,
    pushBlastId = pushBlastId,
    pushTargetUserId = pushTargetUserId,
    kasSystemTitle = kasSystemTitle,
    kasSystemNote = kasSystemNote,
    kasSystemUpdatedBy = kasSystemUpdatedBy,
    kasSystemUpdatedLabel = kasSystemUpdatedLabel,
    deadlineReminderEnabled = deadlineReminderEnabled,
    deadlineReminderDay = deadlineReminderDay,
    tariffEffectiveMonth = tariffEffectiveMonth,
    previousIuranAmount = previousIuranAmount,
    previousHidmatAmount = previousHidmatAmount
)

@Entity(
    tableName = "residents",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["house"])
    ]
)
data class ResidentEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val username: String,
    val name: String,
    val house: String,
    val phone: String,
    val email: String,
    val role: String,
    val roleLabel: String,
    val hidmatEnabled: Boolean
) {
    fun toDomain() = Resident(
        id = id,
        userId = userId,
        username = username,
        name = name,
        house = house,
        phone = phone,
        email = email,
        role = role,
        roleLabel = roleLabel,
        hidmatEnabled = hidmatEnabled
    )
}

fun Resident.toEntity() = ResidentEntity(
    id = id.ifBlank { userId },
    userId = userId,
    username = username,
    name = name,
    house = house,
    phone = phone,
    email = email,
    role = role,
    roleLabel = roleLabel,
    hidmatEnabled = hidmatEnabled
)

@Entity(
    tableName = "payments",
    indices = [
        Index(value = ["userId"]),
        Index(value = ["month"]),
        Index(value = ["month", "status"])
    ]
)
data class PaymentEntity(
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
    val receiptOcrText: String = ""
) {
    fun toDomain() = Payment(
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
        offlineQueued = false
    )
}

fun Payment.toEntity() = PaymentEntity(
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
    receiptOcrText = receiptOcrText
)

@Entity(tableName = "announcements")
data class AnnouncementEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val imageUrl: String,
    val content: String,
    val urgent: Boolean,
    val published: Boolean,
    val displayDate: String,
    val authorId: String,
    val authorName: String,
    val createdAtMillis: Long
) {
    fun toDomain() = Announcement(
        id = id,
        title = title,
        category = category,
        imageUrl = imageUrl,
        content = content,
        urgent = urgent,
        published = published,
        displayDate = displayDate,
        authorId = authorId,
        authorName = authorName
    )
}

fun Announcement.toEntity() = AnnouncementEntity(
    id = id,
    title = title,
    category = category,
    imageUrl = imageUrl,
    content = content,
    urgent = urgent,
    published = published,
    displayDate = displayDate,
    authorId = authorId,
    authorName = authorName,
    createdAtMillis = createdAt?.toDate()?.time ?: System.currentTimeMillis()
)

@Entity(tableName = "monthly_summaries")
data class MonthlySummaryEntity(
    @PrimaryKey val month: String,
    val totalMembers: Long,
    val paidIuranCount: Long,
    val pendingCount: Long
) {
    fun toDomain() = MonthlySummary(
        id = month,
        month = month,
        totalMembers = totalMembers,
        paidIuranCount = paidIuranCount,
        pendingCount = pendingCount
    )
}

fun MonthlySummary.toEntity() = MonthlySummaryEntity(
    month = month,
    totalMembers = totalMembers,
    paidIuranCount = paidIuranCount,
    pendingCount = pendingCount
)

@Entity(
    tableName = "pending_payments",
    indices = [
        Index(value = ["userId"])
    ]
)
data class PendingPaymentEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val month: String,
    val type: String,
    val amount: Long,
    val dateLabel: String,
    val method: String,
    val note: String,
    val receiptImageUrl: String = "",
    val receiptOcrText: String = "",
    val queuedAtMillis: Long = System.currentTimeMillis()
) {
    fun toDomain() = Payment(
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
        offlineQueued = true
    )
}

@Entity(tableName = "dana_live_events")
data class DanaLiveEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val packageName: String,
    val title: String,
    val content: String,
    val parsedAmount: Long,
    val senderHint: String,
    val status: String,
    val matchedSummary: String,
    val receivedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "managed_accounts",
    indices = [
        Index(value = ["username"]),
        Index(value = ["boundGoogleUid"]),
        Index(value = ["registeredEmail"])
    ]
)
data class ManagedAccountEntity(
    @PrimaryKey val accountId: String,
    val username: String,
    val passwordSalt: String,
    val passwordHash: String,
    val active: Boolean,
    val name: String,
    val house: String,
    val phone: String,
    val role: String,
    val roleLabel: String,
    val hidmatEnabled: Boolean,
    val registeredEmail: String,
    val emailActivated: Boolean,
    val boundGoogleUid: String,
    val createdByUid: String,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val pendingProfileSync: Boolean = false
) {
    fun toDomain() = ManagedAccount(
        id = accountId,
        accountId = accountId,
        username = username,
        passwordSalt = passwordSalt,
        passwordHash = passwordHash,
        active = active,
        name = name,
        house = house,
        phone = phone,
        role = role,
        roleLabel = roleLabel,
        hidmatEnabled = hidmatEnabled,
        registeredEmail = registeredEmail,
        emailActivated = emailActivated,
        boundGoogleUid = boundGoogleUid,
        createdByUid = createdByUid
    )
}

fun ManagedAccount.toEntity(pendingProfileSync: Boolean = false) = ManagedAccountEntity(
    accountId = effectiveId,
    username = username,
    passwordSalt = passwordSalt,
    passwordHash = passwordHash,
    active = active,
    name = name,
    house = house,
    phone = phone,
    role = role,
    roleLabel = roleLabel,
    hidmatEnabled = hidmatEnabled,
    registeredEmail = registeredEmail,
    emailActivated = emailActivated,
    boundGoogleUid = boundGoogleUid,
    createdByUid = createdByUid,
    updatedAtMillis = updatedAt?.toDate()?.time ?: System.currentTimeMillis(),
    pendingProfileSync = pendingProfileSync
)

@Entity(
    tableName = "finance_entries",
    indices = [
        Index(value = ["month"]),
        Index(value = ["kind"])
    ]
)
data class FinanceEntryEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val title: String,
    val category: String,
    val amount: Long,
    val month: String,
    val dateLabel: String,
    val note: String,
    val createdByUid: String,
    val createdByName: String,
    val createdAtMillis: Long
) {
    fun toDomain() = FinanceEntry(
        id = id,
        kind = kind,
        title = title,
        category = category,
        amount = amount,
        month = month,
        dateLabel = dateLabel,
        note = note,
        createdByUid = createdByUid,
        createdByName = createdByName
    )
}

fun FinanceEntry.toEntity() = FinanceEntryEntity(
    id = id,
    kind = kind,
    title = title,
    category = category,
    amount = amount,
    month = month,
    dateLabel = dateLabel,
    note = note,
    createdByUid = createdByUid,
    createdByName = createdByName,
    createdAtMillis = createdAt?.toDate()?.time ?: System.currentTimeMillis()
)

@Entity(
    tableName = "budget_plans",
    indices = [
        Index(value = ["month"]),
        Index(value = ["status"])
    ]
)
data class BudgetPlanEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val month: String,
    val plannedAmount: Long,
    val realizedAmount: Long,
    val status: String,
    val note: String,
    val createdByUid: String,
    val updatedByName: String,
    val createdAtMillis: Long
) {
    fun toDomain() = BudgetPlan(
        id = id,
        title = title,
        category = category,
        month = month,
        plannedAmount = plannedAmount,
        realizedAmount = realizedAmount,
        status = status,
        note = note,
        createdByUid = createdByUid,
        updatedByName = updatedByName
    )
}

fun BudgetPlan.toEntity() = BudgetPlanEntity(
    id = id,
    title = title,
    category = category,
    month = month,
    plannedAmount = plannedAmount,
    realizedAmount = realizedAmount,
    status = status,
    note = note,
    createdByUid = createdByUid,
    updatedByName = updatedByName,
    createdAtMillis = createdAt?.toDate()?.time ?: System.currentTimeMillis()
)

@Entity(tableName = "global_kas_summary")
data class GlobalKasSummaryEntity(
    @PrimaryKey val id: String = "kas_summary",
    val allTimePaidIuran: Long,
    val allTimePaidHidmat: Long,
    val allTimePaidTotal: Long,
    val paidByMonthEncoded: String,
    val updatedByName: String,
    val syncedAtMillis: Long = System.currentTimeMillis()
) {
    fun toDomain() = GlobalKasSummary(
        id = id,
        allTimePaidIuran = allTimePaidIuran,
        allTimePaidHidmat = allTimePaidHidmat,
        allTimePaidTotal = allTimePaidTotal,
        paidByMonth = decodePaidByMonthMap(paidByMonthEncoded),
        updatedByName = updatedByName
    )
}

fun GlobalKasSummary.toEntity() = GlobalKasSummaryEntity(
    id = id.ifBlank { "kas_summary" },
    allTimePaidIuran = allTimePaidIuran,
    allTimePaidHidmat = allTimePaidHidmat,
    allTimePaidTotal = allTimePaidTotal,
    paidByMonthEncoded = encodePaidByMonthMap(paidByMonth),
    updatedByName = updatedByName
)

internal fun encodePaidByMonthMap(map: Map<String, Long>): String =
    map.entries
        .filter { it.key.isNotBlank() && it.value >= 0L }
        .sortedBy { it.key }
        .joinToString(";") { "${it.key}=${it.value}" }

internal fun decodePaidByMonthMap(encoded: String): Map<String, Long> {
    if (encoded.isBlank()) return emptyMap()
    val result = linkedMapOf<String, Long>()
    encoded.split(";").forEach { token ->
        val idx = token.indexOf('=')
        if (idx > 0) {
            val k = token.substring(0, idx).trim()
            val v = token.substring(idx + 1).trim().toLongOrNull()
            if (k.isNotBlank() && v != null && v >= 0L) {
                result[k] = v
            }
        }
    }
    return result
}
