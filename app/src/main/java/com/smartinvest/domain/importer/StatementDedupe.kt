package com.smartinvest.domain.importer

import com.smartinvest.domain.engine.HoldingMovement
import java.util.Locale
import kotlin.math.abs

/**
 * Pure duplicate detection for statement imports.
 *
 * The same report is often downloaded twice (or two monthly reports overlap),
 * so the importer must recognise an expense or a holding movement it already
 * has without ever overwriting the existing record. The rules live here, away
 * from Room and Android, so they can be unit-tested.
 */
object StatementDedupe {

    private val nonWord = Regex("[^a-z0-9 ]")
    private val whitespace = Regex("\\s+")

    /**
     * Words that appear in almost every imported description, so an overlap
     * between them does not prove the two expenses are the same.
     */
    private val genericTokens = setOf(
        "pago", "servicios", "servicio", "transferencia", "enviada", "recibida", "con",
        "tienda", "fisica", "física", "importado", "banco", "galicia", "mercado", "de",
        "del", "la", "los", "las", "por", "para",
    )

    /**
     * Normalized text used only for comparisons; the original text is kept for
     * display. `&` becomes `a` to mirror how the historical seed cleaned merchant
     * names (`ESPA&A` → `ESPAAA`), so the same purchase matches after a re-import.
     */
    fun searchable(text: String): String =
        StatementParsing.normalize(text)
            .replace("&", "a")
            .replace(nonWord, " ")
            .replace(whitespace, " ")
            .trim()

    fun expenseKey(expense: StatementExpense): String =
        if (expense.source == StatementSource.CREDIT_CARD) {
            // The comprobante identifies the same purchase across overlapping
            // statements even when the per-installment amount differs by cents.
            // Tax lines have no comprobante, so the amount keeps them apart.
            val identity = expense.externalId.ifBlank { expense.amountCents.toString() }
            "card|${searchable(expense.cardName)}|${expense.date}|" +
                "${searchable(expense.description)}|${expense.installments}|$identity"
        } else {
            "${expense.date}|${expense.amountCents}|${searchable(expense.description)}"
        }

    /**
     * Compares two descriptions that already share the same date and amount.
     * Exact matches, containment and a two-token overlap are accepted; the
     * amount tolerance is handled by the caller.
     */
    fun matchesExpenseDescription(candidate: String, existing: String): Boolean {
        val left = searchable(candidate)
        val right = searchable(existing)
        if (left.isEmpty() || right.isEmpty()) return false
        if (left == right) return true
        if (left.length >= 4 && right.length >= 4 &&
            (left.contains(right) || right.contains(left))
        ) {
            return true
        }
        val leftTokens = meaningfulTokens(left)
        val rightTokens = meaningfulTokens(right)
        return leftTokens.intersect(rightTokens).size >= 2
    }

    /**
     * A credit-card purchase is the same when it falls on the same date, has the
     * same description and the same installment count. The amount is deliberately
     * ignored: the statement total and the stored total can differ by a few cents
     * (e.g. `MOD*BRADEL DEL PUE` stores `3.482,44` on the first installment and
     * `3.482,41` on the next ones).
     *
     * Callers must consume each existing expense at most once, so two identical
     * purchases on the same day are not collapsed into one.
     */
    fun matchesCardExpense(
        candidate: StatementExpense,
        existingDateEpochDay: Long,
        existingDescription: String,
        existingInstallments: Int,
    ): Boolean {
        if (existingDateEpochDay != candidate.date.toEpochDay()) return false
        if (existingInstallments != candidate.installments) return false
        return matchesExpenseDescription(candidate.description, existingDescription)
    }

    fun movementKey(holdingId: Long, movement: StatementAssetMovement): String {
        val sign = if (movement.signedAmountCents >= 0L) "+" else "-"
        val quantity = movement.quantity
            ?.let { value -> String.format(Locale.US, "%.4f", value) }
            .orEmpty()
        return "$holdingId|${movement.date}|$sign|$quantity"
    }

    /**
     * Two movements are the same when they fall on the same date and share the
     * direction. Quantity is the strongest signal; when one side lacks it, the
     * amount is compared with a 1% / one-peso tolerance.
     */
    fun matchesMovement(existing: HoldingMovement, candidate: StatementAssetMovement): Boolean {
        if (existing.date != candidate.date) return false
        val existingPositive = existing.signedAmountCents >= 0L
        val candidatePositive = candidate.signedAmountCents >= 0L
        if (existingPositive != candidatePositive) return false

        val candidateQuantity = candidate.quantity
        val existingQuantity = existing.quantity
        if (candidateQuantity != null && existingQuantity != null) {
            return abs(candidateQuantity - existingQuantity) <= 0.01
        }
        val candidateAmount = abs(candidate.signedAmountCents.toDouble())
        val existingAmount = abs(existing.signedAmountCents.toDouble())
        val tolerance = maxOf(100.0, candidateAmount * 0.01)
        return abs(candidateAmount - existingAmount) <= tolerance
    }

    private fun meaningfulTokens(value: String): Set<String> =
        value.split(' ')
            .filter { it.length >= 4 && it !in genericTokens }
            .toSet()
}
