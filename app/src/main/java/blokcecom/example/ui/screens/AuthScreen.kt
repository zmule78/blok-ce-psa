package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ManagedAccount
import com.example.data.repository.AuthRepository
import com.example.data.repository.AuthSignInOutcome
import com.example.ui.components.EmphasizedDecelerate
import com.example.ui.components.LivePulseDot
import com.example.ui.components.M3ActionButton
import com.example.ui.components.M3SurfaceCard
import com.example.ui.components.StaggeredEntrance
import com.example.ui.theme.DanaBlue
import com.example.ui.theme.Emerald500
import com.example.ui.theme.adaptiveColors
import com.example.ui.theme.adaptiveFieldColors
import kotlinx.coroutines.launch

private enum class AuthPortalMode {
    WARGA,
    ADMIN
}

private enum class WargaLoginMethod {
    MANUAL,
    GOOGLE_SEAMLESS
}

@Composable
fun AuthScreen(
    skipAutoSignIn: Boolean = false,
    initialAdminPortal: Boolean = false,
    authRepository: AuthRepository? = null,
    onPrepareAuthIntent: (isAdminPortal: Boolean, inviteCode: String) -> Unit = { _, _ -> },
    onManualSignIn: suspend (username: String, password: String) -> Result<ManagedAccount> = { _, _ ->
        Result.failure(IllegalStateException("Layanan login manual belum terhubung."))
    },
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ownedAuthRepo = remember(context, authRepository) {
        if (authRepository == null) AuthRepository(context.applicationContext) else null
    }
    DisposableEffect(ownedAuthRepo) {
        onDispose { ownedAuthRepo?.dispose() }
    }
    val resolvedAuthRepo = authRepository ?: ownedAuthRepo!!
    val ac = adaptiveColors

    var portalMode by remember(initialAdminPortal) {
        mutableStateOf(if (initialAdminPortal) AuthPortalMode.ADMIN else AuthPortalMode.WARGA)
    }
    var wargaMethod by remember { mutableStateOf(WargaLoginMethod.MANUAL) }
    var manualUsername by remember { mutableStateOf("") }
    var manualPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    var adminInviteCode by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var isAutoChecking by remember { mutableStateOf(!skipAutoSignIn && !initialAdminPortal) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(skipAutoSignIn, initialAdminPortal) {
        if (skipAutoSignIn || initialAdminPortal) {
            isAutoChecking = false
        } else {
            when (resolvedAuthRepo.attemptAutoSignIn(context)) {
                is AuthSignInOutcome.Success -> {
                    isAutoChecking = false
                    onAuthSuccess()
                }
                AuthSignInOutcome.Cancelled,
                is AuthSignInOutcome.Failure -> {
                    isAutoChecking = false
                }
            }
        }
    }

    val isAdminMode = portalMode == AuthPortalMode.ADMIN
    val isManualWarga = !isAdminMode && wargaMethod == WargaLoginMethod.MANUAL

    val infiniteTransition = rememberInfiniteTransition(label = "auth_float")
    val iconFloat by infiniteTransition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "icon_float"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Minimalist centered brand header
            StaggeredEntrance(delayMillis = 0) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        color = if (isAdminMode) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LivePulseDot(
                                color = if (isAdminMode) MaterialTheme.colorScheme.secondary else Emerald500,
                                size = 7.dp
                            )
                            Text(
                                text = if (isAdminMode) "Portal Pengurus Blok" else "Portal Warga Live",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isAdminMode) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(
                            1.5.dp,
                            if (isAdminMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                        ),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .size(68.dp)
                            .graphicsLayer { translationY = iconFloat }
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_art),
                            contentDescription = "Logo Blok CE PSA",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Blok CE PSA",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (isAdminMode) {
                            "Akses Pengelolaan & Verifikasi Blok"
                        } else {
                            "Paguyuban Warga Silih Asih"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Elevated Floating Minimalist Auth Card (Material 3 surfaceContainerLow)
            StaggeredEntrance(delayMillis = 70) {
                M3SurfaceCard(
                    shape = RoundedCornerShape(28.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    shadowElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 20.dp, vertical = 20.dp)
                            .animateContentSize(
                                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Top M3 accent hairline
                        Box(
                            modifier = Modifier
                                .width(48.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isAdminMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                                )
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Portal Switcher (Warga vs Khusus Admin)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                PortalModeTab(
                                    label = "Warga",
                                    icon = Icons.Filled.Person,
                                    selected = !isAdminMode,
                                    activeContainerColor = MaterialTheme.colorScheme.primary,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                    inactiveTextColor = ac.textSecondary,
                                    onClick = {
                                        portalMode = AuthPortalMode.WARGA
                                        errorMessage = null
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("auth_mode_warga_tab")
                                )
                                PortalModeTab(
                                    label = "Khusus Admin",
                                    icon = Icons.Filled.AdminPanelSettings,
                                    selected = isAdminMode,
                                    activeContainerColor = MaterialTheme.colorScheme.secondary,
                                    activeContentColor = MaterialTheme.colorScheme.onSecondary,
                                    inactiveTextColor = ac.textSecondary,
                                    onClick = {
                                        portalMode = AuthPortalMode.ADMIN
                                        isAutoChecking = false
                                        errorMessage = null
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("auth_mode_admin_tab")
                                )
                            }
                        }

                        if (!isAdminMode) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    PortalModeTab(
                                        label = "Username",
                                        icon = Icons.Filled.Lock,
                                        selected = wargaMethod == WargaLoginMethod.MANUAL,
                                        activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        inactiveTextColor = ac.textSecondary,
                                        onClick = {
                                            wargaMethod = WargaLoginMethod.MANUAL
                                            errorMessage = null
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("warga_method_manual_tab")
                                    )
                                    PortalModeTab(
                                        label = "Google",
                                        icon = Icons.Filled.CloudDone,
                                        selected = wargaMethod == WargaLoginMethod.GOOGLE_SEAMLESS,
                                        activeContainerColor = DanaBlue,
                                        activeContentColor = Color.White,
                                        inactiveTextColor = ac.textSecondary,
                                        onClick = {
                                            wargaMethod = WargaLoginMethod.GOOGLE_SEAMLESS
                                            errorMessage = null
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("warga_method_google_tab")
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        AnimatedContent(
                            targetState = Pair(isAdminMode, wargaMethod),
                            transitionSpec = {
                                (fadeIn(tween(220, easing = EmphasizedDecelerate)) +
                                    slideInVertically(tween(240, easing = EmphasizedDecelerate)) { it / 6 }) togetherWith
                                    (fadeOut(tween(140)) + slideOutVertically(tween(160)) { -it / 6 })
                            },
                            label = "auth_portal_copy"
                        ) { (adminSelected, method) ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = when {
                                        adminSelected -> "Masuk Pengurus & Admin"
                                        method == WargaLoginMethod.MANUAL -> "Masuk Akun Warga"
                                        else -> "Masuk via Google"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ac.textPrimary,
                                    fontWeight = FontWeight.ExtraBold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = when {
                                        adminSelected -> "Gunakan Google admin atau kode undangan resmi."
                                        method == WargaLoginMethod.MANUAL -> "Gunakan username & sandi yang dibuat Admin Utama."
                                        else -> "Khusus email Gmail yang sudah diaktifkan Admin."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ac.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = isAdminMode,
                            enter = expandVertically(tween(260, easing = EmphasizedDecelerate)) +
                                fadeIn(tween(220, easing = EmphasizedDecelerate)),
                            exit = shrinkVertically(tween(180)) + fadeOut(tween(140))
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Spacer(modifier = Modifier.height(14.dp))
                                OutlinedTextField(
                                    value = adminInviteCode,
                                    onValueChange = { adminInviteCode = it.uppercase() },
                                    label = { Text("Kode Undangan Admin (opsional)") },
                                    placeholder = { Text("CE-ADM-XXXX") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Key,
                                            contentDescription = null,
                                            tint = ac.textMuted
                                        )
                                    },
                                    singleLine = true,
                                    colors = adaptiveFieldColors(),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("admin_invite_code_input")
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = isManualWarga,
                            enter = expandVertically(tween(240, easing = EmphasizedDecelerate)) +
                                fadeIn(tween(200, easing = EmphasizedDecelerate)),
                            exit = shrinkVertically(tween(180)) + fadeOut(tween(140))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedTextField(
                                    value = manualUsername,
                                    onValueChange = {
                                        manualUsername = it
                                        errorMessage = null
                                    },
                                    label = { Text("Username atau Email") },
                                    placeholder = { Text("contoh: budi.ce05") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Person,
                                            contentDescription = null,
                                            tint = ac.textMuted
                                        )
                                    },
                                    singleLine = true,
                                    colors = adaptiveFieldColors(),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("manual_username_input")
                                )
                                OutlinedTextField(
                                    value = manualPassword,
                                    onValueChange = {
                                        manualPassword = it
                                        errorMessage = null
                                    },
                                    label = { Text("Password") },
                                    placeholder = { Text("Masukkan kata sandi") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Lock,
                                            contentDescription = null,
                                            tint = ac.textMuted
                                        )
                                    },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { passwordVisible = !passwordVisible },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("toggle_manual_password_visibility")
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
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("manual_password_input")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        AnimatedVisibility(
                            visible = errorMessage != null,
                            enter = expandVertically(tween(220, easing = EmphasizedDecelerate)) + fadeIn(tween(180)),
                            exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Surface(
                                    color = ac.roseSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, ac.roseBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("auth_error_banner")
                                ) {
                                    Text(
                                        text = errorMessage ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ac.roseText,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }

                        if (isManualWarga) {
                            M3ActionButton(
                                onClick = {
                                    errorMessage = null
                                    isLoading = true
                                    scope.launch {
                                        val res = onManualSignIn(manualUsername, manualPassword)
                                        isLoading = false
                                        res.onSuccess {
                                            onAuthSuccess()
                                        }.onFailure { err ->
                                            errorMessage = err.localizedMessage ?: "Username atau password tidak sesuai."
                                        }
                                    }
                                },
                                enabled = !isLoading,
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shape = RoundedCornerShape(16.dp),
                                minHeight = 52.dp,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("manual_login_button")
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text("Memverifikasi akun...", style = MaterialTheme.typography.labelLarge)
                                } else {
                                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Masuk Portal",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        } else {
                            M3ActionButton(
                                onClick = {
                                    errorMessage = null
                                    isLoading = true
                                    onPrepareAuthIntent(isAdminMode, adminInviteCode.trim())
                                    scope.launch {
                                        when (val outcome = resolvedAuthRepo.signInWithGoogle(context)) {
                                            is AuthSignInOutcome.Success -> {
                                                isLoading = false
                                                onAuthSuccess()
                                            }
                                            AuthSignInOutcome.Cancelled -> {
                                                isLoading = false
                                            }
                                            is AuthSignInOutcome.Failure -> {
                                                isLoading = false
                                                errorMessage = outcome.message
                                            }
                                        }
                                    }
                                },
                                enabled = !isLoading && !isAutoChecking,
                                containerColor = if (isAdminMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                contentColor = if (isAdminMode) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary,
                                shape = RoundedCornerShape(16.dp),
                                minHeight = 52.dp,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(if (isAdminMode) "admin_google_sign_in_button" else "google_sign_in_button")
                            ) {
                                if (isLoading || isAutoChecking) {
                                    CircularProgressIndicator(
                                        color = if (isAdminMode) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = if (isAutoChecking) "Memeriksa sesi..." else "Menghubungi Google...",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isAdminMode) Icons.Filled.AdminPanelSettings else Icons.Filled.CloudDone,
                                        contentDescription = null,
                                        modifier = Modifier.size(19.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (isAdminMode) "Masuk Admin (Google)" else "Masuk dengan Google",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Minimal subtle trust footer pills
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MinimalistTrustPill(
                    icon = Icons.Filled.VerifiedUser,
                    label = "Aktivasi Admin"
                )
                MinimalistTrustPill(
                    icon = Icons.Filled.CloudDone,
                    label = "Cloud & Offline Siap"
                )
            }
        }
    }
}

@Composable
private fun PortalModeTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    activeContainerColor: Color,
    activeContentColor: Color,
    inactiveTextColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) activeContainerColor else Color.Transparent,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) activeContentColor else inactiveTextColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) activeContentColor else inactiveTextColor,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MinimalistTrustPill(
    icon: ImageVector,
    label: String
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
