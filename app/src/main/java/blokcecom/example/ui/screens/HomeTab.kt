package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import android.content.Intent
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.export.FinanceReportExporter
import com.example.data.model.AnnualIuranSummary
import com.example.data.model.DuesStatus
import com.example.data.model.computeAnnualIuranSummary
import com.example.data.model.computeFinanceSummary
import com.example.data.model.computeMonthSummary
import com.example.data.model.formatRupiah
import com.example.data.model.monthLabel
import com.example.data.model.parsePeriodCode
import com.example.data.model.resolveTariffForMonth
import com.example.security.BiometricAvailability
import com.example.security.BiometricSecurityState
import com.example.ui.components.AnimatedRupiahText
import com.example.ui.components.M3SurfaceCard
import com.example.ui.components.StaggeredEntrance
import com.example.ui.components.StatusBadge
import com.example.ui.components.pressScale
import com.example.ui.theme.Amber600
import com.example.ui.theme.Cobalt500
import com.example.ui.theme.Emerald500
import com.example.ui.theme.Emerald600
import com.example.ui.theme.Gold400
import com.example.ui.theme.Gold500
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.Navy800
import com.example.ui.theme.Navy950
import com.example.ui.theme.Rose600
import com.example.ui.theme.Sky400
import com.example.ui.theme.adaptiveColors
import com.example.ui.viewmodel.MainTab
import com.example.ui.viewmodel.MainUiState

@Composable
fun HomeTab(
    state: MainUiState,
    biometricState: BiometricSecurityState = BiometricSecurityState(),
    onEnableBiometricClick: () -> Unit = {},
    onDismissBiometricPromo: () -> Unit = {},
    onNavigateTab: (MainTab) -> Unit,
    onOpenQrisScanner: () -> Unit,
    onSaveKasSystemNote: (title: String, note: String) -> Unit = { _, _ -> },
    onAnnualSummaryShared: (String) -> Unit = {}
) {
    val resident = state.currentResident ?: return
    val context = LocalContext.current
    val ac = adaptiveColors
    val (monthIuranTariff, monthHidmatTariff) = resolveTariffForMonth(
        month = state.selectedMonth,
        settings = state.settings
    )
    var showEditKasDialog by remember { mutableStateOf(false) }
    val selectedYear = remember(state.selectedMonth) {
        parsePeriodCode(state.selectedMonth).first
    }
    val annualIuranSummary = remember(selectedYear, resident, state.userPayments, state.settings) {
        computeAnnualIuranSummary(
            year = selectedYear,
            resident = resident,
            payments = state.userPayments,
            settings = state.settings
        )
    }
    val summary = computeMonthSummary(resident, state.userPayments, state.selectedMonth)
    val useGlobalSummary = !resident.adminRole
    val financeSummary = remember(
        state.selectedMonth,
        state.financeEntries,
        state.allPayments,
        state.userPayments,
        state.budgetPlans,
        state.globalKasSummary,
        useGlobalSummary
    ) {
        computeFinanceSummary(
            selectedMonth = state.selectedMonth,
            entries = state.financeEntries,
            payments = if (resident.adminRole) state.allPayments else state.userPayments,
            budgetPlans = state.budgetPlans,
            globalKasSummary = state.globalKasSummary,
            useGlobalSummary = useGlobalSummary
        )
    }

    val (paidCount, totalMembers) = if (resident.adminRole) {
        val members = state.allResidents.filter { !it.adminRole }
        val paid = members.count { member ->
            val pays = state.allPayments.filter { it.userId == member.id }
            computeMonthSummary(member, pays, state.selectedMonth).iuranStatus == DuesStatus.PAID
        }
        paid to members.size
    } else {
        val ms = state.monthlySummary
        (ms?.paidIuranCount?.toInt() ?: 0) to (ms?.totalMembers?.toInt() ?: 0)
    }
    val rawProgress = if (totalMembers > 0) paidCount.toFloat() / totalMembers.toFloat() else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 720, easing = FastOutSlowInEasing),
        label = "home_progress"
    )
    val pct = (animatedProgress * 100).toInt()

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val requiresEmailActivation = state.isManualSession ||
            (state.currentManagedAccount != null && !state.currentManagedAccount.emailActivated)
        if (requiresEmailActivation) {
            StaggeredEntrance(delayMillis = 0) {
                M3SurfaceCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = ac.amberSurface,
                    borderColor = ac.amberBorder,
                    modifier = Modifier.testTag("home_mandatory_email_activation_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = Amber600,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.MarkEmailRead,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Wajib Daftarkan & Aktivasi Email Google",
                                style = MaterialTheme.typography.titleSmall,
                                color = ac.amberText,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Seluruh akun wajib mendaftarkan Gmail di menu Profil agar data cloud terjaga dan bisa masuk otomatis (seamless).",
                                style = MaterialTheme.typography.bodySmall,
                                color = ac.textSecondary
                            )
                        }
                        Button(
                            onClick = { onNavigateTab(MainTab.ACCOUNT) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Amber600,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("home_activate_email_cta")
                        ) {
                            Text("Aktivasi", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }

        if (resident.needsProfileCompletion) {
            StaggeredEntrance(delayMillis = 0) {
                M3SurfaceCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    borderColor = ac.goldBorder
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Lengkapi Profil Anda",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Isi nomor rumah & nomor HP aktif Anda.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.84f)
                            )
                        }
                        Button(
                            onClick = { onNavigateTab(MainTab.ACCOUNT) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.tertiary,
                                contentColor = MaterialTheme.colorScheme.onTertiary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("complete_profile_cta")
                        ) {
                            Text("Isi", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }

        if (biometricState.availability == BiometricAvailability.AVAILABLE &&
            !biometricState.portalLockEnabled &&
            !biometricState.homePromoDismissed
        ) {
            StaggeredEntrance(delayMillis = 20) {
                M3SurfaceCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    borderColor = ac.brandBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_biometric_promo_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Fingerprint,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Lindungi Portal dengan Biometrik",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = "Aktifkan Sidik Jari / Wajah untuk akses lebih aman.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.80f)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onDismissBiometricPromo,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("home_dismiss_biometric_button")
                            ) {
                                Text("Nanti", color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f))
                            }
                            Button(
                                onClick = onEnableBiometricClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("home_enable_biometric_button")
                            ) {
                                Text("Aktifkan", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Main Resident Status & Progress Card
        StaggeredEntrance(delayMillis = 40) {
            M3SurfaceCard(
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = CircleShape,
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = CircleShape,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = resident.name.firstOrNull()?.uppercase() ?: "W",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontWeight = FontWeight.Black
                                            )
                                        }
                                    }
                                }
                            }
                            Column {
                                Text(
                                    text = "Assalamualaikum,",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ac.textMuted,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = resident.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ac.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = resident.house,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ac.textSecondary
                                )
                            }
                        }

                        Surface(
                            color = if (resident.adminRole) ac.goldSurface else ac.brandSurface,
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                if (resident.adminRole) ac.goldBorder else ac.brandBorder
                            )
                        ) {
                            Text(
                                text = resident.roleLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (resident.adminRole) ac.goldText else ac.brandText,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    // Iuran & Hidmat Status Cards
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DuesInfoMiniCard(
                            title = "IURAN",
                            amount = monthIuranTariff,
                            status = summary.iuranStatus,
                            modifier = Modifier.weight(1f)
                        )
                        DuesInfoMiniCard(
                            title = "HIDMAT",
                            amount = monthHidmatTariff,
                            status = summary.hidmatStatus,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Community Progress Bar (Material 3 primaryContainer surface)
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, ac.brandBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "PROGRES IURAN WARGA",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.80f)
                                )
                                Text(
                                    text = if (totalMembers > 0) "$paidCount/$totalMembers" else "—",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                color = Emerald600,
                                trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f),
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(CircleShape)
                            )
                            Text(
                                text = if (totalMembers > 0) {
                                    "$pct% warga lunas ${monthLabel(state.selectedMonth)}"
                                } else {
                                    "Menunggu pembaruan progres ${monthLabel(state.selectedMonth)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }
        }

        // Annual Monthly Iuran Circular Progress Summary
        if (!resident.adminRole) {
            StaggeredEntrance(delayMillis = 70) {
                AnnualIuranProgressCard(
                    summary = annualIuranSummary,
                    onPayClick = { onNavigateTab(MainTab.PAY) },
                    onShareClick = {
                        val shareText = FinanceReportExporter.buildAnnualIuranShareText(
                            resident = resident,
                            summary = annualIuranSummary,
                            blokName = state.settings.blokName
                        )
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(
                                Intent.EXTRA_SUBJECT,
                                "Rekap Iuran Tahunan ${annualIuranSummary.year} - ${resident.house}"
                            )
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        val launched = runCatching {
                            context.startActivity(
                                Intent.createChooser(sendIntent, "Bagikan Rekap Iuran 12 Bulan")
                            )
                        }.isSuccess
                        onAnnualSummaryShared(
                            if (launched) {
                                "Membuka menu berbagi rekap iuran ${annualIuranSummary.year}."
                            } else {
                                "Rekap tahunan siap disalin: ${annualIuranSummary.paidMonths}/12 bulan lunas."
                            }
                        )
                    }
                )
            }
        }

        // Billing Status Banner
        StaggeredEntrance(delayMillis = 100) {
            if (summary.overall != DuesStatus.PAID) {
                M3SurfaceCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    borderColor = ac.roseBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(26.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (summary.overall == DuesStatus.PENDING) {
                                    "Menunggu Verifikasi"
                                } else {
                                    "Tagihan Belum Lunas"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = monthLabel(state.selectedMonth),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            IconButton(
                                onClick = onOpenQrisScanner,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("home_scan_qris_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.QrCodeScanner,
                                    contentDescription = "Scan QRIS pembayaran",
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                        Button(
                            onClick = { onNavigateTab(MainTab.PAY) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("home_pay_now_button")
                        ) {
                            Text("Bayar", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            } else {
                M3SurfaceCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = ac.emeraldSurface,
                    borderColor = ac.emeraldBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = ac.emeraldText,
                            modifier = Modifier.size(26.dp)
                        )
                        Column {
                            Text(
                                text = "Alhamdulillah, Lunas!",
                                style = MaterialTheme.typography.titleSmall,
                                color = ac.emeraldText,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Tagihan ${monthLabel(state.selectedMonth)} sudah lunas.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ac.emeraldText.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        // Transparency Shortcut Card -> Keuangan Blok & RAB
        StaggeredEntrance(delayMillis = 135) {
            val financeInteraction = remember { MutableInteractionSource() }
            M3SurfaceCard(
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                onClick = { onNavigateTab(MainTab.FINANCE) },
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(financeInteraction)
                    .testTag("home_open_finance_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = ac.danaSurface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.AccountBalanceWallet,
                                contentDescription = null,
                                tint = ac.danaText,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Transparansi Kas & Rencana Anggaran",
                            style = MaterialTheme.typography.labelLarge,
                            color = ac.textPrimary,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Saldo Kas Blok: ${formatRupiah(financeSummary.currentKasBalance)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.emeraldText,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Total Iuran Masuk Blok: ${formatRupiah(financeSummary.totalIuranPaidAllTime)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ac.textSecondary
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Buka menu Keuangan",
                        tint = ac.emeraldText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Live Global Kas System Note Card (visible to all roles)
        StaggeredEntrance(delayMillis = 150) {
            GlobalKasNoteCard(
                settings = state.settings,
                isPrimaryAdmin = resident.primaryAdmin,
                isManualSession = state.isManualSession,
                onEditClick = if (resident.primaryAdmin) {
                    { showEditKasDialog = true }
                } else {
                    null
                }
            )
        }

        // Latest Announcement Preview
        val latest = state.announcements.firstOrNull()
        if (latest != null) {
            val previewInteraction = remember { MutableInteractionSource() }
            StaggeredEntrance(delayMillis = 170) {
                M3SurfaceCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressScale(previewInteraction)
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
                            Text(
                                text = "Info Terbaru",
                                style = MaterialTheme.typography.titleSmall,
                                color = ac.textPrimary
                            )
                            TextButton(
                                onClick = { onNavigateTab(MainTab.INFO) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("home_see_all_info_button")
                            ) {
                                Text(
                                    text = "Lihat Semua",
                                    color = ac.brandText,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = ac.brandText,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }

                        Surface(
                            color = ac.cardElevated,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, ac.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(
                                    interactionSource = previewInteraction,
                                    indication = LocalIndication.current
                                ) { onNavigateTab(MainTab.INFO) }
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = latest.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ac.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = latest.content,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ac.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditKasDialog && resident.primaryAdmin) {
        EditGlobalKasSystemDialog(
            settings = state.settings,
            isMutating = state.isMutating,
            onSave = { title, note ->
                onSaveKasSystemNote(title, note)
                showEditKasDialog = false
            },
            onDismiss = { showEditKasDialog = false }
        )
    }
}

@Composable
private fun DuesInfoMiniCard(
    title: String,
    amount: Long,
    status: DuesStatus,
    modifier: Modifier = Modifier
) {
    val ac = adaptiveColors
    Surface(
        color = ac.cardElevated,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, ac.borderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = ac.textMuted
            )
            AnimatedRupiahText(
                targetAmount = amount,
                style = MaterialTheme.typography.titleSmall,
                color = ac.textPrimary,
                fontWeight = FontWeight.ExtraBold,
                useMonospace = true
            )
            StatusBadge(status = status)
        }
    }
}

@Composable
private fun AnnualIuranProgressCard(
    summary: AnnualIuranSummary,
    onPayClick: () -> Unit,
    onShareClick: () -> Unit = {}
) {
    val ac = adaptiveColors
    val animatedFraction by animateFloatAsState(
        targetValue = summary.progressFraction,
        animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing),
        label = "annual_iuran_ring"
    )
    val trackColor = ac.borderSubtle
    val ringColor = if (summary.paidMonths >= summary.totalMonths) Emerald600 else MaterialTheme.colorScheme.primary

    M3SurfaceCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("annual_iuran_summary_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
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
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.CalendarMonth,
                                contentDescription = null,
                                tint = ac.brandText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Ringkasan Iuran Tahunan ${summary.year}",
                            style = MaterialTheme.typography.titleSmall,
                            color = ac.textPrimary,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Progres iuran bulanan 12 bulan berjalan",
                            style = MaterialTheme.typography.bodySmall,
                            color = ac.textMuted
                        )
                    }
                }
                Surface(
                    color = if (summary.paidMonths >= 12) ac.emeraldSurface else ac.goldSurface,
                    shape = CircleShape,
                    border = BorderStroke(
                        1.dp,
                        if (summary.paidMonths >= 12) ac.emeraldBorder else ac.goldBorder
                    )
                ) {
                    Text(
                        text = "${summary.paidMonths}/12 Bln",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (summary.paidMonths >= 12) ac.emeraldText else ac.goldText,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier.size(104.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                        val strokePx = 11.dp.toPx()
                        drawArc(
                            color = trackColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                        if (animatedFraction > 0.001f) {
                            drawArc(
                                color = ringColor,
                                startAngle = -90f,
                                sweepAngle = animatedFraction * 360f,
                                useCenter = false,
                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${summary.percent}%",
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                            color = ac.textPrimary,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "Lunas",
                            style = MaterialTheme.typography.labelSmall,
                            color = ac.textMuted
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Sudah Dibayar (${summary.year})",
                        style = MaterialTheme.typography.labelSmall,
                        color = ac.textMuted
                    )
                    Text(
                        text = formatRupiah(summary.totalPaidAmount),
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = ac.emeraldText,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Target Tahunan: ${formatRupiah(summary.totalExpectedAmount)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textSecondary
                    )
                    val remainingMonths = (summary.totalMonths - summary.paidMonths).coerceAtLeast(0)
                    Text(
                        text = when {
                            remainingMonths == 0 -> "Seluruh 12 bulan ${summary.year} sudah lunas."
                            summary.pendingMonths > 0 -> "${summary.pendingMonths} bln verifikasi • $remainingMonths bln tersisa."
                            else -> "Tersisa $remainingMonths bulan belum dibayar."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (remainingMonths == 0) ac.emeraldText else ac.textMuted,
                        fontWeight = if (remainingMonths == 0) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }

            // 12-month visual strip (2 rows x 6 months)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                summary.monthSlots.chunked(6).forEach { rowSlots ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        rowSlots.forEach { slot ->
                            val (pillBg, pillBorder, pillFg) = when (slot.status) {
                                DuesStatus.PAID -> Triple(ac.emeraldSurface, ac.emeraldBorder, ac.emeraldText)
                                DuesStatus.PENDING -> Triple(ac.amberSurface, ac.amberBorder, ac.amberText)
                                else -> Triple(ac.cardElevated, ac.borderSubtle, ac.textMuted)
                            }
                            Surface(
                                onClick = onPayClick,
                                color = pillBg,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, pillBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("annual_month_chip_${slot.monthNumber}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp)
                                ) {
                                    Text(
                                        text = slot.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = pillFg,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onShareClick,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, ac.brandBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("share_annual_iuran_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = null,
                    tint = ac.brandText,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Bagikan Rekap 12 Bln",
                    color = ac.brandText,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
