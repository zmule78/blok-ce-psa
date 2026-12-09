package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SupportAgent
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.PRIMARY_ADMIN_EMAIL
import com.example.data.model.SystemSettings
import com.example.data.model.formatRupiah
import com.example.ui.components.M3SurfaceCard
import com.example.ui.components.OfflineSyncSnackbar
import com.example.ui.theme.Cobalt600
import com.example.ui.theme.Gold400
import com.example.ui.theme.Gold500
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.Navy800
import com.example.ui.theme.Navy900
import com.example.ui.theme.Navy950
import com.example.ui.theme.Sky100
import com.example.ui.theme.adaptiveColors
import com.example.ui.theme.adaptiveFieldColors
import com.example.ui.viewmodel.MainUiState
import kotlinx.coroutines.launch

enum class FaqCategory(val label: String, val tagSuffix: String) {
    ALL("Semua", "all"),
    PAYMENT("Pembayaran", "payment"),
    RULES("Aturan Blok", "rules"),
    SUPPORT("Kontak Bantuan", "support")
}

private data class FaqEntry(
    val id: String,
    val category: FaqCategory,
    val question: String,
    val answer: String,
    val icon: ImageVector
)

private fun buildFaqEntries(settings: SystemSettings): List<FaqEntry> {
    val iuranLabel = formatRupiah(settings.iuranAmount)
    val hidmatLabel = formatRupiah(settings.hidmatAmount)
    val combinedLabel = formatRupiah(settings.iuranAmount + settings.hidmatAmount)
    return listOf(
        FaqEntry(
            id = "pay_how",
            category = FaqCategory.PAYMENT,
            question = "Bagaimana cara membayar iuran bulanan & Hidmat?",
            answer = "1. Buka tab Bayar dan pastikan periode bulan & tahun sudah sesuai.\n" +
                "2. Pilih paket Iuran Wajib, Hidmat, atau Keduanya.\n" +
                "3. Transfer ke DANA ${settings.danaNumber} (${settings.danaAccountName}) atau pindai QRIS DANA.\n" +
                "4. Lampirkan scan/foto struk bila perlu, lalu tekan Kirim Konfirmasi Pembayaran.",
            icon = Icons.Filled.Payments
        ),
        FaqEntry(
            id = "pay_amount",
            category = FaqCategory.PAYMENT,
            question = "Berapa rincian nominal iuran warga ${settings.blokName}?",
            answer = "Nominal aktif saat ini: Iuran Wajib sebesar $iuranLabel per bulan. " +
                "Bagi warga peserta Hidmat dikenakan tambahan $hidmatLabel per bulan (total gabungan $combinedLabel).",
            icon = Icons.Filled.AccountBalanceWallet
        ),
        FaqEntry(
            id = "pay_verify",
            category = FaqCategory.PAYMENT,
            question = "Berapa lama pembayaran diverifikasi setelah dikirim?",
            answer = "Pembayaran yang Anda kirim berstatus Pending dan langsung masuk ke antrean pengurus. " +
                "Verifikasi dilakukan otomatis melalui integrasi DANA Live/Webhook atau manual oleh pengurus dalam 1x24 jam.",
            icon = Icons.Filled.Schedule
        ),
        FaqEntry(
            id = "pay_offline",
            category = FaqCategory.PAYMENT,
            question = "Apakah bisa mencatat pembayaran saat koneksi internet terputus?",
            answer = "Bisa. Saat perangkat offline, konfirmasi tetap tersimpan aman di antrean lokal Room. " +
                "Begitu koneksi kembali online atau layanan latar belakang WorkManager berjalan, data otomatis dikirim ke Cloud Firestore.",
            icon = Icons.Filled.Payments
        ),
        FaqEntry(
            id = "rules_deadline",
            category = FaqCategory.RULES,
            question = "Kapan batas waktu pembayaran iuran setiap bulan?",
            answer = "Pembayaran iuran diharapkan diselesaikan paling lambat tanggal 10 setiap bulan berjalan. " +
                "Pengurus akan mengirimkan himbauan atau pengingat jatuh tempo secara berkala melalui portal.",
            icon = Icons.Filled.Schedule
        ),
        FaqEntry(
            id = "rules_community",
            category = FaqCategory.RULES,
            question = "Apa saja aturan kebersihan, parkir, dan ketertiban blok?",
            answer = "• Jaga kebersihan saluran air dan area depan rumah masing-masing.\n" +
                "• Keluarkan sampah rumah tangga sesuai jadwal pengangkutan lingkungan.\n" +
                "• Parkir kendaraan secara tertib agar tidak menghalangi akses jalan maupun kendaraan darurat.\n" +
                "• Jaga ketenangan lingkungan terutama setelah pukul 22.00 WIB.",
            icon = Icons.Filled.Gavel
        ),
        FaqEntry(
            id = "rules_account",
            category = FaqCategory.RULES,
            question = "Mengapa tidak ada menu daftar akun mandiri untuk warga baru?",
            answer = "Untuk menjaga keamanan data paguyuban, akun awal hanya dibuat dan diaktifkan oleh Admin Utama. " +
                "Setelah masuk menggunakan username & password awal, setiap warga wajib mendaftarkan Gmail di menu Profil agar bisa masuk otomatis secara seamless.",
            icon = Icons.Filled.Gavel
        ),
        FaqEntry(
            id = "support_reset",
            category = FaqCategory.SUPPORT,
            question = "Bagaimana jika lupa password manual atau ganti perangkat HP?",
            answer = "Hubungi Admin Utama ($PRIMARY_ADMIN_EMAIL) untuk reset password atau aktivasi ulang akun menggunakan Username & Password Anda. " +
                "Jika Gmail Anda sudah diaktivasi di menu Profil, cukup tekan tab Google (Seamless) pada halaman masuk untuk memulihkan akses.",
            icon = Icons.Filled.SupportAgent
        )
    )
}

@Composable
fun FaqScreen(
    state: MainUiState,
    onCopyText: (label: String, text: String) -> Unit,
    onNavigateToPay: () -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val ac = adaptiveColors
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedCategory by remember { mutableStateOf(FaqCategory.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<String?>("pay_how") }
    var offlineSnackbarDismissed by remember { mutableStateOf(false) }

    LaunchedEffect(state.isOnline) {
        if (state.isOnline) {
            offlineSnackbarDismissed = false
        }
    }

    val allEntries = remember(state.settings) { buildFaqEntries(state.settings) }
    val filteredEntries = remember(allEntries, selectedCategory, searchQuery) {
        val query = searchQuery.trim().lowercase()
        allEntries.filter { entry ->
            val matchesCat = selectedCategory == FaqCategory.ALL || entry.category == selectedCategory
            val matchesQuery = query.isBlank() ||
                entry.question.lowercase().contains(query) ||
                entry.answer.lowercase().contains(query)
            matchesCat && matchesQuery
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        snackbarHost = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                OfflineSyncSnackbar(
                    visible = !state.isOnline &&
                        !offlineSnackbarDismissed &&
                        snackbarHostState.currentSnackbarData == null,
                    pendingOfflineCount = state.pendingOfflineCount,
                    onDismiss = { offlineSnackbarDismissed = true }
                )
                SnackbarHost(hostState = snackbarHostState)
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("faq_screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Hero Header with Back Navigation
                M3SurfaceCard(
                    shape = RoundedCornerShape(26.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    borderColor = ac.brandBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ac.brandBorder)
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("faq_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.faq_back_cd),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "PANDUAN & BANTUAN WARGA",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.faq_screen_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Cara bayar, aturan blok, & kontak ${state.settings.blokName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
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
                                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(20.dp)
                            )
                        }
                    }
                }

                // Search & Category Filter Card
                M3SurfaceCard(
                    shape = RoundedCornerShape(22.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text(stringResource(R.string.faq_search_placeholder)) },
                            leadingIcon = {
                                Icon(Icons.Filled.Search, contentDescription = null, tint = ac.textMuted)
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Clear, contentDescription = "Hapus kata kunci", tint = ac.textMuted)
                                    }
                                }
                            },
                            singleLine = true,
                            colors = adaptiveFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("faq_search_input")
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FaqCategory.entries.forEach { category ->
                                val selected = selectedCategory == category
                                val bgColor by animateColorAsState(
                                    targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                                    label = "faq_cat_bg"
                                )
                                Surface(
                                    color = bgColor,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else ac.borderSubtle),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { selectedCategory = category }
                                        .testTag("faq_category_${category.tagSuffix}")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                    ) {
                                        Text(
                                            text = category.label,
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

                // Expandable FAQ Accordion List
                if (filteredEntries.isEmpty()) {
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
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                                contentDescription = null,
                                tint = ac.textMuted,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "Topik tidak ditemukan untuk \"$searchQuery\".",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ac.textMuted
                            )
                        }
                    }
                } else {
                    filteredEntries.forEach { item ->
                        val isExpanded = expandedId == item.id
                        M3SurfaceCard(
                            onClick = {
                                expandedId = if (isExpanded) null else item.id
                            },
                            shape = RoundedCornerShape(22.dp),
                            containerColor = if (isExpanded) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            borderColor = if (isExpanded) ac.brandBorder else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.78f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(
                                    animationSpec = spring(
                                        dampingRatio = 0.85f,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                                .testTag("faq_item_${item.id}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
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
                                                imageVector = item.icon,
                                                contentDescription = null,
                                                tint = ac.brandText,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.category.label.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ac.brandText,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = item.question,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = ac.textPrimary,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = if (isExpanded) "Tutup jawaban" else "Lihat jawaban",
                                        tint = ac.textMuted
                                    )
                                }

                                if (isExpanded) {
                                    HorizontalDivider(color = ac.divider)
                                    Text(
                                        text = item.answer,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ac.textSecondary,
                                        modifier = Modifier.testTag("faq_answer_${item.id}")
                                    )
                                }
                            }
                        }
                    }
                }

                // Support Contact Details Card (always helpful, or filtered cleanly)
                if (selectedCategory == FaqCategory.ALL || selectedCategory == FaqCategory.SUPPORT) {
                    M3SurfaceCard(
                        shape = RoundedCornerShape(24.dp),
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        borderColor = ac.danaBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("faq_support_contact_card")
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
                                    color = ac.danaSurface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.SupportAgent,
                                            contentDescription = null,
                                            tint = ac.danaText,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = "Kontak Bantuan & Pengurus",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ac.textPrimary,
                                        fontWeight = FontWeight.Black
                                    )
                                    Text(
                                        text = "Layanan resmi warga ${state.settings.blokName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ac.textSecondary
                                    )
                                }
                            }

                            HorizontalDivider(color = ac.divider)

                            // Bendahara DANA contact row
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Bendahara / Pembayaran DANA",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ac.textMuted,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${state.settings.danaAccountName} • ${state.settings.danaNumber}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    color = ac.danaText,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            onCopyText("Nomor DANA", state.settings.danaNumber)
                                            scope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar("Nomor DANA ${state.settings.danaNumber} disalin!")
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, ac.danaBorder),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("faq_copy_dana_button")
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, null, tint = ac.danaText, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Salin DANA",
                                            color = ac.textPrimary,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = onNavigateToPay,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Navy800,
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("faq_go_pay_button")
                                    ) {
                                        Icon(Icons.Filled.Payments, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Ke Tab Bayar",
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = ac.divider)

                            // Admin Utama Email contact row
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Admin Utama (Akun, Akses & Kendala Aplikasi)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ac.textMuted,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = PRIMARY_ADMIN_EMAIL,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ac.textPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            onCopyText("Email Admin", PRIMARY_ADMIN_EMAIL)
                                            scope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar("Email Admin $PRIMARY_ADMIN_EMAIL disalin!")
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, ac.brandBorder),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("faq_copy_admin_email_button")
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, null, tint = ac.brandText, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Salin Email",
                                            color = ac.textPrimary,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val mailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                                data = Uri.parse("mailto:$PRIMARY_ADMIN_EMAIL")
                                                putExtra(Intent.EXTRA_SUBJECT, "Bantuan Warga ${state.settings.blokName}")
                                            }
                                            try {
                                                context.startActivity(mailIntent)
                                            } catch (_: Exception) {
                                                scope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar("Aplikasi email tidak ditemukan. Silakan salin $PRIMARY_ADMIN_EMAIL.")
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, ac.brandBorder),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("faq_email_admin_button")
                                    ) {
                                        Icon(Icons.Filled.Email, null, tint = ac.brandText, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Kirim Email",
                                            color = ac.brandText,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            Surface(
                                color = ac.subtleContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Schedule,
                                        contentDescription = null,
                                        tint = ac.brandText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Jam respons pengurus: 08.00 – 20.00 WIB. Pantau tab Info untuk pengumuman mendesak lingkungan.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ac.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(
                    modifier = Modifier.height(
                        if (!state.isOnline && !offlineSnackbarDismissed) 84.dp else 16.dp
                    )
                )
            }
        }
    }
}
