package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Announcement
import com.example.data.model.BudgetPlan
import com.example.data.model.FinanceEntry
import com.example.data.model.PRIMARY_ADMIN_EMAIL
import com.example.data.model.Payment
import com.example.data.model.PaymentPackage
import com.example.data.model.PushEventType
import com.example.data.model.PushNotificationDispatch
import com.example.data.model.Resident
import com.example.data.model.SystemSettings
import com.example.notification.BlokCePushManager
import com.example.notification.HimbauanNotificationHelper
import com.example.security.BiometricAvailability
import com.example.security.BiometricSecurityState
import com.example.ui.components.AppLaunchSplashOverlay
import com.example.ui.screens.AccountTab
import com.example.ui.screens.AdminWargaTab
import com.example.ui.screens.HomeTab
import com.example.ui.screens.InfoTab
import com.example.ui.screens.KeuanganTab
import com.example.ui.screens.PayTab
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.BlokCePsaTheme
import com.example.ui.viewmodel.MainUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PushNotificationAndSplashTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = ApplicationProvider.getApplicationContext()
        appContext.getSharedPreferences("blok_ce_fcm_push_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        appContext.getSharedPreferences("blok_ce_himbauan_notif_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun samplePrimaryAdmin(): Resident = Resident(
        id = "uid_primary_admin",
        username = "admin.blokce",
        name = "Khoerul Primary Admin",
        email = PRIMARY_ADMIN_EMAIL,
        house = "Blok CE-01",
        phone = "08120000001",
        role = "admin",
        roleLabel = "Admin Utama",
        hidmatEnabled = true
    )

    private fun samplePengurusBlok(): Resident = Resident(
        id = "uid_pengurus_blok",
        username = "pengurus.ce02",
        name = "Hendra Pengurus",
        email = "hendra.pengurus@gmail.com",
        house = "Blok CE-02",
        phone = "08120000002",
        role = "admin",
        roleLabel = "Pengurus Blok",
        hidmatEnabled = true
    )

    private fun sampleWarga(): Resident = Resident(
        id = "uid_warga_08",
        username = "sari.ce08",
        name = "Sari Wulandari",
        email = "sari.ce08@gmail.com",
        house = "Blok CE-08",
        phone = "08120000008",
        role = "member",
        roleLabel = "Warga / Member",
        hidmatEnabled = true
    )

    @Test
    fun appLaunchSplashOverlay_displaysMinimalistBrandingAndHidesWhenInvisible() {
        var visible by mutableStateOf(true)

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                AppLaunchSplashOverlay(visible = visible)
            }
        }

        composeRule.mainClock.advanceTimeBy(700)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("app_launch_splash_overlay").assertIsDisplayed()
        composeRule.onNodeWithText("Blok CE PSA").assertIsDisplayed()
        composeRule.onNodeWithText("Paguyuban Warga Silih Asih").assertIsDisplayed()
        composeRule.onNodeWithText("Menyiapkan portal warga...").assertIsDisplayed()

        visible = false
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("app_launch_splash_overlay").fetchSemanticsNodes().size)
    }

    @Test
    fun blokCePushManager_andHelper_persistPreferencesAndRespectDisabledCategories() {
        val app = appContext as Application
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        // Default all categories enabled
        val initial = BlokCePushManager.getPreferences(appContext)
        assertTrue(initial.announcementsEnabled)
        assertTrue(initial.paymentRemindersEnabled)
        assertTrue(initial.systemUpdatesEnabled)

        // Token storage trims & records sync timestamp
        BlokCePushManager.saveTokenLocally(appContext, "  fcm_token_sample_abc123  ")
        val afterToken = BlokCePushManager.getPreferences(appContext)
        assertEquals("fcm_token_sample_abc123", afterToken.cachedToken)
        assertTrue(afterToken.lastSyncedAtMillis > 0L)

        // Toggle PAYMENT_REMINDER off -> non-forced dispatch must return false
        BlokCePushManager.setCategoryEnabled(appContext, PushEventType.PAYMENT_REMINDER, false)
        assertFalse(BlokCePushManager.isCategoryEnabled(appContext, PushEventType.PAYMENT_REMINDER))
        val blocked = HimbauanNotificationHelper.dispatchPushNotification(
            context = appContext,
            alertKey = "push_due_test_1",
            title = "Pengingat Iuran",
            message = "Iuran bulan ini belum dibayar.",
            eventType = PushEventType.PAYMENT_REMINDER,
            forceNotify = false
        )
        assertFalse(blocked)

        // Enabled category (SYSTEM_UPDATE) dispatches notification & creates system channel
        val dispatched = HimbauanNotificationHelper.dispatchPushNotification(
            context = appContext,
            alertKey = "push_sys_test_1",
            title = "Pembaruan Sistem Portal",
            message = "Fitur QRIS cepat telah tersedia.",
            eventType = PushEventType.SYSTEM_UPDATE,
            forceNotify = false
        )
        assertTrue(dispatched)

        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = Shadows.shadowOf(nm)
        assertTrue(shadowNm.allNotifications.isNotEmpty())
        assertNotNull(nm.getNotificationChannel(HimbauanNotificationHelper.SYSTEM_UPDATE_CHANNEL_ID))
        assertNotNull(nm.getNotificationChannel(HimbauanNotificationHelper.DEADLINE_CHANNEL_ID))
        assertNotNull(nm.getNotificationChannel(HimbauanNotificationHelper.CHANNEL_ID))
    }

    @Test
    fun accountTab_fcmPreferencesCard_hiddenForWarga_andTogglesForAdmin() {
        val app = appContext as Application
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        var syncCallCount = 0
        var activeResident by mutableStateOf(sampleWarga())
        val sampleLogs = listOf(
            com.example.data.repository.AuthDiagnosticLogEntry(
                id = 1L,
                timestampMillis = 1_700_000_000_000L,
                category = com.example.data.repository.AuthLogCategory.FIREBASE_AUTH_STATE,
                severity = com.example.data.repository.AuthLogSeverity.WARNING,
                event = "TEST_LOG",
                detail = "Sample auth diagnostic entry"
            )
        )

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        AccountTab(
                            state = MainUiState(
                                isLoading = false,
                                currentResident = activeResident,
                                fcmTokenSynced = true,
                                authDiagnosticLogs = sampleLogs
                            ),
                            onSaveProfile = { _, _, _, _, _ -> },
                            onSaveSettings = {},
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
                            onSyncFcmPreferences = { syncCallCount++ },
                            onSignOut = {}
                        )
                    }
                }
            }
        }

        // Warga must NOT see Auth Diagnostics, FCM Preferences, or Dues Deadline settings
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("fcm_push_preferences_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("dues_deadline_notifier_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("auth_diagnostics_card").fetchSemanticsNodes().size)

        // Admin (Pengurus Blok) sees all 3 cards and can toggle + sync FCM preferences
        activeResident = samplePengurusBlok()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dues_deadline_notifier_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("fcm_push_preferences_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_diagnostics_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Terhubung").performScrollTo().assertIsDisplayed()

        // Toggle all three FCM categories
        composeRule.onNodeWithTag("toggle_fcm_announcements").performScrollTo().performClick()
        composeRule.onNodeWithTag("toggle_fcm_payment_reminders").performScrollTo().performClick()
        composeRule.onNodeWithTag("toggle_fcm_system_updates").performScrollTo().performClick()
        composeRule.waitForIdle()

        val prefsAfterToggle = BlokCePushManager.getPreferences(appContext)
        assertFalse(prefsAfterToggle.announcementsEnabled)
        assertFalse(prefsAfterToggle.paymentRemindersEnabled)
        assertFalse(prefsAfterToggle.systemUpdatesEnabled)
        assertEquals(3, syncCallCount)

        // Manual sync button
        composeRule.onNodeWithTag("sync_fcm_preferences_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(4, syncCallCount)
    }

    @Test
    fun adminWargaTab_pushCenter_validatesAndDispatchesAllEventTypes() {
        val dispatchedList = mutableListOf<Triple<String, PushEventType, String>>()
        val shownMessages = mutableListOf<String>()

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        AdminWargaTab(
                            state = MainUiState(
                                isLoading = false,
                                currentResident = samplePrimaryAdmin(),
                                selectedMonth = "2026-11",
                                pushNotifications = listOf(
                                    PushNotificationDispatch(
                                        id = "pn_1",
                                        title = "Kerja Bakti Blok CE",
                                        message = "Minggu pagi pukul 07.00 WIB",
                                        eventType = PushEventType.ANNOUNCEMENT.wireValue,
                                        targetScope = "all"
                                    )
                                )
                            ),
                            onSetFilter = {},
                            onSetSearch = {},
                            onVerifyPayment = {},
                            onRejectPayment = {},
                            onMarkPaid = { _, _ -> },
                            onToggleHidmat = { _, _ -> },
                            onEditResidentProfile = { _, _, _, _, _, _, _, _ -> },
                            onSetResidentRole = { _, _, _ -> },
                            onDeleteResident = {},
                            onSaveSettings = {},
                            onNavigateToInfo = {},
                            onPushBlast = {},
                            onToggleReminder = {},
                            onGenerateMonthlyBills = {},
                            onToggleDanaAutoVerify = {},
                            onVerifyLiveDanaManual = { _, _, _ -> },
                            onClearDanaLiveEvents = {},
                            onSaveWebhookConfig = { _, _, _, _ -> },
                            onTestWebhookPing = { _, _ -> },
                            onVerifyWebhookEventManual = { _, _, _ -> },
                            onDeleteWebhookEvent = {},
                            onBuildCsv = { "" },
                            onBuildFundRecapCsv = { "" },
                            onSendCustomPush = { title, _, type, scope ->
                                dispatchedList.add(Triple(title, type, scope))
                            },
                            onShowMessage = { shownMessages.add(it) }
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_subtab_sistem").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("admin_push_center_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Kerja Bakti Blok CE").performScrollTo().assertIsDisplayed()

        // Blank fields show validation message without sending
        composeRule.onNodeWithTag("admin_send_push_notification_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("Judul dan pesan push notifikasi wajib diisi."), shownMessages)
        assertTrue(dispatchedList.isEmpty())

        // Send Payment Reminder to Unpaid residents
        composeRule.onNodeWithTag("push_type_payment_reminder").performScrollTo().performClick()
        composeRule.onNodeWithTag("push_target_unpaid").performScrollTo().performClick()
        composeRule.onNodeWithTag("admin_push_title_input").performScrollTo().performTextInput("Jatuh Tempo Iuran")
        composeRule.onNodeWithTag("admin_push_message_input").performScrollTo().performTextInput("Mohon lunasi sebelum tanggal 10.")
        composeRule.onNodeWithTag("admin_send_push_notification_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(1, dispatchedList.size)
        assertEquals(Triple("Jatuh Tempo Iuran", PushEventType.PAYMENT_REMINDER, "unpaid"), dispatchedList.first())

        // Send System Update to Admins
        composeRule.onNodeWithTag("push_type_system_update").performScrollTo().performClick()
        composeRule.onNodeWithTag("push_target_admins").performScrollTo().performClick()
        composeRule.onNodeWithTag("admin_push_title_input").performScrollTo().performTextInput("Update Portal v2.4")
        composeRule.onNodeWithTag("admin_push_message_input").performScrollTo().performTextInput("Sinkronisasi FCM aktif.")
        composeRule.onNodeWithTag("admin_send_push_notification_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(2, dispatchedList.size)
        assertEquals(Triple("Update Portal v2.4", PushEventType.SYSTEM_UPDATE, "admins"), dispatchedList[1])
    }

    @Test
    fun adminWargaTab_pushCenter_templatesPreviewAndEmptyState_renderInDarkTheme() {
        val dispatchedList = mutableListOf<Triple<String, PushEventType, String>>()

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.DARK) {
                Box(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        AdminWargaTab(
                            state = MainUiState(
                                isLoading = false,
                                currentResident = samplePrimaryAdmin(),
                                allResidents = listOf(samplePrimaryAdmin(), sampleWarga()),
                                selectedMonth = "2026-11",
                                pushNotifications = emptyList()
                            ),
                            onSetFilter = {},
                            onSetSearch = {},
                            onVerifyPayment = {},
                            onRejectPayment = {},
                            onMarkPaid = { _, _ -> },
                            onToggleHidmat = { _, _ -> },
                            onEditResidentProfile = { _, _, _, _, _, _, _, _ -> },
                            onSetResidentRole = { _, _, _ -> },
                            onDeleteResident = {},
                            onSaveSettings = {},
                            onNavigateToInfo = {},
                            onPushBlast = {},
                            onToggleReminder = {},
                            onGenerateMonthlyBills = {},
                            onToggleDanaAutoVerify = {},
                            onVerifyLiveDanaManual = { _, _, _ -> },
                            onClearDanaLiveEvents = {},
                            onSaveWebhookConfig = { _, _, _, _ -> },
                            onTestWebhookPing = { _, _ -> },
                            onVerifyWebhookEventManual = { _, _, _ -> },
                            onDeleteWebhookEvent = {},
                            onBuildCsv = { "" },
                            onBuildFundRecapCsv = { "" },
                            onSendCustomPush = { title, _, type, scope ->
                                dispatchedList.add(Triple(title, type, scope))
                            },
                            onShowMessage = {}
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_subtab_sistem").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("admin_push_center_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Siap").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1 penerima").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("0 tercatat").performScrollTo().assertIsDisplayed()

        // Tap quick template -> populates composer and shows live preview
        composeRule.onNodeWithTag("push_template_0").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(450)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pratinjau Push • Blok CE PSA").performScrollTo().assertIsDisplayed()

        // Dispatch populated template
        composeRule.onNodeWithTag("admin_send_push_notification_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, dispatchedList.size)
        assertEquals(
            Triple("Undangan Kerja Bakti Blok CE", PushEventType.ANNOUNCEMENT, "all"),
            dispatchedList.first()
        )
    }

    @Test
    fun allRolesAndBothThemes_renderCleanlyAndEnforcePermissionBoundaries() {
        val warga = sampleWarga()
        val pengurus = samplePengurusBlok()
        val primaryAdmin = samplePrimaryAdmin()
        val settings = SystemSettings(
            blokName = "Blok CE PSA",
            subtitle = "Paguyuban Warga Silih Asih",
            danaNumber = "085263195072",
            danaAccountName = "Bendahara Blok CE PSA",
            iuranAmount = 50_000L,
            hidmatAmount = 25_000L
        )
        val payments = listOf(
            Payment(
                id = "pay_1",
                userId = warga.id,
                type = "iuran",
                month = "2026-11",
                amount = 50_000L,
                status = "paid",
                method = "DANA QRIS"
            )
        )
        val announcements = listOf(
            Announcement(
                id = "ann_1",
                title = "Kerja Bakti Blok CE",
                category = "Kegiatan",
                content = "Pukul 07.00 WIB di lapangan Blok CE.",
                urgent = true
            )
        )
        val financeEntries = listOf(
            FinanceEntry(
                id = "fin_1",
                kind = "kas_awal",
                title = "Saldo Awal Kas",
                category = "Saldo Awal",
                amount = 2_000_000L,
                month = "2026-11"
            )
        )
        val budgetPlans = listOf(
            BudgetPlan(
                id = "rab_1",
                title = "Perawatan Lampu Jalan",
                category = "Infrastruktur",
                month = "2026-11",
                plannedAmount = 300_000L,
                realizedAmount = 150_000L,
                status = "in_progress"
            )
        )

        var currentResident by mutableStateOf(warga)
        var themeMode by mutableStateOf(AppThemeMode.DARK)
        var activeSection by mutableStateOf("HOME")

        composeRule.setContent {
            BlokCePsaTheme(themeMode = themeMode) {
                val uiState = MainUiState(
                    isLoading = false,
                    currentResident = currentResident,
                    allResidents = listOf(primaryAdmin, pengurus, warga),
                    userPayments = payments,
                    allPayments = payments,
                    announcements = announcements,
                    financeEntries = financeEntries,
                    budgetPlans = budgetPlans,
                    settings = settings,
                    selectedMonth = "2026-11",
                    selectedPayPackage = PaymentPackage.HIDMAT
                )
                Box(modifier = Modifier.width(380.dp)) {
                    androidx.compose.runtime.key(currentResident.id, themeMode, activeSection) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            when (activeSection) {
                                "HOME" -> HomeTab(
                                    state = uiState,
                                    onNavigateTab = {},
                                    onOpenQrisScanner = {}
                                )
                                "PAY" -> PayTab(
                                    state = uiState,
                                    onSelectPackage = {},
                                    onCopyDana = {},
                                    onOpenDanaApp = {},
                                    onOpenQrisZoom = {},
                                    onOpenQrisScanner = {},
                                    onClearScannedQris = {},
                                    onSubmitPayment = { _, _ -> }
                                )
                                "KEUANGAN" -> KeuanganTab(
                                    state = uiState,
                                    onSaveFinanceEntry = { _, _, _, _, _, _, _ -> },
                                    onDeleteFinanceEntry = {},
                                    onSaveBudgetPlan = { _, _, _, _, _, _, _, _ -> },
                                    onDeleteBudgetPlan = {}
                                )
                                "INFO" -> InfoTab(
                                    state = uiState,
                                    onSaveAnnouncement = { _, _, _, _, _, _ -> },
                                    onDeleteAnnouncement = {},
                                    onOpenFaq = {}
                                )
                                "ADMIN" -> AdminWargaTab(
                                    state = uiState,
                                    onSetFilter = {},
                                    onSetSearch = {},
                                    onVerifyPayment = {},
                                    onRejectPayment = {},
                                    onMarkPaid = { _, _ -> },
                                    onToggleHidmat = { _, _ -> },
                                    onEditResidentProfile = { _, _, _, _, _, _, _, _ -> },
                                    onSetResidentRole = { _, _, _ -> },
                                    onDeleteResident = {},
                                    onSaveSettings = {},
                                    onNavigateToInfo = {},
                                    onPushBlast = {},
                                    onToggleReminder = {},
                                    onGenerateMonthlyBills = {},
                                    onToggleDanaAutoVerify = {},
                                    onVerifyLiveDanaManual = { _, _, _ -> },
                                    onClearDanaLiveEvents = {},
                                    onSaveWebhookConfig = { _, _, _, _ -> },
                                    onTestWebhookPing = { _, _ -> },
                                    onVerifyWebhookEventManual = { _, _, _ -> },
                                    onDeleteWebhookEvent = {},
                                    onBuildCsv = { "" },
                                    onBuildFundRecapCsv = { "" },
                                    onShowMessage = {}
                                )
                                "ACCOUNT" -> AccountTab(
                                    state = uiState,
                                    onSaveProfile = { _, _, _, _, _ -> },
                                    onSaveSettings = {},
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
                                    onSignOut = {}
                                )
                            }
                        }
                    }
                }
            }
        }

        // 1. Warga (Dark Theme) -> renders Home/Pay/Keuangan/Info/Account; no Admin screen or Primary Admin controls
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("annual_iuran_summary_card").performScrollTo().assertIsDisplayed()
        activeSection = "PAY"
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("submit_payment_button").performScrollTo().assertIsDisplayed()
        activeSection = "KEUANGAN"
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("add_incoming_fund_button").fetchSemanticsNodes().size)
        activeSection = "INFO"
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("add_announcement_button").fetchSemanticsNodes().size)
        activeSection = "ADMIN"
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("admin_subtab_ringkasan").fetchSemanticsNodes().size)
        activeSection = "ACCOUNT"
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("fcm_push_preferences_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("dues_deadline_notifier_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("auth_diagnostics_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("save_system_settings_button").fetchSemanticsNodes().size)

        // 2. Pengurus Blok (Light Theme) -> gets Info write + Admin Ringkasan/Warga/Peran + Admin-only Account cards; NO Sistem/Live Monitor/AccountsManager
        currentResident = pengurus
        themeMode = AppThemeMode.LIGHT
        activeSection = "ACCOUNT"
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dues_deadline_notifier_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("fcm_push_preferences_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_diagnostics_card").performScrollTo().assertIsDisplayed()
        activeSection = "INFO"
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add_announcement_button").performScrollTo().assertIsDisplayed()
        activeSection = "ADMIN"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_subtab_ringkasan").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_subtab_warga").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_subtab_peran").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("admin_subtab_sistem").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("admin_subtab_live_monitor").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("admin_subtab_warga").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(450)
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("admin_utama_accounts_launch_card").fetchSemanticsNodes().size)

        // 3. Admin Utama (Dark Theme) -> full access across Keuangan, Admin Sistem/Live Monitor/Accounts, & Account Settings
        currentResident = primaryAdmin
        themeMode = AppThemeMode.DARK
        activeSection = "KEUANGAN"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add_incoming_fund_button").performScrollTo().assertIsDisplayed()
        activeSection = "ADMIN"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_subtab_sistem").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_subtab_live_monitor").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_subtab_warga").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(700)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_admin_accounts_screen_button").performScrollTo().assertIsDisplayed()
        activeSection = "ACCOUNT"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dues_deadline_notifier_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("fcm_push_preferences_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_diagnostics_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("save_system_settings_button").performScrollTo().assertIsDisplayed()
    }
}
