package com.smartinvest.domain.importer

import com.smartinvest.data.importer.XlsxReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GaliciaStatementParserTest {

    private val rows = listOf(
        listOf("Banco Galicia - Caja Ahorro Pesos"),
        listOf("Nro. de Cuenta: ...2393741"),
        listOf("Fecha Actual: 30/11/2026"),
        listOf(
            "Fecha",
            "Movimiento",
            "Débito",
            "Crédito",
            "Saldo Parcial",
            "Comentarios",
        ),
        listOf(
            "30/11/2026",
            " PAGO DE SERVICIOS /  DGR TUC INMOB /  250273595100 /  4425XXXXXXXXXX09 /  A001",
            "-20.694,35",
            "0,00",
            "0",
            "",
        ),
        listOf(
            "30/11/2026",
            " TRANSFERENCIA DE CUENTA PROPIA /  RICARDO JAVIER NUNEZ /  20264460795 /  VARIOS",
            "0,00",
            "18.844,60",
            "20694,35",
            "",
        ),
        listOf(
            "27/11/2026",
            " PAGO DE SERVICIOS /  EDET SA /  060051249 00 /  4425XXXXXXXXXX09 /  A001",
            "-134.690,00",
            "0,00",
            "0",
            "",
        ),
        listOf(
            "25/11/2026",
            " PAGO DE SERVICIOS /  TARJ CENCOSUD /  123456 /  4425XXXXXXXXXX09 /  A001",
            "-196.360,48",
            "0,00",
            "0",
            "",
        ),
        listOf(
            "25/11/2026",
            " TRANSF. CTAS PROPIAS /  Ricardo Javier Nunez /  20264460795 /  VARIOS",
            "-320.795,15",
            "0,00",
            "1",
            "",
        ),
        listOf(
            "25/11/2026",
            " Compra venta de dolares /  NU#EZ RICARDO JAVIER /  Cotizacion: 1630",
            "-4.699.990,90",
            "0,00",
            "320796,15",
            "",
        ),
        listOf(
            "20/11/2026",
            " PAGO TARJETA MASTER /  OPERACION 0092640861",
            "-247.282,15",
            "0,00",
            "0",
            "",
        ),
        listOf(
            "19/11/2026",
            " SUSCRIPCION FIMA /  FCI Money Market",
            "-50.000,00",
            "0,00",
            "0",
            "",
        ),
        listOf(
            "24/11/2026",
            " EXTRACCION CAJERO /  4425XXXXXXXXXX09 /  A591",
            "-60.000,00",
            "0,00",
            "0",
            "",
        ),
    )

    @Test
    fun `imports only debit service payments`() {
        val parsed = GaliciaStatementParser.parse(rows, "galicia.xlsx")

        assertTrue(parsed.errors.isEmpty())
        assertEquals(2, parsed.expenses.size)

        val dgr = parsed.expenses.first()
        assertEquals(LocalDate.of(2026, 11, 30), dgr.date)
        assertEquals(20_694_35L, dgr.amountCents)
        assertEquals("Pago de servicios - DGR TUC INMOB", dgr.description)
        assertEquals("Servicios", dgr.categoryName)

        val edet = parsed.expenses.last()
        assertEquals(134_690_00L, edet.amountCents)
        assertEquals("Pago de servicios - EDET SA", edet.description)
    }

    @Test
    fun `ignores transfers withdrawals cards and fima`() {
        val parsed = GaliciaStatementParser.parse(rows, "galicia.xlsx")
        val total = parsed.expenses.sumOf { it.amountCents }
        assertEquals(155_384_35L, total)
        assertTrue(parsed.expenses.none { it.amountCents == 320_795_15L })
        assertTrue(parsed.expenses.none { it.amountCents == 247_282_15L })
        assertTrue(parsed.expenses.none { it.amountCents == 196_360_48L })
        assertTrue(parsed.expenses.none { it.amountCents == 50_000_00L })
        assertTrue(parsed.expenses.none { it.amountCents == 60_000_00L })
    }

    @Test
    fun `reads the closing balance from the first row of the latest date`() {
        val parsed = GaliciaStatementParser.parse(rows, "galicia.xlsx")
        val balance = parsed.balances.single { it.accountKey == "GALICIA-ARS" }
        assertEquals(LocalDate.of(2026, 11, 30), balance.date)
        assertEquals(0L, balance.amountCents)
    }

    @Test
    fun `reads galicia namespaced xlsx and multiline movement cells`() {
        val bytes = buildGaliciaNamespacedXlsx()
        val sheets = XlsxReader.read(bytes)
        assertEquals(1, sheets.size)

        val parsed = GaliciaStatementParser.parse(sheets.first().rows, "galicia.xlsx")
        assertTrue(parsed.errors.isEmpty())
        assertEquals(2, parsed.expenses.size)
        assertEquals("Pago de servicios - DGR TUC INMOB", parsed.expenses[0].description)
        assertEquals(20_694_35L, parsed.expenses[0].amountCents)
        assertEquals("Pago de servicios - EDET SA", parsed.expenses[1].description)
        assertEquals(134_690_00L, parsed.expenses[1].amountCents)

        val realZip = File(System.getenv("LOCALAPPDATA"), "Temp/opencode/galicia-xlsx/g.zip")
        if (realZip.exists()) {
            val realRows = XlsxReader.read(realZip.readBytes()).first().rows
            val realParsed = GaliciaStatementParser.parse(realRows, "galicia.xlsx")
            assertTrue(realParsed.errors.isEmpty())
            assertEquals(28, realParsed.expenses.size)
            assertEquals(1_388_528_57L, realParsed.expenses.sumOf { it.amountCents })
        }
    }

    private fun buildGaliciaNamespacedXlsx(): ByteArray {
        val workbook = """
            <?xml version="1.0" encoding="utf-8"?>
            <x:workbook xmlns:x="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <x:sheets>
                    <x:sheet name="Cuentas" sheetId="1" r:id="R1" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" />
                </x:sheets>
            </x:workbook>
        """.trimIndent()
        val rels = """
            <?xml version="1.0" encoding="utf-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="/xl/worksheets/sheet1.xml" Id="R1" />
            </Relationships>
        """.trimIndent()
        val sheet = """
            <?xml version="1.0" encoding="utf-8"?>
            <x:worksheet xmlns:x="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <x:sheetData>
                    <x:row r="1"><x:c s="0" t="str"><x:v>Banco Galicia - Caja Ahorro Pesos</x:v></x:c></x:row>
                    <x:row r="2"><x:c s="0" t="str"><x:v>Fecha</x:v></x:c><x:c s="0" t="str"><x:v>Movimiento</x:v></x:c><x:c s="0" t="str"><x:v>Débito</x:v></x:c><x:c s="0" t="str"><x:v>Crédito</x:v></x:c></x:row>
                    <x:row r="3"><x:c s="0" t="str"><x:v>30/11/2026</x:v></x:c><x:c s="0" t="str"><x:v> PAGO DE SERVICIOS&#10; DGR TUC INMOB&#10; 250273595100&#10; A001</x:v></x:c><x:c s="0" t="str"><x:v>-20.694,35</x:v></x:c><x:c s="0" t="str"><x:v>0,00</x:v></x:c></x:row>
                    <x:row r="4"><x:c s="0" t="str"><x:v>27/11/2026</x:v></x:c><x:c s="0" t="str"><x:v> PAGO DE SERVICIOS&#10; EDET SA&#10; 060051249 00&#10; A001</x:v></x:c><x:c s="0" t="str"><x:v>-134.690,00</x:v></x:c><x:c s="0" t="str"><x:v>0,00</x:v></x:c></x:row>
                </x:sheetData>
            </x:worksheet>
        """.trimIndent()

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun entry(path: String, content: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("xl/workbook.xml", workbook)
            entry("xl/_rels/workbook.xml.rels", rels)
            entry("xl/worksheets/sheet1.xml", sheet)
        }
        return out.toByteArray()
    }
}
