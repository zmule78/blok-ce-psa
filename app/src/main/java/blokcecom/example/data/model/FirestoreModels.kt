package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Keep
@IgnoreExtraProperties
data class SystemSettings(
    @DocumentId val id: String = "config",
    val blokName: String = "Blok CE PSA",
    val subtitle: String = "Paguyuban Warga Perumahan Silih Asih",
    val danaNumber: String = "085263195072",
    val danaAccountName: String = "Bendahara Blok CE PSA",
    val customQrisData: String = "",
    val iuranAmount: Long = 50000L,
    val hidmatAmount: Long = 25000L,
    val reminderEnabled: Boolean = true,
    val reminderTitle: String = "Himbauan Pembayaran Iuran Bulan Ini",
    val reminderMessage: String = "Assalamualaikum Wr. Wb. Bapak/Ibu warga Blok CE PSA, dimohon untuk segera menyelesaikan pembayaran iuran bulan ini melalui akun DANA (085263195072) atau scan QRIS yang tersedia. Terima kasih.",
    val pushBlastId: Long = 0L,
    val pushTargetUserId: String = "all_unpaid",
    val kasSystemTitle: String = "Sistem Kas Blok CE PSA",
    val kasSystemNote: String = "",
    val kasSystemUpdatedBy: String = "",
    val kasSystemUpdatedLabel: String = "",
    val deadlineReminderEnabled: Boolean = true,
    val deadlineReminderDay: Int = 10,
    val tariffEffectiveMonth: String = "",
    val previousIuranAmount: Long = 0L,
    val previousHidmatAmount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GlobalKasSummary(
    @DocumentId val id: String = "kas_summary",
    val allTimePaidIuran: Long = 0L,
    val allTimePaidHidmat: Long = 0L,
    val allTimePaidTotal: Long = 0L,
    val paidByMonth: Map<String, Long> = emptyMap(),
    val updatedByName: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val effectiveAllTimePaidTotal: Long
        get() = if (allTimePaidTotal > 0L) allTimePaidTotal else (allTimePaidIuran + allTimePaidHidmat)
}

const val PRIMARY_ADMIN_EMAIL = "kfkhoerul05@gmail.com"

@Keep
@IgnoreExtraProperties
data class Resident(
    @DocumentId val id: String = "",
    val userId: String = "",
    val username: String = "",
    val name: String = "",
    val house: String = "Blok CE-??",
    val phone: String = "",
    val email: String = "",
    val role: String = "member",
    val roleLabel: String = "Warga / Member",
    val hidmatEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val adminRole: Boolean get() = role == "admin"

    @get:Exclude
    val isPermanentPrimaryEmail: Boolean
        get() = email.equals(PRIMARY_ADMIN_EMAIL, ignoreCase = true)

    @get:Exclude
    val primaryAdmin: Boolean
        get() = adminRole && isPermanentPrimaryEmail

    @get:Exclude
    val needsProfileCompletion: Boolean
        get() = house.isBlank() || house.contains("??") || phone.isBlank()
}

data class AdminStatusResult(
    val isPrimaryAdmin: Boolean,
    val isDelegatedAdmin: Boolean,
    val effectiveRole: String,
    val effectiveRoleLabel: String
) {
    val isAdmin: Boolean get() = isPrimaryAdmin || isDelegatedAdmin
}

fun resolveAdminStatus(
    email: String?,
    emailVerified: Boolean,
    hasAdminDoc: Boolean,
    existingRoleLabel: String = ""
): AdminStatusResult {
    val isPrimary = emailVerified && email.equals(PRIMARY_ADMIN_EMAIL, ignoreCase = true)
    return when {
        isPrimary -> AdminStatusResult(
            isPrimaryAdmin = true,
            isDelegatedAdmin = false,
            effectiveRole = "admin",
            effectiveRoleLabel = "Admin Utama Blok CE"
        )
        hasAdminDoc -> AdminStatusResult(
            isPrimaryAdmin = false,
            isDelegatedAdmin = true,
            effectiveRole = "admin",
            effectiveRoleLabel = existingRoleLabel.takeIf {
                it.isNotBlank() && it != "Warga / Member"
            } ?: "Admin / Pengurus Blok"
        )
        else -> AdminStatusResult(
            isPrimaryAdmin = false,
            isDelegatedAdmin = false,
            effectiveRole = "member",
            effectiveRoleLabel = "Warga / Member"
        )
    }
}

const val MANUAL_UID_PREFIX = "manual:"

@Keep
@IgnoreExtraProperties
data class ManagedAccount(
    @DocumentId val id: String = "",
    val accountId: String = "",
    val username: String = "",
    val passwordSalt: String = "",
    val passwordHash: String = "",
    val active: Boolean = false,
    val name: String = "",
    val house: String = "Blok CE-??",
    val phone: String = "",
    val role: String = "member",
    val roleLabel: String = "Warga / Member",
    val hidmatEnabled: Boolean = false,
    val registeredEmail: String = "",
    val emailActivated: Boolean = false,
    val boundGoogleUid: String = "",
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val effectiveId: String
        get() = accountId.ifBlank { id }

    @get:Exclude
    val effectiveUserId: String
        get() = boundGoogleUid.ifBlank { "$MANUAL_UID_PREFIX$effectiveId" }

    @get:Exclude
    val hasVerifiedEmail: Boolean
        get() = emailActivated && registeredEmail.isNotBlank() && boundGoogleUid.isNotBlank()

    fun toResident(overrideUserId: String = effectiveUserId): Resident = Resident(
        id = overrideUserId,
        userId = overrideUserId,
        username = username,
        name = name,
        house = house,
        phone = phone,
        email = registeredEmail.ifBlank { "$username@belum-aktivasi-email.local" },
        role = role,
        roleLabel = roleLabel,
        hidmatEnabled = hidmatEnabled,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

@Keep
@IgnoreExtraProperties
data class AdminRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val roleLabel: String = "Admin / Pengurus Blok",
    val inviteCode: String = "",
    val grantedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminInvite(
    @DocumentId val id: String = "",
    val code: String = "",
    val targetEmail: String = "",
    val label: String = "Admin / Pengurus Blok",
    val used: Boolean = false,
    val usedByUid: String = "",
    val usedByEmail: String = "",
    val createdByUid: String = "",
    val expiresAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val isExpired: Boolean
        get() = !used && expiresAtMillis > 0L && System.currentTimeMillis() > expiresAtMillis
}

const val MAX_DELEGATED_ADMINS_BY_PENGURUS = 3

@Keep
@IgnoreExtraProperties
data class Payment(
    @DocumentId val id: String = "",
    val userId: String = "",
    val month: String = "2026-11",
    val type: String = "iuran",
    val amount: Long = 0L,
    val status: String = "pending",
    val dateLabel: String = "",
    val method: String = "Transfer DANA",
    val note: String = "",
    val receiptImageUrl: String = "",
    val receiptOcrText: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @get:Exclude val offlineQueued: Boolean = false
) {
    @get:Exclude
    val isAutoGeneratedBill: Boolean
        get() = status == "unpaid" || (status == "pending" && method == AUTO_BILL_METHOD)
}

const val AUTO_BILL_METHOD = "Tagihan Otomatis"

@Keep
@IgnoreExtraProperties
data class Announcement(
    @DocumentId val id: String = "",
    val title: String = "",
    val category: String = "Pengumuman",
    val imageUrl: String = "",
    val content: String = "",
    val urgent: Boolean = false,
    val published: Boolean = true,
    val displayDate: String = "",
    val authorId: String = "",
    val authorName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MonthlySummary(
    @DocumentId val id: String = "",
    val month: String = "2026-11",
    val totalMembers: Long = 0L,
    val paidIuranCount: Long = 0L,
    val pendingCount: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DanaWebhookConfig(
    @DocumentId val id: String = "dana_webhook",
    val webhookUrl: String = "",
    val webhookSecret: String = "",
    val relayFromAndroidEnabled: Boolean = false,
    val autoVerifyWebhookEvents: Boolean = true,
    val updatedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DanaWebhookEvent(
    @DocumentId val id: String = "",
    val referenceId: String = "",
    val source: String = "webhook_server",
    val amount: Long = 0L,
    val senderName: String = "",
    val senderPhone: String = "",
    val houseHint: String = "",
    val monthHint: String = "",
    val paymentTypeHint: String = "",
    val rawPayload: String = "",
    val status: String = "RECEIVED",
    val matchedPaymentId: String = "",
    val matchedSummary: String = "",
    val verifiedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserPresence(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val house: String = "",
    val email: String = "",
    val role: String = "member",
    val roleLabel: String = "Warga / Member",
    val online: Boolean = true,
    val activeScreen: String = "Beranda",
    val lastSeenMillis: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @Exclude
    fun isEffectivelyOnline(nowMillis: Long = System.currentTimeMillis()): Boolean =
        online && (nowMillis - lastSeenMillis) <= 150_000L
}

@Keep
@IgnoreExtraProperties
data class ActivityLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userName: String = "",
    val userEmail: String = "",
    val userRole: String = "",
    val house: String = "",
    val actionType: String = "NAVIGATE",
    val screen: String = "Beranda",
    val detail: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FinanceEntry(
    @DocumentId val id: String = "",
    val kind: String = "masuk",
    val title: String = "",
    val category: String = "Umum",
    val amount: Long = 0L,
    val month: String = "2026-11",
    val dateLabel: String = "",
    val note: String = "",
    val createdByUid: String = "",
    val createdByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BudgetPlan(
    @DocumentId val id: String = "",
    val title: String = "",
    val category: String = "Infrastruktur",
    val month: String = "2026-11",
    val plannedAmount: Long = 0L,
    val realizedAmount: Long = 0L,
    val status: String = "planned",
    val note: String = "",
    val createdByUid: String = "",
    val updatedByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val progressPercent: Int
        get() = if (plannedAmount > 0L) {
            ((realizedAmount.toDouble() / plannedAmount.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else 0
}

enum class DuesStatus {
    PAID,
    PENDING,
    UNPAID,
    NOT_APPLICABLE
}

enum class PaymentPackage {
    IURAN,
    HIDMAT,
    BOTH
}

data class MonthSummary(
    val hidmatActive: Boolean,
    val iuranStatus: DuesStatus,
    val hidmatStatus: DuesStatus,
    val overall: DuesStatus
)

data class MonthOption(val code: String, val label: String)

const val MIN_BILLING_YEAR = 2026
const val MAX_BILLING_YEAR = 2050

val INDONESIAN_MONTHS = listOf(
    "Januari",
    "Februari",
    "Maret",
    "April",
    "Mei",
    "Juni",
    "Juli",
    "Agustus",
    "September",
    "Oktober",
    "November",
    "Desember"
)

val INDONESIAN_MONTHS_SHORT = listOf(
    "Jan", "Feb", "Mar", "Apr", "Mei", "Jun",
    "Jul", "Agu", "Sep", "Okt", "Nov", "Des"
)

val BILLING_YEARS: List<Int> = (MIN_BILLING_YEAR..MAX_BILLING_YEAR).toList()

fun formatPeriodCode(year: Int, month: Int): String =
    String.format(Locale.US, "%04d-%02d", year.coerceIn(MIN_BILLING_YEAR, MAX_BILLING_YEAR), month.coerceIn(1, 12))

fun isWithinBillingHorizon(year: Int, month: Int): Boolean =
    year in MIN_BILLING_YEAR..MAX_BILLING_YEAR && month in 1..12

fun isWithinBillingHorizon(periodCode: String): Boolean {
    val parts = periodCode.split("-")
    if (parts.size != 2) return false
    val year = parts[0].toIntOrNull() ?: return false
    val month = parts[1].toIntOrNull() ?: return false
    return isWithinBillingHorizon(year, month)
}

fun parsePeriodCode(code: String): Pair<Int, Int> {
    val parts = code.split("-")
    val year = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(MIN_BILLING_YEAR, MAX_BILLING_YEAR) ?: MIN_BILLING_YEAR
    val month = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 12) ?: 11
    return year to month
}

fun currentBillingPeriodCode(calendar: Calendar = Calendar.getInstance()): String {
    val rawYear = calendar.get(Calendar.YEAR)
    val rawMonth = calendar.get(Calendar.MONTH) + 1
    return when {
        rawYear < MIN_BILLING_YEAR -> formatPeriodCode(MIN_BILLING_YEAR, 1)
        rawYear > MAX_BILLING_YEAR -> formatPeriodCode(MAX_BILLING_YEAR, 12)
        else -> formatPeriodCode(rawYear, rawMonth)
    }
}

val BILLING_MONTHS: List<MonthOption> = BILLING_YEARS.flatMap { year ->
    (1..12).map { month ->
        MonthOption(
            code = formatPeriodCode(year, month),
            label = "${INDONESIAN_MONTHS[month - 1]} $year"
        )
    }
}

fun monthNameOnly(monthNumber: Int): String =
    INDONESIAN_MONTHS.getOrElse(monthNumber - 1) { "Januari" }

fun monthLabel(code: String): String {
    val parts = code.split("-")
    val year = parts.getOrNull(0)?.toIntOrNull()
    val month = parts.getOrNull(1)?.toIntOrNull()
    return if (year != null && month != null && month in 1..12) {
        "${INDONESIAN_MONTHS[month - 1]} $year"
    } else {
        code
    }
}

fun formatRupiah(amount: Long): String {
    val str = amount.toString()
    val sb = StringBuilder()
    var count = 0
    for (i in str.length - 1 downTo 0) {
        sb.append(str[i])
        count++
        if (count % 3 == 0 && i != 0) sb.append('.')
    }
    return "Rp ${sb.reverse()}"
}

fun resolveTariffForMonth(month: String, settings: SystemSettings): Pair<Long, Long> {
    val eff = settings.tariffEffectiveMonth.trim()
    if (eff.isBlank() || month >= eff) {
        return settings.iuranAmount.coerceAtLeast(0L) to settings.hidmatAmount.coerceAtLeast(0L)
    }
    val hasPreviousSnapshot = settings.previousIuranAmount > 0L || settings.previousHidmatAmount > 0L
    val prevIuran = if (settings.previousIuranAmount > 0L) settings.previousIuranAmount else settings.iuranAmount
    val prevHidmat = if (hasPreviousSnapshot) settings.previousHidmatAmount else settings.hidmatAmount
    return prevIuran.coerceAtLeast(0L) to prevHidmat.coerceAtLeast(0L)
}

fun nextBillingPeriodCode(month: String): String {
    val (y, m) = parsePeriodCode(month)
    val totalIdx = y * 12 + (m - 1) + 1
    val nextY = (totalIdx / 12).coerceIn(MIN_BILLING_YEAR, MAX_BILLING_YEAR)
    val nextM = if (nextY == MAX_BILLING_YEAR && totalIdx / 12 > MAX_BILLING_YEAR) 12 else (totalIdx % 12) + 1
    return formatPeriodCode(nextY, nextM)
}

fun resolvePeriodWindow(anchorMonth: String, monthCount: Int): List<String> {
    val (selYear, selMonthNum) = parsePeriodCode(anchorMonth)
    val count = monthCount.coerceIn(1, 24)
    return (-(count - 1)..0).mapNotNull { offset ->
        val totalIdx = (selYear * 12 + (selMonthNum - 1)) + offset
        val y = totalIdx / 12
        val m = (totalIdx % 12) + 1
        if (isWithinBillingHorizon(y, m)) formatPeriodCode(y, m) else null
    }.ifEmpty { listOf(anchorMonth) }
}

fun computeMonthSummary(
    resident: Resident?,
    payments: List<Payment>,
    month: String
): MonthSummary {
    val hidmatActive = resident?.hidmatEnabled == true
    val monthPays = payments.filter { it.month == month }
    val iuranStatus = when {
        monthPays.any { it.type == "iuran" && it.status == "paid" } -> DuesStatus.PAID
        monthPays.any { it.type == "iuran" && it.status == "pending" && !it.isAutoGeneratedBill } -> DuesStatus.PENDING
        else -> DuesStatus.UNPAID
    }
    val hidmatStatus = when {
        !hidmatActive -> DuesStatus.NOT_APPLICABLE
        monthPays.any { it.type == "hidmat" && it.status == "paid" } -> DuesStatus.PAID
        monthPays.any { it.type == "hidmat" && it.status == "pending" && !it.isAutoGeneratedBill } -> DuesStatus.PENDING
        else -> DuesStatus.UNPAID
    }
    val overall = when {
        !hidmatActive -> iuranStatus
        iuranStatus == DuesStatus.PAID && hidmatStatus == DuesStatus.PAID -> DuesStatus.PAID
        iuranStatus == DuesStatus.PENDING || hidmatStatus == DuesStatus.PENDING ||
            iuranStatus == DuesStatus.PAID || hidmatStatus == DuesStatus.PAID -> DuesStatus.PENDING
        else -> DuesStatus.UNPAID
    }
    return MonthSummary(hidmatActive, iuranStatus, hidmatStatus, overall)
}

data class MonthIuranSlot(
    val monthNumber: Int,
    val shortLabel: String,
    val status: DuesStatus
)

data class AnnualIuranSummary(
    val year: Int,
    val paidMonths: Int,
    val pendingMonths: Int,
    val unpaidMonths: Int,
    val totalMonths: Int = 12,
    val totalPaidAmount: Long,
    val totalExpectedAmount: Long,
    val progressFraction: Float,
    val percent: Int,
    val monthSlots: List<MonthIuranSlot>
)

fun computeAnnualIuranSummary(
    year: Int,
    resident: Resident?,
    payments: List<Payment>,
    settings: SystemSettings
): AnnualIuranSummary {
    val safeYear = year.coerceIn(MIN_BILLING_YEAR, MAX_BILLING_YEAR)
    var paidMonths = 0
    var pendingMonths = 0
    var unpaidMonths = 0
    var totalPaidAmount = 0L

    var totalExpectedAmount = 0L

    val slots = (1..12).map { m ->
        val code = formatPeriodCode(safeYear, m)
        val (monthIuranTariff, _) = resolveTariffForMonth(code, settings)
        totalExpectedAmount += monthIuranTariff
        val monthPays = payments.filter { it.month == code && it.type == "iuran" }
        val paidItems = monthPays.filter { it.status == "paid" }
        val status = when {
            paidItems.isNotEmpty() -> {
                paidMonths++
                val paidValue = paidItems.sumOf { p ->
                    if (p.amount > 0L) p.amount else monthIuranTariff
                }
                totalPaidAmount += paidValue
                DuesStatus.PAID
            }
            monthPays.any { it.status == "pending" && !it.isAutoGeneratedBill } -> {
                pendingMonths++
                DuesStatus.PENDING
            }
            else -> {
                unpaidMonths++
                DuesStatus.UNPAID
            }
        }
        MonthIuranSlot(
            monthNumber = m,
            shortLabel = INDONESIAN_MONTHS_SHORT.getOrElse(m - 1) { m.toString() },
            status = status
        )
    }

    val expectedAmount = totalExpectedAmount.coerceAtLeast(0L)
    val fraction = (paidMonths / 12f).coerceIn(0f, 1f)
    val percent = ((paidMonths * 100f) / 12f).toInt().coerceIn(0, 100)

    return AnnualIuranSummary(
        year = safeYear,
        paidMonths = paidMonths,
        pendingMonths = pendingMonths,
        unpaidMonths = unpaidMonths,
        totalMonths = 12,
        totalPaidAmount = totalPaidAmount,
        totalExpectedAmount = expectedAmount,
        progressFraction = fraction,
        percent = percent,
        monthSlots = slots
    )
}

data class FundMethodBreakdown(
    val method: String,
    val count: Int,
    val totalAmount: Long
)

data class FundRecap(
    val month: String,
    val totalResidentsCount: Int,
    val paidIuranAmount: Long,
    val paidHidmatAmount: Long,
    val totalCollectedMonth: Long,
    val pendingVerificationAmount: Long,
    val expectedMonthTotal: Long,
    val unpaidOutstandingAmount: Long,
    val collectionPercent: Int,
    val yearTotalCollected: Long,
    val allTimeCollected: Long,
    val methodBreakdowns: List<FundMethodBreakdown>
)

fun computeFundRecap(
    month: String,
    residents: List<Resident>,
    payments: List<Payment>,
    settings: SystemSettings
): FundRecap {
    val activeMembers = residents.filter { !it.adminRole }
    val (monthIuranTariff, monthHidmatTariff) = resolveTariffForMonth(month, settings)
    val expectedIuran = activeMembers.size.toLong() * monthIuranTariff
    val expectedHidmat = activeMembers.count { it.hidmatEnabled }.toLong() * monthHidmatTariff
    val expectedTotal = expectedIuran + expectedHidmat

    val monthPaid = payments.filter { it.month == month && it.status == "paid" }
    val paidIuran = monthPaid.filter { it.type == "iuran" }.sumOf { it.amount }
    val paidHidmat = monthPaid.filter { it.type == "hidmat" }.sumOf { it.amount }
    val collectedMonth = paidIuran + paidHidmat

    val pendingVerif = payments
        .filter { it.month == month && it.status == "pending" && it.method != AUTO_BILL_METHOD }
        .sumOf { it.amount }

    val outstanding = (expectedTotal - collectedMonth).coerceAtLeast(0L)
    val pct = if (expectedTotal > 0L) {
        ((collectedMonth.toDouble() / expectedTotal.toDouble()) * 100.0).toInt().coerceIn(0, 100)
    } else 0

    val selectedYearPrefix = month.take(4)
    val yearCollected = payments
        .filter { it.status == "paid" && it.month.startsWith(selectedYearPrefix) }
        .sumOf { it.amount }
    val allTimeCollected = payments
        .filter { it.status == "paid" }
        .sumOf { it.amount }

    val breakdowns = monthPaid
        .groupBy { it.method.ifBlank { "Lainnya" } }
        .map { (method, list) ->
            FundMethodBreakdown(
                method = method,
                count = list.size,
                totalAmount = list.sumOf { it.amount }
            )
        }
        .sortedByDescending { it.totalAmount }

    return FundRecap(
        month = month,
        totalResidentsCount = activeMembers.size,
        paidIuranAmount = paidIuran,
        paidHidmatAmount = paidHidmat,
        totalCollectedMonth = collectedMonth,
        pendingVerificationAmount = pendingVerif,
        expectedMonthTotal = expectedTotal,
        unpaidOutstandingAmount = outstanding,
        collectionPercent = pct,
        yearTotalCollected = yearCollected,
        allTimeCollected = allTimeCollected,
        methodBreakdowns = breakdowns
    )
}

data class MonthlyTrendPoint(
    val monthCode: String,
    val shortLabel: String,
    val fullLabel: String,
    val iuranPaid: Long,
    val hidmatPaid: Long,
    val totalPaid: Long,
    val pendingAmount: Long,
    val unpaidAmount: Long,
    val expectedAmount: Long
)

data class AdminDashboardAnalytics(
    val selectedMonthRecap: FundRecap,
    val totalCollectedAllTime: Long,
    val totalCollectedSelectedYear: Long,
    val totalUnpaidSelectedMonth: Long,
    val totalPendingSelectedMonth: Long,
    val totalRecordedUnpaidAllPeriods: Long,
    val monthlyTrends: List<MonthlyTrendPoint>
)

fun formatCompactRupiah(amount: Long): String = when {
    amount >= 1_000_000_000L -> {
        val v = amount / 1_000_000_000.0
        String.format(Locale.US, "Rp%.1fM", v).replace(".0", "")
    }
    amount >= 1_000_000L -> {
        val v = amount / 1_000_000.0
        String.format(Locale.US, "Rp%.1fjt", v).replace(".0", "")
    }
    amount >= 1_000L -> {
        val v = amount / 1_000L
        "Rp${v}rb"
    }
    else -> "Rp$amount"
}

fun computeAdminDashboardAnalytics(
    selectedMonth: String,
    residents: List<Resident>,
    payments: List<Payment>,
    settings: SystemSettings,
    monthWindowSize: Int = 6
): AdminDashboardAnalytics {
    val selectedRecap = computeFundRecap(selectedMonth, residents, payments, settings)
    val activeMembers = residents.filter { !it.adminRole }
    val hidmatMembersCount = activeMembers.count { it.hidmatEnabled }.toLong()

    val (selYear, selMonthNum) = parsePeriodCode(selectedMonth)
    val periodCodes: List<String> = if (monthWindowSize >= 12) {
        (1..12).map { m -> formatPeriodCode(selYear, m) }
    } else {
        val count = monthWindowSize.coerceIn(3, 12)
        val rawOffsets = (-(count - 1)..0).map { offset ->
            val totalIdx = (selYear * 12 + (selMonthNum - 1)) + offset
            val y = totalIdx / 12
            val m = (totalIdx % 12) + 1
            y to m
        }
        val valid = rawOffsets.filter { (y, m) -> isWithinBillingHorizon(y, m) }
        val finalPairs = if (valid.size >= 3) {
            valid
        } else {
            (1..count).map { m -> MIN_BILLING_YEAR to m }
        }
        finalPairs.map { (y, m) -> formatPeriodCode(y, m) }
    }

    val trends = periodCodes.map { code ->
        val (_, mNum) = parsePeriodCode(code)
        val (codeIuranTariff, codeHidmatTariff) = resolveTariffForMonth(code, settings)
        val expectedBaseline = activeMembers.size.toLong() * codeIuranTariff +
            hidmatMembersCount * codeHidmatTariff
        val monthPays = payments.filter { it.month == code }
        val paidIuran = monthPays.filter { it.status == "paid" && it.type == "iuran" }.sumOf { it.amount }
        val paidHidmat = monthPays.filter { it.status == "paid" && it.type == "hidmat" }.sumOf { it.amount }
        val totalPaid = paidIuran + paidHidmat
        val pendingAmt = monthPays
            .filter { it.status == "pending" && it.method != AUTO_BILL_METHOD }
            .sumOf { it.amount }
        val explicitUnpaidAmt = monthPays
            .filter { it.isAutoGeneratedBill }
            .sumOf { it.amount }
        val computedGap = (expectedBaseline - totalPaid - pendingAmt).coerceAtLeast(0L)
        val unpaidAmt = maxOf(explicitUnpaidAmt, if (code <= selectedMonth) computedGap else explicitUnpaidAmt)

        MonthlyTrendPoint(
            monthCode = code,
            shortLabel = INDONESIAN_MONTHS_SHORT.getOrElse(mNum - 1) { "Jan" },
            fullLabel = monthLabel(code),
            iuranPaid = paidIuran,
            hidmatPaid = paidHidmat,
            totalPaid = totalPaid,
            pendingAmount = pendingAmt,
            unpaidAmount = unpaidAmt,
            expectedAmount = expectedBaseline
        )
    }

    val recordedUnpaidAll = payments
        .filter { it.isAutoGeneratedBill }
        .sumOf { it.amount }

    return AdminDashboardAnalytics(
        selectedMonthRecap = selectedRecap,
        totalCollectedAllTime = selectedRecap.allTimeCollected,
        totalCollectedSelectedYear = selectedRecap.yearTotalCollected,
        totalUnpaidSelectedMonth = selectedRecap.unpaidOutstandingAmount,
        totalPendingSelectedMonth = selectedRecap.pendingVerificationAmount,
        totalRecordedUnpaidAllPeriods = maxOf(recordedUnpaidAll, selectedRecap.unpaidOutstandingAmount),
        monthlyTrends = trends
    )
}

data class CurrentMonthStatusSummary(
    val month: String,
    val totalActiveResidents: Int,
    val paidResidents: Int,
    val pendingResidents: Int,
    val unpaidResidents: Int
)

fun computeCurrentMonthStatusSummary(
    month: String,
    residents: List<Resident>,
    payments: List<Payment>
): CurrentMonthStatusSummary {
    val activeMembers = residents.filter { !it.adminRole }
    var paidCount = 0
    var pendingCount = 0
    var unpaidCount = 0
    activeMembers.forEach { resident ->
        val mine = payments.filter { it.userId == resident.id && it.month == month }
        when (computeMonthSummary(resident, mine, month).overall) {
            DuesStatus.PAID -> paidCount++
            DuesStatus.PENDING -> pendingCount++
            DuesStatus.UNPAID, DuesStatus.NOT_APPLICABLE -> unpaidCount++
        }
    }
    return CurrentMonthStatusSummary(
        month = month,
        totalActiveResidents = activeMembers.size,
        paidResidents = paidCount,
        pendingResidents = pendingCount,
        unpaidResidents = unpaidCount
    )
}

data class FinanceSummary(
    val selectedMonth: String,
    val totalIuranPaidAllTime: Long,
    val totalKasBlokInitial: Long,
    val totalManualMasuk: Long,
    val totalKeluar: Long,
    val currentKasBalance: Long,
    val monthMasukTotal: Long,
    val monthKeluarTotal: Long,
    val monthKasBlokTotal: Long,
    val totalPlannedBudget: Long,
    val totalRealizedBudget: Long
)

fun computeFinanceSummary(
    selectedMonth: String,
    entries: List<FinanceEntry>,
    payments: List<Payment>,
    budgetPlans: List<BudgetPlan>,
    globalKasSummary: GlobalKasSummary? = null,
    useGlobalSummary: Boolean = false
): FinanceSummary {
    val hasLiveGlobalSummary = useGlobalSummary && globalKasSummary != null && (
        globalKasSummary.updatedByName.isNotBlank() ||
            globalKasSummary.effectiveAllTimePaidTotal > 0L ||
            globalKasSummary.paidByMonth.isNotEmpty()
        )
    val paidDuesAllTime = if (hasLiveGlobalSummary) {
        globalKasSummary!!.effectiveAllTimePaidTotal
    } else {
        payments.filter { it.status == "paid" }.sumOf { it.amount }
    }
    val paidDuesMonth = if (hasLiveGlobalSummary) {
        globalKasSummary!!.paidByMonth[selectedMonth] ?: 0L
    } else {
        payments.filter { it.status == "paid" && it.month == selectedMonth }.sumOf { it.amount }
    }

    val kasBlokAll = entries.filter { it.kind == "kas_blok" }.sumOf { it.amount }
    val manualMasukAll = entries.filter { it.kind == "masuk" }.sumOf { it.amount }
    val keluarAll = entries.filter { it.kind == "keluar" }.sumOf { it.amount }

    val balance = (kasBlokAll + manualMasukAll + paidDuesAllTime) - keluarAll

    val monthEntries = entries.filter { it.month == selectedMonth }
    val monthMasuk = monthEntries.filter { it.kind == "masuk" }.sumOf { it.amount } + paidDuesMonth
    val monthKeluar = monthEntries.filter { it.kind == "keluar" }.sumOf { it.amount }
    val monthKas = monthEntries.filter { it.kind == "kas_blok" }.sumOf { it.amount }

    val plannedTotal = budgetPlans.sumOf { it.plannedAmount }
    val realizedTotal = budgetPlans.sumOf { it.realizedAmount }

    return FinanceSummary(
        selectedMonth = selectedMonth,
        totalIuranPaidAllTime = paidDuesAllTime,
        totalKasBlokInitial = kasBlokAll,
        totalManualMasuk = manualMasukAll,
        totalKeluar = keluarAll,
        currentKasBalance = balance,
        monthMasukTotal = monthMasuk,
        monthKeluarTotal = monthKeluar,
        monthKasBlokTotal = monthKas,
        totalPlannedBudget = plannedTotal,
        totalRealizedBudget = realizedTotal
    )
}

data class MonthlyKasPoint(
    val monthCode: String,
    val shortLabel: String,
    val fullLabel: String,
    val masukAmount: Long,
    val keluarAmount: Long,
    val kasInitialAmount: Long,
    val netDelta: Long,
    val runningBalance: Long
)

fun computeMonthlyKasTimeline(
    selectedMonth: String,
    entries: List<FinanceEntry>,
    payments: List<Payment>,
    monthWindowSize: Int = 6,
    globalKasSummary: GlobalKasSummary? = null,
    useGlobalSummary: Boolean = false
): List<MonthlyKasPoint> {
    val hasLiveGlobalSummary = useGlobalSummary && globalKasSummary != null && (
        globalKasSummary.updatedByName.isNotBlank() ||
            globalKasSummary.effectiveAllTimePaidTotal > 0L ||
            globalKasSummary.paidByMonth.isNotEmpty()
        )
    val (selYear, selMonthNum) = parsePeriodCode(selectedMonth)
    val count = monthWindowSize.coerceIn(3, 12)
    val rawOffsets = (-(count - 1)..0).map { offset ->
        val totalIdx = (selYear * 12 + (selMonthNum - 1)) + offset
        val y = totalIdx / 12
        val m = (totalIdx % 12) + 1
        y to m
    }
    val valid = rawOffsets.filter { (y, m) -> isWithinBillingHorizon(y, m) }
    val finalPairs = if (valid.size >= 3) {
        valid
    } else {
        (1..count).map { m -> MIN_BILLING_YEAR to m }
    }
    val periodCodes = finalPairs.map { (y, m) -> formatPeriodCode(y, m) }
    val firstPeriod = periodCodes.first()

    // Cumulative balance strictly before the displayed window
    val priorEntriesMasuk = entries.filter { it.month < firstPeriod && it.kind == "masuk" }.sumOf { it.amount }
    val priorEntriesKas = entries.filter { it.month < firstPeriod && it.kind == "kas_blok" }.sumOf { it.amount }
    val priorEntriesKeluar = entries.filter { it.month < firstPeriod && it.kind == "keluar" }.sumOf { it.amount }
    val priorPaidDues = if (hasLiveGlobalSummary) {
        globalKasSummary!!.paidByMonth.entries
            .filter { it.key < firstPeriod }
            .sumOf { it.value }
    } else {
        payments.filter { it.month < firstPeriod && it.status == "paid" }.sumOf { it.amount }
    }
    var running = (priorEntriesKas + priorEntriesMasuk + priorPaidDues) - priorEntriesKeluar

    return periodCodes.map { code ->
        val (_, mNum) = parsePeriodCode(code)
        val mEntries = entries.filter { it.month == code }
        val kasInit = mEntries.filter { it.kind == "kas_blok" }.sumOf { it.amount }
        val manualIn = mEntries.filter { it.kind == "masuk" }.sumOf { it.amount }
        val duesIn = if (hasLiveGlobalSummary) {
            globalKasSummary!!.paidByMonth[code] ?: 0L
        } else {
            payments.filter { it.month == code && it.status == "paid" }.sumOf { it.amount }
        }
        val totalIn = manualIn + duesIn
        val totalOut = mEntries.filter { it.kind == "keluar" }.sumOf { it.amount }
        val net = (kasInit + totalIn) - totalOut
        running += net
        MonthlyKasPoint(
            monthCode = code,
            shortLabel = INDONESIAN_MONTHS_SHORT.getOrElse(mNum - 1) { "Jan" },
            fullLabel = monthLabel(code),
            masukAmount = totalIn,
            keluarAmount = totalOut,
            kasInitialAmount = kasInit,
            netDelta = net,
            runningBalance = running
        )
    }
}

enum class PushEventType(
    val wireValue: String,
    val label: String,
    val defaultTargetTab: String
) {
    ANNOUNCEMENT("announcement", "Pengumuman Baru", "INFO"),
    PAYMENT_REMINDER("payment_reminder", "Pengingat Iuran", "PAY"),
    SYSTEM_UPDATE("system_update", "Update Sistem", "ACCOUNT");

    companion object {
        fun fromWire(value: String): PushEventType =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: ANNOUNCEMENT
    }
}

@Keep
@IgnoreExtraProperties
data class FcmDeviceToken(
    val uid: String = "",
    val token: String = "",
    val platform: String = "android",
    val role: String = "member",
    val announcementsEnabled: Boolean = true,
    val paymentRemindersEnabled: Boolean = true,
    val systemUpdatesEnabled: Boolean = true,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PushNotificationDispatch(
    @DocumentId val id: String = "",
    val title: String = "",
    val message: String = "",
    val eventType: String = "announcement",
    val targetScope: String = "all",
    val targetTab: String = "INFO",
    val authorUid: String = "",
    val authorName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class KasSyncIntegrityState(val label: String) {
    SYNCED("Tersinkron Live"),
    STALE("Perlu Sinkronisasi"),
    SYNCING("Menyinkronkan"),
    MANUAL_LOCAL("Mode Lokal Manual"),
    OFFLINE("Mode Offline")
}

data class SyncAuditCollectionItem(
    val key: String,
    val label: String,
    val localSummary: String,
    val serverSummary: String,
    val isMatched: Boolean,
    val lastSyncedAtMillis: Long = 0L
)

data class KasSyncAuditReport(
    val integrityState: KasSyncIntegrityState = KasSyncIntegrityState.SYNCED,
    val lastSuccessfulSyncAtMillis: Long = 0L,
    val lastAuditCheckedAtMillis: Long = 0L,
    val lastSyncedActorName: String = "",
    val kasPolicyTitle: String = "Sistem Kas Blok CE PSA",
    val kasPolicyUpdatedLabel: String = "",
    val serverKasBalance: Long = 0L,
    val localKasBalance: Long = 0L,
    val serverPaidTotal: Long = 0L,
    val localPaidTotal: Long = 0L,
    val items: List<SyncAuditCollectionItem> = emptyList(),
    val statusMessage: String = "Menunggu pemeriksaan sinkronisasi dengan Server Firestore."
) {
    val hasDiscrepancy: Boolean
        get() = integrityState == KasSyncIntegrityState.STALE || items.any { !it.isMatched }
}

fun formatSyncAuditTimestamp(epochMillis: Long): String {
    if (epochMillis <= 0L) return "Belum ada sinkronisasi"
    return SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale("id", "ID")).format(Date(epochMillis))
}

fun buildKasSyncAuditComparison(
    localSettings: SystemSettings,
    serverSettings: SystemSettings,
    localKasSummary: GlobalKasSummary,
    serverKasSummary: GlobalKasSummary,
    localEntries: List<FinanceEntry>,
    serverEntries: List<FinanceEntry>,
    localBudgetPlans: List<BudgetPlan>,
    serverBudgetPlans: List<BudgetPlan>,
    localPaidDuesOverride: Long? = null,
    selectedMonth: String = currentBillingPeriodCode(),
    checkedAtMillis: Long = System.currentTimeMillis(),
    lastSuccessfulSyncAtMillis: Long = 0L,
    forcedOverwriteApplied: Boolean = false
): KasSyncAuditReport {
    val effectiveLocalPaid = localPaidDuesOverride ?: localKasSummary.effectiveAllTimePaidTotal
    val effectiveServerPaid = serverKasSummary.effectiveAllTimePaidTotal

    val localSummaryComputed = computeFinanceSummary(
        selectedMonth = selectedMonth,
        entries = localEntries,
        payments = emptyList(),
        budgetPlans = localBudgetPlans,
        globalKasSummary = localKasSummary.copy(allTimePaidTotal = effectiveLocalPaid),
        useGlobalSummary = true
    )
    val serverSummaryComputed = computeFinanceSummary(
        selectedMonth = selectedMonth,
        entries = serverEntries,
        payments = emptyList(),
        budgetPlans = serverBudgetPlans,
        globalKasSummary = serverKasSummary,
        useGlobalSummary = true
    )

    val settingsMatched = localSettings.kasSystemTitle.trim() == serverSettings.kasSystemTitle.trim() &&
        localSettings.kasSystemNote.trim() == serverSettings.kasSystemNote.trim() &&
        localSettings.iuranAmount == serverSettings.iuranAmount &&
        localSettings.hidmatAmount == serverSettings.hidmatAmount

    val kasSummaryMatched = effectiveLocalPaid == effectiveServerPaid &&
        localKasSummary.paidByMonth == serverKasSummary.paidByMonth

    val localEntryIdsAndAmounts = localEntries.associate { it.id to (it.kind to it.amount) }
    val serverEntryIdsAndAmounts = serverEntries.associate { it.id to (it.kind to it.amount) }
    val entriesMatched = localEntryIdsAndAmounts == serverEntryIdsAndAmounts

    val localPlanMap = localBudgetPlans.associate { it.id to (it.plannedAmount to it.realizedAmount) }
    val serverPlanMap = serverBudgetPlans.associate { it.id to (it.plannedAmount to it.realizedAmount) }
    val budgetsMatched = localPlanMap == serverPlanMap

    val syncTs = if (forcedOverwriteApplied) checkedAtMillis else lastSuccessfulSyncAtMillis
    val items = listOf(
        SyncAuditCollectionItem(
            key = "system_settings_config",
            label = "Sistem Kas Global (Catatan Tertulis)",
            localSummary = "${localSettings.kasSystemTitle.ifBlank { "Sistem Kas" }} (${localSettings.kasSystemNote.length} kr)",
            serverSummary = "${serverSettings.kasSystemTitle.ifBlank { "Sistem Kas" }} (${serverSettings.kasSystemNote.length} kr)",
            isMatched = forcedOverwriteApplied || settingsMatched,
            lastSyncedAtMillis = syncTs
        ),
        SyncAuditCollectionItem(
            key = "system_settings_kas_summary",
            label = "Agregat Iuran Terkumpul Blok",
            localSummary = formatRupiah(effectiveLocalPaid),
            serverSummary = formatRupiah(effectiveServerPaid),
            isMatched = forcedOverwriteApplied || kasSummaryMatched,
            lastSyncedAtMillis = syncTs
        ),
        SyncAuditCollectionItem(
            key = "finance_entries",
            label = "Buku Kas (Masuk, Keluar & Kas Awal)",
            localSummary = "${localEntries.size} entri • Net ${formatRupiah(localSummaryComputed.totalKasBlokInitial + localSummaryComputed.totalManualMasuk - localSummaryComputed.totalKeluar)}",
            serverSummary = "${serverEntries.size} entri • Net ${formatRupiah(serverSummaryComputed.totalKasBlokInitial + serverSummaryComputed.totalManualMasuk - serverSummaryComputed.totalKeluar)}",
            isMatched = forcedOverwriteApplied || entriesMatched,
            lastSyncedAtMillis = syncTs
        ),
        SyncAuditCollectionItem(
            key = "budget_plans",
            label = "Rencana Anggaran Blok (RAB)",
            localSummary = "${localBudgetPlans.size} program • ${formatRupiah(localSummaryComputed.totalPlannedBudget)}",
            serverSummary = "${serverBudgetPlans.size} program • ${formatRupiah(serverSummaryComputed.totalPlannedBudget)}",
            isMatched = forcedOverwriteApplied || budgetsMatched,
            lastSyncedAtMillis = syncTs
        )
    )

    val allMatched = forcedOverwriteApplied || items.all { it.isMatched }
    val integrity = if (allMatched) KasSyncIntegrityState.SYNCED else KasSyncIntegrityState.STALE
    val msg = when {
        forcedOverwriteApplied -> "Cache Room ditimpa ulang & tersinkron 100% dengan Server Firestore."
        allMatched -> "Data cache Room lokal sama persis dengan Server Firestore."
        else -> "Terdeteksi perbedaan antara cache Room lokal dan Server Firestore. Tarik ke bawah untuk menyinkronkan."
    }

    return KasSyncAuditReport(
        integrityState = integrity,
        lastSuccessfulSyncAtMillis = syncTs,
        lastAuditCheckedAtMillis = checkedAtMillis,
        lastSyncedActorName = serverKasSummary.updatedByName.ifBlank { serverSettings.kasSystemUpdatedBy },
        kasPolicyTitle = serverSettings.kasSystemTitle.ifBlank { "Sistem Kas Blok CE PSA" },
        kasPolicyUpdatedLabel = serverSettings.kasSystemUpdatedLabel,
        serverKasBalance = serverSummaryComputed.currentKasBalance,
        localKasBalance = if (forcedOverwriteApplied) serverSummaryComputed.currentKasBalance else localSummaryComputed.currentKasBalance,
        serverPaidTotal = effectiveServerPaid,
        localPaidTotal = if (forcedOverwriteApplied) effectiveServerPaid else effectiveLocalPaid,
        items = items,
        statusMessage = msg
    )
}



