package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.auth.AdminVerificationResult
import com.example.data.model.ManagedAccount
import com.example.data.model.PRIMARY_ADMIN_EMAIL
import com.example.data.model.Resident
import com.example.ui.components.M3SurfaceCard
import com.example.ui.components.OfflineSyncSnackbar
import com.example.ui.components.directionalTabTransition
import com.example.ui.theme.Emerald600
import com.example.ui.theme.Rose600
import com.example.ui.theme.adaptiveColors
import com.example.ui.theme.adaptiveFieldColors
import com.example.ui.viewmodel.MainUiState

private enum class AccountsSectionTab(val label: String, val icon: ImageVector) {
    MANAGED_LIST("Daftar Akun", Icons.Filled.Badge),
    CREATE_CREDENTIALS("Buat Akun", Icons.Filled.PersonAdd),
    REGISTERED_USERS("User Cloud", Icons.Filled.CloudDone)
}

private enum class AccountListFilter(val label: String) {
    ALL("Semua"),
    ACTIVE("Aktif"),
    INACTIVE("Nonaktif"),
    PENDING_EMAIL("Belum Email")
}

@Composable
fun AdminUtamaAccountsScreen(
    state: MainUiState,
    onCreateAccount: (
        username: String,
        password: String,
        name: String,
        house: String,
        phone: String,
        email: String,
        hidmatEnabled: Boolean,
        activeNow: Boolean
    ) -> Unit,
    onToggleActive: (accountId: String, active: Boolean) -> Unit,
    onResetPassword: (accountId: String, newPassword: String) -> Unit,
    onDeleteManagedAccount: (accountId: String) -> Unit,
    onDeleteCloudResident: (residentId: String) -> Unit,
    onCopyCredentials: (ManagedAccount) -> Unit,
    onBack: () -> Unit,
    onCreateAccountResult: (suspend (
        username: String,
        password: String,
        name: String,
        house: String,
        phone: String,
        email: String,
        hidmatEnabled: Boolean,
        activeNow: Boolean
    ) -> Result<ManagedAccount>)? = null,
    onEditProfile: (
        targetUid: String,
        username: String,
        name: String,
        house: String,
        phone: String,
        hidmatEnabled: Boolean,
        makeAdmin: Boolean,
        roleLabel: String,
        newPasswordOrNull: String?,
        active: Boolean?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> }
) {
    BackHandler(onBack = onBack)
    val coroutineScope = rememberCoroutineScope()

    val ac = adaptiveColors
    val unauthorizedState = state.adminVerification as? AdminVerificationResult.Unauthorized
    val verificationAllowsPrimary = when (val verification = state.adminVerification) {
        null -> true
        is AdminVerificationResult.Authorized -> verification.isPrimaryAdmin
        AdminVerificationResult.Checking,
        is AdminVerificationResult.Unauthorized -> false
    }
    val isPrimaryAdmin = state.currentResident?.primaryAdmin == true && verificationAllowsPrimary

    var activeSection by remember { mutableStateOf(AccountsSectionTab.MANAGED_LIST) }
    var searchQuery by remember { mutableStateOf("") }
    var listFilter by remember { mutableStateOf(AccountListFilter.ALL) }

    // Create credential form state
    var newUsername by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var newPasswordVisible by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newHouse by remember { mutableStateOf("") }
    var newPhone by remember { mutableStateOf("") }
    var newEmail by remember { mutableStateOf("") }
    var newHidmat by remember { mutableStateOf(false) }
    var newActiveNow by remember { mutableStateOf(true) }
    var createFormError by remember { mutableStateOf<String?>(null) }

    // Dialog states
    var resetTarget by remember { mutableStateOf<ManagedAccount?>(null) }
    var resetPasswordInput by remember { mutableStateOf("") }
    var deleteManagedTarget by remember { mutableStateOf<ManagedAccount?>(null) }
    var deleteResidentTarget by remember { mutableStateOf<Resident?>(null) }
    var editingManagedAccount by remember { mutableStateOf<ManagedAccount?>(null) }
    var editingCloudResident by remember { mutableStateOf<Resident?>(null) }

    var offlineSnackbarDismissed by remember { mutableStateOf(false) }
    LaunchedEffect(state.isOnline, state.pendingOfflineCount) {
        if (state.isOnline) {
            offlineSnackbarDismissed = false
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            OfflineSyncSnackbar(
                visible = !state.isOnline && !offlineSnackbarDismissed,
                pendingOfflineCount = state.pendingOfflineCount,
                onDismiss = { offlineSnackbarDismissed = true }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (!isPrimaryAdmin) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    M3SurfaceCard(
                        shape = RoundedCornerShape(24.dp),
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        borderColor = ac.roseBorder,
                        modifier = Modifier.widthIn(max = 420.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AdminPanelSettings,
                                contentDescription = null,
                                tint = ac.roseText,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Akses Ditolak (Khusus Admin Utama)",
                                style = MaterialTheme.typography.titleMedium,
                                color = ac.textPrimary,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = unauthorizedState?.feedbackMessage
                                    ?: "Hanya Admin Utama ($PRIMARY_ADMIN_EMAIL) yang berwenang membuat, mengaktifkan, atau menghapus akun pengguna Blok CE PSA.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ac.textSecondary,
                                textAlign = TextAlign.Center
                            )
                            if (!unauthorizedState?.technicalDetail.isNullOrBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "${unauthorizedState?.reasonCode?.name.orEmpty()}: ${unauthorizedState?.technicalDetail.orEmpty()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ac.textMuted,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                            Button(
                                onClick = onBack,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_accounts_back_button")
                            ) {
                                Text("Kembali", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                return@Box
            }

            val managed = state.managedAccounts
            val activeCount = remember(managed) { managed.count { it.active } }
            val inactiveCount = remember(managed) { managed.count { !it.active } }
            val emailVerifiedCount = remember(managed) {
                managed.count { it.emailActivated && it.registeredEmail.isNotBlank() }
            }

            val cleanQuery = searchQuery.trim().lowercase()
            val filteredManaged = remember(managed, cleanQuery, listFilter) {
                managed.filter { acc ->
                    val matchesFilter = when (listFilter) {
                        AccountListFilter.ALL -> true
                        AccountListFilter.ACTIVE -> acc.active
                        AccountListFilter.INACTIVE -> !acc.active
                        AccountListFilter.PENDING_EMAIL -> !acc.emailActivated || acc.registeredEmail.isBlank()
                    }
                    val matchesQuery = cleanQuery.isBlank() ||
                        acc.username.lowercase().contains(cleanQuery) ||
                        acc.name.lowercase().contains(cleanQuery) ||
                        acc.house.lowercase().contains(cleanQuery) ||
                        acc.registeredEmail.lowercase().contains(cleanQuery) ||
                        acc.phone.contains(cleanQuery)
                    matchesFilter && matchesQuery
                }
            }

            val filteredCloudUsers = remember(state.allResidents, cleanQuery) {
                state.allResidents.filter { r ->
                    cleanQuery.isBlank() ||
                        r.name.lowercase().contains(cleanQuery) ||
                        r.username.lowercase().contains(cleanQuery) ||
                        r.house.lowercase().contains(cleanQuery) ||
                        r.email.lowercase().contains(cleanQuery)
                }
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("admin_utama_accounts_screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Dedicated Material 3 Primary Container Hero Header with Back Navigation
                M3SurfaceCard(
                    shape = RoundedCornerShape(26.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    borderColor = ac.brandBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                IconButton(
                                    onClick = onBack,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("admin_accounts_back_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Kembali ke Panel Admin",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ADMIN UTAMA • MANAJEMEN AKUN",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Kredensial & Aktivasi Warga",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, ac.brandBorder)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(10.dp)
                                        .size(20.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AccountMetricTile("Aktif", activeCount.toString(), ac.emeraldText, Modifier.weight(1f))
                            AccountMetricTile("Nonaktif", inactiveCount.toString(), ac.roseText, Modifier.weight(1f))
                            AccountMetricTile("Email OK", emailVerifiedCount.toString(), ac.brandText, Modifier.weight(1f))
                            AccountMetricTile("Cloud", state.allResidents.size.toString(), ac.danaText, Modifier.weight(1f))
                        }
                    }
                }

                // Spacious Section Switcher (prevents stacked forms overlapping list)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, ac.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AccountsSectionTab.entries.forEach { tab ->
                            val selected = activeSection == tab
                            val containerBg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                label = "acc_sec_bg"
                            )
                            Surface(
                                color = containerBg,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { activeSection = tab }
                                    .testTag("accounts_section_${tab.name.lowercase()}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = null,
                                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else ac.textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else ac.textPrimary,
                                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = activeSection,
                    transitionSpec = {
                        directionalTabTransition(forward = targetState.ordinal >= initialState.ordinal)
                    },
                    modifier = Modifier.animateContentSize(
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                    ),
                    label = "accounts_section_content"
                ) { section ->
                    when (section) {
                        AccountsSectionTab.MANAGED_LIST -> {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                M3SurfaceCard(
                                    shape = RoundedCornerShape(22.dp),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            placeholder = { Text("Cari @username, nama, blok rumah, email...") },
                                            leadingIcon = {
                                                Icon(Icons.Filled.Search, contentDescription = null, tint = ac.textMuted)
                                            },
                                            trailingIcon = {
                                                if (searchQuery.isNotEmpty()) {
                                                    IconButton(
                                                        onClick = { searchQuery = "" },
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Icon(Icons.Filled.Clear, contentDescription = "Hapus pencarian", tint = ac.textMuted)
                                                    }
                                                }
                                            },
                                            singleLine = true,
                                            colors = adaptiveFieldColors(),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("accounts_search_input")
                                        )

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            AccountListFilter.entries.forEach { filter ->
                                                val selected = listFilter == filter
                                                Surface(
                                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                                                    shape = RoundedCornerShape(12.dp),
                                                    border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else ac.borderSubtle),
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .clickable { listFilter = filter }
                                                        .testTag("accounts_filter_${filter.name.lowercase()}")
                                                ) {
                                                    Box(
                                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = filter.label,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else ac.textPrimary,
                                                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                                            maxLines = 1
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (filteredManaged.isEmpty()) {
                                    M3SurfaceCard(
                                        shape = RoundedCornerShape(22.dp),
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(24.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Group,
                                                contentDescription = null,
                                                tint = ac.brandText,
                                                modifier = Modifier.size(34.dp)
                                            )
                                            Text(
                                                text = if (managed.isEmpty()) {
                                                    "Belum ada akun manual yang dibuat Admin Utama"
                                                } else {
                                                    "Tidak ada akun yang cocok dengan filter ini"
                                                },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = ac.textPrimary,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.Center
                                            )
                                            Button(
                                                onClick = { activeSection = AccountsSectionTab.CREATE_CREDENTIALS },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = MaterialTheme.colorScheme.primary,
                                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                                ),
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("empty_state_create_account_btn")
                                            ) {
                                                Icon(Icons.Filled.PersonAdd, null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text("Buat Kredensial Baru", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                } else {
                                    filteredManaged.forEach { acc ->
                                        val accId = acc.effectiveId
                                        M3SurfaceCard(
                                            shape = RoundedCornerShape(22.dp),
                                            containerColor = if (acc.active) MaterialTheme.colorScheme.surfaceContainerLow else ac.amberSurface,
                                            borderColor = if (acc.active) ac.brandBorder else ac.amberBorder,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(14.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            Text(
                                                                text = "@${acc.username}",
                                                                style = MaterialTheme.typography.titleSmall,
                                                                color = ac.textPrimary,
                                                                fontWeight = FontWeight.Black,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Surface(
                                                                color = if (acc.active) ac.emeraldSurface else ac.roseSurface,
                                                                shape = CircleShape
                                                            ) {
                                                                Text(
                                                                    text = if (acc.active) "AKTIF" else "NONAKTIF",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = if (acc.active) ac.emeraldText else ac.roseText,
                                                                    fontWeight = FontWeight.Black,
                                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                                )
                                                            }
                                                        }
                                                        Text(
                                                            text = "${acc.name} • ${acc.house}" +
                                                                if (acc.phone.isNotBlank()) " • ${acc.phone}" else "",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = ac.textSecondary,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = when {
                                                                acc.emailActivated && acc.registeredEmail.isNotBlank() ->
                                                                    "Email aktif: ${acc.registeredEmail}"
                                                                acc.registeredEmail.isNotBlank() ->
                                                                    "Email terdaftar (menunggu Google): ${acc.registeredEmail}"
                                                                else -> "Warga belum aktivasi email di Profil"
                                                            },
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = if (acc.emailActivated) ac.emeraldText else ac.amberText,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }

                                                    Spacer(modifier = Modifier.width(8.dp))

                                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                        Switch(
                                                            checked = acc.active,
                                                            onCheckedChange = { checked -> onToggleActive(accId, checked) },
                                                            colors = SwitchDefaults.colors(
                                                                checkedThumbColor = Color.White,
                                                                checkedTrackColor = Emerald600,
                                                                uncheckedThumbColor = Color.White,
                                                                uncheckedTrackColor = Rose600.copy(alpha = 0.55f)
                                                            ),
                                                            modifier = Modifier.testTag("toggle_account_active_$accId")
                                                        )
                                                        Text(
                                                            text = if (acc.active) "Aktif" else "Nonaktif",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (acc.active) ac.emeraldText else ac.roseText,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }

                                                HorizontalDivider(color = ac.divider)

                                                // Spacious non-cramped action bar (48dp+ height, single line labels)
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    OutlinedButton(
                                                        onClick = { onCopyCredentials(acc) },
                                                        shape = RoundedCornerShape(12.dp),
                                                        border = BorderStroke(1.dp, ac.brandBorder),
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .heightIn(min = 48.dp)
                                                            .testTag("copy_account_credentials_$accId")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.ContentCopy,
                                                            contentDescription = null,
                                                            tint = ac.brandText,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text(
                                                            text = "Salin Akun",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = ac.textPrimary,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            resetTarget = acc
                                                            resetPasswordInput = ""
                                                        },
                                                        shape = RoundedCornerShape(12.dp),
                                                        border = BorderStroke(1.dp, ac.danaBorder),
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .heightIn(min = 48.dp)
                                                            .testTag("reset_account_password_$accId")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.LockReset,
                                                            contentDescription = null,
                                                            tint = ac.danaText,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text(
                                                            text = "Reset PW",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = ac.textPrimary,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Surface(
                                                        color = ac.brandSurface,
                                                        shape = RoundedCornerShape(12.dp),
                                                        border = BorderStroke(1.dp, ac.brandBorder)
                                                    ) {
                                                        IconButton(
                                                            onClick = { editingManagedAccount = acc },
                                                            modifier = Modifier
                                                                .size(48.dp)
                                                                .testTag("edit_managed_account_$accId")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.Edit,
                                                                contentDescription = "Edit profil @${acc.username}",
                                                                tint = ac.brandText
                                                            )
                                                        }
                                                    }
                                                    Surface(
                                                        color = ac.roseSurface,
                                                        shape = RoundedCornerShape(12.dp),
                                                        border = BorderStroke(1.dp, ac.roseBorder)
                                                    ) {
                                                        IconButton(
                                                            onClick = { deleteManagedTarget = acc },
                                                            modifier = Modifier
                                                                .size(48.dp)
                                                                .testTag("delete_managed_account_$accId")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.Delete,
                                                                contentDescription = "Hapus akun @${acc.username}",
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
                        }

                        AccountsSectionTab.CREATE_CREDENTIALS -> {
                            M3SurfaceCard(
                                shape = RoundedCornerShape(24.dp),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Buat Kredensial Akun Warga",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = ac.textPrimary,
                                        fontWeight = FontWeight.Black
                                    )
                                    Text(
                                        text = "Tidak ada registrasi mandiri. Hanya akun yang dibuat & diaktifkan di sini yang bisa masuk ke portal.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ac.textSecondary
                                    )

                                    OutlinedTextField(
                                        value = newUsername,
                                        onValueChange = {
                                            newUsername = it
                                            createFormError = null
                                        },
                                        label = { Text("Username Awal (wajib)") },
                                        placeholder = { Text("contoh: budi.ce05") },
                                        singleLine = true,
                                        colors = adaptiveFieldColors(),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("admin_new_account_username_input")
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = newPassword,
                                            onValueChange = {
                                                newPassword = it
                                                createFormError = null
                                            },
                                            label = { Text("Password Awal (min 4 karakter)") },
                                            visualTransformation = if (newPasswordVisible) {
                                                VisualTransformation.None
                                            } else {
                                                PasswordVisualTransformation()
                                            },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                            trailingIcon = {
                                                IconButton(
                                                    onClick = { newPasswordVisible = !newPasswordVisible },
                                                    modifier = Modifier.size(48.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (newPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                        contentDescription = if (newPasswordVisible) "Sembunyikan" else "Tampilkan",
                                                        tint = ac.textMuted
                                                    )
                                                }
                                            },
                                            singleLine = true,
                                            colors = adaptiveFieldColors(),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("admin_new_account_password_input")
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                val randomSuffix = (1000..9999).random()
                                                newPassword = "BlokCE$randomSuffix"
                                                newPasswordVisible = true
                                                createFormError = null
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, ac.brandBorder),
                                            modifier = Modifier
                                                .heightIn(min = 54.dp)
                                                .testTag("generate_random_password_button")
                                        ) {
                                            Icon(Icons.Filled.Casino, null, tint = ac.brandText, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Acak", color = ac.brandText, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }
                                    }

                                    OutlinedTextField(
                                        value = newName,
                                        onValueChange = {
                                            newName = it
                                            createFormError = null
                                        },
                                        label = { Text("Nama Lengkap Warga (wajib)") },
                                        singleLine = true,
                                        colors = adaptiveFieldColors(),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("admin_new_account_name_input")
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = newHouse,
                                            onValueChange = {
                                                newHouse = it
                                                createFormError = null
                                            },
                                            label = { Text("No. Rumah") },
                                            placeholder = { Text("Blok CE-05") },
                                            singleLine = true,
                                            colors = adaptiveFieldColors(),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("admin_new_account_house_input")
                                        )
                                        OutlinedTextField(
                                            value = newPhone,
                                            onValueChange = { newPhone = it },
                                            label = { Text("No. HP") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                            singleLine = true,
                                            colors = adaptiveFieldColors(),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("admin_new_account_phone_input")
                                        )
                                    }

                                    OutlinedTextField(
                                        value = newEmail,
                                        onValueChange = {
                                            newEmail = it
                                            createFormError = null
                                        },
                                        label = { Text("Email Google (opsional / diisi warga di Profil)") },
                                        placeholder = { Text("nama@gmail.com") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                        singleLine = true,
                                        colors = adaptiveFieldColors(),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("admin_new_account_email_input")
                                    )

                                    Surface(
                                        color = ac.cardElevated,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, ac.borderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Wajib Iuran Hidmat",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = ac.textPrimary,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Switch(
                                                    checked = newHidmat,
                                                    onCheckedChange = { newHidmat = it },
                                                    colors = SwitchDefaults.colors(
                                                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                                        checkedTrackColor = MaterialTheme.colorScheme.primary
                                                    )
                                                )
                                            }
                                            HorizontalDivider(color = ac.divider)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Langsung Aktifkan Akun Sekarang",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = ac.textPrimary,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Switch(
                                                    checked = newActiveNow,
                                                    onCheckedChange = { newActiveNow = it },
                                                    colors = SwitchDefaults.colors(
                                                        checkedThumbColor = Color.White,
                                                        checkedTrackColor = Emerald600
                                                    )
                                                )
                                            }
                                        }
                                    }

                                    if (createFormError != null) {
                                        Surface(
                                            color = ac.roseSurface,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, ac.roseBorder),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = createFormError ?: "",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ac.roseText,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(10.dp)
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            val cleanEmail = newEmail.trim()
                                            when {
                                                newUsername.trim().length < 3 ->
                                                    createFormError = "Username awal minimal 3 karakter."
                                                newPassword.length < 4 ->
                                                    createFormError = "Password awal minimal 4 karakter."
                                                newName.isBlank() || newHouse.isBlank() ->
                                                    createFormError = "Nama lengkap dan nomor rumah wajib diisi."
                                                cleanEmail.isNotBlank() && (!cleanEmail.contains("@") || !cleanEmail.contains(".")) ->
                                                    createFormError = "Format email Google tidak valid."
                                                else -> {
                                                    if (onCreateAccountResult != null) {
                                                        coroutineScope.launch {
                                                            val res = onCreateAccountResult(
                                                                newUsername,
                                                                newPassword,
                                                                newName,
                                                                newHouse,
                                                                newPhone,
                                                                cleanEmail,
                                                                newHidmat,
                                                                newActiveNow
                                                            )
                                                            if (res.isSuccess) {
                                                                newUsername = ""
                                                                newPassword = ""
                                                                newName = ""
                                                                newHouse = ""
                                                                newPhone = ""
                                                                newEmail = ""
                                                                newHidmat = false
                                                                newActiveNow = true
                                                                createFormError = null
                                                                activeSection = AccountsSectionTab.MANAGED_LIST
                                                            } else {
                                                                createFormError = res.exceptionOrNull()?.localizedMessage
                                                                    ?: "Gagal menyimpan akun ke Cloud. Periksa koneksi & coba lagi."
                                                            }
                                                        }
                                                    } else {
                                                        onCreateAccount(
                                                            newUsername,
                                                            newPassword,
                                                            newName,
                                                            newHouse,
                                                            newPhone,
                                                            cleanEmail,
                                                            newHidmat,
                                                            newActiveNow
                                                        )
                                                        newUsername = ""
                                                        newPassword = ""
                                                        newName = ""
                                                        newHouse = ""
                                                        newPhone = ""
                                                        newEmail = ""
                                                        newHidmat = false
                                                        newActiveNow = true
                                                        createFormError = null
                                                        activeSection = AccountsSectionTab.MANAGED_LIST
                                                    }
                                                }
                                            }
                                        },
                                        enabled = !state.isMutating,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .testTag("admin_create_account_button")
                                    ) {
                                        Icon(Icons.Filled.PersonAdd, null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Buat & Simpan ke Cloud",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            }
                        }

                        AccountsSectionTab.REGISTERED_USERS -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text("Cari pengguna Cloud...") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Search, contentDescription = null, tint = ac.textMuted)
                                    },
                                    singleLine = true,
                                    colors = adaptiveFieldColors(),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (filteredCloudUsers.isEmpty()) {
                                    M3SurfaceCard(
                                        shape = RoundedCornerShape(22.dp),
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Tidak ada pengguna Cloud terdaftar sesuai pencarian.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ac.textMuted,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(24.dp)
                                        )
                                    }
                                } else {
                                    filteredCloudUsers.forEach { res ->
                                        M3SurfaceCard(
                                            shape = RoundedCornerShape(20.dp),
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Surface(
                                                    color = when {
                                                        res.primaryAdmin -> ac.goldSurface
                                                        res.adminRole -> ac.purpleSurface
                                                        else -> ac.brandSurface
                                                    },
                                                    shape = CircleShape,
                                                    modifier = Modifier.size(44.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = if (res.adminRole) Icons.Filled.VerifiedUser else Icons.Filled.MarkEmailRead,
                                                            contentDescription = null,
                                                            tint = when {
                                                                res.primaryAdmin -> ac.goldText
                                                                res.adminRole -> ac.purpleText
                                                                else -> ac.brandText
                                                            },
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            text = res.name,
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = ac.textPrimary,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Surface(
                                                            color = if (res.primaryAdmin) ac.goldSurface else if (res.adminRole) ac.purpleSurface else ac.emeraldSurface,
                                                            shape = CircleShape
                                                        ) {
                                                            Text(
                                                                text = if (res.primaryAdmin) "ADMIN UTAMA" else if (res.adminRole) "PENGURUS" else "WARGA",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = if (res.primaryAdmin) ac.goldText else if (res.adminRole) ac.purpleText else ac.emeraldText,
                                                                fontWeight = FontWeight.Black,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = "@${res.username} • ${res.house}" + if (res.hidmatEnabled) " • Hidmat" else "",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = ac.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = res.email,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = ac.danaText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Surface(
                                                        color = ac.brandSurface,
                                                        shape = RoundedCornerShape(12.dp)
                                                    ) {
                                                        IconButton(
                                                            onClick = { editingCloudResident = res },
                                                            modifier = Modifier
                                                                .size(48.dp)
                                                                .testTag("edit_cloud_resident_${res.id}")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.Edit,
                                                                contentDescription = "Edit profil ${res.name}",
                                                                tint = ac.brandText
                                                            )
                                                        }
                                                    }
                                                    if (!res.isPermanentPrimaryEmail) {
                                                        Surface(
                                                            color = ac.roseSurface,
                                                            shape = RoundedCornerShape(12.dp)
                                                        ) {
                                                            IconButton(
                                                                onClick = { deleteResidentTarget = res },
                                                                modifier = Modifier
                                                                    .size(48.dp)
                                                                    .testTag("delete_cloud_resident_${res.id}")
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Filled.Delete,
                                                                    contentDescription = "Hapus akun ${res.name}",
                                                                    tint = ac.roseText
                                                                )
                                                            }
                                                        }
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Filled.CheckCircle,
                                                            contentDescription = "Admin Utama",
                                                            tint = ac.goldText,
                                                            modifier = Modifier.size(22.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    resetTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { resetTarget = null },
            containerColor = ac.cardContainer,
            title = { Text("Reset Password @${target.username}", color = ac.textPrimary) },
            text = {
                OutlinedTextField(
                    value = resetPasswordInput,
                    onValueChange = { resetPasswordInput = it },
                    label = { Text("Password Baru (min 4 karakter)") },
                    singleLine = true,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onResetPassword(target.effectiveId, resetPasswordInput)
                        resetTarget = null
                    },
                    enabled = resetPasswordInput.length >= 4,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Simpan Password")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { resetTarget = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Batal", color = ac.textSecondary)
                }
            }
        )
    }

    deleteManagedTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteManagedTarget = null },
            containerColor = ac.cardContainer,
            title = { Text("Hapus Akun @${target.username}?", color = ac.textPrimary) },
            text = {
                Text(
                    text = "Akun ${target.name} (${target.house}) tidak akan bisa masuk lagi secara manual setelah dihapus.",
                    color = ac.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteManagedAccount(target.effectiveId)
                        deleteManagedTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose600, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Hapus Akun")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteManagedTarget = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Batal", color = ac.textSecondary)
                }
            }
        )
    }

    deleteResidentTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteResidentTarget = null },
            containerColor = ac.cardContainer,
            title = { Text("Hapus Pengguna Cloud?", color = ac.textPrimary) },
            text = {
                Text(
                    text = "Hapus akun ${target.name} (${target.house}) • ${target.email} dari daftar warga Cloud?",
                    color = ac.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteCloudResident(target.id)
                        deleteResidentTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose600, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteResidentTarget = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Batal", color = ac.textSecondary)
                }
            }
        )
    }

    editingManagedAccount?.let { acc ->
        EditResidentDialog(
            resident = acc.toResident(),
            currentAdminUid = state.currentResident?.id.orEmpty(),
            isPrimaryAdmin = isPrimaryAdmin,
            canPromoteMore = true,
            isMutating = state.isMutating,
            showActiveToggle = true,
            initialActive = acc.active,
            showPasswordReset = true,
            onSave = { username, name, house, phone, hidmat, makeAdmin, roleLabel ->
                onEditProfile(
                    acc.effectiveUserId,
                    username,
                    name,
                    house,
                    phone,
                    hidmat,
                    makeAdmin,
                    roleLabel,
                    null,
                    null
                )
                editingManagedAccount = null
            },
            onSaveWithCredentials = { username, name, house, phone, hidmat, makeAdmin, roleLabel, pw, act ->
                onEditProfile(
                    acc.effectiveUserId,
                    username,
                    name,
                    house,
                    phone,
                    hidmat,
                    makeAdmin,
                    roleLabel,
                    pw,
                    act
                )
                editingManagedAccount = null
            },
            onDismiss = { editingManagedAccount = null }
        )
    }

    editingCloudResident?.let { res ->
        val linkedAcc = state.managedAccounts.firstOrNull {
            it.boundGoogleUid == res.id ||
                (it.username.isNotBlank() && it.username.equals(res.username, ignoreCase = true))
        }
        EditResidentDialog(
            resident = res,
            currentAdminUid = state.currentResident?.id.orEmpty(),
            isPrimaryAdmin = isPrimaryAdmin,
            canPromoteMore = true,
            isMutating = state.isMutating,
            showActiveToggle = linkedAcc != null && !res.isPermanentPrimaryEmail,
            initialActive = linkedAcc?.active ?: true,
            showPasswordReset = linkedAcc != null,
            onSave = { username, name, house, phone, hidmat, makeAdmin, roleLabel ->
                onEditProfile(res.id, username, name, house, phone, hidmat, makeAdmin, roleLabel, null, null)
                editingCloudResident = null
            },
            onSaveWithCredentials = { username, name, house, phone, hidmat, makeAdmin, roleLabel, pw, act ->
                onEditProfile(res.id, username, name, house, phone, hidmat, makeAdmin, roleLabel, pw, act)
                editingCloudResident = null
            },
            onDismiss = { editingCloudResident = null }
        )
    }
}

@Composable
private fun AccountMetricTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val ac = adaptiveColors
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = valueColor,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ac.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
