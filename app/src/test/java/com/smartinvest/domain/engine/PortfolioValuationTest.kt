package com.smartinvest.domain.engine

import com.smartinvest.domain.importer.EcoValoresStatementParser
import com.smartinvest.domain.importer.IebStatementParser
import com.smartinvest.domain.model.BrokerOperation
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.FxRate
import com.smartinvest.domain.model.HoldingCatalog
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.MarketSource
import com.smartinvest.domain.model.QuoteUnit
import com.smartinvest.domain.model.StoredBrokerMovement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PortfolioValuationTest {

    @Test
    fun `derives holdings and statistics accurately from combined ieb and eco valores 3-month statements`() {
        val iebText = """
            RESUMEN DE CUENTA
            Comitente: 315018 NUNEZ, RICARDO JAVIER Fecha: 29/12/26
            POSICION AL 01/10/26
            Especie Detalle Custodia Cantidad Precio Importe en Pesos % de Cartera Importe en Dolares % de Cartera
            SPY CEDEAR SPDR S&P 500 Cert.Deposito Argentino (Cedear)
            Acciones
            CAJA VALORES 531.00 20720.000 11,002,320.00 86.24 7,252.68 86.24
            S30N6 LETRA TESORO NAC CAP 30/11/26 ${'$'} Letra del Tesoro CAJA VALORES 1,400,204.00 125.190 1,752,915.39 13.74 1,155.51 13.74
            DOLARES USA ESP 7000 Cuenta Corriente CAJA VALORES 1.73 1517.000 2,624.41 0.02 1.73 0.02
            TOTAL POSICION AL 01/10/26 12,757,201.78 8,409.49
            POSICION AL 29/12/26
            Especie Detalle Custodia Cantidad Precio Importe en Pesos % de Cartera Importe en Dolares % de Cartera
            SPY CEDEAR SPDR S&P 500 Cert.Deposito Argentino (Cedear)
            Acciones
            CAJA VALORES 672.00 21680.000 14,568,960.00 89.81 8,938.01 89.81
            T15E7 BONO TESORO NAC CAP V.15/01/27 ${'$'} CG Bono CAJA VALORES 504,061.00 159.180 802,364.30 4.95 492.25 4.95
            AO27 BONO TESORO NACIONAL 6% 29/10/27 USD Titulos Publicos CAJA VALORES 481.00 171520.000 825,011.20 5.09 506.14 506.14
            DOLARES USA ESP 7000 Cuenta Corriente CAJA VALORES 13.43 1630.000 21,890.90 0.13 13.43 0.13
            U${'$'} Cuenta Corriente 2.40 1630.000 3,912.00 0.02 2.40 2.40
            TOTAL POSICION AL 29/12/26 16,221,272.40 9,951.70
            DETALLE DE MOVIMIENTOS
            07/10/26 07/10/26 CPRA 1368082 S30N6 LETRA TESORO NAC CAP 30/11/26 ${'$'} 1,564,305.00 125.511 1,963,378.84-
            07/10/26 07/10/26 CPRA 1368105 SPY CEDEAR SPDR S&P 500 141.00 20872.620 2,943,039.46-
            11/11/26 11/11/26 CPRA 1542803 T15E7 BONO TESORO NAC CAP V.15/01/27 ${'$'} CG 504,061.00 154.295 777,740.20-
            11/11/26 11/11/26 CPRA 1542837 AO27 BONO TESORO NACIONAL 6% 29/10/27 USD 481.00 161464.037 776,642.02-
            30/11/26 30/11/26 RTA 518936 AO27 BONO TESORO NACIONAL 6% 29/10/27 USD 1.95- 2.40
            30/11/26 30/11/26 RTA 520795 S30N6 LETRA TESORO NAC CAP 30/11/26 ${'$'} 3,850,541.44
            MOVIMIENTOS POR ESPECIE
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

        val ecoText = """
            Nº de Comitente: 213858
            Nombre: NUÑEZ, RICARDO JAVIER
            Detalle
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

        val ieb = IebStatementParser.parse(iebText, "ieb.pdf")
        val eco = EcoValoresStatementParser.parse(ecoText, "eco.pdf")

        val stored = (ieb.assetMovements + eco.assetMovements).mapIndexed { idx, mov ->
            StoredBrokerMovement(
                id = idx + 1L,
                fingerprint = BrokerMovementImporter.buildFingerprint(
                    mov.symbol, mov.date, mov.operationCode, mov.signedAmountCents,
                    mov.quantity, mov.price, mov.source.label,
                ),
                symbol = mov.symbol,
                speciesName = mov.speciesName,
                date = mov.date,
                operationCode = mov.operationCode,
                signedAmountCents = mov.signedAmountCents,
                quantity = mov.quantity,
                price = mov.price,
                currency = mov.currency,
                source = mov.source.label,
                fileName = "test.pdf",
            )
        }

        val quotes = (ieb.quotes + eco.quotes).map { q ->
            val desc = HoldingCatalog.resolveDescriptor(q.symbol, q.speciesName, q.currency)
            InstrumentQuote(
                marketKey = desc.marketKey,
                symbol = desc.symbol,
                source = desc.source,
                price = q.price,
                currency = desc.currency,
                quoteUnit = desc.quoteUnit,
                date = q.date,
                fetchedAt = 1L,
            )
        }

        val fx = listOf(FxRate("bolsa", "MEP", 1630.0, 1630.0, 1L))
        val valuation = PortfolioValuationEngine.calculate(
            movements = stored,
            fxRates = fx,
            allQuotes = quotes,
            today = LocalDate.of(2026, 12, 29),
        )

        // 5 active holdings: ADCAP-BAL3, SPY, AO27, T15E7, DOLARUSA (S30N6 closed!)
        assertEquals(5, valuation.holdings.size)
        assertTrue(valuation.holdings.none { it.holding.symbol == "S30N6" })

        val spy = valuation.holdings.single { it.holding.symbol == "SPY" }
        assertEquals(672.0, spy.holding.quantity, 0.001)
        assertEquals(14_568_960_00L, spy.valueArsCents)
        assertEquals(623_600_54L, spy.unrealizedGainArsCents)

        val t15 = valuation.holdings.single { it.holding.symbol == "T15E7" }
        assertEquals(504_061.0, t15.holding.quantity, 0.001)
        assertEquals(802_364_30L, t15.valueArsCents)

        val ao27 = valuation.holdings.single { it.holding.symbol == "AO27" }
        assertEquals(481.0, ao27.holding.quantity, 0.001)
        assertEquals(825_011_20L, ao27.valueArsCents)

        val usd = valuation.holdings.single { it.holding.symbol == "DOLARUSA" }
        assertEquals(15.83, usd.holding.quantity, 0.001)
        assertEquals(14_10L, usd.holding.dividendsUsdCents)

        val adcap = valuation.holdings.single { it.holding.symbol == "ADCAP-BAL3" }
        assertTrue("ADCAP cuotapartes must be estimated", adcap.holding.quantityEstimated)
        assertTrue("ADCAP value must exceed net invested (~15.8M)", adcap.valueArsCents in 15_600_000_00L..16_000_000_00L)

        // Closed position S30N6 realized +134,247.21 ARS
        val s30Closed = valuation.stats.closedPositions.single { it.symbol == "S30N6" }
        assertEquals(134_247_21L, s30Closed.realizedGainArsCents)

        // Portfolio totals & monthly stats
        assertEquals(89, valuation.stats.periodDays)
        assertTrue("Total gain should be positive (> 1.5M ARS)", valuation.stats.totalGainArsCents > 1_500_000_00L)
        assertTrue("Monthly average gain should be > 500k ARS/mes", valuation.stats.monthlyAverageGainArsCents > 500_000_00L)
        assertTrue("Monthly TEM should be positive (1%..5%)", valuation.stats.monthlyAverageReturnPercent in 1.0..5.0)
        assertEquals(2, valuation.byBroker.size)
    }

    @Test
    fun `sanitizes off-hours glitches while preserving confirmed cedear splits`() {
        val series = listOf(
            quote("rava:SPY", LocalDate.of(2026, 5, 28), 56_000.0),
            quote("rava:SPY", LocalDate.of(2026, 5, 29), 18_780.0),
            quote("rava:SPY", LocalDate.of(2026, 6, 1), 18_880.0),
            quote("rava:SPY", LocalDate.of(2026, 6, 2), 90_000.0), // 1-day glitch
            quote("rava:SPY", LocalDate.of(2026, 6, 3), 19_100.0),
        )
        val clean = PortfolioValuationEngine.sanitizeQuoteSeries(series)
        assertEquals(3, clean.size)
        assertEquals(18_780.0, clean.first().price, 0.01)
        assertEquals(19_100.0, clean.last().price, 0.01)
    }

    @Test
    fun `fingerprint distinguishes different dates and deduplicates identical movements`() {
        val fp1 = BrokerMovementImporter.buildFingerprint(
            "SPY", LocalDate.of(2026, 10, 7), BrokerOperation.COMPRA, 2_943_039_46L, 141.0, 20872.62, "IEB+",
        )
        val fp2 = BrokerMovementImporter.buildFingerprint(
            "spy", LocalDate.of(2026, 10, 7), "compra", 2_943_039_46L, 141.0, 20872.62, "ieb+",
        )
        val fp3 = BrokerMovementImporter.buildFingerprint(
            "SPY", LocalDate.of(2026, 10, 8), BrokerOperation.COMPRA, 2_943_039_46L, 141.0, 20872.62, "IEB+",
        )
        assertEquals(fp1, fp2)
        assertTrue(fp1 != fp3)
    }

    @Test
    fun `computes 7-day average TNA per instrument and weighted portfolio TNA`() {
        val movements = listOf(
            StoredBrokerMovement(
                id = 1L,
                fingerprint = "SPY|1",
                symbol = "SPY",
                speciesName = "SPY CEDEAR",
                date = LocalDate.of(2026, 12, 1),
                operationCode = BrokerOperation.COMPRA,
                signedAmountCents = 100_000_00L,
                quantity = 5.0,
                price = 20_000.0,
                currency = CurrencyCode.ARS,
                source = "IEB+",
                fileName = "ieb.pdf",
            ),
            StoredBrokerMovement(
                id = 2L,
                fingerprint = "ADCAP|1",
                symbol = "ADCAP-BAL3",
                speciesName = "4070-ADCAP BALANCEADO 3 Clase A",
                date = LocalDate.of(2026, 12, 1),
                operationCode = BrokerOperation.SSMF,
                signedAmountCents = 100_000_00L,
                quantity = 20_000.0,
                price = 5.0,
                currency = CurrencyCode.ARS,
                source = "Eco Valores",
                fileName = "eco.pdf",
            ),
        )

        // SPY: +0.7% in 7 days => TNA = 0.007 * (365 / 7) * 100 = 36.5%
        // ADCAP-BAL3: +0.5% in 7 days => TNA = 0.005 * (365 / 7) * 100 = 26.0714%
        val quotes = listOf(
            quote("rava:SPY", LocalDate.of(2026, 12, 22), 20_000.0),
            quote("rava:SPY", LocalDate.of(2026, 12, 29), 20_140.0),
            InstrumentQuote(
                marketKey = "cafci:1402:4070",
                symbol = "ADCAP-BAL3",
                source = MarketSource.CAFCI,
                price = 5.000,
                currency = CurrencyCode.ARS,
                quoteUnit = QuoteUnit.PER_UNIT,
                date = LocalDate.of(2026, 12, 22),
                fetchedAt = 1L,
            ),
            InstrumentQuote(
                marketKey = "cafci:1402:4070",
                symbol = "ADCAP-BAL3",
                source = MarketSource.CAFCI,
                price = 5.025,
                currency = CurrencyCode.ARS,
                quoteUnit = QuoteUnit.PER_UNIT,
                date = LocalDate.of(2026, 12, 29),
                fetchedAt = 1L,
            ),
        )

        val valuation = PortfolioValuationEngine.calculate(
            movements = movements,
            fxRates = listOf(FxRate("bolsa", "MEP", 1630.0, 1630.0, 1L)),
            allQuotes = quotes,
            today = LocalDate.of(2026, 12, 29),
        )

        val spy = valuation.holdings.single { it.holding.symbol == "SPY" }
        assertEquals(36.5, spy.tna7dPercent!!, 0.05)
        assertEquals(7, spy.tna7dDays)

        val adcap = valuation.holdings.single { it.holding.symbol == "ADCAP-BAL3" }
        assertEquals(26.07, adcap.tna7dPercent!!, 0.05)
        assertEquals(7, adcap.tna7dDays)

        // Weighted average of ~50% SPY (36.5%) and ~50% ADCAP (26.07%) ≈ 31.29%
        assertEquals(31.29, valuation.stats.portfolioTna7dPercent!!, 0.15)
    }

    @Test
    fun `tna 7d handles weekend shifted quote dates and rejects stale gaps`() {
        // 9 calendar days between 20/12 and 29/12 with +0.9% return => TNA = 0.009 * 365 / 9 * 100 = 36.5%
        val weekendSeries = listOf(
            quote("rava:T15E7", LocalDate.of(2026, 12, 20), 150.0),
            quote("rava:T15E7", LocalDate.of(2026, 12, 29), 151.35),
        )
        val result = PortfolioValuationEngine.calculateTna7d(weekendSeries)
        assertEquals(36.5, result!!.first, 0.05)
        assertEquals(9, result.second)

        // Gap > 21 days must return null
        val staleSeries = listOf(
            quote("rava:T15E7", LocalDate.of(2026, 11, 1), 150.0),
            quote("rava:T15E7", LocalDate.of(2026, 12, 29), 160.0),
        )
        assertEquals(null, PortfolioValuationEngine.calculateTna7d(staleSeries))
    }

    private fun quote(key: String, date: LocalDate, price: Double) = InstrumentQuote(
        marketKey = key,
        symbol = key.substringAfter(':'),
        source = MarketSource.RAVA,
        price = price,
        currency = CurrencyCode.ARS,
        quoteUnit = QuoteUnit.PER_UNIT,
        date = date,
        fetchedAt = 1L,
    )
}
