package com.smartinvest.domain.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StatementParsingTest {

    @Test
    fun `parses argentine and us amount formats into cents`() {
        assertEquals(184_96L, StatementParsing.parseCents("184,96"))
        assertEquals(-70_000_00L, StatementParsing.parseCents("-70.000,00"))
        assertEquals(1_234_567_89L, StatementParsing.parseCents("1.234.567,89"))
        assertEquals(1_234_567_89L, StatementParsing.parseCents("1,234,567.89"))
        assertEquals(-278_656_000L, StatementParsing.parseCents("2,786,560.00-"))
        assertEquals(983_394_59L, StatementParsing.parseCents("$ 983.394,59"))
        assertNull(StatementParsing.parseCents("-"))
        assertNull(StatementParsing.parseCents(""))
    }

    @Test
    fun `parses quantities with up to six decimals`() {
        assertEquals(1_207_904.0, StatementParsing.parseDecimal("1,207,904.00")!!, 0.0)
        assertEquals(-37_342.38, StatementParsing.parseDecimal("-37.342,38")!!, 0.0)
        assertEquals(504_061.0, StatementParsing.parseDecimal("504,061.00")!!, 0.0)
        assertNull(StatementParsing.parseDecimal("-"))
    }

    @Test
    fun `parses both statement date formats`() {
        assertEquals(LocalDate.of(2026, 9, 1), StatementParsing.parseDate("01-09-2026"))
        assertEquals(LocalDate.of(2026, 11, 24), StatementParsing.parseDate("24/11/26"))
        assertNull(StatementParsing.parseDate(""))
    }

    @Test
    fun `detects every spelling of the account holder`() {
        assertTrue(StatementParsing.isOwnName("Ricardo Javier Nuñez"))
        assertTrue(StatementParsing.isOwnName("Ricardo Javier Nu±ez"))
        assertTrue(StatementParsing.isOwnName("RICARDO JAVIER NU#EZ"))
        assertTrue(StatementParsing.isOwnName("NUNEZ, RICARDO JAVIER"))
        assertTrue(StatementParsing.isOwnName("NUÐEZ, RICARDO JAVIER"))
        assertFalse(StatementParsing.isOwnName("Jose Daniel Acosta"))
    }

    @Test
    fun `repairs legacy encoding artefacts for display`() {
        assertEquals("Descripción", StatementParsing.display("Descripci¾n"))
        assertEquals("DÓLARES", StatementParsing.display("DËLARES"))
        assertEquals("Nuñez", StatementParsing.display("Nu±ez"))
    }

    @Test
    fun `categorizes without matching inside people names`() {
        assertEquals(
            "Transferencias",
            StatementParsing.categorize(
                "Transferencia a Bustos Claudia Noemi",
                StatementSource.MERCADO_PAGO,
            ),
        )
        assertEquals(
            "Supermercado",
            StatementParsing.categorize("Pago QR Supermercado Dia", StatementSource.MERCADO_PAGO),
        )
        assertEquals(
            "Servicios",
            StatementParsing.categorize(
                "Pago de servicios - EDET SA",
                StatementSource.GALICIA,
            ),
        )
        assertEquals(
            "Salud",
            StatementParsing.categorize(
                "Pago tienda Farmacia Del Pueblo",
                StatementSource.MERCADO_PAGO,
            ),
        )
        assertEquals(
            "Transferencias",
            StatementParsing.categorize(
                "Transferencia a Diaz Soledad Marilyn",
                StatementSource.MERCADO_PAGO,
            ),
        )
    }
}
