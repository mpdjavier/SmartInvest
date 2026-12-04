package com.smartinvest.domain.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class IebStatementParserTest {

    private val report = """
        RESUMEN DE CUENTA
        Comitente: 315018 NUNEZ, RICARDO JAVIER Fecha: 30/11/26
        Desde Fecha: 01/01/26 Hasta Fecha: 30/11/26 Hoja: 1
        DETALLE DE MOVIMIENTOS
        Fecha Liq. Fecha Conc. Comprobante Numero Especie Cantidad Precio Importe en Pesos
        02/01/26 02/01/26 VTAS 3314 KO CEDEAR COCA-COLA COMPANY 46.00- 21177.180 974,150.28
        13/02/26 13/02/26 VTAS 233873 SPY CEDEAR SPDR S&P 500 56.00- 49729.895 2,786,560.00-
        09/06/26 09/06/26 CPRA 743056 SPY CEDEAR SPDR S&P 500 52.00 18911.434 983,394.59-
        10/06/26 10/06/26 CPRA 752790 SPY CEDEAR SPDR S&P 500 13.00 18411.132 239,344.72-
        11/11/26 11/11/26 CPRA 1542803 T15E7 BONO TESORO NAC CAP V.15/01/27 ${'$'} CG 504,061.00 154.295 777,740.20-
        MOVIMIENTOS POR ESPECIE
        Fecha Liq. Fecha Conc. Comprobante Numero Detalle Custodia Corresponsal Cantidad Precio Saldo
        KO CEDEAR COCA-COLA COMPANY
        02/01/26 02/01/26 VTAS 3314 CAJA VALORES 46.00- 21177.180
        SPY CEDEAR SPDR S&P 500
        13/02/26 13/02/26 VTAS 233873 CAJA VALORES 56.00- 49729.895
        09/06/26 09/06/26 CPRA 743056 CAJA VALORES 52.00 18911.434 52.00
        10/06/26 10/06/26 CPRA 752790 CAJA VALORES 13.00 18411.132 65.00
        T15E7 BONO TESORO NAC CAP V.15/01/27 ${'$'} CG
        11/11/26 11/11/26 CPRA 1542803 CAJA VALORES 504,061.00 154.295 504,061.00
        DETALLE DE COMISIONES
        Fecha Comprobante Numero Especie Moneda Importe
    """.trimIndent()

    @Test
    fun `joins species rows with detail amounts and drops fully sold lots`() {
        val parsed = IebStatementParser.parse(report, "ieb.PDF")

        assertTrue(parsed.errors.isEmpty())

        val spy = parsed.assetMovements.filter { it.symbol == "SPY" }.sortedBy { it.date }
        assertEquals(2, spy.size)
        assertEquals(LocalDate.of(2026, 6, 9), spy[0].date)
        assertEquals(983_394_59L, spy[0].signedAmountCents)
        assertEquals(52.0, spy[0].quantity!!, 0.0)
        assertEquals(239_344_72L, spy[1].signedAmountCents)
        assertEquals(13.0, spy[1].quantity!!, 0.0)

        val t15e7 = parsed.assetMovements.single { it.symbol == "T15E7" }
        assertEquals(LocalDate.of(2026, 11, 11), t15e7.date)
        assertEquals(777_740_20L, t15e7.signedAmountCents)
        assertEquals(504_061.0, t15e7.quantity!!, 0.0)

        // KO was fully sold before the current position, so it is not re-imported.
        assertTrue(parsed.assetMovements.none { it.symbol == "KO" })
    }

    @Test
    fun `reads the last position block and merges the usd cash rows`() {
        val withPositions = """
            RESUMEN DE CUENTA
            Comitente: 315018 NUNEZ, RICARDO JAVIER Fecha: 30/11/26
            POSICION AL 30/11/26
            Especie Detalle Custodia Cantidad Precio Importe en Pesos % de Cartera Importe en Dolares % de Cartera
            TITULOS PRIVADOS LOCALES
            SPY CEDEAR SPDR S&P 500 Cert.Deposito Argentino (Cedear) Acciones CAJA VALORES 672.00 21410.000 14,387,520.00 72.48 8,964.19 72.48
            RENTA FIJA EN PESOS
            T15E7 BONO TESORO NAC CAP V.15/01/27 ${'$'} CG Bono CAJA VALORES 504,061.00 156.377 788,235.47 3.97 491.11 3.97
            RENTA FIJA EN DOLARES
            AO27 BONO TESORO NACIONAL 6% 29/10/27 USD Titulos Publicos CAJA VALORES 481.00 168500.000 810,485.00 4.08 504.98 4.08
            CASH
            PESOS Cuenta Corriente 6,656.14- 1.000 6,656.14- 0.03- 4.15- 0.03-
            DOLARES USA ESP 7000 Cuenta Corriente CAJA VALORES 13.43 1605.000 21,555.15 0.11 13.43 0.11
            U${'$'} Cuenta Corriente 2.40 1605.000 3,852.00 0.02 2.40 0.02
            TOTAL POSICION AL 30/11/26 19,849,218.53 12,367.11
            MOVIMIENTOS POR ESPECIE
            Fecha Liq. Fecha Conc. Comprobante Numero Detalle Custodia Corresponsal Cantidad Precio Saldo
            SPY CEDEAR SPDR S&P 500
            09/06/26 09/06/26 CPRA 743056 CAJA VALORES 52.00 18911.434 52.00
            DETALLE DE COMISIONES
        """.trimIndent()

        val parsed = IebStatementParser.parse(withPositions, "ieb.PDF")

        assertTrue(parsed.errors.isEmpty())
        val spy = parsed.positions.single { it.symbol == "SPY" }
        assertEquals(LocalDate.of(2026, 11, 30), spy.date)
        assertEquals(672.0, spy.quantity!!, 0.0)
        assertEquals(14_387_520_00L, spy.valueCents)

        val t15 = parsed.positions.single { it.symbol == "T15E7" }
        assertEquals(504_061.0, t15.quantity!!, 0.0)
        assertEquals(788_235_47L, t15.valueCents)

        val ao27 = parsed.positions.single { it.symbol == "AO27" }
        assertEquals(481.0, ao27.quantity!!, 0.0)
        assertEquals(810_485_00L, ao27.valueCents)

        val dollars = parsed.positions.single { it.symbol == "DOLARUSA" }
        assertEquals(15.83, dollars.quantity!!, 0.001)
        assertEquals(1_583L, dollars.valueCents)
        assertEquals(com.smartinvest.domain.model.CurrencyCode.USD, dollars.currency)

        assertTrue(parsed.positions.none { it.symbol == "PESOS" })
    }
}
