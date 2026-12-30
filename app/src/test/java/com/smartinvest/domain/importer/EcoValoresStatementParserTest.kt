package com.smartinvest.domain.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EcoValoresStatementParserTest {

    private val compactReport = """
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

    private val multilineOctDecReport = """
        Nº de Comitente: 213858
        Nombre: NUÑEZ, RICARDO JAVIER
        Pesos Fecha Operación: 29/12/2026
        Desde fecha: 01/10/2026 Hasta fecha: 31/12/2099
        Detalle
        Liquida Operado Cpbt Nº
        Cpbt Especie Cantidad Precio Importe Saldo Referencia
        22/12/26 22/12/26 PAGO 141135 -250.692,00 0,00 MOVIMIENTO
        22/12/26 21/12/26 LRSM 65901
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -43.527,73 5.760,26 250.731,00 250.692,00
        18/12/26 18/12/26 SSMF 65846
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -1.829.333,67 -39,00
        04/12/26 04/12/26 SSMF 65304
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -3.920.423,48 -38,00
        01/12/26 01/12/26 SSMF 65092
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -4.765.126,37 -37,00
        25/11/26 24/11/26 LRSM 64765
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -899.498,33 5.579,15 5.018.437,02 -36,00
        11/11/26 11/11/26 SSMF 64165
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -2.333.253,66 0,00
        02/11/26 02/11/26 SSMF 63905
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -400.000,00 0,00
        22/10/26 21/10/26 LRSM 63460
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -111.415,65 5.390,63 600.600,53 600.600,53
        16/10/26 15/10/26 LRSM 63244
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -37.342,38 5.360,73 200.182,38 200.182,38
        07/10/26 07/10/26 SSMF 62910
        4070-ADCAP
        BALANCEADO 3
        Clase A
        -7.853.437,82 0,00
    """.trimIndent()

    @Test
    fun `reads subscriptions as positive and redemptions as negative with unit vcp`() {
        val parsed = EcoValoresStatementParser.parse(compactReport, "ecovalores.pdf")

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
        assertEquals(5.57915, redemption.price!!, 0.00001)
    }

    @Test
    fun `parses full 3-month multiline eco valores statement and extracts latest vcp quote`() {
        val parsed = EcoValoresStatementParser.parse(multilineOctDecReport, "eco_oct_dic.pdf")

        assertTrue(parsed.errors.isEmpty())
        assertEquals(10, parsed.assetMovements.size)
        val totalSubs = parsed.assetMovements.filter { it.operationCode == "SSMF" }.sumOf { it.signedAmountCents }
        val totalReds = parsed.assetMovements.filter { it.operationCode == "LRSM" }.sumOf { -it.signedAmountCents }
        assertEquals(21_101_575_00L, totalSubs)
        assertEquals(6_069_950_93L, totalReds)

        val latestQuote = parsed.quotes.single()
        assertEquals("ADCAP-BAL3", latestQuote.symbol)
        assertEquals(LocalDate.of(2026, 12, 21), latestQuote.date)
        assertEquals(5.76026, latestQuote.price, 0.00001)
    }
}
