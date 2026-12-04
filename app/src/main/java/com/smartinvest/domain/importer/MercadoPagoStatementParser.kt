package com.smartinvest.domain.importer

import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.ExpensePaymentMethod
import java.time.LocalDate

/**
 * Parses the "RESUMEN DE CUENTA EN PESOS" section of a Mercado Pago monthly
 * statement. The USD holdings section is only used to read its closing balance.
 *
 * Two layouts coexist. In the older one the description precedes the numeric
 * row:
 * ```
 * Transferencia enviada Jose
 * 01-09-2026 176654619570 $ -70.000,00 $ 290.683,22
 * Daniel Acosta
 * ```
 * In the current one the date sits on its own line, the description spans the
 * following lines and the amounts close the operation:
 * ```
 * 01-12-2026
 * Transferencia enviada Jose
 * Daniel Acosta 191551320769 $ -70.000,00 $ 1.627.523,96
 * ```
 */
object MercadoPagoStatementParser {

    private val fullRow = Regex(
        """^(\d{2}-\d{2}-\d{4})\s*(.*?)\s+(\d{10,})\s+\$\s*(-?[\d.]+,\d{2})\s+\$\s*(-?[\d.]+,\d{2})\s*$""",
    )
    private val amountOnlyRow = Regex(
        """^(.*?)\s+(\d{10,})\s+\$\s*(-?[\d.]+,\d{2})\s+\$\s*(-?[\d.]+,\d{2})\s*$""",
    )
    private val dateOnly = Regex("""^\d{2}-\d{2}-\d{4}$""")
    private val anyDate = Regex("""\d{2}-\d{2}-\d{4}""")
    private val operationStart = Regex(
        """^(transferencia|pago|ingreso|rendimientos|cobro|compra|venta|devolucion|retiro|deposito)\b""",
    )
    private val pageNumber = Regex("""^\d+/\d+$""")

    private data class OperationRow(
        val date: LocalDate,
        val amountCents: Long,
        val externalId: String,
        val parts: MutableList<String> = mutableListOf(),
    )

    fun parse(rawText: String, fileName: String): ParsedStatement {
        val text = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val start = text.indexOf("RESUMEN DE CUENTA EN PESOS", ignoreCase = true)
        val usdStart = text.indexOf("RESUMEN DE TENENCIAS", start.coerceAtLeast(0), ignoreCase = true)
        val arsSection = when {
            start >= 0 && usdStart > start -> text.substring(start, usdStart)
            start >= 0 -> text.substring(start)
            else -> text
        }
        val usdSection = if (usdStart >= 0) text.substring(usdStart) else ""

        val rows = mutableListOf<OperationRow>()
        val prefix = mutableListOf<String>()
        var current: OperationRow? = null
        var pendingDate: LocalDate? = null

        fun flush() {
            current?.let(rows::add)
            current = null
        }

        arsSection.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || isNoise(line)) return@forEach

            val full = fullRow.find(line)
            if (full != null) {
                flush()
                val date = StatementParsing.parseDate(full.groupValues[1]) ?: return@forEach
                val amount = StatementParsing.parseCents(full.groupValues[4]) ?: return@forEach
                val row = OperationRow(date, amount, full.groupValues[3])
                row.parts += prefix
                prefix.clear()
                val inline = StatementParsing.cleanDescription(full.groupValues[2])
                if (inline.isNotBlank()) row.parts += inline
                current = row
                pendingDate = null
                return@forEach
            }

            val amountOnly = amountOnlyRow.find(line)
            if (amountOnly != null) {
                val date = pendingDate ?: current?.date ?: return@forEach
                flush()
                val amount = StatementParsing.parseCents(amountOnly.groupValues[3]) ?: return@forEach
                val row = OperationRow(date, amount, amountOnly.groupValues[2])
                row.parts += prefix
                prefix.clear()
                val inline = StatementParsing.cleanDescription(amountOnly.groupValues[1])
                if (inline.isNotBlank()) row.parts += inline
                current = row
                pendingDate = null
                return@forEach
            }

            if (dateOnly.matches(line)) {
                flush()
                pendingDate = StatementParsing.parseDate(line)
                return@forEach
            }

            val normalized = StatementParsing.normalize(line)
            if (operationStart.containsMatchIn(normalized)) {
                // A new operation description starts: close the previous one.
                flush()
                prefix += line
            } else if (current != null) {
                current!!.parts += line
            } else {
                prefix += line
            }
        }
        flush()

        val expenses = mutableListOf<StatementExpense>()
        val skipped = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        rows.forEach { row ->
            val description = StatementParsing.cleanDescription(row.parts.joinToString(" "))
            val normalized = StatementParsing.normalize(description)
            val isRendimiento = normalized.startsWith("rendimientos") || normalized.contains(" rendimientos")
            val isIncoming = normalized.startsWith("transferencia recibida") ||
                normalized.contains("transferencia recibida")
            val isOwnTransfer = normalized.contains("transferencia enviada") &&
                StatementParsing.isOwnName(description)
            val isExcludedTransfer = normalized.contains("transferencia enviada") &&
                StatementParsing.isExcludedTransferName(description)
            val isOutgoing = row.amountCents < 0L
            val isQr = normalized.contains("pago con qr")
            val isStore = normalized.contains("pago en tienda")
            val isTransfer = normalized.contains("transferencia enviada")
            val isPayment = normalized.startsWith("pago ") || normalized.contains(" pago ")
            val isPurchase = normalized.contains("compra")

            when {
                isRendimiento -> skipped += "Rendimiento del ${row.date}: no es un gasto."
                isIncoming -> skipped += "Transferencia recibida del ${row.date}: no es un gasto."
                !isOutgoing -> skipped += "Movimiento entrante del ${row.date}: no es un gasto."
                isOwnTransfer -> skipped += "Transferencia a cuenta propia del ${row.date}: se omite."
                isExcludedTransfer -> skipped += "Transferencia a un contacto excluido del ${row.date}: se omite."
                !(isTransfer || isQr || isStore || isPayment || isPurchase) -> {
                    skipped += "Movimiento \"$description\" del ${row.date}: no es un gasto reconocido."
                }
                else -> {
                    val friendly = friendlyDescription(description, isTransfer, isQr, isStore)
                    if (friendly.isBlank()) {
                        warnings += "Movimiento sin descripción el ${row.date}; se omite."
                    } else {
                        expenses += StatementExpense(
                            date = row.date,
                            description = friendly,
                            amountCents = kotlin.math.abs(row.amountCents),
                            source = StatementSource.MERCADO_PAGO,
                            categoryName = StatementParsing.categorize(friendly, StatementSource.MERCADO_PAGO),
                            paymentMethod = ExpensePaymentMethod.TRANSFER,
                            externalId = row.externalId,
                            notes = "Importado de Mercado Pago",
                        )
                    }
                }
            }
        }

        val balances = mutableListOf<StatementBalance>()
        // The closing balance belongs to the last movement, not to the report
        // generation date printed in the footer.
        val arsDate = rows.maxOfOrNull { it.date } ?: maxDateIn(arsSection)
        Regex("""Saldo final:\s*\$\s*(-?[\d.]+,\d{2})""", RegexOption.IGNORE_CASE)
            .find(arsSection)
            ?.groupValues?.getOrNull(1)
            ?.let(StatementParsing::parseCents)
            ?.let { cents ->
                if (arsDate != null) {
                    balances += StatementBalance(
                        accountKey = "MP-ARS",
                        label = "Mercado Pago (ARS)",
                        date = arsDate,
                        amountCents = cents,
                        currency = CurrencyCode.ARS,
                        source = StatementSource.MERCADO_PAGO,
                    )
                }
            }
        val usdDate = maxDateIn(usdSection) ?: arsDate
        Regex("""Saldo final:\s*US\$\s*(-?[\d.]+,\d{2})""", RegexOption.IGNORE_CASE)
            .find(usdSection)
            ?.groupValues?.getOrNull(1)
            ?.let(StatementParsing::parseCents)
            ?.let { cents ->
                if (usdDate != null) {
                    balances += StatementBalance(
                        accountKey = "MP-USD",
                        label = "Mercado Pago (USD)",
                        date = usdDate,
                        amountCents = cents,
                        currency = CurrencyCode.USD,
                        source = StatementSource.MERCADO_PAGO,
                    )
                }
            }

        return ParsedStatement(
            source = StatementSource.MERCADO_PAGO,
            fileName = fileName,
            expenses = expenses,
            balances = balances,
            skipped = skipped,
            warnings = warnings,
        )
    }

    private fun maxDateIn(section: String): LocalDate? =
        section.lineSequence()
            .filterNot { StatementParsing.normalize(it).contains("fecha de generacion") }
            .flatMap { line -> anyDate.findAll(line).asSequence() }
            .mapNotNull { StatementParsing.parseDate(it.value) }
            .maxOrNull()

    private fun friendlyDescription(
        description: String,
        isTransfer: Boolean,
        isQr: Boolean,
        isStore: Boolean,
    ): String {
        val cleaned = StatementParsing.cleanDescription(description)
        return when {
            isTransfer -> {
                val rest = Regex("""(?i)^transferencia\s+enviada\s*""").replace(cleaned, "").trim()
                if (rest.isBlank()) "Transferencia enviada" else "Transferencia a $rest"
            }
            isQr -> {
                val rest = Regex("""(?i)^pago\s+con\s+qr\s*""").replace(cleaned, "").trim()
                if (rest.isBlank()) "Pago con QR" else "Pago QR $rest"
            }
            isStore -> {
                val rest = Regex("""(?i)^pago\s+en\s+tienda\s+f[ií]sica\s*""").replace(cleaned, "").trim()
                if (rest.isBlank()) "Pago en tienda" else "Pago tienda $rest"
            }
            else -> cleaned
        }
    }

    private fun isNoise(line: String): Boolean {
        if (pageNumber.matches(line)) return true
        val normalized = StatementParsing.normalize(line)
        return normalized.contains("fecha descripcion") ||
            normalized.contains("operacion valor") ||
            normalized.contains("fecha de generacion") ||
            normalized.contains("mercado libre s.r.l") ||
            normalized.contains("mercadopago.com") ||
            normalized.contains("estas operaciones fueron realizadas") ||
            normalized.contains("de consulta en") ||
            normalized.contains("resumen de cuenta") ||
            normalized.contains("resumen de tenencias") ||
            normalized.contains("detalle de movimientos") ||
            normalized.contains("saldo inicial") ||
            normalized.contains("saldo final") ||
            normalized.contains("entradas:") ||
            normalized.contains("salidas:") ||
            normalized.contains("cvu:") ||
            normalized.contains("cuit/ cuil") ||
            normalized.contains("periodo:") ||
            normalized.startsWith("ricardo javier")
    }
}
