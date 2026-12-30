package com.smartinvest.domain.importer

import com.smartinvest.domain.model.BrokerOperation
import com.smartinvest.domain.model.CurrencyCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class IebStatementParserTest {

    private val annualReport = """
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
    fun `joins species rows with detail amounts and drops fully sold orphan lots`() {
        val parsed = IebStatementParser.parse(annualReport, "ieb.PDF")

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

        assertTrue(parsed.assetMovements.none { it.symbol == "KO" })
    }

    @Test
    fun `parses 3-month ieb statement with opening position, wrapped SPY row, amortization, dividends and closing quotes`() {
        val octDecReport = """
            RESUMEN DE CUENTA
            Comitente: 315018 NUNEZ, RICARDO JAVIER Fecha: 29/12/26
            Desde Fecha: 01/10/26 Hasta Fecha: 29/12/26 Hoja: 2
            POSICION AL 01/10/26
            Especie Detalle Custodia Cantidad Precio Importe en Pesos % de Cartera Importe en Dolares % de Cartera
            SPY CEDEAR SPDR S&P 500 Cert.Deposito Argentino (Cedear)
            Acciones
            CAJA VALORES 531.00 20720.000 11,002,320.00 86.24 7,252.68 86.24
            RENTA FIJA EN PESOS
            S30N6 LETRA TESORO NAC CAP 30/11/26 ${'$'} Letra del Tesoro CAJA VALORES 1,400,204.00 125.190 1,752,915.39 13.74 1,155.51 13.74
            CASH
            PESOS Cuenta Corriente 658.02- 1.000 658.02- 0.01- 0.43- 0.01-
            DOLARES USA ESP 7000 Cuenta Corriente CAJA VALORES 1.73 1517.000 2,624.41 0.02 1.73 0.02
            TOTAL POSICION AL 01/10/26 12,757,201.78 8,409.49
            POSICION AL 29/12/26
            Especie Detalle Custodia Cantidad Precio Importe en Pesos % de Cartera Importe en Dolares % de Cartera
            TITULOS PRIVADOS LOCALES
            SPY CEDEAR SPDR S&P 500 Cert.Deposito Argentino (Cedear)
            Acciones
            CAJA VALORES 672.00 21680.000 14,568,960.00 89.81 8,938.01 89.81
            RENTA FIJA EN PESOS
            T15E7 BONO TESORO NAC CAP V.15/01/27 ${'$'} CG Bono CAJA VALORES 504,061.00 159.180 802,364.30 4.95 492.25 4.95
            RENTA FIJA EN DOLARES
            AO27 BONO TESORO NACIONAL 6% 29/10/27 USD Titulos Publicos CAJA VALORES 481.00 171520.000 825,011.20 5.09 506.14 506.14
            CASH
            PESOS Cuenta Corriente 866.00- 1.000 866.00- 0.01- 0.53- 0.01-
            DOLARES USA ESP 7000 Cuenta Corriente CAJA VALORES 13.43 1630.000 21,890.90 0.13 13.43 0.13
            U${'$'} Cuenta Corriente 2.40 1630.000 3,912.00 0.02 2.40 2.40
            TOTAL POSICION AL 29/12/26 16,221,272.40 9,951.70
            DETALLE DE MOVIMIENTOS
            Fecha Liq. Fecha Conc. Comprobante Numero Especie Cantidad Precio Importe en Pesos Importe USD
            07/10/26 07/10/26 CPRA 1368082 S30N6 LETRA TESORO NAC CAP 30/11/26 ${'$'} 1,564,305.00 125.511 1,963,378.84-
            07/10/26 07/10/26 CPRA 1368105 SPY CEDEAR SPDR S&P 500 141.00 20872.620 2,943,039.46-
            11/11/26 11/11/26 CPRA 1542803 T15E7 BONO TESORO NAC CAP V.15/01/27 ${'$'} CG 504,061.00 154.295 777,740.20-
            11/11/26 11/11/26 CPRA 1542837 AO27 BONO TESORO NACIONAL 6% 29/10/27 USD 481.00 161464.037 776,642.02-
            30/11/26 30/11/26 RTA 518936 AO27 BONO TESORO NACIONAL 6% 29/10/27 USD 1.95- 2.40
            30/11/26 30/11/26 RTA 520795 S30N6 LETRA TESORO NAC CAP 30/11/26 ${'$'} 3,850,541.44
            MOVIMIENTOS POR ESPECIE
            Fecha Liq. Fecha Conc. Comprobante Numero Detalle Custodia Corresponsal Cantidad Precio Saldo
            DOLARUSA DOLARES USA ESP 7000
            02/11/26 02/11/26 DIV 478980 EFECT 8549 TENENCIA CAJA VALORES 11.70 13.43
            SPY CEDEAR SPDR S&P 500
            07/10/26 07/10/26 CPRA 1368105 CAJA VALORES 141.00 20872.620 672.00
            T15E7 BONO TESORO NAC CAP V.15/01/27 ${'$'} CG
            11/11/26 11/11/26 CPRA 1542803 CAJA VALORES 504,061.00 154.295 504,061.00
            S30N6 LETRA TESORO NAC CAP 30/11/26 ${'$'}
            07/10/26 07/10/26 CPRA 1368082 CAJA VALORES 1,564,305.00 125.511 2,964,509.00
            30/11/26 30/11/26 RTA 520795 AMORT 9368 TENENCIA CAJA VALORES 2,964,509.00- 129.888
            AO27 BONO TESORO NACIONAL 6% 29/10/27 USD
            11/11/26 11/11/26 CPRA 1542837 CAJA VALORES 481.00 161464.037 481.00
            DETALLE DE COMISIONES
        """.trimIndent()

        val parsed = IebStatementParser.parse(octDecReport, "ieb_oct_dic.pdf")

        assertTrue(parsed.errors.isEmpty())

        // Opening SPY (531) + Buy SPY (141) = 672
        val spyMovs = parsed.assetMovements.filter { it.symbol == "SPY" }
        assertEquals(2, spyMovs.size)
        assertEquals(672.0, spyMovs.sumOf { it.quantity ?: 0.0 }, 0.001)

        // S30N6: Opening (1,400,204) + Buy (1,564,305) + Amort (-2,964,509) = 0
        val s30n6Movs = parsed.assetMovements.filter { it.symbol == "S30N6" }
        assertEquals(3, s30n6Movs.size)
        assertEquals(0.0, s30n6Movs.sumOf { it.quantity ?: 0.0 }, 0.001)
        val amort = s30n6Movs.single { it.operationCode == BrokerOperation.AMORT }
        assertEquals(-3_850_541_44L, amort.signedAmountCents)

        // DOLARUSA: Opening 1.73 + DIV 11.70 + RENTA 2.40 = 15.83 USD
        val usdMovs = parsed.assetMovements.filter { it.symbol == "DOLARUSA" }
        assertEquals(3, usdMovs.size)
        assertEquals(15.83, usdMovs.sumOf { it.quantity ?: 0.0 }, 0.001)
        assertTrue(usdMovs.all { it.currency == CurrencyCode.USD })

        // Closing quotes & FX hint
        assertEquals(3, parsed.quotes.size)
        assertEquals(21_680.0, parsed.quotes.single { it.symbol == "SPY" }.price, 0.01)
        assertNotNull(parsed.fxHint)
        assertEquals(1_630.0, parsed.fxHint!!.rate, 0.01)
    }
}
