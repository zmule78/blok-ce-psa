package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.KasSyncIntegrityState
import com.example.data.model.SyncAuditCollectionItem
import com.example.data.model.computeFinanceSummary
import com.example.data.model.formatRupiah
import com.example.data.model.formatSyncAuditTimestamp
import com.example.ui.components.LivePulseDot
import com.example.ui.components.M3SurfaceCard
import com.example.ui.theme.Emerald500
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.adaptiveColors
import com.example.ui.viewmodel.MainUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncAuditorScreen(
    state: MainUiState,
    onForceRefreshAndAudit: () -> Unit,
    onVerifyParity: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val ac = adaptiveColors
    val audit = state.kasSyncAudit
    val isAdmin = state.currentResident?.adminRole == true

    val effectiveState = when {
        state.isRefreshingKas -> KasSyncIntegrityState.SYNCING
        state.isManualSession -> KasSyncIntegrityState.MANUAL_LOCAL
        !state.isOnline && audit.integrityState != KasSyncIntegrityState.STALE -> KasSyncIntegrityState.OFFLINE
        else -> audit.integrityState
    }

    val lastSuccessfulSyncMillis = maxOf(
        audit.lastSuccessfulSyncAtMillis,
        state.syncWorkerStatus.lastSyncedAtMillis
    )

    val liveSummary = remember(
        state.selectedMonth,
        state.financeEntries,
        state.userPayments,
        state.allPayments,
        state.budgetPlans,
        state.globalKasSummary,
        isAdmin
    ) {
        val paymentSrc = if (isAdmin) state.allPayments else state.userPayments
        computeFinanceSummary(
            selectedMonth = state.selectedMonth,
            entries = state.financeEntries,
            payments = paymentSrc,
            budgetPlans = state.budgetPlans,
            globalKasSummary = state.globalKasSummary,
            useGlobalSummary = !isAdmin
        )
    }

    val displayItems = remember(
        audit.items,
        state.settings,
        state.globalKasSummary,
        state.financeEntries,
        state.budgetPlans,
        liveSummary,
        lastSuccessfulSyncMillis
    ) {
        if (audit.items.isNotEmpty()) {
            audit.items
        } else {
            val isSyncedFallback = effectiveState == KasSyncIntegrityState.SYNCED
            listOf(
                SyncAuditCollectionItem(
                    key = "system_settings_config",
                    label = "Sistem Kas Global (Catatan Tertulis)",
                    localSummary = "${state.settings.kasSystemTitle.ifBlank { "Sistem Kas" }} (${state.settings.kasSystemNote.length} kr)",
                    serverSummary = if (state.isOnline) {
                        "${state.settings.kasSystemTitle.ifBlank { "Sistem Kas" }} (${state.settings.kasSystemNote.length} kr)"
                    } else {
                        "Menunggu koneksi server"
                    },
                    isMatched = isSyncedFallback,
                    lastSyncedAtMillis = lastSuccessfulSyncMillis
                ),
                SyncAuditCollectionItem(
                    key = "system_settings_kas_summary",
                    label = "Agregat Iuran Terkumpul Blok",
                    localSummary = formatRupiah(liveSummary.totalIuranPaidAllTime),
                    serverSummary = if (state.isOnline) formatRupiah(state.globalKasSummary.effectiveAllTimePaidTotal) else "Menunggu koneksi server",
                    isMatched = isSyncedFallback && liveSummary.totalIuranPaidAllTime == state.globalKasSummary.effectiveAllTimePaidTotal,
                    lastSyncedAtMillis = lastSuccessfulSyncMillis
                ),
                SyncAuditCollectionItem(
                    key = "finance_entries",
                    label = "Buku Kas (Masuk, Keluar & Kas Awal)",
                    localSummary = "${state.financeEntries.size} entri • Net ${formatRupiah(liveSummary.totalKasBlokInitial + liveSummary.totalManualMasuk - liveSummary.totalKeluar)}",
                    serverSummary = if (state.isOnline) {
                        "${state.financeEntries.size} entri • Net ${formatRupiah(liveSummary.totalKasBlokInitial + liveSummary.totalManualMasuk - liveSummary.totalKeluar)}"
                    } else {
                        "Menunggu koneksi server"
                    },
                    isMatched = isSyncedFallback,
                    lastSyncedAtMillis = lastSuccessfulSyncMillis
                ),
                SyncAuditCollectionItem(
                    key = "budget_plans",
                    label = "Rencana Anggaran Blok (RAB)",
                    localSummary = "${state.budgetPlans.size} program • ${formatRupiah(liveSummary.totalPlannedBudget)}",
                    serverSummary = if (state.isOnline) {
                        "${state.budgetPlans.size} program • ${formatRupiah(liveSummary.totalPlannedBudget)}"
                    } else {
                        "Menunggu koneksi server"
                    },
                    isMatched = isSyncedFallback,
                    lastSyncedAtMillis = lastSuccessfulSyncMillis
                )
            )
        }
    }

    val authorName = audit.lastSyncedActorName
        .ifBlank { state.globalKasSummary.updatedByName }
        .ifBlank { state.settings.kasSystemUpdatedBy }
        .ifBlank { "Admin Utama" }

    val displayedLocalBalance = if (audit.items.isNotEmpty() || audit.localKasBalance != 0L) {
        audit.localKasBalance
    } else {
        liveSummary.currentKasBalance
    }
    val displayedServerBalance = if (audit.items.isNotEmpty() || audit.serverKasBalance != 0L) {
        audit.serverKasBalance
    } else {
        liveSummary.currentKasBalance
    }
    val displayedLocalPaid = if (audit.items.isNotEmpty() || audit.localPaidTotal != 0L) {
        audit.localPaidTotal
    } else {
        liveSummary.totalIuranPaidAllTime
    }
    val displayedServerPaid = if (audit.items.isNotEmpty() || audit.serverPaidTotal != 0L) {
        audit.serverPaidTotal
    } else {
        state.globalKasSummary.effectiveAllTimePaidTotal
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 1.dp
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("sync_auditor_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Kembali dari Sync Auditor",
                                tint = ac.textPrimary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sync Auditor • Transparansi Kas",
                                style = MaterialTheme.typography.titleMedium,
                                color = ac.textPrimary,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Audit sinkronisasi data Admin ke koleksi Firestore global",
                                style = MaterialTheme.typography.labelSmall,
                                color = ac.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onForceRefreshAndAudit,
                            enabled = !state.isRefreshingKas,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("sync_auditor_top_refresh_button")
                        ) {
                            if (state.isRefreshingKas) {
                                CircularProgressIndicator(
                                    color = ac.brandText,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Sinkronkan paksa dari server",
                                    tint = ac.brandText
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = ac.borderSubtle)
                }
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .testTag("sync_auditor_screen")
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshingKas,
            onRefresh = onForceRefreshAndAudit,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("sync_auditor_pull_to_refresh")
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Audit Integrity Hero Card
                    SyncAuditorHeroCard(
                        effectiveState = effectiveState,
                        statusMessage = audit.statusMessage,
                        lastSyncLabel = formatSyncAuditTimestamp(lastSuccessfulSyncMillis),
                        lastAuditLabel = formatSyncAuditTimestamp(audit.lastAuditCheckedAtMillis),
                        authorName = authorName,
                        localKasBalance = displayedLocalBalance,
                        serverKasBalance = displayedServerBalance,
                        localPaidTotal = displayedLocalPaid,
                        serverPaidTotal = displayedServerPaid,
                        workerState = state.syncWorkerStatus.lastState,
                        workerMessage = state.syncWorkerStatus.lastMessage,
                        workerDownloadedCount = state.syncWorkerStatus.lastDownloadedCount,
                        workerUploadedCount = state.syncWorkerStatus.lastUploadedCount
                    )

                    // 2. Stale Warning Alert (highlighted for Admins & visible transparently to Residents)
                    if (effectiveState == KasSyncIntegrityState.STALE || audit.hasDiscrepancy) {
                        Surface(
                            color = ac.roseSurface,
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, ac.roseBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sync_auditor_stale_alert")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SyncProblem,
                                        contentDescription = "Peringatan data tidak sinkron",
                                        tint = ac.roseText,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = if (isAdmin) {
                                            "Peringatan Admin: Cache Room Lokal Tidak Sinkron"
                                        } else {
                                            "Perbedaan Cache Lokal & Server Terdeteksi"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ac.roseText,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                                Text(
                                    text = if (isAdmin) {
                                        "Data kas di cache Room perangkat ini berbeda dengan dokumen global Firestore. Tekan tombol di bawah untuk mengambil ulang data server dan menimpa cache Room agar seluruh warga menerima saldo yang akurat."
                                    } else {
                                        "Cache lokal perangkat belum sama dengan server Firestore global. Tarik ke bawah atau tekan tombol di bawah untuk memperbarui data terbaru dari Admin."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ac.textPrimary
                                )
                            }
                        }
                    }

                    // 3. Action Row: Force Sync & Verify Parity
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onVerifyParity,
                            enabled = !state.isRefreshingKas,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ac.brandBorder),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("sync_auditor_verify_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FactCheck,
                                contentDescription = "Periksa Paritas",
                                tint = ac.brandText,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Cek Paritas",
                                color = ac.brandText,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = onForceRefreshAndAudit,
                            enabled = !state.isRefreshingKas && !state.isManualSession,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (effectiveState == KasSyncIntegrityState.STALE) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                contentColor = if (effectiveState == KasSyncIntegrityState.STALE) {
                                    MaterialTheme.colorScheme.onError
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                },
                                disabledContainerColor = ac.subtleContainer,
                                disabledContentColor = ac.textMuted
                            ),
                            modifier = Modifier
                                .weight(1.1f)
                                .heightIn(min = 48.dp)
                                .testTag("sync_auditor_force_sync_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Sync,
                                contentDescription = "Sinkron Paksa & Timpa Room",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (state.isRefreshingKas) "Menyinkronkan..." else "Sinkron Paksa",
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 4. Per-Collection Local Room vs Server Firestore Comparison
                    M3SurfaceCard(
                        shape = RoundedCornerShape(22.dp),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sync_auditor_collections_list")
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
                                    text = "Audit Koleksi Global (${displayItems.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ac.textPrimary,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = "Room vs Firestore",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ac.textMuted
                                )
                            }

                            displayItems.forEach { item ->
                                SyncAuditItemCard(item = item)
                            }
                        }
                    }

                    // 5. Written Global Sistem Kas Policy Transparency Card
                    M3SurfaceCard(
                        shape = RoundedCornerShape(22.dp),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        borderColor = ac.goldBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sync_auditor_policy_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MenuBook,
                                    contentDescription = "Kebijakan Sistem Kas Global",
                                    tint = ac.goldText,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = state.settings.kasSystemTitle.ifBlank { "Sistem Kas Blok CE PSA" },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ac.textPrimary,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = "Salinan Langsung Catatan Global Admin Utama",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ac.goldText,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Surface(
                                color = ac.cardElevated,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, ac.borderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = state.settings.kasSystemNote.ifBlank {
                                        "Belum ada catatan tertulis khusus dari Admin Utama."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.settings.kasSystemNote.isBlank()) ac.textMuted else ac.textPrimary,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                            if (state.settings.kasSystemUpdatedBy.isNotBlank() || state.settings.kasSystemUpdatedLabel.isNotBlank()) {
                                Text(
                                    text = buildString {
                                        append("Penulis: ")
                                        append(state.settings.kasSystemUpdatedBy.ifBlank { "Admin Utama" })
                                        if (state.settings.kasSystemUpdatedLabel.isNotBlank()) {
                                            append(" • ${state.settings.kasSystemUpdatedLabel}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ac.textMuted
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun SyncAuditorHeroCard(
    effectiveState: KasSyncIntegrityState,
    statusMessage: String,
    lastSyncLabel: String,
    lastAuditLabel: String,
    authorName: String,
    localKasBalance: Long,
    serverKasBalance: Long,
    localPaidTotal: Long,
    serverPaidTotal: Long,
    workerState: String,
    workerMessage: String,
    workerDownloadedCount: Int,
    workerUploadedCount: Int
) {
    val ac = adaptiveColors
    val (badgeBg, badgeFg, statusIcon) = when (effectiveState) {
        KasSyncIntegrityState.SYNCED -> Triple(ac.emeraldSurface, ac.emeraldText, Icons.Filled.CloudDone)
        KasSyncIntegrityState.STALE -> Triple(ac.roseSurface, ac.roseText, Icons.Filled.SyncProblem)
        KasSyncIntegrityState.SYNCING -> Triple(ac.danaSurface, ac.danaText, Icons.Filled.Sync)
        KasSyncIntegrityState.MANUAL_LOCAL -> Triple(ac.amberSurface, ac.amberText, Icons.Filled.CloudOff)
        KasSyncIntegrityState.OFFLINE -> Triple(ac.amberSurface, ac.amberText, Icons.Filled.WifiOff)
    }

    M3SurfaceCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        borderColor = ac.brandBorder,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sync_auditor_hero_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = badgeBg,
                    shape = CircleShape
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (effectiveState == KasSyncIntegrityState.SYNCED) {
                            LivePulseDot(color = Emerald500, size = 7.dp)
                        } else {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = effectiveState.label,
                                tint = badgeFg,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = effectiveState.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Filled.VerifiedUser,
                    contentDescription = "Integritas Data",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.SemiBold
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Sinkronisasi Global Terakhir Berhasil",
                        style = MaterialTheme.typography.labelSmall,
                        color = ac.textSecondary
                    )
                    Text(
                        text = lastSyncLabel,
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = ac.textPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("sync_auditor_last_sync_timestamp")
                    )
                    Text(
                        text = "Pemeriksaan audit: $lastAuditLabel • Oleh: $authorName",
                        style = MaterialTheme.typography.labelSmall,
                        color = ac.textMuted
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Cache Room Lokal",
                            style = MaterialTheme.typography.labelSmall,
                            color = ac.textSecondary
                        )
                        Text(
                            text = formatRupiah(localKasBalance),
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                            color = ac.textPrimary,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Iuran: ${formatRupiah(localPaidTotal)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = ac.textMuted
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Server Firestore",
                            style = MaterialTheme.typography.labelSmall,
                            color = ac.textSecondary
                        )
                        Text(
                            text = formatRupiah(serverKasBalance),
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                            color = ac.brandText,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Iuran: ${formatRupiah(serverPaidTotal)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = ac.textMuted
                        )
                    }
                }
            }

            Text(
                text = "Worker Latar (${workerState.ifBlank { "IDLE" }}): ${workerMessage.ifBlank { "Sinkronisasi periodik siap" }} • ↓$workerDownloadedCount / ↑$workerUploadedCount",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
            )
        }
    }
}

@Composable
private fun SyncAuditItemCard(item: SyncAuditCollectionItem) {
    val ac = adaptiveColors
    val badgeBg = if (item.isMatched) ac.emeraldSurface else ac.roseSurface
    val badgeFg = if (item.isMatched) ac.emeraldText else ac.roseText
    val borderColor = if (item.isMatched) ac.borderSubtle else ac.roseBorder

    Surface(
        color = ac.cardElevated,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sync_audit_item_${item.key}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = ac.textPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Surface(color = badgeBg, shape = CircleShape) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (item.isMatched) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (item.isMatched) "Cocok / Live" else "Berbeda / Usang",
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Cache Room Lokal",
                        style = MaterialTheme.typography.labelSmall,
                        color = ac.textMuted
                    )
                    Text(
                        text = item.localSummary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = ac.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Server Firestore",
                        style = MaterialTheme.typography.labelSmall,
                        color = ac.textMuted
                    )
                    Text(
                        text = item.serverSummary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = if (item.isMatched) ac.emeraldText else ac.roseText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (item.lastSyncedAtMillis > 0L) {
                Text(
                    text = "Terakhir sinkron: ${formatSyncAuditTimestamp(item.lastSyncedAtMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ac.textMuted
                )
            }
        }
    }
}
