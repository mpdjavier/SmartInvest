package com.smartinvest.domain.importer

import com.smartinvest.domain.engine.HoldingMovement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StatementDedupeTest {

    private val day = LocalDate.of(2026, 10, 5)

    @Test
    fun `matches expenses with the same or a contained description`() {
        assertTrue(
            StatementDedupe.matchesExpenseDescription(
                "Pago de servicios - EDET SA",
                "Pago de servicios - EDET SA",
            ),
        )
        assertTrue(
            StatementDedupe.matchesExpenseDescription(
                "Transferencia a Jose Daniel Acosta",
                "Transferencia enviada Jose Daniel Acosta",
            ),
        )
        assertTrue(
            StatementDedupe.matchesExpenseDescription(
                "Pago QR Carrefour",
                "Pago QR Carrefour Sucursal Centro",
            ),
        )
    }

    @Test
    fun `rejects unrelated descriptions`() {
        assertFalse(
            StatementDedupe.matchesExpenseDescription(
                "Transferencia a Jose Daniel Acosta",
                "Pago QR Farmacia Del Pueblo",
            ),
        )
        assertFalse(StatementDedupe.matchesExpenseDescription("", "Pago QR Carrefour"))
    }

    @Test
    fun `expense key uses date amount and normalized description`() {
        val expense = StatementExpense(
            date = day,
            description = "Pago de servicios - EDET SA",
            amountCents = 134_690_00L,
            source = StatementSource.GALICIA,
            categoryName = "Servicios",
        )
        assertEquals("2026-10-05|13469000|pago de servicios edet sa", StatementDedupe.expenseKey(expense))
    }

    @Test
    fun `matches movements by date direction and quantity`() {
        val existing = HoldingMovement(day, 100_000_00L, "COMPRA", "SPY", 52.0)
        val same = StatementAssetMovement(
            symbol = "SPY",
            speciesName = "SPY",
            date = day,
            signedAmountCents = 100_000_00L,
            operationCode = "COMPRA",
            quantity = 52.0,
            source = StatementSource.IEB,
        )
        assertTrue(StatementDedupe.matchesMovement(existing, same))
        assertFalse(StatementDedupe.matchesMovement(existing, same.copy(quantity = 13.0)))
        assertFalse(StatementDedupe.matchesMovement(existing, same.copy(signedAmountCents = -100_000_00L)))
        assertFalse(StatementDedupe.matchesMovement(existing, same.copy(date = day.plusDays(1))))
    }

    @Test
    fun `falls back to amount tolerance when quantity is missing`() {
        val existing = HoldingMovement(day, -5_018_437_02L, "LRSM", "ADCAP-BAL3", null)
        val close = StatementAssetMovement(
            symbol = "ADCAP-BAL3",
            speciesName = "ADCAP-BAL3",
            date = day,
            signedAmountCents = -5_018_437_02L - 10_000_00L,
            operationCode = "LRSM",
            quantity = null,
            source = StatementSource.ECO_VALORES,
        )
        assertTrue(StatementDedupe.matchesMovement(existing, close))
        assertFalse(StatementDedupe.matchesMovement(existing, close.copy(signedAmountCents = -4_000_000_00L)))
    }

    @Test
    fun `card expense key uses the comprobante and ignores the amount`() {
        val expense = StatementExpense(
            date = LocalDate.of(2026, 8, 19),
            description = "MOD*BRADEL DEL PUE",
            amountCents = 20_894_46L,
            source = StatementSource.CREDIT_CARD,
            categoryName = "Otros",
            cardName = "Mastercard Black",
            installments = 6,
            externalId = "08191",
        )
        assertEquals(
            "card|mastercard black|2026-08-19|mod bradel del pue|6|08191",
            StatementDedupe.expenseKey(expense),
        )
        assertEquals(
            StatementDedupe.expenseKey(expense),
            StatementDedupe.expenseKey(expense.copy(amountCents = 20_894_64L)),
        )
    }

    @Test
    fun `card tax lines without comprobante stay apart by amount`() {
        val first = StatementExpense(
            date = LocalDate.of(2026, 10, 29),
            description = "Impuesto de sellos - Visa Galicia",
            amountCents = 15_041_26L,
            source = StatementSource.CREDIT_CARD,
            categoryName = "Servicios",
            cardName = "Visa Galicia",
            installments = 1,
        )
        val second = first.copy(amountCents = 20_971_20L)
        assertTrue(StatementDedupe.expenseKey(first) != StatementDedupe.expenseKey(second))
    }

    @Test
    fun `matches a card purchase by date description and installments ignoring cents`() {
        val expense = StatementExpense(
            date = LocalDate.of(2026, 8, 19),
            description = "MOD*BRADEL DEL PUE",
            amountCents = 20_894_64L,
            source = StatementSource.CREDIT_CARD,
            categoryName = "Otros",
            cardName = "Mastercard Black",
            installments = 6,
        )
        assertTrue(
            StatementDedupe.matchesCardExpense(
                candidate = expense,
                existingDateEpochDay = expense.date.toEpochDay(),
                existingDescription = "MOD*BRADEL DEL PUE",
                existingInstallments = 6,
            ),
        )
        assertFalse(
            StatementDedupe.matchesCardExpense(
                candidate = expense,
                existingDateEpochDay = expense.date.toEpochDay(),
                existingDescription = "MOD*BRADEL DEL PUE",
                existingInstallments = 3,
            ),
        )
        assertFalse(
            StatementDedupe.matchesCardExpense(
                candidate = expense,
                existingDateEpochDay = expense.date.plusDays(1).toEpochDay(),
                existingDescription = "MOD*BRADEL DEL PUE",
                existingInstallments = 6,
            ),
        )
    }

    @Test
    fun `searchable treats ampersand like the historical seed`() {
        assertEquals(
            StatementDedupe.searchable("PINTURERIA ESPA&A SRL"),
            StatementDedupe.searchable("PINTURERIA ESPAAA SRL"),
        )
    }
}
