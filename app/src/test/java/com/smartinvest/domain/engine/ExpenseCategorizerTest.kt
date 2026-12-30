package com.smartinvest.domain.engine

import com.smartinvest.domain.model.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class ExpenseCategorizerTest {

    private fun category(description: String, detail: String = "", amount: Long = -10_000L) =
        ExpenseCategorizer.categorize(description, detail, amount)

    @Test
    fun `classifies refunds income own transfers and investments before expenses`() {
        assertEquals(
            ExpenseCategory.REFUNDS,
            category("REINTEGRO PROMOCION GALICIA", "Mcdonalds", 184_975L),
        )
        assertEquals(
            ExpenseCategory.INCOME,
            category("Rendimientos", amount = 88_618L),
        )
        assertEquals(
            ExpenseCategory.OWN_TRANSFERS,
            category("TRANSFERENCIA DE CUENTA", "PROPIA"),
        )
        assertEquals(
            ExpenseCategory.OWN_TRANSFERS,
            category("TRANSF. CTAS PROPIAS"),
        )
        assertEquals(
            ExpenseCategory.INVESTMENTS,
            category("TRANSFERENCIA DE TERCEROS", "INVERTIR EN BOLSA .S LINK"),
        )
        assertEquals(
            ExpenseCategory.INVESTMENTS,
            category("TRANSFERENCIA A TERCEROS", "LINK"),
        )
    }

    @Test
    fun `classifies fixed expense categories from bank descriptions`() {
        assertEquals(ExpenseCategory.CARDS, category("PAGO TARJETA VISA", "OPERACION 4091022845"))
        assertEquals(ExpenseCategory.SERVICES, category("PAGO DE SERVICIOS", "NATURGY NOA"))
        assertEquals(ExpenseCategory.TAXES, category("PAGO DE SERVICIOS", "DGR TUC INMO"))
        assertEquals(ExpenseCategory.INSURANCE, category("DEBITO AUTOMATICO", "ALBIERO SEG"))
        assertEquals(ExpenseCategory.SERVICES, category("Pago de servicio EDET"))
        assertEquals(ExpenseCategory.TAXES, category("Municipalidad de San Miguel", "de Tucumán"))
    }

    @Test
    fun `classifies variable expenses fees food and generic transfers`() {
        assertEquals(ExpenseCategory.FOOD, category("Pago en tienda física Casapan"))
        assertEquals(ExpenseCategory.FEES, category("COMISION MANTENIMIENTO"))
        assertEquals(ExpenseCategory.TRANSFERS, category("Transferencia enviada Jose", "Daniel Acosta"))
        assertEquals(ExpenseCategory.OTHER, category("Movimiento desconocido"))
        assertEquals(ExpenseCategory.INCOME, category("Transferencia recibida", amount = 50_000L))
    }

    @Test
    fun `default fixed categories are the recurring household ones`() {
        assertEquals(
            setOf(
                ExpenseCategory.SERVICES,
                ExpenseCategory.CARDS,
                ExpenseCategory.INSURANCE,
                ExpenseCategory.TAXES,
            ),
            ExpenseCategory.parseSet("SERVICES,CARDS,INSURANCE,TAXES"),
        )
        assertEquals("SERVICES,CARDS", ExpenseCategory.encodeSet(
            listOf(ExpenseCategory.SERVICES, ExpenseCategory.CARDS),
        ))
    }
}
