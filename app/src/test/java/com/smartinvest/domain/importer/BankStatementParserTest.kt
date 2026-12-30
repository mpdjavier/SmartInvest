package com.smartinvest.domain.importer

import com.smartinvest.domain.model.BankSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BankStatementParserTest {

    @Test
    fun `detects the three supported bank and wallet statements`() {
        assertEquals(
            BankSource.GALICIA,
            BankStatementParser.detectSource("Resumen de Caja de Ahorro en Pesos\nMovimientos"),
        )
        assertEquals(
            BankSource.MERCADO_PAGO,
            BankStatementParser.detectSource("RESUMEN DE CUENTA EN PESOS\nCVU: 0000003100096540822738"),
        )
        assertEquals(
            BankSource.UALA,
            BankStatementParser.detectSource("Ualá\nEste es el resumen de tu Caja de Ahorro en Pesos"),
        )
        assertEquals(null, BankStatementParser.detectSource("Resumen de Cuenta\nComitente: 315018"))
    }

    @Test
    fun `parses Galicia caja de ahorro movements with credits debits and period`() {
        val text = """
            Resumen de Caja de Ahorro en Pesos
            RICARDO JAVIER NU#EZ
            N° 4010723-9 374-1
            CBU 27/11/2026 24/12/2026 ${'$'}2,84
            Movimientos
            Fecha       Descripción                            Origen                 Crédito                         Débito                           Saldo
            30/11/26    REINTEGRO PROMOCION GALICIA                                       1.849,75                                                     1.849,75
                        Mcdonalds
            30/11/26    TRANSFERENCIA DE CUENTA                                         18.844,60                                                    20.694,35
                        PROPIA
                        RICARDO JAVIER NUNEZ
                        20264460795
            30/11/26    PAGO DE SERVICIOS                      0001                                                   -20.694,35                            0,00
                        DGR TUC INMO
                        250273595100
            01/12/26    PAGO TARJETA VISA                                                                           -285.014,72                        850,00
                        OPERACION 4091022845
            04/12/26    TRANSFERENCIA DE TERCEROS              00D5                 3.843.885,30                                                   7.941.875,61
                        INVERTIR EN BOLSA .S
                        VARIOS
            Resumen de Caja de Ahorro en Pesos                                      Página     1 / 6
            20261224046546043P
                    Total                                                             ${'$'} 17.374.793,43                 -${'$'} 17.374.790,59                             ${'$'} 2,84
        """.trimIndent()

        val parsed = BankStatementParser.parseIfSupported("galicia.pdf", text)
        assertNotNull(parsed)
        parsed!!
        assertEquals(BankSource.GALICIA, parsed.source)
        assertEquals(LocalDate.of(2026, 11, 27), parsed.periodStart)
        assertEquals(LocalDate.of(2026, 12, 24), parsed.periodEnd)
        assertTrue(parsed.accountLabel.contains("4010723"))
        assertTrue(parsed.errors.isEmpty())
        assertEquals(5, parsed.movements.size)

        val refund = parsed.movements[0]
        assertEquals(LocalDate.of(2026, 11, 30), refund.date)
        assertEquals("REINTEGRO PROMOCION GALICIA", refund.description)
        assertEquals(184_975L, refund.signedAmountCents)
        assertTrue(refund.detail.contains("Mcdonalds"))

        val ownTransfer = parsed.movements[1]
        assertEquals("TRANSFERENCIA DE CUENTA", ownTransfer.description)
        assertEquals(1_884_460L, ownTransfer.signedAmountCents)
        assertTrue(ownTransfer.detail.contains("PROPIA"))

        val service = parsed.movements[2]
        assertEquals("PAGO DE SERVICIOS", service.description)
        assertEquals(-2_069_435L, service.signedAmountCents)
        assertTrue(service.detail.contains("DGR TUC INMO"))
        assertFalse(service.detail.contains("250273595100"))

        val card = parsed.movements[3]
        assertEquals("PAGO TARJETA VISA", card.description)
        assertEquals(-28_501_472L, card.signedAmountCents)

        val investment = parsed.movements[4]
        assertEquals("TRANSFERENCIA DE TERCEROS", investment.description)
        assertEquals(384_388_530L, investment.signedAmountCents)
        assertTrue(investment.detail.contains("INVERTIR EN BOLSA"))
    }

    @Test
    fun `parses Mercado Pago ARS section and ignores USD section`() {
        val text = """
            RESUMEN DE CUENTA EN PESOS
            Ricardo Javier Nuñez
            CVU: 0000003100096540822738
            Periodo: Del 1 al 29 de diciembre de 2026
            Saldo inicial: ${'$'} 1.696.637,78                Entradas: ${'$'} 5.363.129,94                       Saldo final: ${'$'} 194.049,00
            DETALLE DE MOVIMIENTOS
            Fecha           Descripción                         ID de la                               Valor                   Saldo
                                                            operación
            01-12-2026      Rendimientos                        1753966025806                       ${'$'} 886,18          ${'$'} 1.697.523,96
            01-12-2026      Transferencia enviada Jose          191551320769                   ${'$'} -70.000,00           ${'$'} 1.627.523,96
                            Daniel Acosta
            22-12-2026      Municipalidad de San Miguel         196902058168                     ${'$'} -126.888,12             ${'$'} 474.517,36
                            de Tucumán
            Fecha de generación: 30-12-2026
            RESUMEN DE TENENCIAS EN DÓLARES
            Periodo: Del 1 al 29 de diciembre de 2026
            29-12-2026      Rendimientos usd                    1755368505190                     ${'$'} 105,34             ${'$'} 194.049,00
        """.trimIndent()

        val parsed = BankStatementParser.parseIfSupported("mp.pdf", text)
        assertNotNull(parsed)
        parsed!!
        assertEquals(BankSource.MERCADO_PAGO, parsed.source)
        assertEquals(LocalDate.of(2026, 12, 1), parsed.periodStart)
        assertEquals(LocalDate.of(2026, 12, 29), parsed.periodEnd)
        assertTrue(parsed.accountLabel.contains("2738"))
        assertTrue(parsed.errors.isEmpty())
        assertEquals(3, parsed.movements.size)

        val income = parsed.movements[0]
        assertEquals("Rendimientos", income.description)
        assertEquals(88_618L, income.signedAmountCents)

        val transfer = parsed.movements[1]
        assertEquals("Transferencia enviada Jose", transfer.description)
        assertEquals(-7_000_000L, transfer.signedAmountCents)
        assertTrue(transfer.detail.contains("Daniel Acosta"))

        val tax = parsed.movements[2]
        assertEquals("Municipalidad de San Miguel", tax.description)
        assertEquals(-12_688_812L, tax.signedAmountCents)
        assertTrue(tax.detail.contains("de Tucumán"))
    }

    @Test
    fun `parses Uala empty statement period`() {
        val text = """
            ¡Hola,
            Ricardo Javier Nuñez!
            Ualá
            Este es el resumen de tu Caja de
            Ahorro en Pesos en Noviembre.
            Saldo final                                      Período
            ${'$'} 0,00                                           2026-11-01 - 2026-11-30
            Número de cuenta
            38402000000927362-01
            Saldo Inicial                                                                                                                                            ${'$'} 0,00
            Movimientos del mes
            Fecha                Descripción                                                            Débitos                    Créditos                           Saldo
            Tu cuenta no tuvo movimientos durante el mes
            Información útil
            Canales de atención
        """.trimIndent()

        val parsed = BankStatementParser.parseIfSupported("uala.pdf", text)
        assertNotNull(parsed)
        parsed!!
        assertEquals(BankSource.UALA, parsed.source)
        assertEquals(LocalDate.of(2026, 11, 1), parsed.periodStart)
        assertEquals(LocalDate.of(2026, 11, 30), parsed.periodEnd)
        assertTrue(parsed.accountLabel.contains("38402000000927362-01"))
        assertTrue(parsed.movements.isEmpty())
        assertTrue(parsed.errors.isEmpty())
        assertTrue(parsed.warnings.any { it.contains("no registró movimientos") })
    }

    @Test
    fun `parses Uala movements and infers debit and credit signs from running balance`() {
        val text = """
            Ualá
            Caja de Ahorro en Pesos
            Período 2026-11-01 - 2026-11-30
            Número de cuenta
            38402000000927362-01
            Saldo Inicial ${'$'} 100.000,00
            Movimientos del mes
            Fecha                Descripción                                                            Débitos                    Créditos                           Saldo
            05/11/2026           Pago de servicio EDET                                                 15.000,00                                                85.000,00
            06/11/2026           Transferencia recibida                                                20.000,00                                                105.000,00
            Información útil
        """.trimIndent()

        val parsed = BankStatementParser.parseIfSupported("uala.pdf", text)
        assertNotNull(parsed)
        parsed!!
        assertEquals(2, parsed.movements.size)
        assertEquals("Pago de servicio EDET", parsed.movements[0].description)
        assertEquals(-1_500_000L, parsed.movements[0].signedAmountCents)
        assertEquals("Transferencia recibida", parsed.movements[1].description)
        assertEquals(2_000_000L, parsed.movements[1].signedAmountCents)
    }
}
