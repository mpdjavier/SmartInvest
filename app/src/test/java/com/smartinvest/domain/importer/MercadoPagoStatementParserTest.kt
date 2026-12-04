package com.smartinvest.domain.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MercadoPagoStatementParserTest {

    private val report = """
        RESUMEN DE CUENTA EN PESOS
        Ricardo Javier Nu±ez
        CVU: 0000003100096540822738 CUIT/ CUIL: 20264460795
        Periodo: Del 1 al 30 de septiembre de 2026
        Entradas: $ 8.544.399,17
        Saldo inicial: $ 360.498,26 Saldo final: $ 7.283.630,75
        Salidas: $ -1.621.266,68
        DETALLE DE MOVIMIENTOS
        Fecha Descripci¾n ID de la
        operaci¾n Valor Saldo
        01-09-2026 Rendimientos 1749259618508 $ 184,96 $ 360.683,22
        Transferencia enviada Jose
        01-09-2026 176654619570 $ -70.000,00 $ 290.683,22
        Daniel Acosta
        Transferencia enviada Ricardo
        04-09-2026 176238210609 $ -283.134,00 $ 7.998,98
        Javier Nu#ez
        Transferencia recibida
        05-09-2026 176504069711 $ 40.000,00 $ 47.998,98
        Ricardo Javier NuNez
        Transferencia enviada Bustos
        05-09-2026 177464840626 $ -40.000,00 $ 7.998,98
        Claudia Noemi
        Pago con QR
        08-09-2026 177900000001 $ -12.500,00 $ 7.986,98
        Supermercado Dia
        Pago en tienda fÝsica
        09-09-2026 177900000002 $ -8.000,00 $ 7.978,98
        Farmacia Del Pueblo
        Fecha de generación: 12-09-2026
        RESUMEN DE TENENCIAS EN DËLARES
        Transferencia enviada Ignorado
        10-09-2026 177900000003 $ -999.000,00 $ 0,00
        Alguien
    """.trimIndent()

    @Test
    fun `keeps outgoing non-own expenses and skips the rest`() {
        val parsed = MercadoPagoStatementParser.parse(report, "mp-sep26.pdf")

        assertTrue(parsed.errors.isEmpty())
        assertEquals(4, parsed.expenses.size)

        val byAmount = parsed.expenses.associateBy { it.amountCents }
        val jose = byAmount[70_000_00L]!!
        assertEquals(LocalDate.of(2026, 9, 1), jose.date)
        assertEquals("Transferencia a Jose Daniel Acosta", jose.description)
        assertEquals("Transferencias", jose.categoryName)

        val bustos = byAmount[40_000_00L]!!
        assertEquals("Transferencia a Bustos Claudia Noemi", bustos.description)

        val qr = byAmount[12_500_00L]!!
        assertEquals("Pago QR Supermercado Dia", qr.description)

        val store = byAmount[8_000_00L]!!
        assertEquals("Pago tienda Farmacia Del Pueblo", store.description)
        assertEquals("Salud", store.categoryName)

        // Rendimientos, own transfers, incoming transfers and the USD section are ignored.
        assertTrue(parsed.expenses.none { it.amountCents == 184_96L })
        assertTrue(parsed.expenses.none { it.amountCents == 283_134_00L })
        assertTrue(parsed.expenses.none { it.description.contains("recibida") })
        assertTrue(parsed.expenses.none { it.amountCents == 999_000_00L })
    }

    @Test
    fun `records why each movement was skipped`() {
        val parsed = MercadoPagoStatementParser.parse(report, "mp-sep26.pdf")
        assertTrue(parsed.skipped.any { it.contains("Rendimiento") })
        assertTrue(parsed.skipped.any { it.contains("recibida") })
        assertTrue(parsed.skipped.any { it.contains("propia") })
    }

    @Test
    fun `reads the closing ars balance`() {
        val parsed = MercadoPagoStatementParser.parse(report, "mp-sep26.pdf")
        val balance = parsed.balances.single { it.accountKey == "MP-ARS" }
        assertEquals(728_363_075L, balance.amountCents)
        assertEquals(LocalDate.of(2026, 9, 9), balance.date)
    }
}
