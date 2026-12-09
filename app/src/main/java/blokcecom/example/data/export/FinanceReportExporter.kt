package com.example.data.export

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.data.model.AnnualIuranSummary
import com.example.data.model.BudgetPlan
import com.example.data.model.DuesStatus
import com.example.data.model.FinanceEntry
import com.example.data.model.FinanceSummary
import com.example.data.model.GlobalKasSummary
import com.example.data.model.MonthlyKasPoint
import com.example.data.model.Payment
import com.example.data.model.Resident
import com.example.data.model.SystemSettings
import com.example.data.model.formatRupiah
import com.example.data.model.monthLabel
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FinanceReportExporter {

    private fun csvEscape(raw: String): String = "\"" + raw.replace("\"", "\"\"") + "\""

    fun buildFinancialSummaryCsv(
        selectedMonth: String,
        blokName: String,
        summary: FinanceSummary,
        kasTimeline: List<MonthlyKasPoint>,
        entries: List<FinanceEntry>,
        budgetPlans: List<BudgetPlan>,
        adminName: String
    ): String {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        val periodLabel = monthLabel(selectedMonth)
        val generatedAt = SimpleDateFormat("dd MMM yyyy HH:mm", Locale("id", "ID")).format(Date())

        sb.appendLine(csvEscape("LAPORAN RINGKASAN KEUANGAN & KAS $blokName"))
        sb.appendLine("Periode Laporan,${csvEscape(periodLabel)}")
        sb.appendLine("Dicetak Oleh,${csvEscape(adminName.ifBlank { "Admin Utama" })}")
        sb.appendLine("Waktu Ekspor,${csvEscape(generatedAt)}")
        sb.appendLine()

        sb.appendLine("Metrik Ringkasan Kas,Nilai (IDR)")
        sb.appendLine("Saldo Kas Blok Saat Ini,${summary.currentKasBalance}")
        sb.appendLine("Saldo Awal Kas Blok (All Time),${summary.totalKasBlokInitial}")
        sb.appendLine("Total Iuran & Hidmat Lunas (All Time),${summary.totalIuranPaidAllTime}")
        sb.appendLine("Total Kas Masuk Manual (All Time),${summary.totalManualMasuk}")
        sb.appendLine("Total Kas Keluar (All Time),${summary.totalKeluar}")
        sb.appendLine("Pemasukan Bulan $periodLabel,${summary.monthMasukTotal}")
        sb.appendLine("Pengeluaran Bulan $periodLabel,${summary.monthKeluarTotal}")
        sb.appendLine("Total Rencana Anggaran (RAB),${summary.totalPlannedBudget}")
        sb.appendLine("Total Realisasi Anggaran (RAB),${summary.totalRealizedBudget}")
        sb.appendLine()

        sb.appendLine("Tren Saldo Kas 6 Bulan,Periode,Kas Awal,Masuk,Keluar,Delta Bersih,Saldo Akhir")
        kasTimeline.forEach { pt ->
            sb.appendLine(
                listOf(
                    csvEscape(pt.shortLabel),
                    csvEscape(pt.fullLabel),
                    pt.kasInitialAmount.toString(),
                    pt.masukAmount.toString(),
                    pt.keluarAmount.toString(),
                    pt.netDelta.toString(),
                    pt.runningBalance.toString()
                ).joinToString(",")
            )
        }
        sb.appendLine()

        sb.appendLine("Catatan Mutasi Keuangan (${entries.size})")
        sb.appendLine("Tanggal,Periode,Jenis,Kategori,Judul,Nominal,Catatan,Dicatat Oleh")
        entries.forEach { entry ->
            val kindLabel = when (entry.kind) {
                "keluar" -> "Kas Keluar"
                "kas_blok" -> "Kas Blok"
                else -> "Kas Masuk"
            }
            sb.appendLine(
                listOf(
                    csvEscape(entry.dateLabel.ifBlank { "-" }),
                    csvEscape(monthLabel(entry.month)),
                    csvEscape(kindLabel),
                    csvEscape(entry.category),
                    csvEscape(entry.title),
                    entry.amount.toString(),
                    csvEscape(entry.note),
                    csvEscape(entry.createdByName)
                ).joinToString(",")
            )
        }
        sb.appendLine()

        sb.appendLine("Rencana Anggaran / RAB (${budgetPlans.size})")
        sb.appendLine("Periode,Program,Kategori,Target Anggaran,Realisasi,Progres %,Status,Catatan")
        budgetPlans.forEach { plan ->
            val statusText = when (plan.status) {
                "completed" -> "Selesai"
                "in_progress" -> "Berjalan"
                else -> "Direncanakan"
            }
            sb.appendLine(
                listOf(
                    csvEscape(monthLabel(plan.month)),
                    csvEscape(plan.title),
                    csvEscape(plan.category),
                    plan.plannedAmount.toString(),
                    plan.realizedAmount.toString(),
                    "${plan.progressPercent}%",
                    csvEscape(statusText),
                    csvEscape(plan.note)
                ).joinToString(",")
            )
        }

        return sb.toString()
    }

    fun writeFinancialSummaryPdf(
        outputStream: OutputStream,
        selectedMonth: String,
        blokName: String,
        summary: FinanceSummary,
        kasTimeline: List<MonthlyKasPoint>,
        entries: List<FinanceEntry>,
        budgetPlans: List<BudgetPlan>,
        adminName: String
    ) {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 36f
        val contentWidth = pageWidth - margin * 2f

        val doc = PdfDocument()
        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var y = margin

        val headerBgPaint = Paint().apply { color = Color.rgb(6, 78, 59) }
        val cardBgPaint = Paint().apply { color = Color.rgb(241, 245, 249) }
        val borderPaint = Paint().apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(209, 250, 229)
            textSize = 9.5f
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 9f
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 9.5f
        }
        val boldBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val emeraldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rosePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(225, 29, 72)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val generatedAt = SimpleDateFormat("dd MMM yyyy HH:mm", Locale("id", "ID")).format(Date())
        val periodLabel = monthLabel(selectedMonth)

        fun drawFooter() {
            canvas.drawLine(margin, pageHeight - 36f, pageWidth - margin, pageHeight - 36f, borderPaint)
            canvas.drawText(
                "$blokName • Diekspor oleh ${adminName.ifBlank { "Admin Utama" }} • $generatedAt",
                margin,
                pageHeight - 20f,
                labelPaint
            )
            val pageStr = "Hal $pageNumber"
            canvas.drawText(
                pageStr,
                pageWidth - margin - labelPaint.measureText(pageStr),
                pageHeight - 20f,
                labelPaint
            )
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > pageHeight - 50f) {
                drawFooter()
                doc.finishPage(page)
                pageNumber++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                canvas = page.canvas
                y = margin
            }
        }

        // 1. Header Banner
        canvas.drawRoundRect(margin, y, pageWidth - margin, y + 66f, 12f, 12f, headerBgPaint)
        canvas.drawText("LAPORAN RINGKASAN KEUANGAN & KAS", margin + 14f, y + 26f, titlePaint)
        canvas.drawText(
            "$blokName • Periode $periodLabel",
            margin + 14f,
            y + 42f,
            subtitlePaint
        )
        canvas.drawText(
            "Saldo Kas Saat Ini: ${formatRupiah(summary.currentKasBalance)}",
            margin + 14f,
            y + 56f,
            subtitlePaint
        )
        y += 82f

        // 2. KPI Summary Box
        canvas.drawRoundRect(margin, y, pageWidth - margin, y + 92f, 10f, 10f, cardBgPaint)
        canvas.drawRoundRect(margin, y, pageWidth - margin, y + 92f, 10f, 10f, borderPaint)
        val col2X = margin + contentWidth * 0.52f
        canvas.drawText("Saldo Kas Awal (All Time):", margin + 12f, y + 20f, labelPaint)
        canvas.drawText(formatRupiah(summary.totalKasBlokInitial), margin + 12f, y + 33f, boldBodyPaint)
        canvas.drawText("Masuk Bulan Ini (Manual + Iuran):", col2X, y + 20f, labelPaint)
        canvas.drawText(formatRupiah(summary.monthMasukTotal), col2X, y + 33f, emeraldPaint)

        canvas.drawText("Iuran & Hidmat Lunas (All Time):", margin + 12f, y + 52f, labelPaint)
        canvas.drawText(formatRupiah(summary.totalIuranPaidAllTime), margin + 12f, y + 65f, emeraldPaint)
        canvas.drawText("Keluar Bulan Ini:", col2X, y + 52f, labelPaint)
        canvas.drawText(formatRupiah(summary.monthKeluarTotal), col2X, y + 65f, rosePaint)

        canvas.drawText(
            "RAB: Realisasi ${formatRupiah(summary.totalRealizedBudget)} dari Target ${formatRupiah(summary.totalPlannedBudget)}",
            margin + 12f,
            y + 82f,
            boldBodyPaint
        )
        y += 108f

        // 3. 6-Month Kas Timeline
        ensureSpace(40f + kasTimeline.size * 18f)
        canvas.drawText("Ringkasan Tren Saldo Kas (${kasTimeline.size} Bulan)", margin, y, sectionPaint)
        y += 14f
        canvas.drawRect(margin, y, pageWidth - margin, y + 18f, cardBgPaint)
        canvas.drawText("Bulan", margin + 6f, y + 13f, boldBodyPaint)
        canvas.drawText("Masuk", margin + 125f, y + 13f, boldBodyPaint)
        canvas.drawText("Keluar", margin + 235f, y + 13f, boldBodyPaint)
        canvas.drawText("Delta", margin + 335f, y + 13f, boldBodyPaint)
        canvas.drawText("Saldo Akhir", margin + 430f, y + 13f, boldBodyPaint)
        y += 22f

        kasTimeline.forEach { pt ->
            ensureSpace(20f)
            canvas.drawText(pt.fullLabel.take(18), margin + 6f, y + 11f, bodyPaint)
            canvas.drawText(formatRupiah(pt.masukAmount), margin + 125f, y + 11f, emeraldPaint)
            canvas.drawText(formatRupiah(pt.keluarAmount), margin + 235f, y + 11f, rosePaint)
            val deltaPrefix = if (pt.netDelta >= 0) "+" else ""
            canvas.drawText("$deltaPrefix${formatRupiah(pt.netDelta)}", margin + 335f, y + 11f, bodyPaint)
            canvas.drawText(formatRupiah(pt.runningBalance), margin + 430f, y + 11f, boldBodyPaint)
            y += 16f
        }
        y += 14f

        // 4. Mutasi Keuangan Table
        ensureSpace(42f)
        canvas.drawText("Catatan Mutasi Keuangan (${entries.size})", margin, y, sectionPaint)
        y += 14f
        if (entries.isEmpty()) {
            canvas.drawText("Belum ada mutasi keuangan tercatat.", margin, y + 12f, labelPaint)
            y += 24f
        } else {
            canvas.drawRect(margin, y, pageWidth - margin, y + 18f, cardBgPaint)
            canvas.drawText("Tanggal", margin + 6f, y + 13f, boldBodyPaint)
            canvas.drawText("Jenis", margin + 88f, y + 13f, boldBodyPaint)
            canvas.drawText("Kategori", margin + 150f, y + 13f, boldBodyPaint)
            canvas.drawText("Judul", margin + 235f, y + 13f, boldBodyPaint)
            canvas.drawText("Nominal", margin + 425f, y + 13f, boldBodyPaint)
            y += 22f

            entries.forEach { entry ->
                ensureSpace(20f)
                val kindLabel = when (entry.kind) {
                    "keluar" -> "KELUAR"
                    "kas_blok" -> "KAS BLOK"
                    else -> "MASUK"
                }
                val amountPaint = if (entry.kind == "keluar") rosePaint else emeraldPaint
                val amountStr = (if (entry.kind == "keluar") "- " else "+ ") + formatRupiah(entry.amount)
                canvas.drawText(entry.dateLabel.ifBlank { entry.month }.take(13), margin + 6f, y + 11f, bodyPaint)
                canvas.drawText(kindLabel, margin + 88f, y + 11f, boldBodyPaint)
                canvas.drawText(entry.category.take(14), margin + 150f, y + 11f, bodyPaint)
                canvas.drawText(entry.title.take(30), margin + 235f, y + 11f, bodyPaint)
                canvas.drawText(amountStr, margin + 425f, y + 11f, amountPaint)
                y += 17f
            }
        }
        y += 14f

        // 5. Budget Plans Table
        ensureSpace(42f)
        canvas.drawText("Rencana Anggaran / RAB (${budgetPlans.size})", margin, y, sectionPaint)
        y += 14f
        if (budgetPlans.isEmpty()) {
            canvas.drawText("Belum ada rencana anggaran tercatat.", margin, y + 12f, labelPaint)
            y += 24f
        } else {
            canvas.drawRect(margin, y, pageWidth - margin, y + 18f, cardBgPaint)
            canvas.drawText("Program", margin + 6f, y + 13f, boldBodyPaint)
            canvas.drawText("Kategori", margin + 180f, y + 13f, boldBodyPaint)
            canvas.drawText("Target", margin + 275f, y + 13f, boldBodyPaint)
            canvas.drawText("Realisasi", margin + 375f, y + 13f, boldBodyPaint)
            canvas.drawText("Progres", margin + 468f, y + 13f, boldBodyPaint)
            y += 22f

            budgetPlans.forEach { plan ->
                ensureSpace(20f)
                canvas.drawText(plan.title.take(28), margin + 6f, y + 11f, bodyPaint)
                canvas.drawText(plan.category.take(15), margin + 180f, y + 11f, bodyPaint)
                canvas.drawText(formatRupiah(plan.plannedAmount), margin + 275f, y + 11f, bodyPaint)
                canvas.drawText(formatRupiah(plan.realizedAmount), margin + 375f, y + 11f, emeraldPaint)
                canvas.drawText("${plan.progressPercent}%", margin + 468f, y + 11f, boldBodyPaint)
                y += 17f
            }
        }

        drawFooter()
        doc.finishPage(page)
        try {
            doc.writeTo(outputStream)
        } finally {
            doc.close()
        }
    }

    fun writePaymentReceiptPdf(
        outputStream: OutputStream,
        payment: Payment,
        resident: Resident,
        settings: SystemSettings
    ) {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 40f

        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create())
        val canvas = page.canvas

        val headerBgPaint = Paint().apply { color = Color.rgb(6, 78, 59) }
        val cardBgPaint = Paint().apply { color = Color.rgb(248, 250, 252) }
        val badgeBgPaint = Paint().apply { color = Color.rgb(209, 250, 229) }
        val borderPaint = Paint().apply {
            color = Color.rgb(203, 213, 225)
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(209, 250, 229)
            textSize = 10f
        }
        val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 10f
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val generatedAt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date())
        val periodLabel = monthLabel(payment.month)
        val typeLabel = if (payment.type == "hidmat") "Iuran Hidmat" else "Iuran Kas Blok"
        val receiptRef = payment.id.ifBlank { "${resident.id}_${payment.month}_${payment.type}" }

        var y = margin
        canvas.drawRoundRect(margin, y, pageWidth - margin, y + 76f, 14f, 14f, headerBgPaint)
        canvas.drawText("KUITANSI PEMBAYARAN LUNAS", margin + 18f, y + 30f, titlePaint)
        canvas.drawText(
            "${settings.blokName.ifBlank { "Blok CE PSA" }} • ${settings.subtitle.ifBlank { "Paguyuban Warga" }}",
            margin + 18f,
            y + 48f,
            subtitlePaint
        )
        canvas.drawText("No. Referensi: $receiptRef", margin + 18f, y + 64f, subtitlePaint)
        y += 94f

        canvas.drawRoundRect(margin, y, margin + 190f, y + 28f, 14f, 14f, badgeBgPaint)
        canvas.drawText("TERVERIFIKASI LUNAS", margin + 14f, y + 18f, stampPaint)
        y += 44f

        val cardTop = y
        val cardBottom = y + 240f
        canvas.drawRoundRect(margin, cardTop, pageWidth - margin, cardBottom, 12f, 12f, cardBgPaint)
        canvas.drawRoundRect(margin, cardTop, pageWidth - margin, cardBottom, 12f, 12f, borderPaint)

        val colLabelX = margin + 18f
        val colValueX = margin + 185f
        var rowY = cardTop + 30f

        fun drawRow(label: String, value: String) {
            canvas.drawText(label, colLabelX, rowY, labelPaint)
            canvas.drawText(value.take(48), colValueX, rowY, valuePaint)
            rowY += 28f
        }

        drawRow("Nama Warga", resident.name.ifBlank { "-" })
        drawRow("Nomor Rumah", resident.house.ifBlank { "-" })
        drawRow("Periode Tagihan", periodLabel)
        drawRow("Jenis Pembayaran", typeLabel)
        drawRow("Metode Bayar", payment.method.ifBlank { "Transfer DANA" })
        drawRow("Tanggal Tercatat", payment.dateLabel.ifBlank { generatedAt })
        drawRow("Penerima Resmi", "${settings.danaAccountName} (${settings.danaNumber})")

        y = cardBottom + 20f
        canvas.drawRoundRect(margin, y, pageWidth - margin, y + 72f, 12f, 12f, badgeBgPaint)
        canvas.drawText("NOMINAL PEMBAYARAN", margin + 18f, y + 24f, labelPaint)
        canvas.drawText(formatRupiah(payment.amount), margin + 18f, y + 50f, amountPaint)
        y += 90f

        if (payment.note.isNotBlank()) {
            canvas.drawText("Catatan Transaksi:", margin, y, labelPaint)
            canvas.drawText(payment.note.take(80), margin, y + 16f, valuePaint)
            y += 38f
        }

        canvas.drawLine(margin, pageHeight - 54f, pageWidth - margin, pageHeight - 54f, borderPaint)
        canvas.drawText(
            "Dokumen kuitansi digital sah diterbitkan oleh ${settings.blokName} • Dicetak $generatedAt",
            margin,
            pageHeight - 34f,
            labelPaint
        )

        doc.finishPage(page)
        try {
            doc.writeTo(outputStream)
        } finally {
            doc.close()
        }
    }

    fun buildFullSystemBackupJson(
        selectedMonth: String,
        settings: SystemSettings,
        globalKasSummary: GlobalKasSummary,
        residents: List<Resident>,
        payments: List<Payment>,
        financeEntries: List<FinanceEntry>,
        budgetPlans: List<BudgetPlan>,
        exportedBy: String
    ): String {
        val root = JSONObject()
        val exportedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date())
        root.put("schemaVersion", 1)
        root.put("exportedAt", exportedAt)
        root.put("exportedBy", exportedBy.ifBlank { "Admin Utama" })
        root.put("selectedMonth", selectedMonth)

        val settingsJson = JSONObject().apply {
            put("blokName", settings.blokName)
            put("subtitle", settings.subtitle)
            put("danaNumber", settings.danaNumber)
            put("danaAccountName", settings.danaAccountName)
            put("hasCustomQris", settings.customQrisData.isNotBlank())
            put("iuranAmount", settings.iuranAmount)
            put("hidmatAmount", settings.hidmatAmount)
            put("tariffEffectiveMonth", settings.tariffEffectiveMonth)
            put("previousIuranAmount", settings.previousIuranAmount)
            put("previousHidmatAmount", settings.previousHidmatAmount)
            put("reminderEnabled", settings.reminderEnabled)
            put("reminderTitle", settings.reminderTitle)
            put("reminderMessage", settings.reminderMessage)
            put("kasSystemTitle", settings.kasSystemTitle)
            put("kasSystemNote", settings.kasSystemNote)
            put("deadlineReminderEnabled", settings.deadlineReminderEnabled)
            put("deadlineReminderDay", settings.deadlineReminderDay)
        }
        root.put("systemSettings", settingsJson)

        val paidByMonthJson = JSONObject()
        globalKasSummary.paidByMonth.forEach { (month, total) ->
            paidByMonthJson.put(month, total)
        }
        root.put(
            "globalKasSummary",
            JSONObject().apply {
                put("allTimePaidIuran", globalKasSummary.allTimePaidIuran)
                put("allTimePaidHidmat", globalKasSummary.allTimePaidHidmat)
                put("allTimePaidTotal", globalKasSummary.effectiveAllTimePaidTotal)
                put("updatedByName", globalKasSummary.updatedByName)
                put("paidByMonth", paidByMonthJson)
            }
        )

        val residentsArray = JSONArray()
        residents.forEach { r ->
            residentsArray.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("username", r.username)
                    put("name", r.name)
                    put("house", r.house)
                    put("phone", r.phone)
                    put("email", r.email)
                    put("role", r.role)
                    put("roleLabel", r.roleLabel)
                    put("hidmatEnabled", r.hidmatEnabled)
                }
            )
        }
        root.put("residents", residentsArray)

        val paymentsArray = JSONArray()
        payments.forEach { p ->
            paymentsArray.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("userId", p.userId)
                    put("month", p.month)
                    put("type", p.type)
                    put("amount", p.amount)
                    put("status", p.status)
                    put("dateLabel", p.dateLabel)
                    put("method", p.method)
                    put("note", p.note)
                    put("hasReceiptImage", p.receiptImageUrl.isNotBlank())
                    put("receiptOcrText", p.receiptOcrText)
                }
            )
        }
        root.put("payments", paymentsArray)

        val entriesArray = JSONArray()
        financeEntries.forEach { e ->
            entriesArray.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("kind", e.kind)
                    put("title", e.title)
                    put("category", e.category)
                    put("amount", e.amount)
                    put("month", e.month)
                    put("dateLabel", e.dateLabel)
                    put("note", e.note)
                    put("createdByName", e.createdByName)
                }
            )
        }
        root.put("financeEntries", entriesArray)

        val budgetsArray = JSONArray()
        budgetPlans.forEach { b ->
            budgetsArray.put(
                JSONObject().apply {
                    put("id", b.id)
                    put("title", b.title)
                    put("category", b.category)
                    put("month", b.month)
                    put("plannedAmount", b.plannedAmount)
                    put("realizedAmount", b.realizedAmount)
                    put("status", b.status)
                    put("note", b.note)
                    put("updatedByName", b.updatedByName)
                }
            )
        }
        root.put("budgetPlans", budgetsArray)

        return root.toString(2)
    }

    fun buildAnnualIuranShareText(
        resident: Resident,
        summary: AnnualIuranSummary,
        blokName: String
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Rekap Iuran Tahunan ${summary.year} • ${blokName.ifBlank { "Blok CE PSA" }}")
        sb.appendLine("Warga: ${resident.name} (${resident.house})")
        sb.appendLine("Progres: ${summary.paidMonths}/${summary.totalMonths} bulan (${summary.percent}%)")
        sb.appendLine("Sudah Dibayar: ${formatRupiah(summary.totalPaidAmount)}")
        sb.appendLine("Target Tahunan: ${formatRupiah(summary.totalExpectedAmount)}")
        sb.appendLine()
        val slotStr = summary.monthSlots.joinToString(" | ") { slot ->
            val icon = when (slot.status) {
                DuesStatus.PAID -> "Lunas"
                DuesStatus.PENDING -> "Pending"
                else -> "Belum"
            }
            "${slot.shortLabel}: $icon"
        }
        sb.appendLine(slotStr)
        return sb.toString().trim()
    }
}
