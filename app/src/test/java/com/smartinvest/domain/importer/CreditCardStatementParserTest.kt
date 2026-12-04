package com.smartinvest.domain.importer

import com.smartinvest.domain.model.CurrencyCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CreditCardStatementParserTest {

    private val mastercard = """
        Resumen N° 027032099478
        Tarjeta Crédito MASTERCARD BLACK
        NU&EZ,RICARDO JAVIER  CONSUMIDOR FINAL         CUIT Banco: 30-50000173-5
        15-Oct-26 23-Oct-26 12-Nov-26 20-Nov-26 17-Dic-26 28-Dic-26
        CONSOLIDADO PESOS DÓLARES
        SALDO ANTERIOR 483.865,41 -1,01
        23-Oct-26 SU PAGO                          -483.865,41 -483.865,41
        15-Oct-26 PEDIDOSYA*MCDONALDS PJ   00604 21.613,00
        19-Ago-26 MOD*BRADEL DEL PUE 03/06 08191 3.482,41
        04-Nov-26 MERPAGO*MERCADOLIBRE 01/06 08828 12.404,40
        IMPUESTO DE SELLOS               2.448,34
        TOTAL A PAGAR 247.282,15 -1,01
    """.trimIndent()

    private val visa = """
        Resumen N° VI00000000012028794
        Tarjeta Crédito VISA
        RICARDO JAVIER NU#EZ           Consumidor Final CUIT Banco: 30-50000173-5
        29-Oct-26 11-Nov-26 26-Nov-26 04-Dic-26 30-Dic-26 08-Ene-27
        DETALLE DEL CONSUMO
        FECHA REFERENCIA CUOTA COMPROBANTE PESOS DÓLARES
        03-10-26 F mytrip_1153072627         USD    1.544,71 463241 1.544,71
        03-10-26 K mytrip_1153072627         USD      790,51 095219 -790,51
        05-10-26 E BKG*HOTEL AT BOOKING.C    USD      136,74 001046 136,74
        26-11-26  IMPUESTO DE SELLOS        ${'$'} 2.821,93
        TOTAL A PAGAR 285.014,72 0,00
    """.trimIndent()

    @Test
    fun `reads the mastercard header and installment purchases`() {
        val parsed = CreditCardStatementParser.parse(mastercard, "resumen.pdf")

        assertTrue(parsed.errors.isEmpty())
        val card = requireNotNull(parsed.card)
        assertEquals("Mastercard Black", card.cardName)
        assertEquals("MASTERCARD", card.brand)
        assertEquals(LocalDate.of(2026, 11, 12), card.closingDate)
        assertEquals(LocalDate.of(2026, 11, 20), card.dueDate)
        assertEquals(247_282_15L, card.totalCents)

        val bradel = parsed.expenses.single { it.description.contains("BRADEL") }
        assertEquals(3_482_41L * 6, bradel.amountCents)
        assertEquals(6, bradel.installments)
        assertEquals(YearMonth.of(2026, 9), bradel.firstInstallmentMonth)
        assertEquals("08191", bradel.externalId)

        val tax = parsed.expenses.single { it.description.startsWith("Impuesto de sellos") }
        assertEquals(2_448_34L, tax.amountCents)
        assertEquals(LocalDate.of(2026, 11, 12), tax.date)
    }

    @Test
    fun `nets usd purchases and refunds and converts to pesos`() {
        val parsed = CreditCardStatementParser.parse(visa, "resumen.pdf")

        assertTrue(parsed.errors.isEmpty())
        val mytrip = parsed.expenses.single { it.description.contains("mytrip") }
        assertEquals(CurrencyCode.ARS, mytrip.currency)
        // (1.544,71 - 790,51) USD × 1.542,00 = 1.162.976,40
        assertEquals(116_297_640L, mytrip.amountCents)
        assertEquals("mytrip_1153072627 (USD)", mytrip.description)

        val booking = parsed.expenses.single { it.description.contains("BOOKING") }
        assertEquals(21_085_308L, booking.amountCents)
    }
}
