package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AUTO_BILL_METHOD
import com.example.data.model.DuesStatus
import com.example.data.model.Payment
import com.example.data.model.Resident
import com.example.data.model.SystemSettings
import com.example.data.model.computeAnnualIuranSummary
import com.example.notification.evaluateDuesDeadlineNotification
import com.example.worker.DuesDeadlineNotificationScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DuesDeadlineAndAnnualProgressTest {

    @Test
    fun computeAnnualIuranSummary_zeroPaidReturnsZeroPercentAndTwelveUnpaidSlots() {
        val settings = SystemSettings(iuranAmount = 50_000L, hidmatAmount = 25_000L)
        val resident = Resident(id = "u1", name = "Budi", house = "Blok CE-01", role = "member")

        val summary = computeAnnualIuranSummary(
            year = 2026,
            resident = resident,
            payments = emptyList(),
            settings = settings
        )

        assertEquals(2026, summary.year)
        assertEquals(0, summary.paidMonths)
        assertEquals(0, summary.pendingMonths)
        assertEquals(12, summary.unpaidMonths)
        assertEquals(0, summary.percent)
        assertEquals(0f, summary.progressFraction, 0.0001f)
        assertEquals(0L, summary.totalPaidAmount)
        assertEquals(600_000L, summary.totalExpectedAmount)
        assertEquals(12, summary.monthSlots.size)
        assertEquals("Jan", summary.monthSlots.first().shortLabel)
        assertEquals("Des", summary.monthSlots.last().shortLabel)
        assertTrue(summary.monthSlots.all { it.status == DuesStatus.UNPAID })
    }

    @Test
    fun computeAnnualIuranSummary_mixedStatusesComputesAccuratePercentageAndAmounts() {
        val settings = SystemSettings(iuranAmount = 50_000L, hidmatAmount = 25_000L)
        val resident = Resident(id = "u1", name = "Budi", house = "Blok CE-01", role = "member")

        val payments = listOf(
            Payment(id = "p1", userId = "u1", month = "2026-01", type = "iuran", amount = 50_000L, status = "paid"),
            Payment(id = "p2", userId = "u1", month = "2026-02", type = "iuran", amount = 50_000L, status = "paid"),
            Payment(id = "p3", userId = "u1", month = "2026-03", type = "iuran", amount = 50_000L, status = "paid"),
            Payment(id = "p4", userId = "u1", month = "2026-04", type = "iuran", amount = 50_000L, status = "paid"),
            // Hidmat payment must not increment iuran paid count
            Payment(id = "h1", userId = "u1", month = "2026-01", type = "hidmat", amount = 25_000L, status = "paid"),
            // Real pending payment from resident
            Payment(id = "p5", userId = "u1", month = "2026-05", type = "iuran", amount = 50_000L, status = "pending", method = "Transfer DANA"),
            // Auto-generated unpaid placeholder must remain UNPAID
            Payment(id = "p6", userId = "u1", month = "2026-06", type = "iuran", amount = 50_000L, status = "pending", method = AUTO_BILL_METHOD),
            // Next year payment must be excluded from 2026 summary
            Payment(id = "p_next", userId = "u1", month = "2027-01", type = "iuran", amount = 50_000L, status = "paid")
        )

        val summary = computeAnnualIuranSummary(
            year = 2026,
            resident = resident,
            payments = payments,
            settings = settings
        )

        assertEquals(4, summary.paidMonths)
        assertEquals(1, summary.pendingMonths)
        assertEquals(7, summary.unpaidMonths)
        assertEquals(33, summary.percent)
        assertEquals(4f / 12f, summary.progressFraction, 0.0001f)
        assertEquals(200_000L, summary.totalPaidAmount)
        assertEquals(600_000L, summary.totalExpectedAmount)
        assertEquals(DuesStatus.PAID, summary.monthSlots[0].status)
        assertEquals(DuesStatus.PAID, summary.monthSlots[3].status)
        assertEquals(DuesStatus.PENDING, summary.monthSlots[4].status)
        assertEquals(DuesStatus.UNPAID, summary.monthSlots[5].status)
    }

    @Test
    fun computeAnnualIuranSummary_allTwelveMonthsPaidReturnsHundredPercent() {
        val settings = SystemSettings(iuranAmount = 50_000L, hidmatAmount = 25_000L)
        val resident = Resident(id = "u1", name = "Budi", house = "Blok CE-01", role = "member")
        val fullYearPayments = (1..12).map { m ->
            Payment(
                id = "full_$m",
                userId = "u1",
                month = String.format("2026-%02d", m),
                type = "iuran",
                amount = 50_000L,
                status = "paid"
            )
        }

        val summary = computeAnnualIuranSummary(2026, resident, fullYearPayments, settings)
        assertEquals(12, summary.paidMonths)
        assertEquals(0, summary.pendingMonths)
        assertEquals(0, summary.unpaidMonths)
        assertEquals(100, summary.percent)
        assertEquals(1f, summary.progressFraction, 0.0001f)
        assertEquals(600_000L, summary.totalPaidAmount)
    }

    @Test
    fun evaluateDuesDeadlineNotification_handlesCountdownDueTodayOverduePaidAndAdmin() {
        val settings = SystemSettings(iuranAmount = 50_000L, hidmatAmount = 25_000L)
        val resident = Resident(
            id = "u1",
            name = "Budi",
            house = "Blok CE-05",
            role = "member",
            hidmatEnabled = true
        )
        val month = "2026-11"

        // H-5 before due date (day 5, due 10)
        val hMinus5 = evaluateDuesDeadlineNotification(
            resident = resident,
            monthPayments = emptyList(),
            currentMonth = month,
            dayOfMonth = 5,
            settings = settings,
            dueDayOfMonth = 10
        )
        assertNotNull(hMinus5)
        assertTrue(hMinus5!!.title.contains("H-5"))
        assertTrue(hMinus5.message.contains("Blok CE-05"))
        assertEquals(2, hMinus5.pendingCount)
        assertEquals(75_000L, hMinus5.pendingAmount)
        assertEquals("PAY", hMinus5.targetTabName)

        // Due today (day 10, due 10)
        val dueToday = evaluateDuesDeadlineNotification(
            resident = resident,
            monthPayments = emptyList(),
            currentMonth = month,
            dayOfMonth = 10,
            settings = settings,
            dueDayOfMonth = 10
        )
        assertNotNull(dueToday)
        assertTrue(dueToday!!.title.contains("Jatuh Tempo Hari Ini"))

        // Overdue by 4 days (day 14, due 10)
        val overdue = evaluateDuesDeadlineNotification(
            resident = resident,
            monthPayments = emptyList(),
            currentMonth = month,
            dayOfMonth = 14,
            settings = settings,
            dueDayOfMonth = 10
        )
        assertNotNull(overdue)
        assertTrue(overdue!!.title.contains("Melewati Jatuh Tempo (4 hari)"))

        // Partial payment (iuran paid, hidmat unpaid) -> reminds only hidmat 25_000
        val iuranPaid = listOf(
            Payment(id = "p1", userId = "u1", month = month, type = "iuran", amount = 50_000L, status = "paid")
        )
        val partial = evaluateDuesDeadlineNotification(
            resident = resident,
            monthPayments = iuranPaid,
            currentMonth = month,
            dayOfMonth = 8,
            settings = settings,
            dueDayOfMonth = 10
        )
        assertNotNull(partial)
        assertEquals(1, partial!!.pendingCount)
        assertEquals(25_000L, partial.pendingAmount)
        assertTrue(partial.message.contains("Hidmat"))

        // All paid -> null
        val allPaid = iuranPaid + Payment(
            id = "p2",
            userId = "u1",
            month = month,
            type = "hidmat",
            amount = 25_000L,
            status = "paid"
        )
        assertNull(
            evaluateDuesDeadlineNotification(resident, allPaid, month, 10, settings, 10)
        )

        // Admin role -> null
        val admin = resident.copy(role = "admin")
        assertNull(
            evaluateDuesDeadlineNotification(admin, emptyList(), month, 10, settings, 10)
        )
    }

    @Test
    fun duesDeadlineScheduler_persistsDueDayAndStatus() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        DuesDeadlineNotificationScheduler.setDueDayOfMonth(context, 15)
        assertEquals(15, DuesDeadlineNotificationScheduler.getDueDayOfMonth(context))

        // Clamping check
        DuesDeadlineNotificationScheduler.setDueDayOfMonth(context, 31)
        assertEquals(28, DuesDeadlineNotificationScheduler.getDueDayOfMonth(context))

        DuesDeadlineNotificationScheduler.recordCheckResult(
            context = context,
            period = "2026-11",
            outstandingCount = 2,
            checkedAtMillis = 999999L
        )
        val status = DuesDeadlineNotificationScheduler.getStatus(context)
        assertEquals("2026-11", status.lastNotifiedPeriod)
        assertEquals(2, status.lastOutstandingCount)
        assertEquals(999999L, status.lastCheckAtMillis)
    }
}
