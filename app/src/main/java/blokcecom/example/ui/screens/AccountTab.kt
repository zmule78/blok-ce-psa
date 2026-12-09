package com.example.ui.screens

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.auth.AdminVerificationResult
import com.example.auth.UserAuthService
import com.example.data.export.FinanceReportExporter
import com.example.data.model.PushEventType
import com.example.data.model.SystemSettings
import com.example.data.model.formatRupiah
import com.example.data.model.monthLabel
import com.example.data.model.nextBillingPeriodCode
import com.example.data.repository.AuthDiagnosticLogEntry
import com.example.data.repository.AuthLogCategory
import com.example.data.repository.AuthLogSeverity
import com.example.data.repository.AuthLoggingService
import com.example.data.repository.BlokCeRepository
import com.example.notification.BlokCePushManager
import com.example.notification.HimbauanNotificationHelper
import com.example.security.BiometricAvailability
import com.example.security.BiometricSecurityState
import com.example.ui.components.M3SurfaceCard
import com.example.ui.components.uriToCompressedDataUri
import com.example.ui.theme.Amber600
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.Cobalt500
import com.example.ui.theme.DanaBlue
import com.example.ui.theme.Gold400
import com.example.ui.theme.Gold500
import com.example.ui.theme.Navy800
import com.example.ui.theme.Rose600
import com.example.ui.theme.Sky400
import com.example.ui.theme.adaptiveColors
import com.example.ui.theme.adaptiveFieldColors
import com.example.ui.viewmodel.MainUiState
import com.example.worker.DuesDeadlineNotificationScheduler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AccountTab(
    state: MainUiState,
    onSaveProfile: (username: String, newPasswordOrNull: String?, name: String, house: String, phone: String) -> Unit,
    onActivateGoogleEmail: (typedEmail: String) -> Unit = {},
    onSaveSettings: (SystemSettings) -> Unit,
    onCreateAdminInvite: (label: String, targetEmail: String) -> Unit,
    onDeleteAdminInvite: (code: String) -> Unit,
    onRevokeDelegatedAdmin: (uid: String) -> Unit,
    onRedeemAdminInvite: (code: String) -> Unit,
    onCopyText: (label: String, text: String) -> Unit,
    onFlushOfflineQueue: () -> Unit,
    onTriggerBackgroundSync: () -> Unit = onFlushOfflineQueue,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onSelectThemeMode: (AppThemeMode) -> Unit = {},
    biometricState: BiometricSecurityState,
    onTogglePortalBiometric: (Boolean) -> Unit,
    onTogglePaymentBiometric: (Boolean) -> Unit,
    onLockPortalNow: () -> Unit,
    onOpenBiometricEnroll: () -> Unit,
    onOpenFaq: () -> Unit = {},
    onSyncFcmPreferences: () -> Unit = {},
    onClearAuthLogs: () -> Unit = {},
    onSignOut: () -> Unit,
    onSaveGlobalDeadlinePolicy: (enabled: Boolean, dueDay: Int) -> Unit = { _, _ -> },
    onCreateAdminInviteWithExpiry: ((label: String, targetEmail: String, expiresInDays: Int) -> Unit)? = null,
    onBackupExportCompleted: (formatLabel: String, message: String) -> Unit = { _, _ -> }
) {
    val resident = state.currentResident ?: return
    val context = LocalContext.current
    val ac = adaptiveColors

    var username by remember(resident.id) { mutableStateOf(resident.username) }
    var newPassword by remember(resident.id) { mutableStateOf("") }
    var confirmPassword by remember(resident.id) { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var profileValidationError by remember { mutableStateOf<String?>(null) }
    var name by remember(resident.id) { mutableStateOf(resident.name) }
    var house by remember(resident.id) { mutableStateOf(resident.house) }
    var phone by remember(resident.id) { mutableStateOf(resident.phone) }
    var activationEmail by remember(state.currentManagedAccount?.registeredEmail, resident.email) {
        mutableStateOf(
            state.currentManagedAccount?.registeredEmail?.takeIf { it.isNotBlank() }
                ?: resident.email.takeIf { it.contains("@") && !it.endsWith(".local") }.orEmpty()
        )
    }
    var activationEmailError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(resident.username, resident.name, resident.house, resident.phone) {
        username = resident.username
        name = resident.name
        house = resident.house
        phone = resident.phone
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Profile Summary Header
        M3SurfaceCard(
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = resident.name.firstOrNull()?.uppercase() ?: "W",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = resident.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = ac.textPrimary
                    )
                    Text(
                        text = "@${resident.username} • ${resident.house}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textSecondary
                    )
                    Text(
                        text = resident.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textMuted
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Surface(
                        color = if (resident.primaryAdmin) ac.goldSurface else if (resident.adminRole) ac.brandSurface else ac.subtleContainer,
                        shape = CircleShape,
                        border = BorderStroke(
                            1.dp,
                            if (resident.primaryAdmin) ac.goldBorder else if (resident.adminRole) ac.brandBorder else ac.borderSubtle
                        )
                    ) {
                        Text(
                            text = if (resident.primaryAdmin) "Admin Utama" else if (resident.adminRole) "Pengurus Blok" else "Warga",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (resident.primaryAdmin) ac.goldText else if (resident.adminRole) ac.brandText else ac.textSecondary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        // Mandatory Google Email Activation Card (for seamless sign-in & cloud track record)
        val isEmailActivated = !state.isManualSession &&
            (state.currentManagedAccount == null || state.currentManagedAccount.emailActivated)
        M3SurfaceCard(
            shape = RoundedCornerShape(24.dp),
            containerColor = if (isEmailActivated) ac.emeraldSurface else ac.amberSurface,
            borderColor = if (isEmailActivated) ac.emeraldBorder else ac.amberBorder,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mandatory_email_activation_card")
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = if (isEmailActivated) ac.emeraldText else Amber600,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isEmailActivated) Icons.Filled.VerifiedUser else Icons.Filled.MarkEmailRead,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isEmailActivated) "Email Teraktifasi & Seamless" else "Wajib Aktivasi Email Google",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (isEmailActivated) ac.emeraldText else ac.amberText,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = if (isEmailActivated) {
                                "Email ${resident.email} terverifikasi. Masuk otomatis via Google & rekam jejak Cloud aktif."
                            } else {
                                "Seluruh akun wajib mendaftarkan Gmail & aktivasi via Google agar data username/pembayaran tersimpan Cloud dan bisa masuk otomatis (seamless)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.textSecondary
                        )
                    }
                }

                if (!isEmailActivated) {
                    OutlinedTextField(
                        value = activationEmail,
                        onValueChange = {
                            activationEmail = it
                            activationEmailError = null
                        },
                        label = { Text("Alamat Gmail Aktif (Wajib)") },
                        placeholder = { Text("contoh: namaanda@gmail.com") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_activation_email_input")
                    )
                    if (activationEmailError != null) {
                        Text(
                            text = activationEmailError ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.roseText,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Button(
                        onClick = {
                            val validation = UserAuthService.validateEmail(
                                rawEmail = activationEmail,
                                currentAccountId = state.currentManagedAccount?.effectiveId,
                                existingAccounts = state.managedAccounts
                            )
                            if (!validation.isValid) {
                                activationEmailError = validation.errorMessage
                                    ?: "Masukkan alamat email Google yang valid terlebih dahulu."
                            } else {
                                activationEmailError = null
                                onActivateGoogleEmail(validation.normalizedEmail)
                            }
                        },
                        enabled = !state.isMutating,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Navy800,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("activate_google_email_button")
                    ) {
                        Icon(Icons.Filled.MarkEmailRead, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Daftarkan & Aktivasi Email (Google)", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }

        // Profile Form
        M3SurfaceCard(
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Profil Saya",
                    style = MaterialTheme.typography.titleSmall,
                    color = ac.textPrimary
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        profileValidationError = null
                    },
                    label = { Text("Username") },
                    singleLine = true,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_username_input")
                )
                if (state.isManualSession || state.currentManagedAccount != null) {
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = {
                            newPassword = it
                            profileValidationError = null
                        },
                        label = { Text("Password Baru (opsional)") },
                        placeholder = { Text("Kosongkan jika tidak mengubah password") },
                        trailingIcon = {
                            IconButton(
                                onClick = { passwordVisible = !passwordVisible },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("toggle_profile_password_visibility")
                            ) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (passwordVisible) "Sembunyikan password" else "Tampilkan password",
                                    tint = ac.textMuted
                                )
                            }
                        },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_new_password_input")
                    )
                    if (newPassword.isNotEmpty()) {
                        OutlinedTextField(
                            value = confirmPassword,
                            onValueChange = {
                                confirmPassword = it
                                profileValidationError = null
                            },
                            label = { Text("Konfirmasi Password Baru") },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            colors = adaptiveFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_confirm_password_input")
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        profileValidationError = null
                    },
                    label = { Text("Nama Lengkap") },
                    singleLine = true,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_name_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = house,
                        onValueChange = {
                            house = it
                            profileValidationError = null
                        },
                        label = { Text("No. Rumah") },
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("profile_house_input")
                    )
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("No. HP") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("profile_phone_input")
                    )
                }
                if (profileValidationError != null) {
                    Text(
                        text = profileValidationError ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.roseText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = if (state.isManualSession) {
                        "Username & password baru tersimpan di perangkat dan otomatis disinkronkan ke Cloud saat Anda mengaktivasi Email Google."
                    } else {
                        "Perubahan username, password & profil tercatat otomatis di Cloud agar rekam jejak tidak hilang."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = ac.textMuted
                )
                Button(
                    onClick = {
                        val trimmedUsername = username.trim()
                        val trimmedName = name.trim()
                        val trimmedHouse = house.trim()
                        val trimmedPw = newPassword.takeIf { it.isNotEmpty() }
                        when {
                            trimmedUsername.length < 3 -> {
                                profileValidationError = "Username minimal 3 karakter (huruf kecil, angka, ., _, -)."
                            }
                            trimmedName.isBlank() -> {
                                profileValidationError = "Nama lengkap wajib diisi."
                            }
                            trimmedHouse.isBlank() -> {
                                profileValidationError = "Blok / No. Rumah wajib diisi."
                            }
                            trimmedPw != null && trimmedPw.length < 4 -> {
                                profileValidationError = "Password baru minimal 4 karakter."
                            }
                            trimmedPw != null && trimmedPw != confirmPassword -> {
                                profileValidationError = "Konfirmasi password baru tidak cocok."
                            }
                            else -> {
                                profileValidationError = null
                                onSaveProfile(trimmedUsername, trimmedPw, trimmedName, trimmedHouse, phone.trim())
                                newPassword = ""
                                confirmPassword = ""
                            }
                        }
                    },
                    enabled = !state.isMutating,
                    colors = ButtonDefaults.buttonColors(containerColor = Navy800, contentColor = Color.White),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("save_profile_button")
                ) {
                    Text("Simpan Profil", fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        // Admin & Admin Utama ONLY: Dues Deadline Local Push & FCM Category Preferences
        if (resident.adminRole) {
            DuesDeadlineNotificationSettingsCard(
                globalSettings = state.settings,
                isPrimaryAdmin = resident.primaryAdmin,
                onSaveGlobalDeadlinePolicy = onSaveGlobalDeadlinePolicy
            )

            FcmPushPreferencesCard(
                fcmSynced = state.fcmTokenSynced,
                onSyncPreferences = onSyncFcmPreferences
            )
        }

        // Biometric Security Card (Fingerprint / FaceID)
        BiometricSecuritySettingsCard(
            biometricState = biometricState,
            onTogglePortalBiometric = onTogglePortalBiometric,
            onTogglePaymentBiometric = onTogglePaymentBiometric,
            onLockPortalNow = onLockPortalNow,
            onOpenBiometricEnroll = onOpenBiometricEnroll
        )

        // Primary Admin ONLY: System Settings Form (Two-Tier Enforcement)
        if (resident.primaryAdmin) {
            val s = state.settings
            var blokName by remember(s.blokName) { mutableStateOf(s.blokName) }
            var subtitle by remember(s.subtitle) { mutableStateOf(s.subtitle) }
            var danaNumber by remember(s.danaNumber) { mutableStateOf(s.danaNumber) }
            var danaOwner by remember(s.danaAccountName) { mutableStateOf(s.danaAccountName) }
            var iuranAmount by remember(s.iuranAmount) { mutableStateOf(s.iuranAmount.toString()) }
            var hidmatAmount by remember(s.hidmatAmount) { mutableStateOf(s.hidmatAmount.toString()) }
            var reminderTitle by remember(s.reminderTitle) { mutableStateOf(s.reminderTitle) }
            var reminderMsg by remember(s.reminderMessage) { mutableStateOf(s.reminderMessage) }
            var customQris by remember(s.customQrisData) { mutableStateOf(s.customQrisData) }
            var applyTariffNextMonth by remember(s.tariffEffectiveMonth) { mutableStateOf(false) }
            var settingsValidationError by remember { mutableStateOf<String?>(null) }

            val qrisPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia()
            ) { uri ->
                if (uri != null) {
                    val encoded = uriToCompressedDataUri(context, uri, maxDim = 512)
                    if (encoded != null) customQris = encoded
                }
            }

            val backupJsonExporter = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                if (uri != null) {
                    try {
                        val jsonPayload = FinanceReportExporter.buildFullSystemBackupJson(
                            selectedMonth = state.selectedMonth,
                            settings = s,
                            globalKasSummary = state.globalKasSummary,
                            residents = state.allResidents,
                            payments = state.allPayments,
                            financeEntries = state.financeEntries,
                            budgetPlans = state.budgetPlans,
                            exportedBy = resident.name.ifBlank { resident.email }
                        )
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(jsonPayload.toByteArray(Charsets.UTF_8))
                        }
                        onBackupExportCompleted(
                            "JSON",
                            "Backup penuh data portal (${state.allResidents.size} warga, ${state.allPayments.size} tagihan) berhasil diekspor!"
                        )
                    } catch (e: Exception) {
                        onBackupExportCompleted(
                            "JSON",
                            e.localizedMessage ?: "Gagal mengekspor backup JSON portal."
                        )
                    }
                }
            }

            M3SurfaceCard(
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.testTag("primary_admin_settings_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Pengaturan Blok (Admin Utama)",
                        style = MaterialTheme.typography.titleSmall,
                        color = ac.textPrimary
                    )
                    OutlinedTextField(
                        value = blokName,
                        onValueChange = { blokName = it },
                        label = { Text("Nama Blok") },
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = subtitle,
                        onValueChange = { subtitle = it },
                        label = { Text("Subjudul") },
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = danaNumber,
                            onValueChange = { danaNumber = it },
                            label = { Text("Nomor DANA") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            colors = adaptiveFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = danaOwner,
                            onValueChange = { danaOwner = it },
                            label = { Text("Atas Nama DANA") },
                            singleLine = true,
                            colors = adaptiveFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = iuranAmount,
                            onValueChange = { iuranAmount = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Tarif Iuran") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            colors = adaptiveFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = hidmatAmount,
                            onValueChange = { hidmatAmount = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Tarif Hidmat") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            colors = adaptiveFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val nextPeriodCode = remember(state.selectedMonth) {
                        nextBillingPeriodCode(state.selectedMonth)
                    }
                    if (s.tariffEffectiveMonth.isNotBlank() && s.tariffEffectiveMonth > state.selectedMonth) {
                        Surface(
                            color = ac.amberSurface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ac.amberBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Jadwal aktif: Tarif lama ${formatRupiah(s.previousIuranAmount)} / ${formatRupiah(s.previousHidmatAmount)} berlaku hingga sebelum ${monthLabel(s.tariffEffectiveMonth)}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ac.amberText,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            false to "Berlaku Sekarang",
                            true to "Mulai ${monthLabel(nextPeriodCode)}"
                        ).forEach { (isNextMonth, chipTitle) ->
                            val selectedChip = applyTariffNextMonth == isNextMonth
                            Surface(
                                color = if (selectedChip) Navy800 else ac.subtleContainer,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (selectedChip) Navy800 else ac.borderSubtle
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { applyTariffNextMonth = isNextMonth }
                                    .testTag(
                                        if (isNextMonth) "tariff_effective_next_month"
                                        else "tariff_effective_now"
                                    )
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = chipTitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selectedChip) Color.White else ac.textSecondary,
                                        fontWeight = if (selectedChip) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = reminderTitle,
                        onValueChange = { reminderTitle = it },
                        label = { Text("Judul Himbauan") },
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = reminderMsg,
                        onValueChange = { reminderMsg = it },
                        label = { Text("Pesan Himbauan") },
                        minLines = 2,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                qrisPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DanaBlue, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.QrCode2, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (customQris.isBlank()) "Pilih QRIS" else "Ganti QRIS")
                        }
                        if (customQris.isNotBlank()) {
                            OutlinedButton(
                                onClick = { customQris = "" },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Reset QRIS", color = ac.textPrimary)
                            }
                        }
                    }
                    if (settingsValidationError != null) {
                        Text(
                            text = settingsValidationError ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.roseText,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Button(
                        onClick = {
                            val parsedIuran = iuranAmount.toLongOrNull()
                            val parsedHidmat = hidmatAmount.toLongOrNull() ?: 0L
                            when {
                                blokName.trim().isBlank() -> {
                                    settingsValidationError = "Nama Blok tidak boleh kosong."
                                }
                                danaNumber.trim().length < 8 -> {
                                    settingsValidationError = "Nomor DANA minimal 8 digit."
                                }
                                danaOwner.trim().isBlank() -> {
                                    settingsValidationError = "Atas Nama DANA wajib diisi."
                                }
                                parsedIuran == null || parsedIuran <= 0L -> {
                                    settingsValidationError = "Tarif Iuran harus lebih dari Rp 0."
                                }
                                else -> {
                                    settingsValidationError = null
                                    val tariffChanged = parsedIuran != s.iuranAmount || parsedHidmat != s.hidmatAmount
                                    val scheduledMonth = if (applyTariffNextMonth && tariffChanged) {
                                        nextBillingPeriodCode(state.selectedMonth)
                                    } else {
                                        ""
                                    }
                                    val prevIuran = if (applyTariffNextMonth && tariffChanged) s.iuranAmount else 0L
                                    val prevHidmat = if (applyTariffNextMonth && tariffChanged) s.hidmatAmount else 0L
                                    onSaveSettings(
                                        s.copy(
                                            blokName = blokName.trim(),
                                            subtitle = subtitle.trim(),
                                            danaNumber = danaNumber.trim(),
                                            danaAccountName = danaOwner.trim(),
                                            iuranAmount = parsedIuran,
                                            hidmatAmount = parsedHidmat,
                                            tariffEffectiveMonth = scheduledMonth,
                                            previousIuranAmount = prevIuran,
                                            previousHidmatAmount = prevHidmat,
                                            reminderTitle = reminderTitle.trim(),
                                            reminderMessage = reminderMsg.trim(),
                                            customQrisData = customQris
                                        )
                                    )
                                }
                            }
                        },
                        enabled = !state.isMutating,
                        colors = ButtonDefaults.buttonColors(containerColor = Navy800, contentColor = Color.White),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("save_system_settings_button")
                    ) {
                        Text("Simpan Pengaturan Blok", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }

            // Primary Admin: Backup & Pemeliharaan Data Portal (JSON)
            M3SurfaceCard(
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.testTag("admin_backup_export_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Backup & Pemeliharaan Data",
                        style = MaterialTheme.typography.titleSmall,
                        color = ac.textPrimary
                    )
                    Text(
                        text = "Ekspor seluruh snapshot warga, tagihan, transaksi kas blok, rencana anggaran, dan pengaturan sistem ke file JSON.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textSecondary
                    )
                    OutlinedButton(
                        onClick = {
                            backupJsonExporter.launch("Backup-BlokCE-${state.selectedMonth}.json")
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ac.brandBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("export_backup_json_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                            tint = ac.brandText,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Ekspor Backup Data Portal (JSON)",
                            color = ac.brandText,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // Primary Admin: Manage Delegated Admin Accounts & Invite Codes
            var inviteLabel by remember { mutableStateOf("Bendahara Blok CE") }
            var inviteEmail by remember { mutableStateOf("") }
            var inviteExpiryDays by remember { mutableIntStateOf(7) }

            M3SurfaceCard(
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            tint = ac.brandText
                        )
                        Text(
                            text = "Kelola Akses Admin & Pengurus",
                            style = MaterialTheme.typography.titleSmall,
                            color = ac.textPrimary
                        )
                    }
                    Surface(
                        color = ac.brandSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ac.brandBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "ADMIN UTAMA",
                                style = MaterialTheme.typography.labelSmall,
                                color = ac.goldText,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = BlokCeRepository.BOOTSTRAPPED_ADMIN_EMAIL,
                                style = MaterialTheme.typography.bodyMedium,
                                color = ac.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    OutlinedTextField(
                        value = inviteLabel,
                        onValueChange = { inviteLabel = it },
                        label = { Text("Jabatan / Label Pengurus") },
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = inviteEmail,
                        onValueChange = { inviteEmail = it },
                        label = { Text("Email Google Pengurus (opsional)") },
                        placeholder = { Text("Kosongkan agar bisa dipakai 1 akun mana saja") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0 to "Tanpa Batas", 7 to "7 Hari", 30 to "30 Hari").forEach { (days, label) ->
                            val selected = inviteExpiryDays == days
                            Surface(
                                color = if (selected) Navy800 else ac.subtleContainer,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Navy800 else ac.borderSubtle
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { inviteExpiryDays = days }
                                    .testTag("invite_expiry_$days")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) Color.White else ac.textSecondary,
                                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            if (onCreateAdminInviteWithExpiry != null) {
                                onCreateAdminInviteWithExpiry.invoke(inviteLabel, inviteEmail, inviteExpiryDays)
                            } else {
                                onCreateAdminInvite(inviteLabel, inviteEmail)
                            }
                            inviteEmail = ""
                        },
                        enabled = !state.isMutating,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Navy800,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("create_admin_invite_button")
                    ) {
                        Icon(Icons.Filled.Key, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Buat Kode Undangan Admin", fontWeight = FontWeight.ExtraBold)
                    }

                    if (state.adminInvites.isNotEmpty()) {
                        HorizontalDivider(color = ac.divider)
                        Text(
                            text = "Daftar Kode Undangan",
                            style = MaterialTheme.typography.labelLarge,
                            color = ac.textPrimary
                        )
                        state.adminInvites.forEach { invite ->
                            val expiryDateStr = if (invite.expiresAtMillis > 0L) {
                                SimpleDateFormat("dd MMM yy", Locale("id", "ID")).format(Date(invite.expiresAtMillis))
                            } else {
                                null
                            }
                            Surface(
                                color = ac.cardElevated,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, ac.borderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = invite.code,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = ac.textPrimary,
                                            fontWeight = FontWeight.Black
                                        )
                                        Text(
                                            text = buildString {
                                                append(invite.label)
                                                if (invite.targetEmail.isNotBlank()) append(" • ${invite.targetEmail}")
                                                when {
                                                    invite.used -> append(" • Terpakai (${invite.usedByEmail})")
                                                    invite.isExpired -> append(" • Kedaluwarsa (${expiryDateStr.orEmpty()})")
                                                    expiryDateStr != null -> append(" • Berlaku s.d $expiryDateStr")
                                                    else -> append(" • Siap Dipakai")
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = when {
                                                invite.used -> ac.textMuted
                                                invite.isExpired -> ac.roseText
                                                else -> ac.emeraldText
                                            }
                                        )
                                    }
                                    if (!invite.used && !invite.isExpired) {
                                        IconButton(
                                            onClick = { onCopyText("Kode Admin", invite.code) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("copy_invite_${invite.code}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.ContentCopy,
                                                contentDescription = "Salin kode ${invite.code}",
                                                tint = ac.brandText
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onDeleteAdminInvite(invite.code) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("delete_invite_${invite.code}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Hapus kode ${invite.code}",
                                            tint = ac.roseText
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.delegatedAdmins.isNotEmpty()) {
                        HorizontalDivider(color = ac.divider)
                        Text(
                            text = "Admin / Pengurus Aktif",
                            style = MaterialTheme.typography.labelLarge,
                            color = ac.textPrimary
                        )
                        state.delegatedAdmins.forEach { admin ->
                            Surface(
                                color = ac.cardElevated,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, ac.borderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = admin.email,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = ac.textPrimary
                                        )
                                        Text(
                                            text = admin.roleLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ac.textSecondary
                                        )
                                    }
                                    if (admin.userId != resident.id) {
                                        IconButton(
                                            onClick = { onRevokeDelegatedAdmin(admin.userId) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("revoke_admin_${admin.userId}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
                                                contentDescription = "Cabut akses admin ${admin.email}",
                                                tint = ac.roseText
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (!resident.adminRole) {
            // Resident: Optional Admin Invite Code Activation
            var redeemCode by remember { mutableStateOf("") }
            M3SurfaceCard(
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            tint = ac.textPrimary
                        )
                        Text(
                            text = "Aktivasi Akses Admin / Pengurus",
                            style = MaterialTheme.typography.titleSmall,
                            color = ac.textPrimary
                        )
                    }
                    Text(
                        text = "Punya kode undangan dari Admin Utama (${BlokCeRepository.BOOTSTRAPPED_ADMIN_EMAIL})? Masukkan di sini untuk mengaktifkan akses pengurus.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textSecondary
                    )
                    OutlinedTextField(
                        value = redeemCode,
                        onValueChange = { redeemCode = it.uppercase() },
                        label = { Text("Kode Undangan Admin") },
                        placeholder = { Text("Contoh: CE-ADM-XXXX") },
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("redeem_admin_code_input")
                    )
                    Button(
                        onClick = {
                            onRedeemAdminInvite(redeemCode)
                            redeemCode = ""
                        },
                        enabled = redeemCode.trim().length >= 6 && !state.isMutating,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Navy800,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("redeem_admin_code_button")
                    ) {
                        Icon(Icons.Filled.Key, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Aktifkan Akses Admin", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }

        // Persistent Appearance & Emerald Theme Selector
        ThemePreferenceCard(
            selectedMode = themeMode,
            onSelectMode = onSelectThemeMode
        )

        // FAQ & Support Quick Card
        M3SurfaceCard(
            onClick = onOpenFaq,
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            borderColor = ac.brandBorder,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .testTag("open_faq_from_account_button")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = ac.brandSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = null,
                            tint = ac.brandText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "FAQ & Kontak Pengurus",
                        style = MaterialTheme.typography.titleSmall,
                        color = ac.textPrimary,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Panduan pembayaran, aturan komunitas, & bantuan",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textSecondary
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Buka FAQ warga",
                    tint = ac.brandText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (resident.adminRole) {
            AuthDiagnosticsCard(
                adminVerification = state.adminVerification,
                logs = state.authDiagnosticLogs,
                onCopyReport = {
                    val report = AuthLoggingService.shared.formatReport()
                    onCopyText("Log Diagnostik Auth & Firestore", report)
                },
                onClearLogs = onClearAuthLogs
            )
        }

        // Cloud & Offline SQLite Status + WorkManager Background Sync + Sign Out
        M3SurfaceCard(
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Cloud Firestore", style = MaterialTheme.typography.bodySmall, color = ac.textSecondary)
                    Text(
                        text = when {
                            state.isManualSession -> "● Lokal (Aktivasi Email untuk Cloud)"
                            state.isOnline -> "● Terhubung"
                            else -> "● Offline"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            state.isManualSession -> ac.amberText
                            state.isOnline -> ac.emeraldText
                            else -> ac.amberText
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Cache SQLite (Room)", style = MaterialTheme.typography.bodySmall, color = ac.textSecondary)
                    Text(
                        text = "● Aktif",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.emeraldText,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("WorkManager Sync (15m)", style = MaterialTheme.typography.bodySmall, color = ac.textSecondary)
                    val syncStatus = state.syncWorkerStatus
                    val syncBadgeColor = when (syncStatus.lastState) {
                        "SUCCESS" -> ac.emeraldText
                        "RUNNING", "RETRYING" -> ac.amberText
                        "FAILED" -> ac.roseText
                        else -> ac.textPrimary
                    }
                    val syncTimeText = if (syncStatus.lastSyncedAtMillis > 0L) {
                        SimpleDateFormat("HH:mm", Locale("id", "ID")).format(Date(syncStatus.lastSyncedAtMillis))
                    } else {
                        "Terjadwal"
                    }
                    Text(
                        text = "● ${syncStatus.lastState} ($syncTimeText)",
                        style = MaterialTheme.typography.bodySmall,
                        color = syncBadgeColor,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = state.syncWorkerStatus.lastMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = ac.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Antrean Offline", style = MaterialTheme.typography.bodySmall, color = ac.textSecondary)
                    Text(
                        text = "${state.pendingOfflineCount} transaksi",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.pendingOfflineCount > 0) ac.amberText else ac.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onTriggerBackgroundSync,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ac.brandBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("manual_workmanager_sync_button")
                ) {
                    Icon(Icons.Filled.Sync, null, modifier = Modifier.size(16.dp), tint = ac.brandText)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (state.pendingOfflineCount > 0) {
                            "Sinkronkan Antrean & Cloud Sekarang"
                        } else {
                            "Sinkronkan Room & Cloud Sekarang"
                        },
                        color = ac.brandText,
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = onSignOut,
                    colors = ButtonDefaults.buttonColors(containerColor = Rose600, contentColor = Color.White),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Keluar Akun", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

@Composable
private fun DuesDeadlineNotificationSettingsCard(
    globalSettings: SystemSettings = SystemSettings(),
    isPrimaryAdmin: Boolean = false,
    onSaveGlobalDeadlinePolicy: (enabled: Boolean, dueDay: Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val ac = adaptiveColors
    var status by remember { mutableStateOf(DuesDeadlineNotificationScheduler.getStatus(context)) }
    var hasPermission by remember { mutableStateOf(HimbauanNotificationHelper.hasNotificationPermission(context)) }
    var selectedDueDay by remember(status.dueDayOfMonth, globalSettings.deadlineReminderDay) {
        mutableIntStateOf(globalSettings.deadlineReminderDay.coerceIn(1, 28))
    }
    var pendingImmediateTest by remember { mutableStateOf(false) }
    LaunchedEffect(globalSettings.deadlineReminderEnabled, globalSettings.deadlineReminderDay) {
        DuesDeadlineNotificationScheduler.setDueDayOfMonth(context, globalSettings.deadlineReminderDay)
        DuesDeadlineNotificationScheduler.setServiceEnabled(context, globalSettings.deadlineReminderEnabled)
        status = DuesDeadlineNotificationScheduler.getStatus(context)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted || HimbauanNotificationHelper.hasNotificationPermission(context)
        if (granted) {
            DuesDeadlineNotificationScheduler.setServiceEnabled(context, true)
            if (isPrimaryAdmin) {
                onSaveGlobalDeadlinePolicy(true, selectedDueDay)
            }
            if (pendingImmediateTest) {
                pendingImmediateTest = false
                DuesDeadlineNotificationScheduler.enqueueImmediateCheck(context, forceNotify = true)
                Toast.makeText(context, "Pengingat jatuh tempo dikirim jika tagihan belum lunas.", Toast.LENGTH_SHORT).show()
            }
            status = DuesDeadlineNotificationScheduler.getStatus(context)
        } else {
            pendingImmediateTest = false
            Toast.makeText(context, "Izin notifikasi diperlukan agar pengingat jatuh tempo muncul.", Toast.LENGTH_SHORT).show()
        }
    }

    M3SurfaceCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("dues_deadline_notifier_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = ac.brandSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = null,
                                tint = ac.brandText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Pengingat Jatuh Tempo Iuran",
                            style = MaterialTheme.typography.titleSmall,
                            color = ac.textPrimary
                        )
                        Text(
                            text = if (isPrimaryAdmin) {
                                "Sinkron kebijakan jatuh tempo global ke seluruh perangkat"
                            } else {
                                "Notifikasi lokal sebelum batas bayar bulanan"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.textSecondary
                        )
                    }
                }
                Switch(
                    checked = if (isPrimaryAdmin) globalSettings.deadlineReminderEnabled else status.enabled,
                    onCheckedChange = { checked ->
                        if (checked && !hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            pendingImmediateTest = false
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            DuesDeadlineNotificationScheduler.setServiceEnabled(context, checked)
                            if (isPrimaryAdmin) {
                                onSaveGlobalDeadlinePolicy(checked, selectedDueDay)
                            }
                            status = DuesDeadlineNotificationScheduler.getStatus(context)
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Navy800
                    ),
                    modifier = Modifier.testTag("toggle_dues_deadline_notifier")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(5, 10, 15, 20).forEach { dayOption ->
                    val isSelected = selectedDueDay == dayOption
                    Surface(
                        onClick = {
                            selectedDueDay = dayOption
                            DuesDeadlineNotificationScheduler.setDueDayOfMonth(context, dayOption)
                            if (isPrimaryAdmin) {
                                onSaveGlobalDeadlinePolicy(globalSettings.deadlineReminderEnabled, dayOption)
                            }
                            status = DuesDeadlineNotificationScheduler.getStatus(context)
                        },
                        color = if (isSelected) Navy800 else ac.cardElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) Navy800 else ac.borderSubtle
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("deadline_due_day_$dayOption")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Tgl $dayOption",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) Color.White else ac.textPrimary,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Text(
                text = "Batas jatuh tempo: Tanggal $selectedDueDay setiap bulan • Pemeriksaan terakhir: ${
                    DuesDeadlineNotificationScheduler.formatLastCheck(status.lastCheckAtMillis)
                }",
                style = MaterialTheme.typography.bodySmall,
                color = ac.textMuted
            )

            OutlinedButton(
                onClick = {
                    if (!hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pendingImmediateTest = true
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        DuesDeadlineNotificationScheduler.enqueueImmediateCheck(context, forceNotify = true)
                        Toast.makeText(
                            context,
                            "Pemeriksaan & pengingat jatuh tempo dijalankan di latar belakang.",
                            Toast.LENGTH_SHORT
                        ).show()
                        status = DuesDeadlineNotificationScheduler.getStatus(context)
                    }
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, ac.brandBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("trigger_dues_deadline_notifier_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.NotificationsActive,
                    contentDescription = null,
                    tint = ac.brandText,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Kirim Pengingat Jatuh Tempo Sekarang",
                    color = ac.brandText,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun BiometricSecuritySettingsCard(
    biometricState: BiometricSecurityState,
    onTogglePortalBiometric: (Boolean) -> Unit,
    onTogglePaymentBiometric: (Boolean) -> Unit,
    onLockPortalNow: () -> Unit,
    onOpenBiometricEnroll: () -> Unit
) {
    val ac = adaptiveColors
    val isAvailable = biometricState.availability == BiometricAvailability.AVAILABLE
    val (statusLabel, statusBg, statusFg) = when {
        isAvailable && biometricState.portalLockEnabled -> Triple("Aktif", ac.emeraldSurface, ac.emeraldText)
        isAvailable -> Triple("Siap Diaktifkan", ac.brandSurface, ac.brandText)
        biometricState.availability == BiometricAvailability.NONE_ENROLLED -> Triple("Belum Terdaftar", ac.amberSurface, ac.amberText)
        else -> Triple("Tidak Didukung", ac.subtleContainer, ac.textMuted)
    }

    M3SurfaceCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("biometric_security_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = ac.brandSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Fingerprint,
                                contentDescription = null,
                                tint = ac.brandText,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Keamanan Biometrik",
                            style = MaterialTheme.typography.titleSmall,
                            color = ac.textPrimary
                        )
                        Text(
                            text = "Sidik Jari / Pengenalan Wajah",
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.textSecondary
                        )
                    }
                }
                Surface(
                    color = statusBg,
                    shape = CircleShape
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusFg,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (biometricState.availability == BiometricAvailability.NONE_ENROLLED) {
                Surface(
                    color = ac.cardElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ac.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Perangkat mendukung sensor biometrik, namun belum ada sidik jari atau wajah yang didaftarkan di Setelan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.textSecondary
                        )
                        OutlinedButton(
                            onClick = onOpenBiometricEnroll,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("enroll_biometric_button")
                        ) {
                            Icon(Icons.Filled.Settings, null, modifier = Modifier.size(16.dp), tint = ac.brandText)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Daftarkan Sidik Jari / Wajah", fontWeight = FontWeight.Bold, color = ac.textPrimary)
                        }
                    }
                }
            } else if (biometricState.availability == BiometricAvailability.NO_HARDWARE ||
                biometricState.availability == BiometricAvailability.TEMPORARILY_UNAVAILABLE
            ) {
                Text(
                    text = if (biometricState.availability == BiometricAvailability.TEMPORARILY_UNAVAILABLE) {
                        "Sensor biometrik sedang sibuk atau belum tersedia sementara."
                    } else {
                        "Perangkat ini tidak memiliki sensor sidik jari atau wajah yang kompatibel."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = ac.textSecondary
                )
            }

            HorizontalDivider(color = ac.divider)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Kunci Portal Warga",
                        style = MaterialTheme.typography.labelLarge,
                        color = ac.textPrimary
                    )
                    Text(
                        text = "Minta sidik jari / wajah saat membuka aplikasi atau kembali dari latar belakang.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textSecondary
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Switch(
                    checked = biometricState.portalLockEnabled,
                    onCheckedChange = onTogglePortalBiometric,
                    enabled = isAvailable || biometricState.portalLockEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Navy800
                    ),
                    modifier = Modifier.testTag("toggle_biometric_portal_lock")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Verifikasi Saat Pembayaran",
                        style = MaterialTheme.typography.labelLarge,
                        color = ac.textPrimary
                    )
                    Text(
                        text = "Konfirmasi biometrik sebelum mengirim bukti pembayaran iuran.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textSecondary
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Switch(
                    checked = biometricState.requireOnPayment,
                    onCheckedChange = onTogglePaymentBiometric,
                    enabled = isAvailable || biometricState.requireOnPayment,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Navy800
                    ),
                    modifier = Modifier.testTag("toggle_biometric_payment_confirm")
                )
            }

            if (isAvailable && biometricState.portalLockEnabled) {
                OutlinedButton(
                    onClick = onLockPortalNow,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ac.brandBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("lock_portal_now_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = ac.brandText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Kunci Portal Sekarang",
                        color = ac.brandText,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemePreferenceCard(
    selectedMode: AppThemeMode,
    onSelectMode: (AppThemeMode) -> Unit
) {
    val ac = adaptiveColors
    M3SurfaceCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("theme_preference_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = ac.brandSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Palette,
                            contentDescription = null,
                            tint = ac.brandText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tampilan & Tema Aplikasi",
                        style = MaterialTheme.typography.titleSmall,
                        color = ac.textPrimary
                    )
                    Text(
                        text = selectedMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val options = listOf(
                    Triple(AppThemeMode.SYSTEM, Icons.Filled.BrightnessAuto, "Sistem"),
                    Triple(AppThemeMode.LIGHT, Icons.Filled.LightMode, "Terang"),
                    Triple(AppThemeMode.DARK, Icons.Filled.DarkMode, "Gelap")
                )
                options.forEach { (mode, icon, shortLabel) ->
                    val isSelected = selectedMode == mode
                    val tag = when (mode) {
                        AppThemeMode.SYSTEM -> "theme_mode_system"
                        AppThemeMode.LIGHT -> "theme_mode_light"
                        AppThemeMode.DARK -> "theme_mode_dark"
                    }
                    Surface(
                        onClick = { onSelectMode(mode) },
                        color = if (isSelected) Navy800 else ac.cardElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) Gold400 else ac.borderSubtle
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag(tag)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = shortLabel,
                                tint = if (isSelected) Gold400 else ac.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) Color.White else ac.textPrimary,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FcmPushPreferencesCard(
    fcmSynced: Boolean,
    onSyncPreferences: () -> Unit
) {
    val context = LocalContext.current
    val ac = adaptiveColors
    var prefs by remember { mutableStateOf(BlokCePushManager.getPreferences(context)) }
    var hasPermission by remember {
        mutableStateOf(HimbauanNotificationHelper.hasNotificationPermission(context))
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (granted) {
            onSyncPreferences()
        }
    }

    M3SurfaceCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("fcm_push_preferences_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = ac.brandSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = null,
                                tint = ac.brandText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Push Notifikasi Cloud (FCM)",
                            style = MaterialTheme.typography.titleSmall,
                            color = ac.textPrimary
                        )
                        Text(
                            text = "Pilih jenis kabar yang ingin diterima langsung",
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.textSecondary
                        )
                    }
                }
                Surface(
                    color = if (fcmSynced) ac.emeraldSurface else ac.brandSurface,
                    shape = CircleShape
                ) {
                    Text(
                        text = if (fcmSynced) "Terhubung" else "Siaga",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (fcmSynced) ac.emeraldText else ac.brandText,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            FcmCategoryToggleRow(
                title = "Pengumuman Baru",
                subtitle = "Info rapat, kerja bakti, dan himbauan darurat",
                checked = prefs.announcementsEnabled,
                testTag = "toggle_fcm_announcements",
                onCheckedChange = { enabled ->
                    prefs = BlokCePushManager.setCategoryEnabled(context, PushEventType.ANNOUNCEMENT, enabled)
                    onSyncPreferences()
                }
            )
            FcmCategoryToggleRow(
                title = "Pengingat Pembayaran",
                subtitle = "Notifikasi iuran bulanan & konfirmasi pelunasan",
                checked = prefs.paymentRemindersEnabled,
                testTag = "toggle_fcm_payment_reminders",
                onCheckedChange = { enabled ->
                    prefs = BlokCePushManager.setCategoryEnabled(context, PushEventType.PAYMENT_REMINDER, enabled)
                    onSyncPreferences()
                }
            )
            FcmCategoryToggleRow(
                title = "Pembaruan Sistem",
                subtitle = "Info pemeliharaan portal, QRIS, dan fitur baru",
                checked = prefs.systemUpdatesEnabled,
                testTag = "toggle_fcm_system_updates",
                onCheckedChange = { enabled ->
                    prefs = BlokCePushManager.setCategoryEnabled(context, PushEventType.SYSTEM_UPDATE, enabled)
                    onSyncPreferences()
                }
            )

            OutlinedButton(
                onClick = {
                    if (!hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        onSyncPreferences()
                        Toast.makeText(
                            context,
                            "Preferensi topik FCM & token perangkat disinkronkan.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, ac.brandBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("sync_fcm_preferences_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Sync,
                    contentDescription = null,
                    tint = ac.brandText,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (hasPermission || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        "Sinkronkan Topik & Token FCM"
                    } else {
                        "Izinkan & Aktifkan Push Notifikasi"
                    },
                    color = ac.brandText,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun FcmCategoryToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val ac = adaptiveColors
    Surface(
        color = ac.cardElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, ac.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = ac.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = ac.textMuted
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Navy800
                ),
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}

@Composable
private fun AuthDiagnosticsCard(
    adminVerification: AdminVerificationResult?,
    logs: List<AuthDiagnosticLogEntry>,
    onCopyReport: () -> Unit,
    onClearLogs: () -> Unit
) {
    val ac = adaptiveColors
    val errorCount = remember(logs) {
        logs.count {
            it.category == AuthLogCategory.FIRESTORE_PERMISSION_ERROR ||
                it.severity == AuthLogSeverity.ERROR
        }
    }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale("id", "ID")) }
    val statusText = when (adminVerification) {
        is AdminVerificationResult.Authorized -> "Koleksi 'admins' Terverifikasi"
        is AdminVerificationResult.Unauthorized -> "Ditolak (${adminVerification.reasonCode.name})"
        AdminVerificationResult.Checking -> "Memeriksa Koleksi 'admins'..."
        null -> "Belum Diperiksa"
    }
    val statusBg = when (adminVerification) {
        is AdminVerificationResult.Authorized -> ac.emeraldSurface
        is AdminVerificationResult.Unauthorized -> ac.roseSurface
        else -> ac.subtleContainer
    }
    val statusFg = when (adminVerification) {
        is AdminVerificationResult.Authorized -> ac.emeraldText
        is AdminVerificationResult.Unauthorized -> ac.roseText
        else -> ac.textSecondary
    }

    M3SurfaceCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = if (errorCount > 0) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        borderColor = if (errorCount > 0) ac.roseBorder else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.78f),
        modifier = Modifier.testTag("auth_diagnostics_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = if (errorCount > 0) ac.roseSurface else ac.brandSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.BugReport,
                                contentDescription = "Diagnostik Auth dan Firestore",
                                tint = if (errorCount > 0) ac.roseText else ac.brandText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Diagnostik Auth & Izin Firestore",
                            style = MaterialTheme.typography.titleSmall,
                            color = ac.textPrimary
                        )
                        Text(
                            text = "${logs.size} event tercatat • $errorCount error izin/sesi",
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.textSecondary
                        )
                    }
                }
                Surface(color = statusBg, shape = CircleShape) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusFg,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (logs.isEmpty()) {
                Text(
                    text = "Belum ada perubahan status Firebase Auth atau penolakan izin Firestore pada sesi ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ac.textMuted
                )
            } else {
                logs.take(5).forEach { entry ->
                    val entryBg = when (entry.severity) {
                        AuthLogSeverity.ERROR -> ac.roseSurface
                        AuthLogSeverity.WARNING -> ac.amberSurface
                        AuthLogSeverity.INFO -> ac.cardElevated
                    }
                    val entryAccent = when (entry.severity) {
                        AuthLogSeverity.ERROR -> ac.roseText
                        AuthLogSeverity.WARNING -> ac.amberText
                        AuthLogSeverity.INFO -> ac.brandText
                    }
                    Surface(
                        color = entryBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ac.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${entry.category.name} • ${entry.event}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = entryAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = timeFormatter.format(Date(entry.timestampMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ac.textMuted
                                )
                            }
                            Text(
                                text = entry.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = ac.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!entry.firestorePath.isNullOrBlank()) {
                                Text(
                                    text = "Path: ${entry.firestoreOperation ?: "op"} ${entry.firestorePath} (${entry.errorCode ?: "-"})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ac.textMuted
                                )
                            }
                            if (!entry.diagnosticHint.isNullOrBlank()) {
                                Text(
                                    text = "Analisis: ${entry.diagnosticHint}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ac.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCopyReport,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ac.brandBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("copy_auth_diagnostics_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = null,
                        tint = ac.brandText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Salin Log", color = ac.brandText, fontWeight = FontWeight.Bold)
                }
                if (logs.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onClearLogs,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ac.borderSubtle),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clear_auth_diagnostics_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Bersihkan log diagnostik",
                            tint = ac.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Bersihkan", color = ac.textSecondary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}



