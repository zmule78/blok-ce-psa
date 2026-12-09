package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.DuesStatus
import com.example.data.model.Payment
import com.example.data.model.Resident
import com.example.data.model.SystemSettings
import com.example.data.model.formatRupiah
import com.example.data.model.monthLabel
import androidx.compose.foundation.background
import com.example.ui.components.M3SurfaceCard
import com.example.ui.components.LivePulseDot
import com.example.ui.components.StatusBadge
import com.example.ui.theme.Cobalt600
import com.example.ui.theme.Emerald500
import com.example.ui.theme.Emerald600
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.Navy800
import com.example.ui.theme.Rose600
import com.example.ui.theme.adaptiveColors
import com.example.ui.theme.adaptiveFieldColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AdminPaymentFilter(val label: String) {
    ALL("Semua"),
    PAID("Lunas"),
    PENDING("Pending"),
    UNPAID("Belum")
}

@Composable
fun GlobalKasNoteCard(
    settings: SystemSettings,
    isPrimaryAdmin: Boolean,
    onEditClick: (() -> Unit)? = null,
    isManualSession: Boolean = false,
    modifier: Modifier = Modifier
) {
    val ac = adaptiveColors
    val displayTitle = settings.kasSystemTitle.trim().ifBlank { "Sistem Kas Blok CE PSA" }
    val displayNote = settings.kasSystemNote.trim().ifBlank {
        "Ketentuan dan catatan tertulis Sistem Kas Global Blok CE PSA ditampilkan di sini secara live untuk seluruh warga & pengurus."
    }

    M3SurfaceCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        borderColor = ac.goldBorder,
        modifier = modifier
            .fillMaxWidth()
            .testTag("global_kas_note_card")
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = ac.goldSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ac.goldBorder),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.MenuBook,
                                contentDescription = "Sistem Kas Global",
                                tint = ac.goldText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = ac.textPrimary,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            LivePulseDot(color = Emerald500, size = 6.dp)
                            Text(
                                text = "SISTEM KAS GLOBAL • LIVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = ac.emeraldText,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
                if (isPrimaryAdmin && onEditClick != null) {
                    OutlinedButton(
                        onClick = onEditClick,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ac.brandBorder),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("edit_global_kas_note_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit Sistem Kas Global",
                            tint = ac.brandText,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Atur",
                            style = MaterialTheme.typography.labelMedium,
                            color = ac.brandText,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            Surface(
                color = ac.cardElevated,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, ac.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = displayNote,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (settings.kasSystemNote.isBlank()) ac.textMuted else ac.textPrimary,
                    modifier = Modifier
                        .padding(14.dp)
                        .testTag("global_kas_note_text")
                )
            }

            if (isManualSession) {
                Surface(
                    color = ac.amberSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ac.amberBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Mode Login Manual Offline — aktivasi Email Google di menu Profil agar catatan & saldo Sistem Kas Global tersinkron live.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ac.amberText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            if (settings.kasSystemUpdatedBy.isNotBlank() || settings.kasSystemUpdatedLabel.isNotBlank()) {
                val meta = buildString {
                    append("Diperbarui")
                    if (settings.kasSystemUpdatedBy.isNotBlank()) append(" oleh ${settings.kasSystemUpdatedBy}")
                    if (settings.kasSystemUpdatedLabel.isNotBlank()) append(" • ${settings.kasSystemUpdatedLabel}")
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = ac.textMuted
                )
            }
        }
    }
}

@Composable
fun EditGlobalKasSystemDialog(
    settings: SystemSettings,
    isMutating: Boolean,
    onSave: (title: String, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    val ac = adaptiveColors
    var title by remember(settings.kasSystemTitle) {
        mutableStateOf(settings.kasSystemTitle.ifBlank { "Sistem Kas Blok CE PSA" })
    }
    var note by remember(settings.kasSystemNote) {
        mutableStateOf(settings.kasSystemNote)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ac.cardContainer,
        titleContentColor = ac.textPrimary,
        textContentColor = ac.textPrimary,
        title = { Text("Atur Sistem Kas Global (Live)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Tulisan yang disimpan di sini akan tersinkron online secara live dan tampil di tab Keuangan serta Beranda untuk seluruh peran (Admin Utama, Pengurus, dan Warga).",
                    style = MaterialTheme.typography.bodySmall,
                    color = ac.textSecondary
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 120) title = it },
                    label = { Text("Judul Sistem Kas") },
                    placeholder = { Text("Sistem Kas Blok CE PSA") },
                    singleLine = true,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("global_kas_title_input")
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= 2000) note = it },
                    label = { Text("Isi Ketentuan / Catatan Kas Global") },
                    placeholder = { Text("Contoh: Saldo kas wajib dipakai untuk kebersihan, keamanan & dana darurat blok. Iuran maksimal tgl 10 setiap bulan...") },
                    minLines = 4,
                    maxLines = 8,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("global_kas_note_input")
                )
                Text(
                    text = "${note.length}/2000 karakter",
                    style = MaterialTheme.typography.labelSmall,
                    color = ac.textMuted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title.trim(), note.trim()) },
                enabled = !isMutating && title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = Navy800, contentColor = Color.White),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_global_kas_button")
            ) {
                Text("Simpan Global")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Batal", color = ac.textSecondary)
            }
        }
    )
}

@Composable
fun AdminPaymentManagerDialog(
    initialResident: Resident?,
    residents: List<Resident>,
    allPayments: List<Payment>,
    selectedResidentPayments: List<Payment>,
    isLoadingPayments: Boolean,
    settings: SystemSettings,
    selectedMonth: String,
    isMutating: Boolean,
    onSelectResident: (Resident) -> Unit,
    onSavePaymentCorrection: (
        targetUid: String,
        existingPaymentId: String?,
        month: String,
        type: String,
        amount: Long,
        status: String,
        method: String,
        dateLabel: String,
        note: String
    ) -> Unit,
    onDeletePaymentRecord: (paymentId: String, targetUid: String) -> Unit,
    onDismiss: () -> Unit
) {
    val ac = adaptiveColors
    val selectableResidents = remember(residents) {
        residents
            .filter { !it.isPermanentPrimaryEmail }
            .sortedWith(compareBy<Resident> { it.adminRole }.thenBy { it.house }.thenBy { it.name })
    }
    var selectedResident by remember(initialResident?.id) {
        mutableStateOf(initialResident ?: selectableResidents.firstOrNull())
    }
    var residentQuery by remember { mutableStateOf("") }
    var paymentFilter by remember { mutableStateOf(AdminPaymentFilter.ALL) }
    var editingPayment by remember { mutableStateOf<Payment?>(null) }
    var showCreateNewPayment by remember { mutableStateOf(false) }
    var pendingDeletePayment by remember { mutableStateOf<Payment?>(null) }

    val activeRes = selectedResident
    val mergedPayments = remember(activeRes?.id, selectedResidentPayments, allPayments, paymentFilter) {
        val uid = activeRes?.id.orEmpty()
        if (uid.isBlank()) {
            emptyList()
        } else {
            val fromFetch = selectedResidentPayments.filter { it.userId == uid }
            val fromAll = allPayments.filter { it.userId == uid }
            val combined = linkedMapOf<String, Payment>()
            fromAll.forEach { combined[it.id] = it }
            fromFetch.forEach { combined[it.id] = it }
            combined.values
                .filter { pay ->
                    when (paymentFilter) {
                        AdminPaymentFilter.ALL -> true
                        AdminPaymentFilter.PAID -> pay.status == "paid"
                        AdminPaymentFilter.PENDING -> pay.status == "pending" && !pay.isAutoGeneratedBill
                        AdminPaymentFilter.UNPAID -> pay.isAutoGeneratedBill
                    }
                }
                .sortedWith(compareByDescending<Payment> { it.month }.thenBy { it.type })
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ac.cardContainer,
        titleContentColor = ac.textPrimary,
        textContentColor = ac.textPrimary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AccountBalanceWallet,
                    contentDescription = null,
                    tint = ac.brandText,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = if (activeRes != null) "Kelola Iuran • ${activeRes.name}" else "Koreksi Iuran Warga",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Resident switcher (always shown when opened from SISTEM, or allows quick switching)
                if (initialResident == null) {
                    OutlinedTextField(
                        value = residentQuery,
                        onValueChange = { residentQuery = it },
                        placeholder = { Text("Cari nama / rumah warga...") },
                        leadingIcon = { Icon(Icons.Filled.Search, null, tint = ac.textMuted) },
                        trailingIcon = {
                            if (residentQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { residentQuery = "" },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Filled.Clear, contentDescription = "Bersihkan pencarian", tint = ac.textMuted)
                                }
                            }
                        },
                        singleLine = true,
                        colors = adaptiveFieldColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_payment_resident_search")
                    )

                    val filteredCandidates = remember(selectableResidents, residentQuery) {
                        val q = residentQuery.trim().lowercase()
                        selectableResidents.filter { r ->
                            q.isBlank() || r.name.lowercase().contains(q) ||
                                r.house.lowercase().contains(q) ||
                                r.username.lowercase().contains(q)
                        }.take(12)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filteredCandidates.forEach { cand ->
                            val isSel = activeRes?.id == cand.id
                            Surface(
                                color = if (isSel) Navy800 else ac.cardElevated,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, if (isSel) Navy800 else ac.borderSubtle),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        selectedResident = cand
                                        onSelectResident(cand)
                                    }
                                    .testTag("select_payment_resident_${cand.id}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = cand.name.ifBlank { cand.username },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSel) Color.White else ac.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = cand.house,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSel) Color.White.copy(alpha = 0.78f) else ac.textMuted,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                if (activeRes == null) {
                    Text(
                        text = "Pilih warga terlebih dahulu untuk melihat dan mengoreksi riwayat iuran / uang masuk.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ac.textMuted
                    )
                } else {
                    Surface(
                        color = ac.brandSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ac.brandBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${activeRes.name} (${activeRes.house})",
                                style = MaterialTheme.typography.labelLarge,
                                color = ac.textPrimary,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "@${activeRes.username} • ${if (activeRes.hidmatEnabled) "Peserta Hidmat" else "Iuran Pokok Saja"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ac.textSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AdminPaymentFilter.entries.forEach { f ->
                            val isSel = paymentFilter == f
                            Surface(
                                color = if (isSel) Navy800 else ac.subtleContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { paymentFilter = f }
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = f.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSel) Color.White else ac.textSecondary,
                                        fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { showCreateNewPayment = true },
                        enabled = !isMutating,
                        colors = ButtonDefaults.buttonColors(containerColor = Emerald600, contentColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("admin_add_resident_payment_button")
                    ) {
                        Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Catat / Koreksi Periode Baru", fontWeight = FontWeight.ExtraBold)
                    }

                    if (isLoadingPayments) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Navy800)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Memuat riwayat iuran...", style = MaterialTheme.typography.bodySmall, color = ac.textMuted)
                        }
                    } else if (mergedPayments.isEmpty()) {
                        Surface(
                            color = ac.cardElevated,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Belum ada catatan iuran atau uang masuk pada filter ini.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ac.textMuted,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    } else {
                        mergedPayments.forEach { pay ->
                            val duesStatus = when {
                                pay.status == "paid" -> DuesStatus.PAID
                                pay.status == "pending" && !pay.isAutoGeneratedBill -> DuesStatus.PENDING
                                else -> DuesStatus.UNPAID
                            }
                            Surface(
                                color = ac.cardElevated,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, ac.borderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${pay.type.uppercase()} • ${monthLabel(pay.month)}",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = ac.textPrimary,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                            Text(
                                                text = formatRupiah(pay.amount),
                                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                                                color = ac.emeraldText,
                                                fontWeight = FontWeight.Black
                                            )
                                        }
                                        StatusBadge(status = duesStatus)
                                    }
                                    Text(
                                        text = "${pay.method.ifBlank { "-" }}${if (pay.dateLabel.isNotBlank()) " • ${pay.dateLabel}" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ac.textSecondary
                                    )
                                    if (pay.note.isNotBlank()) {
                                        Text(
                                            text = "Catatan: ${pay.note}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ac.textMuted
                                        )
                                    }
                                    HorizontalDivider(color = ac.divider)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { editingPayment = pay },
                                            enabled = !isMutating,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, ac.brandBorder),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("admin_edit_payment_${pay.id}")
                                        ) {
                                            Icon(Icons.Filled.Edit, null, modifier = Modifier.size(16.dp), tint = ac.brandText)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Edit", color = ac.brandText, fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = { pendingDeletePayment = pay },
                                            enabled = !isMutating,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, ac.roseBorder),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("admin_delete_payment_${pay.id}")
                                        ) {
                                            Icon(Icons.Filled.Delete, null, modifier = Modifier.size(16.dp), tint = ac.roseText)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Hapus", color = ac.roseText, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Tutup", color = ac.textSecondary)
            }
        }
    )

    val residentTarget = activeRes
    if (residentTarget != null && (editingPayment != null || showCreateNewPayment)) {
        EditPaymentRecordDialog(
            resident = residentTarget,
            existingPayment = editingPayment,
            defaultMonth = selectedMonth,
            settings = settings,
            isMutating = isMutating,
            onSave = { month, type, amount, status, method, dateLabel, note ->
                onSavePaymentCorrection(
                    residentTarget.id,
                    editingPayment?.id,
                    month,
                    type,
                    amount,
                    status,
                    method,
                    dateLabel,
                    note
                )
                editingPayment = null
                showCreateNewPayment = false
            },
            onDismiss = {
                editingPayment = null
                showCreateNewPayment = false
            }
        )
    }

    val deleteTarget = pendingDeletePayment
    if (deleteTarget != null && residentTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDeletePayment = null },
            containerColor = ac.cardContainer,
            titleContentColor = ac.textPrimary,
            textContentColor = ac.textPrimary,
            title = { Text("Hapus Catatan Iuran?") },
            text = {
                Text(
                    "Catatan ${deleteTarget.type.uppercase()} ${monthLabel(deleteTarget.month)} sebesar ${formatRupiah(deleteTarget.amount)} milik ${residentTarget.name} akan dihapus permanen. Saldo Kas Blok global akan dihitung ulang otomatis."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePaymentRecord(deleteTarget.id, residentTarget.id)
                        pendingDeletePayment = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose600, contentColor = Color.White),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_delete_payment_button")
                ) {
                    Text("Ya, Hapus")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeletePayment = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Batal", color = ac.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun EditPaymentRecordDialog(
    resident: Resident,
    existingPayment: Payment?,
    defaultMonth: String,
    settings: SystemSettings,
    isMutating: Boolean,
    onSave: (
        month: String,
        type: String,
        amount: Long,
        status: String,
        method: String,
        dateLabel: String,
        note: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val ac = adaptiveColors
    val todayLabel = remember {
        SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date())
    }
    var month by remember(existingPayment?.id) {
        mutableStateOf(existingPayment?.month ?: defaultMonth)
    }
    var type by remember(existingPayment?.id) {
        mutableStateOf(existingPayment?.type?.takeIf { it == "iuran" || it == "hidmat" } ?: "iuran")
    }
    var status by remember(existingPayment?.id) {
        mutableStateOf(
            existingPayment?.status?.takeIf { it in listOf("paid", "pending", "unpaid") } ?: "paid"
        )
    }
    var amountText by remember(existingPayment?.id) {
        val defaultAmt = existingPayment?.amount
            ?: if (type == "hidmat") settings.hidmatAmount else settings.iuranAmount
        mutableStateOf(defaultAmt.toString())
    }
    var method by remember(existingPayment?.id) {
        mutableStateOf(existingPayment?.method?.ifBlank { "Koreksi Admin Utama" } ?: "Koreksi Admin Utama")
    }
    var dateLabel by remember(existingPayment?.id) {
        mutableStateOf(existingPayment?.dateLabel?.ifBlank { todayLabel } ?: todayLabel)
    }
    var note by remember(existingPayment?.id) {
        mutableStateOf(existingPayment?.note.orEmpty())
    }

    val monthValid = Regex("""\d{4}-(0[1-9]|1[0-2])""").matches(month.trim())
    val parsedAmount = amountText.toLongOrNull() ?: 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ac.cardContainer,
        titleContentColor = ac.textPrimary,
        textContentColor = ac.textPrimary,
        title = {
            Text(
                if (existingPayment != null) "Edit Iuran • ${resident.name}" else "Catat Iuran • ${resident.name}"
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Jenis Iuran",
                    style = MaterialTheme.typography.labelMedium,
                    color = ac.textSecondary,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("iuran" to "Iuran Pokok", "hidmat" to "Hidmat").forEach { (key, label) ->
                        val active = type == key
                        Surface(
                            color = if (active) Cobalt600 else ac.cardElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (active) Cobalt600 else ac.borderSubtle),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    type = key
                                    if (existingPayment == null) {
                                        amountText = (if (key == "hidmat") settings.hidmatAmount else settings.iuranAmount).toString()
                                    }
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) Color.White else ac.textPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Status Pembayaran",
                    style = MaterialTheme.typography.labelMedium,
                    color = ac.textSecondary,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "paid" to "Lunas",
                        "pending" to "Pending",
                        "unpaid" to "Belum"
                    ).forEach { (st, label) ->
                        val active = status == st
                        Surface(
                            color = when {
                                active && st == "paid" -> Emerald600
                                active && st == "pending" -> Navy800
                                active -> Rose600
                                else -> ac.cardElevated
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (active) Color.Transparent else ac.borderSubtle),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { status = st }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) Color.White else ac.textPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = month,
                    onValueChange = { month = it },
                    label = { Text("Periode (YYYY-MM)") },
                    placeholder = { Text(defaultMonth) },
                    isError = month.isNotBlank() && !monthValid,
                    singleLine = true,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("payment_correction_month_input")
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { c -> c.isDigit() } },
                    label = { Text("Nominal (Rp)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("payment_correction_amount_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Koreksi Admin Utama", "Transfer DANA", "DANA QRIS", "Tunai / Admin").forEach { preset ->
                        val sel = method == preset
                        Surface(
                            color = if (sel) ac.brandSurface else ac.subtleContainer,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, if (sel) ac.brandBorder else ac.borderSubtle),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .clickable { method = preset }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = preset,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (sel) ac.brandText else ac.textSecondary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = method,
                    onValueChange = { method = it },
                    label = { Text("Metode Pembayaran") },
                    singleLine = true,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = dateLabel,
                    onValueChange = { dateLabel = it },
                    label = { Text("Tanggal Pembayaran") },
                    singleLine = true,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Catatan / Alasan Koreksi") },
                    placeholder = { Text("Contoh: Salah input nominal / sudah bayar tunai") },
                    minLines = 2,
                    colors = adaptiveFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("payment_correction_note_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        month.trim(),
                        type,
                        parsedAmount,
                        status,
                        method.trim().ifBlank { "Koreksi Admin Utama" },
                        dateLabel.trim().ifBlank { todayLabel },
                        note.trim()
                    )
                },
                enabled = !isMutating && monthValid && parsedAmount > 0L,
                colors = ButtonDefaults.buttonColors(containerColor = Navy800, contentColor = Color.White),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_payment_correction_button")
            ) {
                Text("Simpan Perubahan")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Batal", color = ac.textSecondary)
            }
        }
    )
}
