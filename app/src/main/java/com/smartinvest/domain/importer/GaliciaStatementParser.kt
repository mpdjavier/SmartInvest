package com.smartinvest.domain.importer

import com.smartinvest.domain.model.ExpensePaymentMethod

/**
 * Parses the Galicia "Caja Ahorro Pesos" export (XLSX).
 *
 * Only debit `PAGO DE SERVICIOS` rows become household expenses. Transfers to
 * own accounts, cash withdrawals, card payments, USD purchases and FIMA
 * subscriptions/redemptions are deliberately skipped.
 */
object GaliciaStatementParser {

    fun parse(rows: List<List<String>>, fileName: String): ParsedStatement {
        if (rows.isEmpty()) {
            return ParsedStatement(
                source = StatementSource.GALICIA,
                fileName = fileName,
                errors = listOf("El archivo de Galicia está vacío."),
            )
        }

        // The export has a preamble (`Fecha Actual: ...`, `Hora Actual: ...`) before
        // the real header, so match on the Débito + Movimiento columns instead of
        // only the first `Fecha` cell.
        val headerIndex = rows.indexOfFirst { row ->
            val cells = row.map(StatementParsing::normalize)
            cells.any { it.startsWith("debito") } &&
                cells.any { it.startsWith("movimiento") } &&
                cells.any { it.startsWith("fecha") }
        }
        if (headerIndex < 0) {
            return ParsedStatement(
                source = StatementSource.GALICIA,
                fileName = fileName,
                errors = listOf("No encontré el encabezado Fecha en el reporte de Galicia."),
            )
        }

        val header = rows[headerIndex].map(StatementParsing::normalize)
        val dateColumn = header.indexOfFirst { it.startsWith("fecha") }
        val movementColumn = header.indexOfFirst { it.startsWith("movimiento") }
        val debitColumn = header.indexOfFirst { it.startsWith("debito") }
        val creditColumn = header.indexOfFirst { it.startsWith("credito") }
        val balanceColumn = header.indexOfFirst { it.startsWith("saldo") }

        if (dateColumn < 0 || movementColumn < 0 || debitColumn < 0) {
            return ParsedStatement(
                source = StatementSource.GALICIA,
                fileName = fileName,
                errors = listOf("El reporte de Galicia no tiene las columnas Fecha / Movimiento / Débito."),
            )
        }

        val expenses = mutableListOf<StatementExpense>()
        val skipped = mutableListOf<String>()
        var balanceDate: java.time.LocalDate? = null
        var balanceCents: Long? = null

        rows.drop(headerIndex + 1).forEachIndexed { index, row ->
            val line = headerIndex + index + 2
            if (row.all { it.isBlank() }) return@forEachIndexed

            // The export lists the newest movement first, so the first row of the
            // maximum date carries the closing balance.
            val rowDate = StatementParsing.parseDate(row.getOrNull(dateColumn))
            if (rowDate != null && balanceColumn >= 0 &&
                (balanceDate == null || rowDate > balanceDate!!)
            ) {
                val saldo = StatementParsing.parseCents(row.getOrNull(balanceColumn))
                if (saldo != null) {
                    balanceDate = rowDate
                    balanceCents = saldo
                }
            }

            val movement = row.getOrNull(movementColumn).orEmpty()
            val normalizedMovement = StatementParsing.normalize(movement)
            if (!normalizedMovement.contains("pago de servicios")) {
                return@forEachIndexed
            }

            // Galicia exports the debit column as a negative amount (`-20.694,35`).
            val debit = kotlin.math.abs(
                StatementParsing.parseCents(row.getOrNull(debitColumn)) ?: 0L,
            )
            val credit = kotlin.math.abs(
                if (creditColumn >= 0) {
                    StatementParsing.parseCents(row.getOrNull(creditColumn)) ?: 0L
                } else {
                    0L
                },
            )
            if (debit == 0L || credit > 0L) {
                skipped += "Fila $line: el pago de servicios no tiene débito."
                return@forEachIndexed
            }

            val date = StatementParsing.parseDate(row.getOrNull(dateColumn))
            if (date == null) {
                skipped += "Fila $line: fecha inválida."
                return@forEachIndexed
            }

            val service = movement.split('/', '\n', '\r')
                .map { StatementParsing.cleanDescription(it) }
                .firstOrNull { part ->
                    part.isNotBlank() &&
                        !StatementParsing.normalize(part).contains("pago de servicios") &&
                        !StatementParsing.normalize(part).contains("a001")
                }
                .orEmpty()

            // Some card issuers appear as `PAGO DE SERVICIOS / TARJ ...`; they are
            // still card payments and would duplicate the individual purchases.
            val serviceKey = StatementParsing.normalize(service)
            val isCardPayment = listOf(
                "tarj", "visa", "master", "amex", "cencosud", "naranja", "cabal",
            ).any { serviceKey.contains(it) }
            if (isCardPayment) {
                skipped += "Fila $line: pago de tarjeta ($service), se omite."
                return@forEachIndexed
            }

            val description = if (service.isBlank()) {
                "Pago de servicios"
            } else {
                "Pago de servicios - $service"
            }

            expenses += StatementExpense(
                date = date,
                description = description,
                amountCents = debit,
                source = StatementSource.GALICIA,
                categoryName = StatementParsing.categorize(description, StatementSource.GALICIA),
                paymentMethod = ExpensePaymentMethod.TRANSFER,
                externalId = "${date}_${debit}_${StatementParsing.compact(service)}",
                notes = "Importado de Banco Galicia",
            )
        }

        return ParsedStatement(
            source = StatementSource.GALICIA,
            fileName = fileName,
            expenses = expenses,
            balances = if (balanceDate != null && balanceCents != null) {
                listOf(
                    StatementBalance(
                        accountKey = "GALICIA-ARS",
                        label = "Caja de Ahorro ARS (Galicia)",
                        date = balanceDate!!,
                        amountCents = balanceCents!!,
                        currency = com.smartinvest.domain.model.CurrencyCode.ARS,
                        source = StatementSource.GALICIA,
                    ),
                )
            } else {
                emptyList()
            },
            skipped = skipped,
        )
    }
}
