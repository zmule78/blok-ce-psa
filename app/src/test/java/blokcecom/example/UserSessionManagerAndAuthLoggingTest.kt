package com.example

import android.app.Activity
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.credentials.Credential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.example.auth.AdminCollectionDocStatus
import com.example.auth.AdminCollectionLookup
import com.example.auth.AdminUnauthorizedReason
import com.example.auth.AdminVerificationResult
import com.example.auth.AuthUserSnapshot
import com.example.auth.UserSessionManager
import com.example.data.model.PRIMARY_ADMIN_EMAIL
import com.example.data.model.Resident
import com.example.data.repository.AuthLogCategory
import com.example.data.repository.AuthLogSeverity
import com.example.data.repository.AuthLoggingService
import com.example.data.repository.AuthRepository
import com.example.data.repository.AuthSignInOutcome
import com.example.data.repository.GoogleCredentialGateway
import com.example.data.repository.SharedPrefsAuthSessionStorage
import com.example.security.BiometricAvailability
import com.example.security.BiometricSecurityState
import com.example.ui.screens.AccountTab
import com.example.ui.screens.AdminUtamaAccountsScreen
import com.example.ui.screens.AdminWargaTab
import com.example.ui.theme.BlokCePsaTheme
import com.example.ui.viewmodel.MainUiState
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UserSessionManagerAndAuthLoggingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        Firebase.auth.signOut()
        AuthLoggingService.shared.clear()
    }

    @Test
    fun authLoggingService_recordsAuthTransitionsAndPermissionErrorsWithHints() {
        val logger = AuthLoggingService(maxEntries = 20, clockMillis = { 1_700_000_000_000L })

        logger.recordAuthStateChange(
            previousUid = null,
            previousEmail = null,
            previousVerified = null,
            newUid = "uid_1",
            newEmail = PRIMARY_ADMIN_EMAIL,
            newVerified = false,
            providers = listOf("google.com"),
            isInitialEmission = false
        )
        logger.recordAuthStateChange(
            previousUid = "uid_1",
            previousEmail = PRIMARY_ADMIN_EMAIL,
            previousVerified = false,
            newUid = "uid_2",
            newEmail = "pengurus@gmail.com",
            newVerified = true,
            providers = listOf("google.com"),
            isInitialEmission = false
        )
        logger.recordAuthStateChange(
            previousUid = "uid_2",
            previousEmail = "pengurus@gmail.com",
            previousVerified = true,
            newUid = null,
            newEmail = null,
            newVerified = null,
            isInitialEmission = false
        )

        logger.recordFirestoreException(
            exception = FirebaseFirestoreException(
                "Missing or insufficient permissions.",
                FirebaseFirestoreException.Code.PERMISSION_DENIED
            ),
            operation = "get",
            path = "admins/uid_2",
            uid = "uid_2",
            email = "pengurus@gmail.com",
            emailVerified = true
        )

        val entries = logger.logs.value
        assertEquals(4, entries.size)
        assertEquals(AuthLogCategory.FIRESTORE_PERMISSION_ERROR, entries[0].category)
        assertEquals("FIRESTORE_PERMISSION_DENIED", entries[0].event)
        assertEquals("admins/uid_2", entries[0].firestorePath)
        assertTrue(entries[0].diagnosticHint.orEmpty().contains("admins"))

        assertEquals("SIGNED_OUT", entries[1].event)
        assertEquals("ACCOUNT_SWITCHED", entries[2].event)
        assertEquals("SIGNED_IN", entries[3].event)
        assertEquals(AuthLogSeverity.WARNING, entries[3].severity)
        assertTrue(entries[3].diagnosticHint.orEmpty().contains("email_verified=false"))

        val report = logger.formatReport()
        assertTrue(report.contains("FIRESTORE_PERMISSION_DENIED"))
        assertTrue(report.contains("admins/uid_2"))

        logger.clear()
        assertTrue(logger.logs.value.isEmpty())
    }

    @Test
    fun authRepository_logsAuthStateSignInErrorsAndPermissionDiagnostics() = runBlocking {
        val logger = AuthLoggingService()
        val storage = SharedPrefsAuthSessionStorage(context)
        storage.clearSession()

        var gatewayError: Throwable = GetCredentialUnsupportedException("No provider")
        val fakeGateway = object : GoogleCredentialGateway {
            override suspend fun getCredential(activity: Activity, request: GetCredentialRequest): Credential {
                throw gatewayError
            }

            override suspend fun clearCredentialState(context: Context) = Unit
        }

        val repo = AuthRepository(
            context = context,
            firebaseAuth = Firebase.auth,
            sessionStorage = storage,
            credentialGateway = fakeGateway,
            loggingService = logger
        )
        try {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(
                repo.diagnosticLogs.value.any { it.category == AuthLogCategory.FIREBASE_AUTH_STATE }
            )

            // 1. Non-activity sign in failure
            val noActivity = repo.signInWithGoogle(context)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(noActivity is AuthSignInOutcome.Failure)
            assertTrue(
                repo.diagnosticLogs.value.any {
                    it.category == AuthLogCategory.SIGN_IN_FLOW && it.errorCode == "MISSING_ACTIVITY_CONTEXT"
                }
            )

            // 2. Credential Manager no-credential failure
            val activity = Robolectric.buildActivity(FragmentActivity::class.java).get()
            gatewayError = NoCredentialException("Empty accounts")
            val noCred = repo.signInWithGoogle(activity)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(noCred is AuthSignInOutcome.Failure)
            assertTrue(
                repo.diagnosticLogs.value.any {
                    it.category == AuthLogCategory.SIGN_IN_FLOW && it.errorCode == "NO_CREDENTIAL"
                }
            )

            // 3. Blank ID token rejection logs error event
            val blankToken = repo.exchangeGoogleIdToken(" ")
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(blankToken is AuthSignInOutcome.Failure)
            assertTrue(
                repo.diagnosticLogs.value.any {
                    it.category == AuthLogCategory.SIGN_IN_FLOW && it.errorCode == "BLANK_ID_TOKEN"
                }
            )

            // 4. Direct Firestore permission error recording
            repo.recordFirestoreException(
                exception = FirebaseFirestoreException(
                    "PERMISSION_DENIED: Missing or insufficient permissions.",
                    FirebaseFirestoreException.Code.PERMISSION_DENIED
                ),
                operation = "listen",
                path = "managed_accounts"
            )
            val permLogs = repo.diagnosticLogs.value.filter {
                it.category == AuthLogCategory.FIRESTORE_PERMISSION_ERROR
            }
            assertEquals(1, permLogs.size)
            assertEquals("managed_accounts", permLogs.first().firestorePath)
            assertTrue(repo.exportDiagnosticsReport().contains("managed_accounts"))
        } finally {
            repo.dispose()
        }
    }

    @Test
    fun userSessionManager_blocksManualUnauthenticatedUnverifiedMissingDocAndPermissionDenied() = runBlocking {
        val logger = AuthLoggingService()
        var currentUser: AuthUserSnapshot? = null
        var lookupAction: suspend (String) -> AdminCollectionDocStatus = {
            AdminCollectionDocStatus(exists = false)
        }
        var ensurePrimaryCalled = false

        val manager = UserSessionManager(
            firebaseAuth = Firebase.auth,
            firestore = null,
            loggingService = logger,
            adminLookup = AdminCollectionLookup { uid -> lookupAction(uid) },
            currentUserProvider = { currentUser },
            ensurePrimaryAdminRecord = {
                ensurePrimaryCalled = true
                Result.success(true)
            }
        )

        // 1. Manual session cannot access admin screens
        val manualRes = manager.verifyAdminAccess(isManualSession = true)
        assertTrue(manualRes is AdminVerificationResult.Unauthorized)
        assertEquals(
            AdminUnauthorizedReason.MANUAL_SESSION_ONLY,
            (manualRes as AdminVerificationResult.Unauthorized).reasonCode
        )

        // 2. Unauthenticated Firebase user denied
        val notSignedIn = manager.verifyAdminAccess(isManualSession = false)
        assertTrue(notSignedIn is AdminVerificationResult.Unauthorized)
        assertEquals(
            AdminUnauthorizedReason.NOT_SIGNED_IN,
            (notSignedIn as AdminVerificationResult.Unauthorized).reasonCode
        )

        // 3. Unverified email denied
        currentUser = AuthUserSnapshot(
            uid = "uid_unverified",
            email = PRIMARY_ADMIN_EMAIL,
            isEmailVerified = false
        )
        val unverifiedRes = manager.verifyAdminAccess(isManualSession = false)
        assertTrue(unverifiedRes is AdminVerificationResult.Unauthorized)
        assertEquals(
            AdminUnauthorizedReason.EMAIL_NOT_VERIFIED,
            (unverifiedRes as AdminVerificationResult.Unauthorized).reasonCode
        )

        // 4. Verified user whose UID does not exist in 'admins' collection is denied
        currentUser = AuthUserSnapshot(
            uid = "uid_regular",
            email = "warga.biasa@gmail.com",
            isEmailVerified = true
        )
        lookupAction = { AdminCollectionDocStatus(exists = false) }
        val missingDocRes = manager.verifyAdminAccess(isManualSession = false)
        assertTrue(missingDocRes is AdminVerificationResult.Unauthorized)
        assertEquals(
            AdminUnauthorizedReason.MISSING_ADMINS_DOCUMENT,
            (missingDocRes as AdminVerificationResult.Unauthorized).reasonCode
        )
        assertTrue(missingDocRes.feedbackMessage.contains("koleksi Firestore 'admins'"))

        // 5. Permission denied during 'admins/{uid}' read produces PERMISSION_DENIED feedback and diagnostic log
        currentUser = AuthUserSnapshot(
            uid = "uid_admin_denied",
            email = "pengurus@gmail.com",
            isEmailVerified = true
        )
        lookupAction = {
            throw FirebaseFirestoreException(
                "PERMISSION_DENIED: Caller does not have permission",
                FirebaseFirestoreException.Code.PERMISSION_DENIED
            )
        }
        val permDeniedRes = manager.verifyAdminAccess(isManualSession = false)
        assertTrue(permDeniedRes is AdminVerificationResult.Unauthorized)
        assertEquals(
            AdminUnauthorizedReason.PERMISSION_DENIED,
            (permDeniedRes as AdminVerificationResult.Unauthorized).reasonCode
        )
        assertTrue(
            logger.logs.value.any {
                it.category == AuthLogCategory.FIRESTORE_PERMISSION_ERROR &&
                    it.firestorePath == "admins/uid_admin_denied"
            }
        )

        // 6. Verified Primary Admin whose doc is seeded via ensurePrimaryAdminRecord gets Authorized
        currentUser = AuthUserSnapshot(
            uid = "uid_primary",
            email = PRIMARY_ADMIN_EMAIL,
            isEmailVerified = true
        )
        var fetchCount = 0
        lookupAction = { uid ->
            fetchCount++
            if (fetchCount == 1) {
                AdminCollectionDocStatus(exists = false)
            } else {
                AdminCollectionDocStatus(
                    exists = true,
                    userId = uid,
                    email = PRIMARY_ADMIN_EMAIL,
                    roleLabel = "Admin Utama Blok CE"
                )
            }
        }
        val authorizedRes = manager.verifyAdminAccess(isManualSession = false)
        assertTrue(ensurePrimaryCalled)
        assertTrue(authorizedRes is AdminVerificationResult.Authorized)
        val authInfo = authorizedRes as AdminVerificationResult.Authorized
        assertTrue(authInfo.isPrimaryAdmin)
        assertTrue(authInfo.hasAdminsDocument)
        assertEquals("Admin Utama Blok CE", authInfo.roleLabel)

        // 7. Delegated admin present in 'admins' collection is Authorized with isPrimaryAdmin = false
        currentUser = AuthUserSnapshot(
            uid = "uid_delegated",
            email = "pengurus@gmail.com",
            isEmailVerified = true
        )
        lookupAction = { uid ->
            AdminCollectionDocStatus(
                exists = true,
                userId = uid,
                email = "pengurus@gmail.com",
                roleLabel = "Sekretaris Blok"
            )
        }
        val delegatedRes = manager.verifyAdminAccess(isManualSession = false)
        assertTrue(delegatedRes is AdminVerificationResult.Authorized)
        assertFalse((delegatedRes as AdminVerificationResult.Authorized).isPrimaryAdmin)
    }

    @Test
    fun adminWargaTab_blocksUnauthorizedAccessAndShowsFeedback() {
        val unauthorizedState = AdminVerificationResult.Unauthorized(
            uid = "uid_fake_admin",
            email = "fake.admin@gmail.com",
            reasonCode = AdminUnauthorizedReason.MISSING_ADMINS_DOCUMENT,
            title = "Akun Tidak Terdaftar sebagai Admin",
            feedbackMessage = "Akun fake.admin@gmail.com tidak ditemukan pada koleksi Firestore 'admins'.",
            technicalDetail = "Document admins/uid_fake_admin does not exist in Firestore."
        )
        val spoofedResident = Resident(
            id = "uid_fake_admin",
            username = "fake.admin",
            name = "Fake Admin",
            email = "fake.admin@gmail.com",
            house = "Blok CE-09",
            role = "admin",
            roleLabel = "Admin"
        )

        composeRule.setContent {
            BlokCePsaTheme {
                AdminWargaTab(
                    state = MainUiState(
                        isLoading = false,
                        currentResident = spoofedResident,
                        adminVerification = unauthorizedState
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
                    onShowMessage = {}
                )
            }
        }
        composeRule.onNodeWithTag("admin_warga_unauthorized_card").assertIsDisplayed()
        composeRule.onNodeWithText("Akun Tidak Terdaftar sebagai Admin").assertIsDisplayed()
        composeRule.onNodeWithText(unauthorizedState.feedbackMessage).assertIsDisplayed()
    }

    @Test
    fun adminUtamaAccountsScreen_blocksUnauthorizedPrimaryAdminAndShowsDetail() {
        val unauthorizedState = AdminVerificationResult.Unauthorized(
            uid = "uid_fake_admin",
            email = PRIMARY_ADMIN_EMAIL,
            reasonCode = AdminUnauthorizedReason.PERMISSION_DENIED,
            title = "Izin Firestore Ditolak (PERMISSION_DENIED)",
            feedbackMessage = "Izin Firestore ditolak saat memverifikasi keanggotaan di koleksi 'admins'.",
            technicalDetail = "PERMISSION_DENIED: Missing permissions"
        )
        val resident = Resident(
            id = "uid_fake_admin",
            username = "admin.utama",
            name = "Primary Candidate",
            email = PRIMARY_ADMIN_EMAIL,
            house = "Blok CE-01",
            role = "admin",
            roleLabel = "Admin Utama"
        )

        composeRule.setContent {
            BlokCePsaTheme {
                AdminUtamaAccountsScreen(
                    state = MainUiState(
                        isLoading = false,
                        currentResident = resident,
                        adminVerification = unauthorizedState
                    ),
                    onCreateAccount = { _, _, _, _, _, _, _, _ -> },
                    onToggleActive = { _, _ -> },
                    onResetPassword = { _, _ -> },
                    onDeleteManagedAccount = {},
                    onDeleteCloudResident = {},
                    onCopyCredentials = {},
                    onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Akses Ditolak (Khusus Admin Utama)").assertIsDisplayed()
        composeRule.onNodeWithText(unauthorizedState.feedbackMessage).assertIsDisplayed()
    }

    @Test
    fun accountTab_displaysAuthDiagnosticsAndClearsLogs() {
        val unauthorizedState = AdminVerificationResult.Unauthorized(
            uid = "uid_fake_admin",
            email = "fake.admin@gmail.com",
            reasonCode = AdminUnauthorizedReason.MISSING_ADMINS_DOCUMENT,
            title = "Akun Tidak Terdaftar sebagai Admin",
            feedbackMessage = "Akun fake.admin@gmail.com tidak ditemukan pada koleksi Firestore 'admins'.",
            technicalDetail = "Document admins/uid_fake_admin does not exist in Firestore."
        )
        val logger = AuthLoggingService(clockMillis = { 1_700_000_000_000L })
        logger.recordFirestoreException(
            exception = FirebaseFirestoreException("Permission denied", FirebaseFirestoreException.Code.PERMISSION_DENIED),
            operation = "get",
            path = "admins/uid_fake_admin",
            uid = "uid_fake_admin",
            email = "fake.admin@gmail.com",
            emailVerified = true
        )
        val resident = Resident(
            id = "uid_fake_admin",
            username = "fake.admin",
            name = "Fake Admin",
            email = "fake.admin@gmail.com",
            house = "Blok CE-09",
            role = "admin",
            roleLabel = "Admin"
        )
        var cleared = false

        composeRule.setContent {
            BlokCePsaTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(
                        rememberScrollState()
                    )
                ) {
                    AccountTab(
                        state = MainUiState(
                            isLoading = false,
                            currentResident = resident,
                            adminVerification = unauthorizedState,
                            authDiagnosticLogs = logger.logs.value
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
                        onClearAuthLogs = { cleared = true },
                        onSignOut = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("auth_diagnostics_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("clear_auth_diagnostics_button").performScrollTo().performClick()
        assertTrue(cleared)
    }
}
