package com.smartinvest.domain.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EcoValoresStatementParserTest {

    private val report = """
        N║ de Comitente: 213858
        Nombre: NUÐEZ, RICARDO JAVIER
        Pesos Fecha Operación: 30/11/2026
        Detalle
        Liquida Operado Cpbt N║
        Cpbt Especie Cantidad Precio Importe Saldo Referencia
        4070-ADCAP
        25/11/26 24/11/26 LRSM 64765 BALANCEADO 3 -899.498,33 5.579,15 5.018.437,02 -36,00
        Clase A
        25/11/26 25/11/26 PAGO 138251 -5.018.473,02 -5.018.473,02 Transferencia
        4070-ADCAP
        11/11/26 11/11/26 SSMF 64165 BALANCEADO 3 -2.333.253,66 0,00
        Clase A
        11/11/26 11/11/26 COBR 185447 2.333.253,66 2.333.253,66 MOVIMIENTO
    """.trimIndent()

    @Test
    fun `reads subscriptions as positive and redemptions as negative`() {
        val parsed = EcoValoresStatementParser.parse(report, "ecovalores.pdf")

        assertTrue(parsed.errors.isEmpty())
        assertEquals(2, parsed.assetMovements.size)

        val subscription = parsed.assetMovements.single { it.operationCode == "SSMF" }
        assertEquals(LocalDate.of(2026, 11, 11), subscription.date)
        assertEquals(2_333_253_66L, subscription.signedAmountCents)
        assertEquals("ADCAP-BAL3", subscription.symbol)
        assertEquals("4070-ADCAP BALANCEADO 3 Clase A", subscription.speciesName)

        val redemption = parsed.assetMovements.single { it.operationCode == "LRSM" }
        assertEquals(LocalDate.of(2026, 11, 24), redemption.date)
        assertEquals(-5_018_437_02L, redemption.signedAmountCents)
        assertEquals(-899_498.33, redemption.quantity!!, 0.0)
        assertEquals(5_579.15, redemption.price!!, 0.0)
    }
}
