package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.model.Announcement
import com.example.data.model.BudgetPlan
import com.example.data.model.FinanceEntry
import com.example.data.model.GlobalKasSummary
import com.example.data.model.KasSyncAuditReport
import com.example.data.model.KasSyncIntegrityState
import com.example.data.model.ManagedAccount
import com.example.data.model.PRIMARY_ADMIN_EMAIL
import com.example.data.model.Payment
import com.example.data.model.PaymentPackage
import com.example.data.model.Resident
import com.example.data.model.SyncAuditCollectionItem
import com.example.data.model.SystemSettings
import com.example.security.BiometricAvailability
import com.example.security.BiometricSecurityState
import com.example.security.PasswordHasher
import com.example.ui.components.AppLaunchSplashOverlay
import com.example.ui.components.OfflineSyncSnackbar
import com.example.ui.screens.AccountTab
import com.example.ui.screens.AdminRoleManagementCard
import com.example.ui.screens.AdminUtamaAccountsScreen
import com.example.ui.screens.AdminWargaTab
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.FaqScreen
import com.example.ui.screens.HomeTab
import com.example.ui.screens.InfoTab
import com.example.ui.screens.KeuanganTab
import com.example.ui.screens.PayTab
import com.example.ui.screens.SyncAuditorScreen
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.BlokCePsaTheme
import com.example.ui.viewmodel.AdminFilter
import com.example.ui.viewmodel.MainTab
import com.example.ui.viewmodel.MainUiState
import com.example.worker.DuesDeadlineNotificationScheduler
import com.example.worker.FirestoreSyncScheduler
import com.example.worker.MonthlyBillingScheduler
import com.example.worker.SyncWorkerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SystemEndToEndComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePrimaryAdmin(): Resident = Resident(
        id = "admin_utama_uid",
        username = "admin.blokce",
        name = "Khoerul Primary Admin",
        email = PRIMARY_ADMIN_EMAIL,
        house = "Blok CE-01",
        phone = "08120000001",
        role = "admin",
        roleLabel = "Admin Utama",
        hidmatEnabled = true
    )

    private fun sampleWargaResident(
        email: String = "warga.ce05@gmail.com",
        hidmatEnabled: Boolean = true
    ): Resident = Resident(
        id = "warga_uid_5",
        username = "budi.ce05",
        name = "Budi Santoso",
        email = email,
        house = "Blok CE-05",
        phone = "08129998887",
        role = "member",
        roleLabel = "Warga / Member",
        hidmatEnabled = hidmatEnabled
    )

    private fun sampleManagedAccount(
        id: String = "acc_ce05",
        username: String = "budi.ce05",
        name: String = "Budi Santoso",
        active: Boolean = true,
        email: String = "",
        emailActivated: Boolean = false
    ): ManagedAccount {
        val salt = PasswordHasher.generateSalt()
        return ManagedAccount(
            id = id,
            accountId = id,
            username = username,
            passwordSalt = salt,
            passwordHash = PasswordHasher.hashPassword("BlokCE123", salt),
            active = active,
            name = name,
            house = "Blok CE-05",
            phone = "08129998887",
            role = "member",
            roleLabel = "Warga / Member",
            hidmatEnabled = true,
            registeredEmail = email,
            emailActivated = emailActivated,
            boundGoogleUid = if (emailActivated) "google_bound_$id" else "",
            createdByUid = "admin_utama_uid"
        )
    }

    @Test
    fun authScreen_modeSwitching_andDirectUsernamePasswordLogin() {
        val portableAccount = sampleManagedAccount(id = "acc_tok", username = "siti.ce11", active = true)
        var authSucceeded = false
        var attemptedUsername = ""
        var attemptedPassword = ""

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    AuthScreen(
                        skipAutoSignIn = true,
                        onManualSignIn = { u, p ->
                            attemptedUsername = u
                            attemptedPassword = p
                            if (u == "siti.ce11" && p == "SandiBaru99") {
                                Result.success(portableAccount)
                            } else {
                                Result.failure(IllegalArgumentException("Username atau password salah / akun belum diaktifkan admin."))
                            }
                        },
                        onAuthSuccess = { authSucceeded = true }
                    )
                }
            }
        }

        // Default Warga + Manual tabs (no token importer button)
        composeRule.onNodeWithTag("auth_mode_warga_tab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("warga_method_manual_tab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("manual_login_button").performScrollTo().assertIsDisplayed()

        // Switch to Google seamless & back
        composeRule.onNodeWithTag("warga_method_google_tab").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("google_sign_in_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("warga_method_manual_tab").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Switch to Admin mode & back
        composeRule.onNodeWithTag("auth_mode_admin_tab").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_invite_code_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_google_sign_in_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_mode_warga_tab").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Direct Username + Password login: wrong password triggers error banner
        composeRule.onNodeWithTag("manual_username_input").performScrollTo().performTextInput("siti.ce11")
        composeRule.onNodeWithTag("manual_password_input").performScrollTo().performTextInput("Salah123")
        composeRule.onNodeWithTag("manual_login_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(authSucceeded)
        composeRule.onNodeWithTag("auth_error_banner").performScrollTo().assertIsDisplayed()

        // Correct password triggers onAuthSuccess
        composeRule.onNodeWithTag("manual_password_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("manual_password_input").performTextInput("SandiBaru99")
        composeRule.onNodeWithTag("manual_login_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("siti.ce11", attemptedUsername)
        assertEquals("SandiBaru99", attemptedPassword)
        assertTrue(authSucceeded)
    }

    @Test
    fun adminUtamaAccountsScreen_accessGate_creationValidation_andAccountControls() {
        var backCalled = false
        var showPrimaryAdmin by mutableStateOf(false)
        var createdUsername = ""
        var createdPassword = ""
        var toggledActivePair: Pair<String, Boolean>? = null
        var resetPasswordPair: Pair<String, String>? = null
        var deletedManagedId: String? = null
        var copiedTokenId: String? = null

        val managed1 = sampleManagedAccount(id = "acc_1", username = "budi.ce05", name = "Budi Santoso", active = true, email = "", emailActivated = false)
        val managed2 = sampleManagedAccount(id = "acc_2", username = "ani.ce06", name = "Ani Wijaya", active = false, email = "ani@gmail.com", emailActivated = true)
        val cloudResident = sampleWargaResident()

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    AdminUtamaAccountsScreen(
                        state = MainUiState(
                            isLoading = false,
                            currentResident = if (showPrimaryAdmin) samplePrimaryAdmin() else sampleWargaResident(),
                            managedAccounts = listOf(managed1, managed2),
                            allResidents = listOf(cloudResident)
                        ),
                        onCreateAccount = { u, p, _, _, _, _, _, _ ->
                            createdUsername = u
                            createdPassword = p
                        },
                        onToggleActive = { id, active -> toggledActivePair = id to active },
                        onResetPassword = { id, pw -> resetPasswordPair = id to pw },
                        onDeleteManagedAccount = { id -> deletedManagedId = id },
                        onDeleteCloudResident = {},
                        onCopyCredentials = { acc -> copiedTokenId = acc.effectiveId },
                        onBack = { backCalled = true }
                    )
                }
            }
        }

        // Non-primary admin must see access denied card
        composeRule.onNodeWithText("Akses Ditolak (Khusus Admin Utama)").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_accounts_back_button").performClick()
        assertTrue(backCalled)

        // Switch to Primary Admin view
        showPrimaryAdmin = true
        composeRule.waitForIdle()

        // Navigate to Create Account tab & verify form validation + creation
        composeRule.onNodeWithTag("accounts_section_create_credentials").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_create_account_button").performScrollTo().performClick()
        composeRule.onNodeWithText("Username awal minimal 3 karakter.").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("admin_new_account_username_input").performScrollTo().performTextInput("joko.ce14")
        composeRule.onNodeWithTag("generate_random_password_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("admin_new_account_name_input").performScrollTo().performTextInput("Joko Prasetyo")
        composeRule.onNodeWithTag("admin_new_account_house_input").performScrollTo().performTextInput("Blok CE-14")
        composeRule.onNodeWithTag("admin_create_account_button").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()

        assertEquals("joko.ce14", createdUsername)
        assertTrue(createdPassword.startsWith("BlokCE"))

        // Back in Daftar Akun list: test search, filter, toggle active, copy token, reset PW, delete
        composeRule.onNodeWithTag("accounts_filter_pending_email").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Budi Santoso", substring = true).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("accounts_filter_all").performScrollTo().performClick()
        composeRule.onNodeWithTag("toggle_account_active_acc_1").performScrollTo().performClick()
        assertEquals("acc_1" to false, toggledActivePair)

        composeRule.onNodeWithTag("copy_account_credentials_acc_1").performScrollTo().performClick()
        assertEquals("acc_1", copiedTokenId)

        composeRule.onNodeWithTag("reset_account_password_acc_1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Reset Password @budi.ce05").assertIsDisplayed()
        composeRule.onNodeWithText("Password Baru (min 4 karakter)").performTextInput("NewPass88")
        composeRule.onNodeWithText("Simpan Password").performClick()
        composeRule.waitForIdle()
        assertEquals("acc_1" to "NewPass88", resetPasswordPair)

        composeRule.onNodeWithTag("delete_managed_account_acc_1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Hapus Akun").performClick()
        composeRule.waitForIdle()
        assertEquals("acc_1", deletedManagedId)

        // Cloud users section
        composeRule.onNodeWithTag("accounts_section_registered_users").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Budi Santoso", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun accountTab_emailActivationValidation_profileEdit_themeToggle_andDeadlineSettings() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        DuesDeadlineNotificationScheduler.setDueDayOfMonth(context, 10)

        var activatedEmail: String? = null
        var savedProfileArgs: List<String?> = emptyList()
        var currentThemeMode by mutableStateOf(AppThemeMode.DARK)

        val managed = sampleManagedAccount(id = "acc_ce05", username = "budi.ce05", email = "", emailActivated = false)
        var currentResident by mutableStateOf(managed.toResident())

        composeRule.setContent {
            BlokCePsaTheme(themeMode = currentThemeMode) {
                Box(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        AccountTab(
                            state = MainUiState(
                                isLoading = false,
                                isManualSession = true,
                                currentResident = currentResident,
                                currentManagedAccount = managed,
                                managedAccounts = listOf(managed)
                            ),
                            onSaveProfile = { username, pw, name, house, phone ->
                                savedProfileArgs = listOf(username, pw, name, house, phone)
                            },
                            onActivateGoogleEmail = { email -> activatedEmail = email },
                            onSaveSettings = {},
                            onCreateAdminInvite = { _, _ -> },
                            onDeleteAdminInvite = {},
                            onRevokeDelegatedAdmin = {},
                            onRedeemAdminInvite = {},
                            onCopyText = { _, _ -> },
                            onFlushOfflineQueue = {},
                            themeMode = currentThemeMode,
                            onSelectThemeMode = { currentThemeMode = it },
                            biometricState = BiometricSecurityState(
                                availability = BiometricAvailability.NO_HARDWARE
                            ),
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

        // Invalid email validation
        composeRule.onNodeWithTag("profile_activation_email_input").performScrollTo().performTextInput("bukan-email")
        composeRule.onNodeWithTag("activate_google_email_button").performScrollTo().performClick()
        assertEquals(null, activatedEmail)

        // Valid normalized Gmail passes to callback
        composeRule.onNodeWithTag("profile_activation_email_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("profile_activation_email_input").performTextInput("  Budi.Baru@Gmail.Com ")
        composeRule.onNodeWithTag("activate_google_email_button").performScrollTo().performClick()
        assertEquals("budi.baru@gmail.com", activatedEmail)

        // Password mismatch blocked
        composeRule.onNodeWithTag("profile_new_password_input").performScrollTo().performTextInput("Pass1234")
        composeRule.onNodeWithTag("profile_confirm_password_input").performScrollTo().performTextInput("Pass9999")
        composeRule.onNodeWithTag("save_profile_button").performScrollTo().performClick()
        composeRule.onNodeWithText("Konfirmasi password baru tidak cocok.").assertIsDisplayed()
        assertTrue(savedProfileArgs.isEmpty())

        // Valid profile + matching password saves properly
        composeRule.onNodeWithTag("profile_username_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("profile_username_input").performTextInput("budi.update")
        composeRule.onNodeWithTag("profile_confirm_password_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("profile_confirm_password_input").performTextInput("Pass1234")
        composeRule.onNodeWithTag("save_profile_button").performScrollTo().performClick()
        assertEquals(listOf("budi.update", "Pass1234", "Budi Santoso", "Blok CE-05", "08129998887"), savedProfileArgs)

        // Theme switching toggles AppThemeMode
        composeRule.onNodeWithTag("theme_mode_light").performScrollTo().performClick()
        assertEquals(AppThemeMode.LIGHT, currentThemeMode)
        composeRule.onNodeWithTag("theme_mode_dark").performScrollTo().performClick()
        assertEquals(AppThemeMode.DARK, currentThemeMode)
        composeRule.onNodeWithTag("theme_mode_system").performScrollTo().performClick()
        assertEquals(AppThemeMode.SYSTEM, currentThemeMode)

        // Residents (Warga) must NOT see dues deadline, FCM, or auth diagnostics cards
        assertEquals(0, composeRule.onAllNodesWithTag("dues_deadline_notifier_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("fcm_push_preferences_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("auth_diagnostics_card").fetchSemanticsNodes().size)

        // Switch to Admin role -> Deadline notification due-day persistence is available
        currentResident = currentResident.copy(role = "admin", roleLabel = "Pengurus Blok")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deadline_due_day_15").performScrollTo().performClick()
        assertEquals(15, DuesDeadlineNotificationScheduler.getDueDayOfMonth(context))
    }

    @Test
    fun homeAndPayTabs_360dpResponsive_progressIndicatorAndPaymentTimeline() {
        val resident = sampleWargaResident(hidmatEnabled = true)
        val settings = SystemSettings(iuranAmount = 50_000L, hidmatAmount = 25_000L)
        val payments = (1..6).map { monthIdx ->
            Payment(
                id = "pay_2026_$monthIdx",
                userId = resident.id,
                month = String.format("2026-%02d", monthIdx),
                type = "iuran",
                amount = 50_000L,
                status = "paid",
                method = "Transfer DANA"
            )
        }

        var navigatedTab: MainTab? = null
        var biometricDismissed = false
        var selectedPkg by mutableStateOf(PaymentPackage.IURAN)
        var submittedMethod = ""

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        HomeTab(
                            state = MainUiState(
                                isLoading = false,
                                selectedMonth = "2026-11",
                                currentResident = resident,
                                userPayments = payments,
                                settings = settings
                            ),
                            biometricState = BiometricSecurityState(
                                availability = BiometricAvailability.AVAILABLE,
                                portalLockEnabled = false
                            ),
                            onDismissBiometricPromo = { biometricDismissed = true },
                            onNavigateTab = { navigatedTab = it },
                            onOpenQrisScanner = {}
                        )
                        PayTab(
                            state = MainUiState(
                                isLoading = false,
                                selectedMonth = "2026-11",
                                selectedPayPackage = selectedPkg,
                                currentResident = resident,
                                userPayments = payments,
                                settings = settings
                            ),
                            onSelectPackage = { selectedPkg = it },
                            onCopyDana = {},
                            onOpenDanaApp = {},
                            onOpenQrisZoom = {},
                            onOpenQrisScanner = {},
                            onClearScannedQris = {},
                            onSubmitPayment = { method, _ -> submittedMethod = method }
                        )
                    }
                }
            }
        }

        // Advance clock so StaggeredEntrance animations complete
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()

        // Verify HomeTab biometric card + 6/12 (50%) annual iuran summary
        composeRule.onNodeWithTag("home_dismiss_biometric_button").performScrollTo().performClick()
        assertTrue(biometricDismissed)
        composeRule.onNodeWithTag("annual_iuran_summary_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("50%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("6/12 Bln").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("annual_month_chip_1").performScrollTo().performClick()
        assertEquals(MainTab.PAY, navigatedTab)

        // Verify PayTab package switch + timeline filter + submit payment
        composeRule.onNodeWithTag("pkg_both_button").performScrollTo().performClick()
        assertEquals(PaymentPackage.BOTH, selectedPkg)

        composeRule.onNodeWithTag("timeline_filter_paid").performScrollTo().performClick()
        composeRule.onNodeWithTag("timeline_item_pay_2026_1").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("submit_payment_button").performScrollTo().performClick()
        assertEquals("Transfer DANA", submittedMethod)
    }

    @Test
    fun keuanganAndInfoTabs_adminFormsAndRolePermissionsWorkCleanly() {
        val primaryAdmin = samplePrimaryAdmin()
        val normalWarga = sampleWargaResident()
        var isAdminUser by mutableStateOf(false)
        var savedFinanceTitle = ""
        var savedFinanceAmount = 0L
        var savedAnnouncementTitle = ""

        val sampleEntry = FinanceEntry(
            id = "fin_1",
            kind = "masuk",
            title = "Donasi Lampu Jalan",
            category = "Donasi Warga",
            amount = 200_000L,
            month = "2026-11",
            dateLabel = "10 Nov 2026"
        )
        val sampleBudget = BudgetPlan(
            id = "rab_1",
            title = "Perbaikan Pos Ronda",
            category = "Infrastruktur",
            month = "2026-11",
            plannedAmount = 500_000L,
            realizedAmount = 250_000L,
            status = "in_progress"
        )
        val sampleAnnouncement = Announcement(
            id = "info_1",
            title = "Kerja Bakti Minggu",
            category = "Kegiatan",
            content = "Mulai pukul 07.00 WIB di taman Blok CE."
        )

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.DARK) {
                Box(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        val activeResident = if (isAdminUser) primaryAdmin else normalWarga
                        KeuanganTab(
                            state = MainUiState(
                                isLoading = false,
                                selectedMonth = "2026-11",
                                currentResident = activeResident,
                                financeEntries = listOf(sampleEntry),
                                budgetPlans = listOf(sampleBudget)
                            ),
                            onSaveFinanceEntry = { _, _, title, _, amount, _, _ ->
                                savedFinanceTitle = title
                                savedFinanceAmount = amount
                            },
                            onDeleteFinanceEntry = {},
                            onSaveBudgetPlan = { _, _, _, _, _, _, _, _ -> },
                            onDeleteBudgetPlan = {},
                            onExportCompleted = { _, _ -> }
                        )
                        InfoTab(
                            state = MainUiState(
                                isLoading = false,
                                currentResident = activeResident,
                                announcements = listOf(sampleAnnouncement)
                            ),
                            onSaveAnnouncement = { _, title, _, _, _, _ ->
                                savedAnnouncementTitle = title
                            },
                            onDeleteAnnouncement = {}
                        )
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()

        // Non-admin must NOT see admin creation buttons
        assertEquals(0, composeRule.onAllNodesWithTag("add_incoming_fund_button").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("add_announcement_button").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Kerja Bakti Minggu").performScrollTo().assertIsDisplayed()

        // Switch to Primary Admin -> verify Finance filter tabs, Incoming Fund dialog, Info creation dialog
        isAdminUser = true
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("finance_filter_masuk").performScrollTo().performClick()
        composeRule.onNodeWithTag("finance_filter_all").performScrollTo().performClick()

        composeRule.onNodeWithTag("add_incoming_fund_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("finance_title_input").performScrollTo().performTextInput("Sumbangan RT")
        composeRule.onNodeWithTag("finance_amount_input").performScrollTo().performTextInput("150000")
        composeRule.onNodeWithTag("save_incoming_fund_button").performClick()
        composeRule.waitForIdle()
        assertEquals("Sumbangan RT", savedFinanceTitle)
        assertEquals(150_000L, savedFinanceAmount)

        composeRule.onNodeWithTag("add_announcement_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("announcement_title_input").performScrollTo().performTextInput("Rapat Bulanan Blok CE")
        composeRule.onNodeWithTag("announcement_content_input").performScrollTo().performTextInput("Agenda evaluasi keamanan & kebersihan.")
        composeRule.onNodeWithTag("submit_announcement_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("Rapat Bulanan Blok CE", savedAnnouncementTitle)
    }

    @Test
    fun workManagerSchedulers_andSplashOverlay_runWithoutExceptions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val wm = WorkManager.getInstance(context)

        FirestoreSyncScheduler.ensurePeriodicSyncScheduled(context)
        FirestoreSyncScheduler.enqueueImmediateSync(context, targetMonth = "2026-11", reason = "test")
        DuesDeadlineNotificationScheduler.setServiceEnabled(context, true)
        DuesDeadlineNotificationScheduler.enqueueImmediateCheck(context, forceNotify = true)
        MonthlyBillingScheduler.ensureMonthlyBillingScheduled(context)

        val syncInfos = wm.getWorkInfosForUniqueWork(FirestoreSyncScheduler.UNIQUE_PERIODIC_WORK_NAME).get()
        assertFalse(syncInfos.isEmpty())
        assertTrue(
            syncInfos.first().state == WorkInfo.State.ENQUEUED ||
                syncInfos.first().state == WorkInfo.State.RUNNING
        )

        val deadlineInfos = wm.getWorkInfosForUniqueWork(DuesDeadlineNotificationScheduler.UNIQUE_PERIODIC_WORK_NAME).get()
        assertFalse(deadlineInfos.isEmpty())

        // Verify AppLaunchSplashOverlay renders cleanly with R.drawable.ic_blok_ce_logo
        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                AppLaunchSplashOverlay(visible = true)
            }
        }
        composeRule.onNodeWithTag("app_launch_splash_overlay").assertIsDisplayed()
        composeRule.onNodeWithText("Blok CE PSA").assertIsDisplayed()
    }

    @Test
    fun offlineSyncSnackbar_alertsOfflineMode_showsPendingCount_andDismissesCleanly() {
        var isOnline by mutableStateOf(true)
        var pendingCount by mutableStateOf(0)
        var dismissed by mutableStateOf(false)

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    OfflineSyncSnackbar(
                        visible = !isOnline && !dismissed,
                        pendingOfflineCount = pendingCount,
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }

        // Hidden while online
        assertEquals(0, composeRule.onAllNodesWithTag("offline_mode_snackbar").fetchSemanticsNodes().size)

        // Transitions to offline with 0 pending mutations
        isOnline = false
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_mode_snackbar").assertIsDisplayed()
        composeRule.onNodeWithText("Mode offline • Sinkronisasi data tertunda").assertIsDisplayed()

        // Pending sync count updates dynamically
        pendingCount = 3
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mode offline • 3 data menunggu sinkronisasi").assertIsDisplayed()

        // Dismiss button hides snackbar cleanly
        composeRule.onNodeWithTag("offline_snackbar_dismiss_button").performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.waitForIdle()
        assertTrue(dismissed)
        assertEquals(0, composeRule.onAllNodesWithTag("offline_mode_snackbar").fetchSemanticsNodes().size)
    }

    @Test
    fun faqScreen_search_categoryFilter_expandAccordion_andSupportActions() {
        var backPressed = false
        var payNavigated = false
        var copiedPair: Pair<String, String>? = null
        var openedFromInfo = false
        var openedFromAccount = false
        val settings = SystemSettings(
            blokName = "Blok CE PSA",
            danaNumber = "085263195072",
            danaAccountName = "Bendahara Blok CE PSA",
            iuranAmount = 50_000L,
            hidmatAmount = 25_000L
        )

        var showFaqSection by mutableStateOf(true)

        composeRule.setContent {
            BlokCePsaTheme(themeMode = if (showFaqSection) AppThemeMode.LIGHT else AppThemeMode.DARK) {
                Box(modifier = Modifier.width(360.dp)) {
                    if (showFaqSection) {
                        FaqScreen(
                            state = MainUiState(
                                isLoading = false,
                                isOnline = false,
                                pendingOfflineCount = 2,
                                settings = settings
                            ),
                            onCopyText = { label, text -> copiedPair = label to text },
                            onNavigateToPay = { payNavigated = true },
                            onBack = { backPressed = true }
                        )
                    } else {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            InfoTab(
                                state = MainUiState(isLoading = false, currentResident = sampleWargaResident()),
                                onSaveAnnouncement = { _, _, _, _, _, _ -> },
                                onDeleteAnnouncement = {},
                                onOpenFaq = { openedFromInfo = true }
                            )
                            AccountTab(
                                state = MainUiState(isLoading = false, currentResident = sampleWargaResident()),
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
                                onOpenFaq = { openedFromAccount = true },
                                onSignOut = {}
                            )
                        }
                    }
                }
            }
        }

        // OfflineSyncSnackbar is visible on FaqScreen when offline and can be dismissed
        composeRule.onNodeWithTag("offline_mode_snackbar").assertIsDisplayed()

        // First FAQ is expanded by default and shows payment procedure with live DANA details
        composeRule.onNodeWithTag("faq_item_pay_how").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("faq_answer_pay_how", useUnmergedTree = true).assertIsDisplayed()

        // Dismiss the floating offline snackbar so lower scrolled items aren't covered in Robolectric's 470dp viewport
        composeRule.onNodeWithTag("offline_snackbar_dismiss_button").performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.waitForIdle()

        // Switch to Rules category -> displays rules items & hides support contact card
        composeRule.onNodeWithTag("faq_category_rules").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("faq_item_rules_deadline").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("faq_answer_rules_deadline", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("faq_support_contact_card").fetchSemanticsNodes().size)

        // Switch back to All & search for "hidmat"
        composeRule.onNodeWithTag("faq_category_all").performScrollTo().performClick()
        composeRule.onNodeWithTag("faq_search_input").performScrollTo().performTextInput("hidmat")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("faq_item_pay_amount").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("faq_answer_pay_amount", useUnmergedTree = true).performScrollTo().assertIsDisplayed()

        // Test Support Contact card copy DANA, copy email, go to Pay, and Back button
        composeRule.onNodeWithTag("faq_copy_dana_button").performScrollTo().performClick()
        assertEquals("Nomor DANA" to "085263195072", copiedPair)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nomor DANA 085263195072 disalin!").assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(4500)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("faq_copy_admin_email_button").performScrollTo().performClick()
        assertEquals("Email Admin" to PRIMARY_ADMIN_EMAIL, copiedPair)
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(4500)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("faq_go_pay_button").performScrollTo().performClick()
        assertTrue(payNavigated)

        composeRule.onNodeWithTag("faq_back_button").performScrollTo().performClick()
        assertTrue(backPressed)

        // Verify InfoTab & AccountTab FAQ triggers invoke onOpenFaq
        showFaqSection = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_faq_from_info_button").performScrollTo().performClick()
        assertTrue(openedFromInfo)
        composeRule.onNodeWithTag("open_faq_from_account_button").performScrollTo().performClick()
        assertTrue(openedFromAccount)
    }

    @Test
    fun globalKasSystem_matchesIdenticallyBetweenAdminUtamaAndWargaOnHomeAndKeuanganTabs() {
        val primaryAdmin = samplePrimaryAdmin()
        val warga = sampleWargaResident()
        var activeAsAdmin by mutableStateOf(true)
        var settingsState by mutableStateOf(
            SystemSettings(
                kasSystemTitle = "Aturan Kas Blok CE",
                kasSystemNote = "Dana kas dipakai untuk keamanan dan kebersihan blok.",
                kasSystemUpdatedBy = "Khoerul Primary Admin",
                kasSystemUpdatedLabel = "24 Nov 2026"
            )
        )
        val entries = listOf(
            FinanceEntry(
                id = "fin_init",
                kind = "kas_blok",
                title = "Saldo Awal Kas",
                amount = 1_500_000L,
                month = "2026-10",
                dateLabel = "01 Okt 2026"
            ),
            FinanceEntry(
                id = "fin_out",
                kind = "keluar",
                title = "Perbaikan Pos",
                amount = 200_000L,
                month = "2026-11",
                dateLabel = "15 Nov 2026"
            )
        )
        val allPayments = listOf(
            Payment(id = "w1_2026-11_iuran", userId = warga.id, month = "2026-11", type = "iuran", amount = 50_000L, status = "paid"),
            Payment(id = "w2_2026-11_iuran", userId = "warga_2", month = "2026-11", type = "iuran", amount = 50_000L, status = "paid"),
            Payment(id = "w3_2026-10_iuran", userId = "warga_3", month = "2026-10", type = "iuran", amount = 50_000L, status = "paid")
        )
        val wargaOwnPayments = listOf(allPayments.first())
        val syncedGlobalSummary = GlobalKasSummary(
            allTimePaidIuran = 150_000L,
            allTimePaidHidmat = 0L,
            allTimePaidTotal = 150_000L,
            paidByMonth = mapOf("2026-10" to 50_000L, "2026-11" to 100_000L),
            updatedByName = "Khoerul Primary Admin"
        )
        var savedNoteTitle = ""
        var savedNoteBody = ""

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        val currentResident = if (activeAsAdmin) primaryAdmin else warga
                        val uiState = MainUiState(
                            isLoading = false,
                            selectedMonth = "2026-11",
                            currentResident = currentResident,
                            settings = settingsState,
                            financeEntries = entries,
                            allPayments = if (activeAsAdmin) allPayments else emptyList(),
                            userPayments = if (activeAsAdmin) emptyList() else wargaOwnPayments,
                            globalKasSummary = syncedGlobalSummary
                        )
                        HomeTab(
                            state = uiState,
                            onNavigateTab = {},
                            onOpenQrisScanner = {},
                            onSaveKasSystemNote = { t, n ->
                                savedNoteTitle = t
                                savedNoteBody = n
                                settingsState = settingsState.copy(
                                    kasSystemTitle = t,
                                    kasSystemNote = n
                                )
                            }
                        )
                        KeuanganTab(
                            state = uiState,
                            onSaveFinanceEntry = { _, _, _, _, _, _, _ -> },
                            onDeleteFinanceEntry = {},
                            onSaveBudgetPlan = { _, _, _, _, _, _, _, _ -> },
                            onDeleteBudgetPlan = {},
                            onSaveKasSystemNote = { t, n ->
                                savedNoteTitle = t
                                savedNoteBody = n
                                settingsState = settingsState.copy(
                                    kasSystemTitle = t,
                                    kasSystemNote = n
                                )
                            }
                        )
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()

        // Admin Utama edits Global Sistem Kas note via dialog on HomeTab
        composeRule.onAllNodesWithTag("edit_global_kas_note_button")[0].performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("global_kas_title_input").performTextClearance()
        composeRule.onNodeWithTag("global_kas_title_input").performTextInput("Kebijakan Kas Global Terbaru")
        composeRule.onNodeWithTag("global_kas_note_input").performTextClearance()
        composeRule.onNodeWithTag("global_kas_note_input").performTextInput("Transparansi saldo kas 100% live.")
        composeRule.onNodeWithTag("save_global_kas_button").performClick()
        composeRule.waitForIdle()

        assertEquals("Kebijakan Kas Global Terbaru", savedNoteTitle)
        assertEquals("Transparansi saldo kas 100% live.", savedNoteBody)

        // Switch to Warga screen -> must see exact same note and exact same totals (Balance 1_450_000, Iuran 150_000)
        activeAsAdmin = false
        composeRule.mainClock.advanceTimeBy(900)
        composeRule.waitForIdle()

        // Warga cannot edit Global Sistem Kas note
        assertEquals(0, composeRule.onAllNodesWithTag("edit_global_kas_note_button").fetchSemanticsNodes().size)
        // Both HomeTab and KeuanganTab cards display the live note and identical balance
        composeRule.onAllNodesWithTag("global_kas_note_card")[0].performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithTag("global_kas_note_text")[0].assertTextContains("Transparansi saldo kas 100% live.")
        composeRule.onAllNodesWithTag("global_kas_note_text")[1].performScrollTo().assertTextContains("Transparansi saldo kas 100% live.")
        composeRule.onNodeWithTag("home_open_finance_button").performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Total Iuran Masuk Blok: Rp 150.000").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Total Iuran Terkumpul Blok: Rp 150.000").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun keuanganTab_displaysVisualSyncStatusIndicatorsAndNavigatesToSyncAuditor() {
        val primaryAdmin = samplePrimaryAdmin()
        val staleAudit = KasSyncAuditReport(
            integrityState = KasSyncIntegrityState.STALE,
            lastSuccessfulSyncAtMillis = 1_760_000_000_000L,
            lastAuditCheckedAtMillis = 1_760_000_100_000L,
            lastSyncedActorName = "Admin Utama",
            kasPolicyTitle = "Sistem Kas Blok CE PSA",
            serverKasBalance = 1_500_000L,
            localKasBalance = 1_200_000L,
            serverPaidTotal = 450_000L,
            localPaidTotal = 150_000L,
            items = listOf(
                SyncAuditCollectionItem(
                    key = "system_settings_config",
                    label = "Sistem Kas Global (Catatan Tertulis)",
                    localSummary = "Sistem Kas (12 kr)",
                    serverSummary = "Sistem Kas (48 kr)",
                    isMatched = false,
                    lastSyncedAtMillis = 1_760_000_000_000L
                ),
                SyncAuditCollectionItem(
                    key = "system_settings_kas_summary",
                    label = "Agregat Iuran Terkumpul Blok",
                    localSummary = "Rp 150.000",
                    serverSummary = "Rp 450.000",
                    isMatched = false,
                    lastSyncedAtMillis = 1_760_000_000_000L
                )
            ),
            statusMessage = "Terdeteksi perbedaan antara cache Room lokal dan Server Firestore."
        )
        val syncedAudit = KasSyncAuditReport(
            integrityState = KasSyncIntegrityState.SYNCED,
            lastSuccessfulSyncAtMillis = 1_760_000_200_000L,
            lastAuditCheckedAtMillis = 1_760_000_200_000L,
            lastSyncedActorName = "Admin Utama",
            kasPolicyTitle = "Sistem Kas Blok CE PSA",
            serverKasBalance = 1_500_000L,
            localKasBalance = 1_500_000L,
            serverPaidTotal = 450_000L,
            localPaidTotal = 450_000L,
            items = staleAudit.items.map {
                it.copy(
                    localSummary = it.serverSummary,
                    isMatched = true,
                    lastSyncedAtMillis = 1_760_000_200_000L
                )
            },
            statusMessage = "Cache Room ditimpa ulang & tersinkron 100% dengan Server Firestore."
        )

        var currentAudit by mutableStateOf(staleAudit)
        var showAuditor by mutableStateOf(false)
        var refreshCalls = 0
        var verifyCalls = 0

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                val uiState = MainUiState(
                    isLoading = false,
                    selectedMonth = "2026-11",
                    currentResident = primaryAdmin,
                    settings = SystemSettings(
                        kasSystemTitle = "Sistem Kas Blok CE PSA",
                        kasSystemNote = "Saldo kas diaudit transparan oleh Admin Utama.",
                        kasSystemUpdatedBy = "Admin Utama",
                        kasSystemUpdatedLabel = "24 Nov 2026"
                    ),
                    globalKasSummary = GlobalKasSummary(
                        allTimePaidIuran = 450_000L,
                        allTimePaidTotal = 450_000L,
                        updatedByName = "Admin Utama"
                    ),
                    syncWorkerStatus = SyncWorkerStatus(
                        lastSyncedAtMillis = 1_760_000_000_000L,
                        lastState = "SUCCESS",
                        lastMessage = "Sinkronisasi periodik siap"
                    ),
                    kasSyncAudit = currentAudit
                )
                if (showAuditor) {
                    SyncAuditorScreen(
                        state = uiState,
                        onForceRefreshAndAudit = {
                            refreshCalls++
                            currentAudit = syncedAudit
                        },
                        onVerifyParity = { verifyCalls++ },
                        onBack = { showAuditor = false }
                    )
                } else {
                    Box(modifier = Modifier.width(360.dp)) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            KeuanganTab(
                                state = uiState,
                                onSaveFinanceEntry = { _, _, _, _, _, _, _ -> },
                                onDeleteFinanceEntry = {},
                                onSaveBudgetPlan = { _, _, _, _, _, _, _, _ -> },
                                onDeleteBudgetPlan = {},
                                onRefreshKas = {
                                    refreshCalls++
                                    currentAudit = syncedAudit
                                },
                                onOpenSyncAuditor = { showAuditor = true }
                            )
                        }
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kas_sync_status_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("kas_sync_status_badge").performScrollTo().assertTextContains("Perlu Sinkronisasi")
        composeRule.onNodeWithTag("kas_sync_stale_alert").performScrollTo()
            .assertTextContains("Peringatan Admin: Data Cache Lokal Berbeda dengan Server Firestore!")

        // Trigger Sync Auditor screen while stale
        composeRule.onNodeWithTag("open_sync_auditor_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sync_auditor_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_auditor_hero_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_auditor_last_sync_timestamp").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_auditor_stale_alert").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_audit_item_system_settings_config").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_audit_item_system_settings_kas_summary").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_auditor_policy_card").performScrollTo().assertIsDisplayed()

        // Verify parity check & force sync overwrite button
        composeRule.onNodeWithTag("sync_auditor_verify_button").performScrollTo().performClick()
        assertEquals(1, verifyCalls)

        composeRule.onNodeWithTag("sync_auditor_force_sync_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, refreshCalls)
        composeRule.onNodeWithText("Tersinkron Live").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("sync_auditor_stale_alert").fetchSemanticsNodes().size)

        // Back returns to KeuanganTab with live synced badge
        composeRule.onNodeWithTag("sync_auditor_back_button").performClick()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kas_sync_status_badge").performScrollTo().assertTextContains("Tersinkron Live")
        composeRule.onNodeWithText("Cache Room = Server Firestore").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun accountTab_profileInlineValidation_andSettingsPreserveDraftDuringLiveUpdates() {
        var savedSettings: SystemSettings? = null
        var liveSettings by mutableStateOf(
            SystemSettings(
                blokName = "Blok CE PSA",
                subtitle = "Komplek Asri",
                danaNumber = "085263195072",
                danaAccountName = "Bendahara Blok CE PSA",
                iuranAmount = 50_000L,
                hidmatAmount = 25_000L,
                kasSystemNote = "Catatan awal"
            )
        )
        var profileSaveCount = 0

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.DARK) {
                Box(modifier = Modifier.width(320.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        AccountTab(
                            state = MainUiState(
                                isLoading = false,
                                currentResident = samplePrimaryAdmin(),
                                settings = liveSettings
                            ),
                            onSaveProfile = { _, _, _, _, _ -> profileSaveCount++ },
                            onSaveSettings = { savedSettings = it },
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

        // Inline profile validation catches blank name and short username
        composeRule.onNodeWithTag("profile_username_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("profile_username_input").performTextInput("ab")
        composeRule.onNodeWithTag("save_profile_button").performScrollTo().performClick()
        composeRule.onNodeWithText("Username minimal 3 karakter (huruf kecil, angka, ., _, -).").assertIsDisplayed()
        assertEquals(0, profileSaveCount)

        composeRule.onNodeWithTag("profile_username_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("profile_username_input").performTextInput("admin.blokce")
        composeRule.onNodeWithTag("profile_name_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("save_profile_button").performScrollTo().performClick()
        composeRule.onNodeWithText("Nama lengkap wajib diisi.").assertIsDisplayed()
        assertEquals(0, profileSaveCount)

        // Restore valid profile name
        composeRule.onNodeWithTag("profile_name_input").performScrollTo().performTextInput("Khoerul Admin")

        // Type draft change into Pengaturan Blok (Admin Utama)
        composeRule.onNodeWithTag("primary_admin_settings_card").performScrollTo()
        composeRule.onNodeWithText("Nama Blok").performScrollTo().performTextClearance()
        composeRule.onNodeWithText("Nama Blok").performTextInput("Blok CE Harmoni")

        // Unrelated live update arrives (pushBlastId + kasSystemNote + deadlineReminderDay)
        liveSettings = liveSettings.copy(
            pushBlastId = 999_999L,
            kasSystemNote = "Catatan baru dari Firestore",
            deadlineReminderDay = 20
        )
        composeRule.waitForIdle()

        // Unsaved draft Blok Name must remain intact and save cleanly
        composeRule.onNodeWithTag("save_system_settings_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("Blok CE Harmoni", savedSettings?.blokName)
        assertEquals("Catatan baru dari Firestore", savedSettings?.kasSystemNote)
        assertEquals(20, savedSettings?.deadlineReminderDay)
    }

    @Test
    fun allRoles_compact320dpAndTablet840dp_lightAndDarkThemes_renderWithStrictRoleIsolation() {
        val primaryAdmin = samplePrimaryAdmin()
        val pengurus = Resident(
            id = "pengurus_uid_1",
            username = "sekretaris.ce",
            name = "Sekretaris Blok",
            email = "pengurus.ce@gmail.com",
            house = "Blok CE-02",
            role = "admin",
            roleLabel = "Sekretaris Blok",
            hidmatEnabled = false
        )
        val wargaGoogle = sampleWargaResident()
        val wargaManual = sampleManagedAccount(id = "acc_m1", username = "manual.ce07", active = true)

        var activeRoleIdx by mutableStateOf(0)
        var screenWidth by mutableStateOf(320.dp)
        var themeMode by mutableStateOf(AppThemeMode.LIGHT)

        composeRule.setContent {
            val activeResident = when (activeRoleIdx) {
                0 -> primaryAdmin
                1 -> pengurus
                2 -> wargaGoogle
                else -> wargaManual.toResident()
            }
            val uiState = MainUiState(
                isLoading = false,
                isManualSession = activeRoleIdx == 3,
                selectedMonth = "2026-11",
                currentResident = activeResident,
                currentManagedAccount = if (activeRoleIdx == 3) wargaManual else null,
                allResidents = listOf(primaryAdmin, pengurus, wargaGoogle),
                allPayments = listOf(
                    Payment(
                        id = "${wargaGoogle.id}_2026-11_iuran",
                        userId = wargaGoogle.id,
                        month = "2026-11",
                        type = "iuran",
                        amount = 50_000L,
                        status = "paid"
                    )
                ),
                userPayments = listOf(
                    Payment(
                        id = "${wargaGoogle.id}_2026-11_iuran",
                        userId = wargaGoogle.id,
                        month = "2026-11",
                        type = "iuran",
                        amount = 50_000L,
                        status = "paid"
                    )
                )
            )

            BlokCePsaTheme(themeMode = themeMode) {
                Box(modifier = Modifier.width(screenWidth)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        if (activeResident.adminRole) {
                            AdminWargaTab(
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
                            AdminRoleManagementCard(
                                state = uiState,
                                onOpenPromoteDialog = {},
                                onDemoteAdmin = {},
                                onEditAdminProfile = {}
                            )
                        }
                        AccountTab(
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

        // 0: Admin Utama @ 320dp Light
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("primary_admin_settings_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("dues_deadline_notifier_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("fcm_push_preferences_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_diagnostics_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("demote_admin_${pengurus.id}").performScrollTo().assertIsDisplayed()

        // 1: Pengurus Blok @ 840dp Tablet Dark
        activeRoleIdx = 1
        screenWidth = 840.dp
        themeMode = AppThemeMode.DARK
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("primary_admin_settings_card").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("dues_deadline_notifier_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("fcm_push_preferences_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_diagnostics_card").performScrollTo().assertIsDisplayed()

        // 2: Warga Google @ 320dp Dark — diagnostics, FCM, deadline, and Admin settings must stay hidden
        activeRoleIdx = 2
        screenWidth = 320.dp
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("primary_admin_settings_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("dues_deadline_notifier_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("fcm_push_preferences_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("auth_diagnostics_card").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("redeem_admin_code_input").performScrollTo().assertIsDisplayed()

        // 3: Warga Manual Offline @ 320dp Light — sees Gmail activation card, no diagnostics/FCM/deadline
        activeRoleIdx = 3
        themeMode = AppThemeMode.LIGHT
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("dues_deadline_notifier_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("fcm_push_preferences_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("auth_diagnostics_card").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("profile_activation_email_input").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun keuanganTab_wargaHidesSyncAuditorAndShowsMinimalistRefreshButton() {
        var currentUser by mutableStateOf(sampleWargaResident())
        var refreshCalls = 0
        var openAuditorCalls = 0

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                val uiState = MainUiState(
                    isLoading = false,
                    selectedMonth = "2026-11",
                    currentResident = currentUser,
                    settings = SystemSettings(
                        kasSystemTitle = "Sistem Kas Blok CE PSA",
                        kasSystemNote = "Transparansi kas aktif untuk seluruh warga."
                    ),
                    globalKasSummary = GlobalKasSummary(
                        allTimePaidIuran = 300_000L,
                        allTimePaidTotal = 300_000L,
                        updatedByName = "Admin Utama"
                    ),
                    kasSyncAudit = KasSyncAuditReport(
                        integrityState = KasSyncIntegrityState.SYNCED,
                        lastSuccessfulSyncAtMillis = 1_760_000_000_000L,
                        localKasBalance = 300_000L,
                        serverKasBalance = 300_000L
                    )
                )
                Box(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        KeuanganTab(
                            state = uiState,
                            onSaveFinanceEntry = { _, _, _, _, _, _, _ -> },
                            onDeleteFinanceEntry = {},
                            onSaveBudgetPlan = { _, _, _, _, _, _, _, _ -> },
                            onDeleteBudgetPlan = {},
                            onRefreshKas = { refreshCalls++ },
                            onOpenSyncAuditor = { openAuditorCalls++ }
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kas_sync_status_card").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("open_sync_auditor_button").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("refresh_kas_now_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Segarkan")
            .performClick()
        assertEquals(1, refreshCalls)
        assertEquals(0, openAuditorCalls)

        // Switching to Primary Admin reveals Sync Auditor button again
        currentUser = samplePrimaryAdmin()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_sync_auditor_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("refresh_kas_now_button").performScrollTo().assertTextContains("Segarkan Server")
    }

    @Test
    fun adminWargaTab_quickLaunchAndInnerFocusFiltersIsolateSectionsCleanly() {
        val primaryAdmin = samplePrimaryAdmin()
        val warga = sampleWargaResident()
        val pendingPay = Payment(
            id = "pay_pending_1",
            userId = warga.id,
            month = "2026-11",
            type = "iuran",
            amount = 50_000L,
            status = "pending",
            method = "DANA",
            note = "Transfer DANA"
        )
        var openAccountsCalls = 0
        var loadPaymentsTarget: String? = null

        composeRule.setContent {
            BlokCePsaTheme(themeMode = AppThemeMode.LIGHT) {
                val uiState = MainUiState(
                    isLoading = false,
                    selectedMonth = "2026-11",
                    currentResident = primaryAdmin,
                    allResidents = listOf(primaryAdmin, warga),
                    allPayments = listOf(pendingPay),
                    managedAccounts = listOf(
                        ManagedAccount(
                            id = warga.id,
                            username = warga.username,
                            name = warga.name,
                            house = warga.house,
                            active = true
                        )
                    ),
                    settings = SystemSettings(
                        blokName = "Blok CE PSA",
                        kasSystemTitle = "Kas Global",
                        kasSystemNote = "Catatan kas"
                    )
                )
                Box(modifier = Modifier.width(360.dp)) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        AdminWargaTab(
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
                            onOpenAccountsManager = { openAccountsCalls++ },
                            onLoadResidentPayments = { loadPaymentsTarget = it },
                            onShowMessage = {}
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        // 2x2 Admin Utama Quick-Access Launcher is immediately accessible
        composeRule.onNodeWithTag("admin_utama_quick_launch_grid").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("quick_launch_accounts").performClick()
        assertEquals(1, openAccountsCalls)

        // Tap "Kas & Tarif" quick-launch -> jumps straight to SISTEM + KAS_TARIF focus
        composeRule.onNodeWithTag("quick_launch_kas_tarif").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_system_focus_filter_bar").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_system_payment_correction_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("global_deadline_policy_card").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("admin_push_center_card").fetchSemanticsNodes().size)

        // Tap "Push & Jadwal" inner focus -> isolates push cards and hides kas_tarif cards
        composeRule.onNodeWithTag("admin_system_focus_filter_bar").performScrollTo()
        composeRule.onNodeWithTag("admin_system_focus_push_automation").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_push_center_card").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("admin_system_payment_correction_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("global_deadline_policy_card").fetchSemanticsNodes().size)

        // Switch to WARGA sub-tab and verify inner focus pills isolate sections cleanly
        composeRule.onNodeWithTag("admin_role_hero_header").performScrollTo()
        composeRule.onNodeWithTag("admin_subtab_warga").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_warga_focus_filter_bar").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("admin_warga_focus_verifikasi").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("verify_payment_pay_pending_1").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("admin_search_input").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("admin_utama_accounts_launch_card").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("admin_warga_focus_filter_bar").performScrollTo()
        composeRule.onNodeWithTag("admin_warga_focus_warga_list").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_search_input").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("verify_payment_pay_pending_1").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("admin_warga_focus_filter_bar").performScrollTo()
        composeRule.onNodeWithTag("admin_warga_focus_akun_tagihan").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_utama_accounts_launch_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("generate_monthly_bills_button").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("admin_search_input").fetchSemanticsNodes().size)
        assertEquals(null, loadPaymentsTarget)
    }
}
