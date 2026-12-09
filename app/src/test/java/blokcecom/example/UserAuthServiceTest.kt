package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.auth.AccountActivationCheck
import com.example.auth.UserAuthService
import com.example.data.local.AppDatabase
import com.example.data.local.ManagedAccountEntity
import com.example.data.model.ManagedAccount
import com.example.security.PasswordHasher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UserAuthServiceTest {

    private lateinit var db: AppDatabase
    private lateinit var authService: UserAuthService

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        authService = UserAuthService(dao = db.blokCeDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun validateEmail_acceptsValidGmailAndRejectsInvalidPlaceholderOrDuplicate() {
        val existing = listOf(
            ManagedAccount(
                id = "acc_1",
                accountId = "acc_1",
                username = "warga.satu",
                registeredEmail = "warga.satu@gmail.com"
            )
        )

        val gmailValid = UserAuthService.validateEmail(
            rawEmail = "  Budi.CE05@Gmail.Com ",
            currentAccountId = "acc_2",
            existingAccounts = existing
        )
        assertTrue(gmailValid.isValid)
        assertEquals("budi.ce05@gmail.com", gmailValid.normalizedEmail)
        assertTrue(gmailValid.isGoogleAccountEmail)

        val nonGmailValid = UserAuthService.validateEmail("siti@yahoo.co.id")
        assertTrue(nonGmailValid.isValid)
        assertFalse(nonGmailValid.isGoogleAccountEmail)

        assertFalse(UserAuthService.validateEmail("").isValid)
        assertFalse(UserAuthService.validateEmail("bukan-email").isValid)
        assertFalse(UserAuthService.validateEmail("user@belum-aktivasi-email.local").isValid)
        assertFalse(UserAuthService.validateEmail("admin@blokcepsa.id").isValid)
        assertFalse(UserAuthService.validateEmail("demo@example.com").isValid)

        val conflict = UserAuthService.validateEmail(
            rawEmail = "WARGA.SATU@gmail.com",
            currentAccountId = "acc_2",
            existingAccounts = existing
        )
        assertFalse(conflict.isValid)
        assertTrue(conflict.errorMessage?.contains("sudah terdaftar") == true)

        val sameOwner = UserAuthService.validateEmail(
            rawEmail = "warga.satu@gmail.com",
            currentAccountId = "acc_1",
            existingAccounts = existing
        )
        assertTrue(sameOwner.isValid)
    }

    @Test
    fun checkAccountActivatedByAdmin_returnsNotFoundInactiveOrActive() = runBlocking {
        val dao = db.blokCeDao()
        assertTrue(authService.checkAccountActivatedByAdmin("") is AccountActivationCheck.NotFound)
        assertTrue(authService.checkAccountActivatedByAdmin("tidak.ada") is AccountActivationCheck.NotFound)

        val salt = PasswordHasher.generateSalt()
        val hash = PasswordHasher.hashPassword("BlokCe123", salt)
        dao.upsertManagedAccount(
            ManagedAccountEntity(
                accountId = "acc_ce07",
                username = "andi.ce07",
                passwordSalt = salt,
                passwordHash = hash,
                active = false,
                name = "Andi Wijaya",
                house = "Blok CE-07",
                phone = "08120000007",
                role = "member",
                roleLabel = "Warga / Member",
                hidmatEnabled = false,
                registeredEmail = "",
                emailActivated = false,
                boundGoogleUid = "",
                createdByUid = "admin_utama",
                updatedAtMillis = 1000L
            )
        )

        val inactiveCheck = authService.checkAccountActivatedByAdmin("andi.ce07")
        assertTrue(inactiveCheck is AccountActivationCheck.Inactive)

        dao.upsertManagedAccount(
            dao.getManagedAccountById("acc_ce07")!!.copy(active = true)
        )

        val activeCheck = authService.checkAccountActivatedByAdmin("ANDI.CE07")
        assertTrue(activeCheck is AccountActivationCheck.Active)
        assertEquals("acc_ce07", (activeCheck as AccountActivationCheck.Active).account.effectiveId)
    }

    @Test
    fun loginManual_andValidateEmailForActivation_enforceAdminActivationAndPassword() = runBlocking {
        val dao = db.blokCeDao()
        val salt = PasswordHasher.generateSalt()
        val hash = PasswordHasher.hashPassword("SandiCE09!", salt)

        val baseAccount = ManagedAccountEntity(
            accountId = "acc_ce09",
            username = "rina.ce09",
            passwordSalt = salt,
            passwordHash = hash,
            active = false,
            name = "Rina Kartika",
            house = "Blok CE-09",
            phone = "08130000009",
            role = "member",
            roleLabel = "Warga / Member",
            hidmatEnabled = true,
            registeredEmail = "",
            emailActivated = false,
            boundGoogleUid = "",
            createdByUid = "admin_utama",
            updatedAtMillis = 1000L
        )
        dao.upsertManagedAccount(baseAccount)

        // Inactive account must fail login
        assertTrue(authService.loginManual("rina.ce09", "SandiCE09!").isFailure)

        // Activate account by Admin Utama
        dao.upsertManagedAccount(baseAccount.copy(active = true))

        // Wrong password must fail
        assertTrue(authService.loginManual("rina.ce09", "SalahPass").isFailure)

        // Correct password succeeds and flags missing email activation
        val firstLogin = authService.loginManual("rina.ce09", "SandiCE09!").getOrThrow()
        assertEquals("acc_ce09", firstLogin.account.effectiveId)
        assertTrue(firstLogin.requiresEmailActivation)

        // Register & activate verified email
        dao.upsertManagedAccount(
            baseAccount.copy(
                active = true,
                registeredEmail = "rina.ce09@gmail.com",
                emailActivated = true,
                boundGoogleUid = "google_uid_ce09"
            )
        )

        // Can now sign in seamlessly via registered email or username without needing email activation again
        val loginByEmail = authService.loginManual("RINA.CE09@GMAIL.COM", "SandiCE09!").getOrThrow()
        assertFalse(loginByEmail.requiresEmailActivation)
        assertEquals("rina.ce09@gmail.com", loginByEmail.registeredEmail)

        // validateEmailForActivation rejects mismatch against pre-assigned email and accepts exact match
        assertTrue(
            authService.validateEmailForActivation("acc_ce09", "other@gmail.com", firebaseUser = null).isFailure
        )
        assertEquals(
            "rina.ce09@gmail.com",
            authService.validateEmailForActivation("acc_ce09", "  Rina.CE09@gmail.com ", firebaseUser = null).getOrThrow()
        )
    }

    @Test
    fun loginManual_handlesLeadingAtUsername_andCrossDeviceCloudLookupAndFreshnessOverride() = runBlocking {
        val dao = db.blokCeDao()
        val oldSalt = PasswordHasher.generateSalt()
        val oldHash = PasswordHasher.hashPassword("PassLama1", oldSalt)

        // Pre-populate stale Room cache with old password & active = true
        dao.upsertManagedAccount(
            ManagedAccountEntity(
                accountId = "acc_ce15",
                username = "budi.ce15",
                passwordSalt = oldSalt,
                passwordHash = oldHash,
                active = true,
                name = "Budi Stale",
                house = "Blok CE-15",
                phone = "0815000015",
                role = "member",
                roleLabel = "Warga / Member",
                hidmatEnabled = false,
                registeredEmail = "budi.ce15@gmail.com",
                emailActivated = false,
                boundGoogleUid = "",
                createdByUid = "admin_utama",
                updatedAtMillis = 1000L
            )
        )

        // Admin Utama resets password in Cloud (manual_login_index)
        val freshSalt = PasswordHasher.generateSalt()
        val freshHash = PasswordHasher.hashPassword("PassBaru2026", freshSalt)
        val freshCloudAccount = ManagedAccount(
            id = PasswordHasher.usernameLookupId("budi.ce15"), // Simulate Firestore @DocumentId returning lookupId
            accountId = "acc_ce15",
            username = "budi.ce15",
            passwordSalt = freshSalt,
            passwordHash = freshHash,
            active = true,
            name = "Budi Fresh Cloud",
            house = "Blok CE-15",
            phone = "0815000015",
            role = "member",
            roleLabel = "Warga / Member",
            hidmatEnabled = true,
            registeredEmail = "budi.ce15@gmail.com",
            emailActivated = false,
            boundGoogleUid = "",
            createdByUid = "admin_utama"
        )

        val brandNewSalt = PasswordHasher.generateSalt()
        val brandNewHash = PasswordHasher.hashPassword("AkunBaru88", brandNewSalt)
        val crossDeviceAccount = ManagedAccount(
            id = PasswordHasher.usernameLookupId("warga.baru"),
            accountId = "acc_ce22",
            username = "warga.baru",
            passwordSalt = brandNewSalt,
            passwordHash = brandNewHash,
            active = true,
            name = "Warga Perangkat Baru",
            house = "Blok CE-22",
            phone = "0812222222",
            role = "member",
            roleLabel = "Warga / Member",
            hidmatEnabled = false,
            registeredEmail = "",
            emailActivated = false,
            boundGoogleUid = "",
            createdByUid = "admin_utama"
        )

        val remoteStore = mapOf(
            PasswordHasher.usernameLookupId("budi.ce15") to freshCloudAccount,
            PasswordHasher.emailLookupId("budi.ce15@gmail.com") to freshCloudAccount,
            PasswordHasher.usernameLookupId("warga.baru") to crossDeviceAccount
        )
        val cloudBackedService = UserAuthService(
            dao = dao,
            firebaseAuth = null, // Signed out / unauthenticated resident device
            firestore = null,
            manualIndexFetcher = { lookupId -> remoteStore[lookupId] }
        )

        // 1. Fresh Cloud password succeeds with leading '@' + uppercase + whitespace & normalizes id == acc_ce15
        val cloudOverrideLogin = cloudBackedService.loginManual("  @Budi.CE15  ", "PassBaru2026").getOrThrow()
        assertEquals("acc_ce15", cloudOverrideLogin.account.effectiveId)
        assertEquals("acc_ce15", cloudOverrideLogin.account.id)
        assertEquals("Budi Fresh Cloud", cloudOverrideLogin.account.name)

        // Old cached password must now fail because Cloud fresh hash overwrote Room
        assertTrue(cloudBackedService.loginManual("budi.ce15", "PassLama1").isFailure)

        // 2. Cross-device login works for account that never existed in local Room before
        val crossDeviceLogin = cloudBackedService.loginManual("@warga.baru", "AkunBaru88").getOrThrow()
        assertEquals("acc_ce22", crossDeviceLogin.account.effectiveId)
        assertEquals("acc_ce22", dao.getManagedAccountById("acc_ce22")?.accountId)
    }
}
