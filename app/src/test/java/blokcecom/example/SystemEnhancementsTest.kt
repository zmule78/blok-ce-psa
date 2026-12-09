package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.OutputStream
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.data.export.FinanceReportExporter
import com.example.data.model.AdminInvite
import com.example.data.model.BudgetPlan
import com.example.data.model.DuesStatus
import com.example.data.model.FinanceEntry
import com.example.data.model.GlobalKasSummary
import com.example.data.model.PRIMARY_ADMIN_EMAIL
import com.example.data.model.Payment
import com.example.data.model.Resident
import com.example.data.model.SystemSettings
import com.example.data.model.computeAnnualIuranSummary
import com.example.data.model.computeFundRecap
import com.example.data.model.nextBillingPeriodCode
import com.example.data.model.resolvePeriodWindow
import com.example.data.model.resolveTariffForMonth
import com.example.notification.evaluateDuesDeadlineNotification
import com.example.security.BiometricAvailability
import com.example.security.BiometricSecurityState
import com.example.ui.screens.AccountTab
import com.example.ui.screens.HomeTab
import com.example.ui.screens.KeuanganTab
import com.example.ui.screens.PayTab
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.BlokCePsaTheme
import com.example.ui.viewmodel.MainUiState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@Implements(PdfDocument::class)
class TestShadowPdfDocument {
    @Implementation
    fun __constructor__() {}

    @Implementation
    fun startPage(pageInfo: PdfDocument.PageInfo): PdfDocument.Page {
        val bitmap = Bitmap.createBitmap(
            pageInfo.pageWidth.coerceAtLeast(1),
            pageInfo.pageHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        val ctor = PdfDocument.Page::class.java.getDeclaredConstructor(
            Canvas::class.java,
            PdfDocument.PageInfo::class.java
        )
        ctor.isAccessible = true
        return ctor.newInstance(canvas, pageInfo)
    }

    @Implementation
    fun finishPage(page: PdfDocument.Page) {}

    @Implementation
    fun writeTo(out: OutputStream) {
        out.write("%PDF-1.4\n%BlokCeReceipt\n%%EOF\n".toByteArray(Charsets.US_ASCII))
    }

    @Implementation
    fun close() {}

    @Implementation
    fun finalize() {}
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SystemEnhancementsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleMember(): Resident = Resident(
        id = "uid_member_1",
        username = "budi.ce05",
        name = "Budi Santoso",
        house = "Blok CE-05",
        phone = "081234567890",
        email = "budi@example.com",
        role = "member",
        roleLabel = "Warga / Member",
        hidmatEnabled = true
    )

    private fun samplePrimaryAdmin(): Resident = Resident(
        id = "uid_admin_1",
        username = "admin.utama",
        name = "Khoerul Primary Admin",
        house = "Blok CE-01",
        phone = "081200000001",
        email = PRIMARY_ADMIN_EMAIL,
        role = "admin",
        roleLabel = "Admin Utama",
        hidmatEnabled = false
    )

    @Test
    fun tariffScheduleHelpers_resolvePreviousAndEffectiveMonthsAccurately() {
        val scheduled = SystemSettings(
            iuranAmount = 60_000L,
            hidmatAmount = 30_000L,
            tariffEffectiveMonth = "2027-01",
            previousIuranAmount = 50_000L,
            previousHidmatAmount = 25_000L
        )

        assertEquals(50_000L to 25_000L, resolveTariffForMonth("2026-12", scheduled))
        assertEquals(60_000L to 30_000L, resolveTariffForMonth("2027-01", scheduled))
        assertEquals(60_000L to 30_000L, resolveTariffForMonth("2027-06", scheduled))

        assertEquals("2027-01", nextBillingPeriodCode("2026-12"))
        assertEquals("2026-04", nextBillingPeriodCode("2026-03"))
        assertEquals(listOf("2026-10", "2026-11", "2026-12"), resolvePeriodWindow("2026-12", 3))
        assertEquals(listOf("2026-12", "2027-01", "2027-02"), resolvePeriodWindow("2027-02", 3))

        val member = sampleMember()
        val annual2026 = computeAnnualIuranSummary(
            year = 2026,
            resident = member,
            payments = emptyList(),
            settings = scheduled
        )
        assertEquals(600_000L, annual2026.totalExpectedAmount)

        val fundRecapDec = computeFundRecap(
            month = "2026-12",
            residents = listOf(member),
            payments = emptyList(),
            settings = scheduled
        )
        assertEquals(75_000L, fundRecapDec.expectedMonthTotal)
        assertEquals(75_000L, fundRecapDec.unpaidOutstandingAmount)

        val fundRecapJan = computeFundRecap(
            month = "2027-01",
            residents = listOf(member),
            payments = emptyList(),
            settings = scheduled
        )
        assertEquals(90_000L, fundRecapJan.expectedMonthTotal)
        assertEquals(90_000L, fundRecapJan.unpaidOutstandingAmount)
    }

    @Test
    fun adminInviteExpiration_evaluatesBoundaryConditions() {
        val neverExpires = AdminInvite(code = "CE-INF-01", expiresAtMillis = 0L, used = false)
        assertFalse(neverExpires.isExpired)

        val validFuture = AdminInvite(
            code = "CE-FUT-01",
            expiresAtMillis = System.currentTimeMillis() + 3600_000L,
            used = false
        )
        assertFalse(validFuture.isExpired)

        val expiredPast = AdminInvite(
            code = "CE-PAS-01",
            expiresAtMillis = System.currentTimeMillis() - 60_000L,
            used = false
        )
        assertTrue(expiredPast.isExpired)

        val alreadyUsedPast = AdminInvite(
            code = "CE-USD-01",
            expiresAtMillis = System.currentTimeMillis() - 60_000L,
            used = true
        )
        assertFalse(alreadyUsedPast.isExpired)
    }

    @Test
    fun deadlineNotifier_skipsPendingAndProducesTieredStageKeys() {
        val member = sampleMember()
        val scheduled = SystemSettings(
            iuranAmount = 65_000L,
            hidmatAmount = 30_000L,
            tariffEffectiveMonth = "2027-01",
            previousIuranAmount = 50_000L,
            previousHidmatAmount = 25_000L
        )

        // Pending payments waiting admin verification must NOT trigger unpaid deadline nag
        val pendingPays = listOf(
            Payment(
                id = "p_iuran",
                userId = member.id,
                month = "2026-11",
                type = "iuran",
                amount = 50_000L,
                status = "pending",
                method = "Transfer DANA"
            ),
            Payment(
                id = "p_hidmat",
                userId = member.id,
                month = "2026-11",
                type = "hidmat",
                amount = 25_000L,
                status = "pending",
                method = "Transfer DANA"
            )
        )
        assertNull(
            evaluateDuesDeadlineNotification(
                resident = member,
                monthPayments = pendingPays,
                currentMonth = "2026-11",
                dayOfMonth = 10,
                settings = scheduled,
                dueDayOfMonth = 10
            )
        )

        val early = evaluateDuesDeadlineNotification(member, emptyList(), "2026-11", 5, scheduled, 10)
        val h3Final = evaluateDuesDeadlineNotification(member, emptyList(), "2026-11", 8, scheduled, 10)
        val dueToday = evaluateDuesDeadlineNotification(member, emptyList(), "2026-11", 10, scheduled, 10)
        val overdue3 = evaluateDuesDeadlineNotification(member, emptyList(), "2026-11", 12, scheduled, 10)
        val overdueLate = evaluateDuesDeadlineNotification(member, emptyList(), "2026-11", 16, scheduled, 10)

        assertNotNull(early)
        assertTrue(early!!.alertKey.contains("EARLY_5"))
        assertEquals(75_000L, early.pendingAmount)

        assertNotNull(h3Final)
        assertTrue(h3Final!!.alertKey.contains("H3_FINAL"))

        assertNotNull(dueToday)
        assertTrue(dueToday!!.alertKey.contains("DUE_TODAY"))

        assertNotNull(overdue3)
        assertTrue(overdue3!!.alertKey.contains("OVERDUE_3"))

        assertNotNull(overdueLate)
        assertTrue(overdueLate!!.alertKey.contains("OVERDUE_LATE"))

        // Effective month 2027-01 resolves new tariff 65k + 30k = 95k
        val nextYearEval = evaluateDuesDeadlineNotification(member, emptyList(), "2027-01", 10, scheduled, 10)
        assertEquals(95_000L, nextYearEval!!.pendingAmount)
    }

    @Test
    @Config(sdk = [36], shadows = [TestShadowPdfDocument::class])
    fun exporters_generateValidPdfReceiptBackupJsonAndShareText() {
        val member = sampleMember()
        val settings = SystemSettings(
            blokName = "Blok CE PSA",
            danaNumber = "085263195072",
            danaAccountName = "Bendahara Blok CE",
            iuranAmount = 50_000L,
            hidmatAmount = 25_000L,
            tariffEffectiveMonth = "2027-01",
            previousIuranAmount = 45_000L,
            previousHidmatAmount = 20_000L
        )
        val paidPayment = Payment(
            id = "uid_member_1_2026-11_iuran",
            userId = member.id,
            month = "2026-11",
            type = "iuran",
            amount = 50_000L,
            status = "paid",
            dateLabel = "25 Nov 2026",
            method = "Transfer DANA",
            note = "Lunas November"
        )

        val pdfOut = ByteArrayOutputStream()
        FinanceReportExporter.writePaymentReceiptPdf(pdfOut, paidPayment, member, settings)
        val pdfBytes = pdfOut.toByteArray()
        assertTrue(pdfBytes.size > 10)
        assertEquals("%PDF-", String(pdfBytes, 0, 5, Charsets.US_ASCII))

        val backupJson = FinanceReportExporter.buildFullSystemBackupJson(
            selectedMonth = "2026-11",
            settings = settings,
            globalKasSummary = GlobalKasSummary(
                allTimePaidIuran = 500_000L,
                allTimePaidHidmat = 100_000L,
                allTimePaidTotal = 600_000L
            ),
            residents = listOf(member),
            payments = listOf(paidPayment),
            financeEntries = listOf(
                FinanceEntry(
                    id = "fe_1",
                    kind = "masuk",
                    title = "Donasi Lampu",
                    category = "Donasi",
                    amount = 150_000L,
                    month = "2026-11",
                    dateLabel = "25 Nov 2026"
                )
            ),
            budgetPlans = listOf(
                BudgetPlan(
                    id = "bp_1",
                    title = "Cat Pos Keamanan",
                    category = "Perawatan",
                    month = "2026-11",
                    plannedAmount = 250_000L
                )
            ),
            exportedBy = "Khoerul Admin"
        )
        val parsed = JSONObject(backupJson)
        assertEquals(1, parsed.getInt("schemaVersion"))
        assertEquals("2027-01", parsed.getJSONObject("systemSettings").getString("tariffEffectiveMonth"))
        assertEquals(1, parsed.getJSONArray("residents").length())
        assertEquals(1, parsed.getJSONArray("payments").length())
        assertEquals(1, parsed.getJSONArray("financeEntries").length())
        assertEquals(1, parsed.getJSONArray("budgetPlans").length())

        val annual = computeAnnualIuranSummary(2026, member, listOf(paidPayment), settings)
        val shareText = FinanceReportExporter.buildAnnualIuranShareText(member, annual, settings.blokName)
        assertTrue(shareText.contains("Budi Santoso"))
        assertTrue(shareText.contains("Blok CE-05"))
        assertTrue(shareText.contains("1/12"))
        assertTrue(shareText.contains("Nov: Lunas"))
    }

    @Test
    fun payTabAndHomeTab_renderReceiptPdfForPaidAndShareButton() {
        val member = sampleMember()
        val paidItem = Payment(
            id = "p_paid_nov",
            userId = member.id,
            month = "2026-11",
            type = "iuran",
            amount = 50_000L,
            status = "paid",
            dateLabel = "10 Nov 2026",
            method = "Transfer DANA"
        )
        val pendingItem = Payment(
            id = "p_pending_nov",
            userId = member.id,
            month = "2026-11",
            type = "hidmat",
            amount = 25_000L,
            status = "pending",
            dateLabel = "12 Nov 2026",
            method = "DANA QRIS"
        )
        var shareTriggeredMessage = ""

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    val uiState = MainUiState(
                        isLoading = false,
                        currentResident = member,
                        selectedMonth = "2026-11",
                        settings = SystemSettings(iuranAmount = 50_000L, hidmatAmount = 25_000L),
                        userPayments = listOf(paidItem, pendingItem)
                    )
                    HomeTab(
                        state = uiState,
                        biometricState = BiometricSecurityState(availability = BiometricAvailability.NO_HARDWARE),
                        onNavigateTab = {},
                        onOpenQrisScanner = {},
                        onAnnualSummaryShared = { shareTriggeredMessage = it }
                    )
                    PayTab(
                        state = uiState,
                        onSelectPackage = {},
                        onCopyDana = {},
                        onOpenDanaApp = {},
                        onOpenQrisZoom = {},
                        onOpenQrisScanner = {},
                        onClearScannedQris = {},
                        onSubmitPayment = { _, _ -> }
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("share_annual_iuran_button").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(shareTriggeredMessage.isNotBlank())

        composeRule.onNodeWithTag("download_receipt_pdf_p_paid_nov").performScrollTo().assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithTag("download_receipt_pdf_p_pending_nov").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun keuanganTab_threeMonthPeriodFilter_filtersEntriesProperly() {
        val member = sampleMember()
        val entryJul = FinanceEntry(
            id = "f_jul",
            kind = "masuk",
            title = "Saldo Juli Lama",
            category = "Kas",
            amount = 100_000L,
            month = "2026-07",
            dateLabel = "10 Jul 2026"
        )
        val entryOct = FinanceEntry(
            id = "f_oct",
            kind = "masuk",
            title = "Donasi Oktober",
            category = "Donasi",
            amount = 200_000L,
            month = "2026-10",
            dateLabel = "10 Okt 2026"
        )
        val entryNov = FinanceEntry(
            id = "f_nov",
            kind = "keluar",
            title = "Perawatan November",
            category = "Perawatan",
            amount = 50_000L,
            month = "2026-11",
            dateLabel = "15 Nov 2026"
        )

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    KeuanganTab(
                        state = MainUiState(
                            isLoading = false,
                            currentResident = member,
                            selectedMonth = "2026-11",
                            financeEntries = listOf(entryJul, entryOct, entryNov)
                        ),
                        onSaveFinanceEntry = { _, _, _, _, _, _, _ -> },
                        onDeleteFinanceEntry = {},
                        onSaveBudgetPlan = { _, _, _, _, _, _, _, _ -> },
                        onDeleteBudgetPlan = {}
                    )
                }
            }
        }

        // All periods: all 3 visible
        composeRule.onNodeWithText("Saldo Juli Lama").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Donasi Oktober").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Perawatan November").performScrollTo().assertIsDisplayed()

        // 3 Bulan (Sep, Oct, Nov): Oct & Nov visible, Jul hidden
        composeRule.onNodeWithTag("finance_period_3m_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Donasi Oktober").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Perawatan November").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("finance_entry_f_jul").fetchSemanticsNodes().size)

        // Bulan Dipilih (Nov only): only Nov visible
        composeRule.onNodeWithTag("finance_month_filter_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Perawatan November").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun accountTab_primaryAdminInviteExpiryTariffScheduleAndBackupCardWork() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val admin = samplePrimaryAdmin()
        var capturedExpiryDays = -1
        var capturedSettings: SystemSettings? = null

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Box(
                    modifier = Modifier
                        .width(360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    AccountTab(
                        state = MainUiState(
                            isLoading = false,
                            currentResident = admin,
                            selectedMonth = "2026-11",
                            settings = SystemSettings(iuranAmount = 50_000L, hidmatAmount = 25_000L),
                            adminInvites = listOf(
                                AdminInvite(
                                    code = "CE-ADM-EXP1",
                                    label = "Pengurus Lama",
                                    used = false,
                                    expiresAtMillis = System.currentTimeMillis() - 120_000L
                                )
                            )
                        ),
                        onSaveProfile = { _, _, _, _, _ -> },
                        onSaveSettings = { capturedSettings = it },
                        onCreateAdminInvite = { _, _ -> },
                        onDeleteAdminInvite = {},
                        onRevokeDelegatedAdmin = {},
                        onRedeemAdminInvite = {},
                        onCopyText = { _, _ -> },
                        onFlushOfflineQueue = {},
                        biometricState = BiometricSecurityState(availability = BiometricAvailability.NO_HARDWARE),
                        onTogglePortalBiometric = {},
                        onTogglePaymentBiometric = {},
                        onLockPortalNow = {},
                        onOpenBiometricEnroll = {},
                        onSignOut = {},
                        onCreateAdminInviteWithExpiry = { _, _, days ->
                            capturedExpiryDays = days
                        }
                    )
                }
            }
        }

        // Primary Admin Backup Card is displayed
        composeRule.onNodeWithTag("admin_backup_export_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("export_backup_json_button").performScrollTo().assertIsDisplayed()

        // Invite Expiry selection 30 days & expired invite badge rendering
        composeRule.onNodeWithTag("invite_expiry_30").performScrollTo().performClick()
        composeRule.onNodeWithTag("create_admin_invite_button").performScrollTo().performClick()
        assertEquals(30, capturedExpiryDays)
        composeRule.onNodeWithTag("delete_invite_CE-ADM-EXP1").performScrollTo().assertIsDisplayed()

        // Next month tariff toggle is clickable and saves clean settings when tariff unchanged
        composeRule.onNodeWithTag("tariff_effective_next_month").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_system_settings_button").performScrollTo().performClick()
        assertNotNull(capturedSettings)
    }
}
