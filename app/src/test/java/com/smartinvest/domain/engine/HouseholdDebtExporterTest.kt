package com.smartinvest.domain.engine

import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseScope
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.model.MonthlyExpenseItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class HouseholdDebtExporterTest {

    private val month = YearMonth.of(2025, 5)
    private val me = HouseholdMember(1, "Vos", true, "#22C55E", true)
    private val mom = HouseholdMember(2, "Mamá", false, "#A78BFA", true)

    private fun expense(
        id: Long,
        payer: Long,
        cents: Long,
        description: String,
        scope: ExpenseScope = ExpenseScope.SHARED,
    ) = MonthlyExpenseItem(
        expenseId = id,
        installmentId = null,
        description = description,
        totalCents = cents,
        monthlyCents = cents,
        date = LocalDate.of(2025, 5, 10),
        categoryId = 1,
        paidByMemberId = payer,
        paymentMethod = ExpensePaymentMethod.CASH,
        paidFromFund = false,
        installmentNumber = null,
        installmentCount = null,
        installmentPaid = null,
        creditCardId = null,
        scope = scope,
    )

    @Test
    fun `share text includes transfer, contributions and shared expenses`() {
        val expenses = listOf(
            expense(1, me.id, 60_000_00, "Supermercado"),
            expense(2, mom.id, 20_000_00, "Verdulería"),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 0)

        val text = HouseholdDebtExporter.shareText(summary, expenses, listOf(me, mom))

        assertTrue(text.contains("Deuda acumulada del hogar"))
        assertTrue(text.contains("Objetivo igualitario"))
        assertTrue(text.contains("Aportes netos acumulados por integrante"))
        assertTrue(text.contains("Mamá → Vos"))
        assertTrue(text.contains("Supermercado"))
        assertTrue(text.contains("Verdulería"))
        assertTrue(text.contains("pagó Vos"))
        assertTrue(text.contains("pagó Mamá"))
    }

    @Test
    fun `personal expenses are listed outside the shared split`() {
        val expenses = listOf(
            expense(1, me.id, 60_000_00, "Supermercado"),
            expense(2, me.id, 20_000_00, "Regalo", ExpenseScope.OWN),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 0)

        val text = HouseholdDebtExporter.shareText(summary, expenses, listOf(me, mom))

        assertTrue(text.contains("Gastos personales (no se reparten)"))
        assertTrue(text.contains("Propios"))
        assertFalse(text.contains("· Regalo ·"))
    }

    @Test
    fun `shared expense detail is labeled with the selected month`() {
        val expenses = listOf(expense(1, me.id, 60_000_00, "Supermercado"))
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 0)

        val text = HouseholdDebtExporter.shareText(
            summary = summary,
            expenses = expenses,
            members = listOf(me, mom),
            detailMonth = month,
        )

        assertTrue(text.contains("Gastos compartidos de Mayo 2025 (1)"))
    }

    @Test
    fun `balanced month reports no pending transfers`() {
        val expenses = listOf(
            expense(1, me.id, 25_000_00, "Luz"),
            expense(2, mom.id, 25_000_00, "Agua"),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 0)

        val text = HouseholdDebtExporter.shareText(summary, expenses, listOf(me, mom))

        assertTrue(text.contains("Sin transferencias pendientes."))
        assertTrue(text.contains("Luz"))
        assertTrue(text.contains("Agua"))
    }
}
