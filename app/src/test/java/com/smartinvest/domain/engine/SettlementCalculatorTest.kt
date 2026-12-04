package com.smartinvest.domain.engine

import com.smartinvest.domain.model.ExpensePaymentMethod
import com.smartinvest.domain.model.ExpenseScope
import com.smartinvest.domain.model.FundMovement
import com.smartinvest.domain.model.FundMovementType
import com.smartinvest.domain.model.HouseholdMember
import com.smartinvest.domain.model.MonthlyExpenseItem
import com.smartinvest.domain.model.RegisteredSettlement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class SettlementCalculatorTest {

    private val month = YearMonth.of(2025, 5)
    private val me = HouseholdMember(1, "Vos", true, "#22C55E", true)
    private val mom = HouseholdMember(2, "Mamá", false, "#A78BFA", true)

    private fun expense(
        id: Long,
        payer: Long,
        cents: Long,
        method: ExpensePaymentMethod = ExpensePaymentMethod.CASH,
        installment: Boolean = false,
        pendingClose: Boolean = false,
    ) = MonthlyExpenseItem(
        expenseId = id,
        installmentId = if (installment) id * 10 else null,
        description = "gasto $id",
        totalCents = cents,
        monthlyCents = cents,
        date = LocalDate.of(2025, 5, 10),
        categoryId = 1,
        paidByMemberId = payer,
        paymentMethod = method,
        paidFromFund = method == ExpensePaymentMethod.COMMON_FUND,
        installmentNumber = if (installment) 1 else null,
        installmentCount = if (installment) 6 else null,
        installmentPaid = null,
        creditCardId = if (installment) 1 else null,
        cardClosingDate = if (pendingClose) LocalDate.of(2025, 5, 25) else null,
        pendingClose = pendingClose,
    )

    @Test
    fun `equal split asks the lower contributor to transfer the difference`() {
        val expenses = listOf(
            expense(1, me.id, 60_000_00),
            expense(2, mom.id, 20_000_00),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 0)

        assertEquals(80_000_00L, summary.totalNetContributionsCents)
        assertEquals(40_000_00L, summary.fairShareCents)
        assertEquals(1, summary.transfers.size)
        val transfer = summary.transfers.first()
        assertEquals(mom.id, transfer.fromMemberId)
        assertEquals(me.id, transfer.toMemberId)
        assertEquals(20_000_00L, transfer.amountCents)
    }

    @Test
    fun `fund covered expenses are not attributed to a member`() {
        val expenses = listOf(
            expense(1, me.id, 30_000_00),
            expense(2, me.id, 50_000_00, ExpensePaymentMethod.COMMON_FUND),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 500_000_00)

        assertEquals(30_000_00L, summary.directSpendCents)
        assertEquals(50_000_00L, summary.fundSpendCents)
        assertEquals(30_000_00L, summary.totalNetContributionsCents)
        assertEquals(15_000_00L, summary.transfers.first().amountCents)
    }

    @Test
    fun `withdrawals reduce the withdrawing member contribution`() {
        val movements = listOf(
            FundMovement(1, FundMovementType.CONTRIBUTION, 40_000_00, LocalDate.of(2025, 5, 3), month, me.id, "aporte", null),
            FundMovement(2, FundMovementType.WITHDRAWAL, 10_000_00, LocalDate.of(2025, 5, 9), month, me.id, "retiro", null),
            FundMovement(3, FundMovementType.CONTRIBUTION, 20_000_00, LocalDate.of(2025, 5, 4), month, mom.id, "aporte", null),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), emptyList(), movements, 100_000_00)

        val mine = summary.members.first { it.memberId == me.id }
        val hers = summary.members.first { it.memberId == mom.id }
        assertEquals(30_000_00L, mine.netContributionCents)
        assertEquals(20_000_00L, hers.netContributionCents)
        assertEquals(5_000_00L, summary.transfers.first().amountCents)
    }

    @Test
    fun `negative total keeps every cent assigned`() {
        val movements = listOf(
            FundMovement(1, FundMovementType.WITHDRAWAL, 7, LocalDate.of(2025, 5, 9), month, mom.id, "retiro", null),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), emptyList(), movements, 0)

        assertEquals(-7L, summary.totalNetContributionsCents)
        assertEquals(-4L, summary.fairShareCents)
        assertEquals(-7L, summary.members.sumOf { it.targetCents })
        assertEquals(1, summary.transfers.size)
        val transfer = summary.transfers.first()
        assertEquals(mom.id, transfer.fromMemberId)
        assertEquals(me.id, transfer.toMemberId)
        assertEquals(3L, transfer.amountCents)
    }

    @Test
    fun `balanced month has no transfers`() {
        val expenses = listOf(
            expense(1, me.id, 25_000_00),
            expense(2, mom.id, 25_000_00),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 0)
        assertTrue(summary.isBalanced)
        assertTrue(summary.transfers.isEmpty())
        assertFalse(summary.isMonthClosed)
    }

    @Test
    fun `manual settlement closes the month and records date and amount`() {
        val expenses = listOf(
            expense(1, me.id, 60_000_00),
            expense(2, mom.id, 20_000_00),
        )
        val paidDate = LocalDate.of(2025, 6, 3)
        val registered = listOf(
            RegisteredSettlement(
                id = 99,
                month = month,
                fromMemberId = mom.id,
                fromName = mom.name,
                toMemberId = me.id,
                toName = me.name,
                amountCents = 20_000_00L,
                date = paidDate,
                note = "Transferencia MP",
                createdAt = 1_000L,
            ),
        )
        val summary = SettlementCalculator.calculate(
            month = month,
            members = listOf(me, mom),
            expenses = expenses,
            fundMovements = emptyList(),
            fundBalanceCents = 0,
            settlements = registered,
        )

        assertTrue(summary.isMonthClosed)
        assertEquals(20_000_00L, summary.registeredSettlementCents)
        assertEquals(paidDate, summary.settlementDate)
        assertTrue(summary.isBalanced)
        assertTrue(summary.transfers.isEmpty())
        assertEquals(0L, summary.members.sumOf { it.differenceCents })
        assertEquals(20_000_00L, summary.members.first { it.memberId == mom.id }.settledAdjustmentCents)
        assertEquals(-20_000_00L, summary.members.first { it.memberId == me.id }.settledAdjustmentCents)
    }

    @Test
    fun `partial settlement leaves only the pending difference`() {
        val expenses = listOf(
            expense(1, me.id, 60_000_00),
            expense(2, mom.id, 20_000_00),
        )
        val registered = listOf(
            RegisteredSettlement(
                id = 100,
                month = month,
                fromMemberId = mom.id,
                fromName = mom.name,
                toMemberId = me.id,
                toName = me.name,
                amountCents = 5_000_00L,
                date = LocalDate.of(2025, 5, 20),
                note = "Pago parcial",
                createdAt = 2_000L,
            ),
        )
        val summary = SettlementCalculator.calculate(
            month = month,
            members = listOf(me, mom),
            expenses = expenses,
            fundMovements = emptyList(),
            fundBalanceCents = 0,
            settlements = registered,
        )

        assertEquals(1, summary.transfers.size)
        assertEquals(15_000_00L, summary.transfers.first().amountCents)
        assertEquals(-15_000_00L, summary.members.first { it.memberId == mom.id }.differenceCents)
        assertEquals(15_000_00L, summary.members.first { it.memberId == me.id }.differenceCents)
    }

    @Test
    fun `multiple partial settlements accumulate and reduce remaining debt`() {
        val expenses = listOf(
            expense(1, me.id, 100_000_00),
            expense(2, mom.id, 20_000_00),
        )
        // Initial debt: Mom owes Me 40.000. She pays 15.000 and then 10.000 -> 15.000 left.
        val registered = listOf(
            RegisteredSettlement(
                id = 101,
                month = month,
                fromMemberId = mom.id,
                fromName = mom.name,
                toMemberId = me.id,
                toName = me.name,
                amountCents = 15_000_00L,
                date = LocalDate.of(2025, 5, 18),
                note = "Pago parcial 1",
                createdAt = 1_000L,
            ),
            RegisteredSettlement(
                id = 102,
                month = month,
                fromMemberId = mom.id,
                fromName = mom.name,
                toMemberId = me.id,
                toName = me.name,
                amountCents = 10_000_00L,
                date = LocalDate.of(2025, 5, 25),
                note = "Pago parcial 2",
                createdAt = 2_000L,
            ),
        )
        val summary = SettlementCalculator.calculate(
            month = month,
            members = listOf(me, mom),
            expenses = expenses,
            fundMovements = emptyList(),
            fundBalanceCents = 0,
            settlements = registered,
        )

        assertEquals(25_000_00L, summary.registeredSettlementCents)
        assertEquals(1, summary.transfers.size)
        assertEquals(15_000_00L, summary.transfers.first().amountCents)
        assertEquals(-15_000_00L, summary.members.first { it.memberId == mom.id }.differenceCents)
        assertEquals(15_000_00L, summary.members.first { it.memberId == me.id }.differenceCents)
    }

    @Test
    fun `credit installments pending card closing do not enter the month total`() {
        val expenses = listOf(
            expense(1, me.id, 60_000_00),
            expense(2, mom.id, 20_000_00),
            expense(3, mom.id, 90_000_00, ExpensePaymentMethod.CREDIT, installment = true, pendingClose = true),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 0)

        // The pending-close card row is visible but does not add to the total or the split.
        assertEquals(80_000_00L, summary.totalSpendCents)
        assertEquals(0L, summary.installmentSpendCents)
        assertEquals(0, summary.installmentCount)
        assertEquals(90_000_00L, summary.pendingCloseCents)
        assertEquals(1, summary.pendingCloseCount)
        assertEquals(40_000_00L, summary.fairShareCents)
        assertEquals(20_000_00L, summary.transfers.first().amountCents)
        assertTrue(summary.hasActivity)
    }

    @Test
    fun `card statement payment does not add to the month total`() {
        val expenses = listOf(
            expense(1, me.id, 60_000_00),
            expense(2, mom.id, 20_000_00),
            expense(3, me.id, 247_282_15, ExpensePaymentMethod.WALLET_FCI).copy(isStatementPayment = true),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 0)

        // Paying the statement settles installments that are already counted, so it is
        // visible in the month but never added to the total or the split.
        assertEquals(80_000_00L, summary.totalSpendCents)
        assertEquals(247_282_15L, summary.statementPaymentCents)
        assertEquals(1, summary.statementPaymentCount)
        assertEquals(40_000_00L, summary.fairShareCents)
        assertEquals(20_000_00L, summary.transfers.first().amountCents)
        assertTrue(summary.hasActivity)
    }

    @Test
    fun `cumulative balance includes every month and prior payments`() {
        val may = YearMonth.of(2025, 5)
        val june = YearMonth.of(2025, 6)
        val expenses = listOf(
            expense(1, me.id, 60_000_00).copy(date = LocalDate.of(2025, 5, 10)),
            expense(2, mom.id, 20_000_00).copy(date = LocalDate.of(2025, 5, 11)),
            expense(3, me.id, 40_000_00).copy(date = LocalDate.of(2025, 6, 10)),
        )
        // A payment registered in May must keep reducing the running balance in June.
        val registered = listOf(
            RegisteredSettlement(
                id = 103,
                month = may,
                fromMemberId = mom.id,
                fromName = mom.name,
                toMemberId = me.id,
                toName = me.name,
                amountCents = 15_000_00L,
                date = LocalDate.of(2025, 5, 20),
                note = "Pago de mayo",
                createdAt = 1_000L,
            ),
        )
        val cumulative = SettlementCalculator.calculateCumulative(
            members = listOf(me, mom),
            expenses = expenses,
            fundMovements = emptyList(),
            fundBalanceCents = 0,
            settlements = registered,
            month = june,
        )

        assertEquals(120_000_00L, cumulative.totalSpendCents)
        assertEquals(60_000_00L, cumulative.fairShareCents)
        assertEquals(1, cumulative.transfers.size)
        assertEquals(mom.id, cumulative.transfers.single().fromMemberId)
        assertEquals(25_000_00L, cumulative.transfers.single().amountCents)
    }

    @Test
    fun `changing a shared expense to own recalculates totals and debt`() {
        val shared = listOf(
            expense(1, me.id, 60_000_00),
            expense(2, mom.id, 20_000_00),
        )
        val before = SettlementCalculator.calculate(month, listOf(me, mom), shared, emptyList(), 0)
        assertEquals(80_000_00L, before.totalSpendCents)
        assertEquals(40_000_00L, before.fairShareCents)
        assertEquals(20_000_00L, before.transfers.single().amountCents)

        // The same expense is edited to "own": it leaves the shared split and the debt
        // must be recomputed from the remaining shared spend.
        val after = SettlementCalculator.calculate(
            month = month,
            members = listOf(me, mom),
            expenses = listOf(shared[0], shared[1].copy(scope = ExpenseScope.OWN)),
            fundMovements = emptyList(),
            fundBalanceCents = 0,
        )

        assertEquals(60_000_00L, after.totalSpendCents)
        assertEquals(20_000_00L, after.ownSpendCents)
        assertEquals(0L, after.otherSpendCents)
        assertEquals(30_000_00L, after.fairShareCents)
        assertEquals(1, after.transfers.size)
        assertEquals(mom.id, after.transfers.single().fromMemberId)
        assertEquals(me.id, after.transfers.single().toMemberId)
        assertEquals(30_000_00L, after.transfers.single().amountCents)
    }

    @Test
    fun `changing a shared expense to the other party removes it from the split`() {
        val shared = listOf(
            expense(1, me.id, 60_000_00),
            expense(2, me.id, 20_000_00),
        )
        val after = SettlementCalculator.calculate(
            month = month,
            members = listOf(me, mom),
            expenses = listOf(shared[0], shared[1].copy(scope = ExpenseScope.OTHER)),
            fundMovements = emptyList(),
            fundBalanceCents = 0,
        )

        assertEquals(60_000_00L, after.totalSpendCents)
        assertEquals(20_000_00L, after.otherSpendCents)
        assertEquals(0L, after.ownSpendCents)
        assertEquals(30_000_00L, after.fairShareCents)
        assertEquals(30_000_00L, after.transfers.single().amountCents)
    }

    @Test
    fun `own and other party expenses are tracked separately and never divided`() {
        val expenses = listOf(
            expense(1, me.id, 60_000_00),
            expense(2, mom.id, 20_000_00),
            expense(3, me.id, 35_000_00).copy(scope = ExpenseScope.OWN),
            expense(4, mom.id, 15_000_00, ExpensePaymentMethod.CASH).copy(scope = ExpenseScope.OTHER),
        )
        val summary = SettlementCalculator.calculate(month, listOf(me, mom), expenses, emptyList(), 0)

        assertEquals(80_000_00L, summary.totalSpendCents)
        assertEquals(35_000_00L, summary.ownSpendCents)
        assertEquals(15_000_00L, summary.otherSpendCents)
        assertEquals(40_000_00L, summary.fairShareCents)
        assertEquals(20_000_00L, summary.transfers.single().amountCents)
    }
}
