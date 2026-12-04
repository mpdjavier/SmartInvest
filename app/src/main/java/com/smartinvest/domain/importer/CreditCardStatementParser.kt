package com.smartinvest.domain.importer

import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.ExpensePaymentMethod
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToLong

/**
 * Parses the Galicia Visa / Mastercard credit-card statement.
 *
 * Both brands share the same layout:
 * ```
 * Tarjeta Crédito MASTERCARD BLACK
 * 15-Oct-26 23-Oct-26 12-Nov-26 20-Nov-26 17-Dic-26 28-Dic-26
 * ...
 * 15-Oct-26 PEDIDOSYA*MCDONALDS PJ   00604 21.613,00
 * 19-Ago-26 MOD*BRADEL DEL PUE 03/06 08191 3.482,41
 * IMPUESTO DE SELLOS                 2.448,34
 * TOTAL A PAGAR 247.282,15
 * ```
 *
 * The third date of the header is the current closing date and the fourth is
 * the due date. Purchases are charged as `CREDIT` expenses; an installment
 * purchase stores the total (`installment amount × count`) and anchors the first
 * installment to the statement period. USD purchases and refunds are netted per
 * card/date/description and converted to ARS at [USD_ARS_RATE], matching the
 * rate used by the historical seed.
 */
object CreditCardStatementParser {

    /** Implicit BNA seller rate observed in the Visa statement. */
    const val USD_ARS_RATE = 1542.00

    private val dateRow = Regex("""^(\d{2}-[A-Za-z0-9]{2,4}-\d{2,4})\s+(.*)$""")
    private val datesLine = Regex(
        """^(\d{2}-[A-Za-z0-9]{2,4}-\d{2,4})\s+(\d{2}-[A-Za-z0-9]{2,4}-\d{2,4})\s+""" +
            """(\d{2}-[A-Za-z0-9]{2,4}-\d{2,4})\s+(\d{2}-[A-Za-z0-9]{2,4}-\d{2,4})\s+""" +
            """(\d{2}-[A-Za-z0-9]{2,4}-\d{2,4})\s+(\d{2}-[A-Za-z0-9]{2,4}-\d{2,4})\s*$""",
    )
    private val statementNumber = Regex("""Resumen\s*N[°º]?\s*([A-Z0-9]+)""", RegexOption.IGNORE_CASE)
    private val totalRegex = Regex("""TOTAL A PAGAR\s+(-?[\d.]+,\d{2})""", RegexOption.IGNORE_CASE)
    private val moneyRegex = Regex("""-?\d[\d.,]*,\d{2}""")
    private val cuotaRegex = Regex("""^(\d{1,2})/(\d{1,2})$""")
    private val comprobanteRegex = Regex("""^\d{4,6}$""")
    private val markers = setOf("*", "K", "F", "E")

    private val skipWords = listOf(
        "saldo", "su pago", "total", "subtotal", "impuesto de sellos", "db.rg", "dev.imp",
        "cuota del mes", "compras del mes", "detalle", "fecha", "pago minimo", "tarjeta",
        "plan v", "cftea", "cuotas a vencer", "vencimiento", "limite", "tasa", "cft",
        "consolidado", "referencia", "comprobante", "pesos", "dolares", "resumen",
        "debitaremos", "opciones de financiacion", "informacion",
    )

    private data class CardRow(
        val date: LocalDate,
        val description: String,
        val comprobante: String,
        val installmentNumber: Int,
        val installments: Int,
        val amountCents: Long,
        val currency: CurrencyCode,
    )

    fun parse(rawText: String, fileName: String): ParsedStatement {
        val text = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val normalizedText = StatementParsing.normalize(text)
        val isMastercard = normalizedText.contains("mastercard")
        val isVisa = normalizedText.contains("visa")
        val brand = when {
            isMastercard -> "MASTERCARD"
            isVisa -> "VISA"
            else -> ""
        }
        val cardName = when {
            isMastercard -> "Mastercard Black"
            isVisa -> "Visa Galicia"
            else -> "Tarjeta de crédito"
        }

        val headerDates = text.lineSequence()
            .map { it.trim() }
            .firstOrNull { datesLine.matches(it) }
            ?.let { datesLine.find(it) }
        val closingDate = headerDates?.groupValues?.getOrNull(3)?.let(StatementParsing::parseCardDate)
        val dueDate = headerDates?.groupValues?.getOrNull(4)?.let(StatementParsing::parseCardDate)
        if (closingDate == null) {
            return ParsedStatement(
                source = StatementSource.CREDIT_CARD,
                fileName = fileName,
                errors = listOf("No pude leer las fechas de cierre y vencimiento del resumen de tarjeta."),
            )
        }
        val statementNo = statementNumber.find(text)?.groupValues?.getOrNull(1).orEmpty()
        val totalCents = totalRegex.find(text)?.groupValues?.getOrNull(1)
            ?.let(StatementParsing::parseCents) ?: 0L
        val currentInstallmentMonth = if (closingDate.dayOfMonth <= 5) {
            YearMonth.from(closingDate).minusMonths(1)
        } else {
            YearMonth.from(closingDate)
        }

        val rows = mutableListOf<CardRow>()
        val taxes = mutableListOf<StatementExpense>()
        val warnings = mutableListOf<String>()

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            if (StatementParsing.normalize(line).contains("impuesto de sellos")) {
                val cents = moneyRegex.findAll(line)
                    .mapNotNull { StatementParsing.parseCents(it.value) }
                    .lastOrNull()
                if (cents != null && cents > 0) {
                    taxes += StatementExpense(
                        date = closingDate,
                        description = "Impuesto de sellos - $cardName",
                        amountCents = cents,
                        source = StatementSource.CREDIT_CARD,
                        categoryName = "Servicios",
                        paymentMethod = ExpensePaymentMethod.CREDIT,
                        cardName = cardName,
                        cardBrand = brand,
                        installments = 1,
                        firstInstallmentMonth = YearMonth.from(closingDate),
                        cardClosingDate = closingDate,
                        cardDueDate = dueDate,
                        notes = "Importado de resumen $cardName",
                    )
                }
                return@forEach
            }

            val match = dateRow.find(line) ?: return@forEach
            val date = StatementParsing.parseCardDate(match.groupValues[1]) ?: return@forEach
            val rest = match.groupValues[2].trim()
            if (rest.isEmpty()) return@forEach
            val normalizedRest = StatementParsing.normalize(rest)
            if (skipWords.any { normalizedRest.contains(it) }) return@forEach
            if (moneyRegex.find(rest) == null) return@forEach

            val tokens = rest.split(Regex("""\s+"""))
            val usdIndex = tokens.indexOfFirst { it.equals("USD", ignoreCase = true) }
            val isUsd = usdIndex >= 0
            val comprobante: String
            val amountCents: Long
            val descriptionTokens: List<String>
            val cuota: MatchResult?

            if (isUsd) {
                val after = tokens.drop(usdIndex + 1)
                val comprobanteIndex = after.indexOfFirst { comprobanteRegex.matches(it) }
                if (comprobanteIndex < 0) return@forEach
                comprobante = after[comprobanteIndex]
                amountCents = after.lastOrNull { moneyRegex.matches(it) }
                    ?.let(StatementParsing::parseCents) ?: return@forEach
                descriptionTokens = tokens.take(usdIndex)
                cuota = null
            } else {
                val comprobanteIndex = tokens.indexOfLast { comprobanteRegex.matches(it) }
                if (comprobanteIndex < 0) return@forEach
                comprobante = tokens[comprobanteIndex]
                val amounts = tokens.drop(comprobanteIndex + 1).filter { moneyRegex.matches(it) }
                if (amounts.isEmpty()) return@forEach
                amountCents = StatementParsing.parseCents(amounts.last()) ?: return@forEach
                val before = tokens.take(comprobanteIndex)
                cuota = before.lastOrNull { cuotaRegex.matches(it) }?.let(cuotaRegex::find)
                descriptionTokens = before
            }

            val installmentNumber = cuota?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            val installments = cuota?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 1

            val description = StatementParsing.cleanDescription(
                descriptionTokens.filterNot { token ->
                    token in markers ||
                        token.equals("USD", ignoreCase = true) ||
                        cuotaRegex.matches(token)
                }.joinToString(" "),
            )
            if (description.isBlank()) return@forEach
            if (!isUsd && amountCents < 0) return@forEach

            rows += CardRow(
                date = date,
                description = description,
                comprobante = comprobante,
                installmentNumber = installmentNumber,
                installments = installments,
                amountCents = amountCents,
                currency = if (isUsd) CurrencyCode.USD else CurrencyCode.ARS,
            )
        }

        val expenses = mutableListOf<StatementExpense>()

        // ARS rows: one expense per purchase, total = installment × count. When
        // two statements overlap, keep the earliest installment number.
        val arsByKey = linkedMapOf<String, CardRow>()
        rows.filter { it.currency == CurrencyCode.ARS }.forEach { row ->
            val key = "${row.date}|${row.description}|${row.comprobante}|${row.installments}"
            val existing = arsByKey[key]
            if (existing == null || row.installmentNumber < existing.installmentNumber) {
                arsByKey[key] = row
            }
        }
        arsByKey.values.forEach { row ->
            val total = row.amountCents * row.installments
            val firstMonth = currentInstallmentMonth.minusMonths((row.installmentNumber - 1).toLong())
            expenses += StatementExpense(
                date = row.date,
                description = row.description,
                amountCents = total,
                source = StatementSource.CREDIT_CARD,
                categoryName = StatementParsing.categorize(row.description, StatementSource.CREDIT_CARD),
                paymentMethod = ExpensePaymentMethod.CREDIT,
                externalId = row.comprobante,
                notes = "Importado de resumen $cardName",
                cardName = cardName,
                cardBrand = brand,
                installments = row.installments,
                firstInstallmentMonth = firstMonth,
                cardClosingDate = closingDate,
                cardDueDate = dueDate,
            )
        }

        // USD rows: net purchases and refunds per card/date/description.
        val usdByKey = linkedMapOf<String, CardRow>()
        rows.filter { it.currency == CurrencyCode.USD }.forEach { row ->
            val key = "${row.date}|${row.description}"
            val existing = usdByKey[key]
            usdByKey[key] = if (existing == null) {
                row
            } else {
                existing.copy(amountCents = existing.amountCents + row.amountCents)
            }
        }
        usdByKey.values.forEach { row ->
            if (row.amountCents <= 0L) return@forEach
            val totalArs = (row.amountCents * USD_ARS_RATE).roundToLong()
            expenses += StatementExpense(
                date = row.date,
                description = "${row.description} (USD)",
                amountCents = totalArs,
                source = StatementSource.CREDIT_CARD,
                categoryName = StatementParsing.categorize(row.description, StatementSource.CREDIT_CARD),
                paymentMethod = ExpensePaymentMethod.CREDIT,
                externalId = row.comprobante,
                notes = "Importado de resumen $cardName (USD, TC 1542,00)",
                cardName = cardName,
                cardBrand = brand,
                installments = 1,
                firstInstallmentMonth = currentInstallmentMonth,
                cardClosingDate = closingDate,
                cardDueDate = dueDate,
            )
        }

        expenses += taxes
        if (expenses.isEmpty()) {
            warnings += "No encontré compras en el resumen de $cardName."
        }

        val card = StatementCard(
            brand = brand,
            cardName = cardName,
            statementNumber = statementNo,
            closingDate = closingDate,
            dueDate = dueDate ?: closingDate,
            totalCents = totalCents,
            currency = CurrencyCode.ARS,
            source = StatementSource.CREDIT_CARD,
        )

        return ParsedStatement(
            source = StatementSource.CREDIT_CARD,
            fileName = fileName,
            expenses = expenses,
            card = card,
            warnings = warnings,
        )
    }
}
