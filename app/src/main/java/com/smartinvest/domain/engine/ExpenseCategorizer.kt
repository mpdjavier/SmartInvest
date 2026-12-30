package com.smartinvest.domain.engine

import com.smartinvest.domain.model.ExpenseCategory
import java.text.Normalizer
import java.util.Locale

/**
 * Deterministic heuristics to classify bank/wallet movements into expense categories.
 * All matching is done on an uppercase, accent-free version of description + detail.
 */
object ExpenseCategorizer {

    fun categorize(description: String, detail: String, amountCents: Long): ExpenseCategory {
        val text = normalize("$description $detail")
        val isOutflow = amountCents < 0L

        if (text.contains("REINTEGRO") || text.contains("DEVOLUCION") || text.contains("CASHBACK")) {
            return ExpenseCategory.REFUNDS
        }
        if (text.contains("RENDIMIENTO") ||
            text.contains("INTERES") ||
            text.contains("INTERESES")
        ) {
            return ExpenseCategory.INCOME
        }

        // Transfers between the user's own accounts should never be counted as expenses.
        if (text.contains("TRANSF. CTAS PROPIAS") ||
            text.contains("TRANSF CTAS PROPIAS") ||
            (text.contains("TRANSFERENCIA DE CUENTA") && text.contains("PROPIA")) ||
            (text.contains("TRANSFERENCIA") && text.contains("BANCO DE GALICIA"))
        ) {
            return ExpenseCategory.OWN_TRANSFERS
        }
        val mentionsOwnWallet = text.contains(" UALA ") ||
            text.contains("MERCADO LIBRE SRL") ||
            text.contains("MERCADO PAGO")
        if (text.contains("TRANSFERENCIA") && mentionsOwnWallet) {
            return ExpenseCategory.OWN_TRANSFERS
        }

        // Investments, broker transfers and bond/coupon movements.
        if (text.contains("INVERTIR EN BOLSA") ||
            text.contains("ECO VALORES") ||
            text.contains("AMORTIZACION") ||
            text.contains("EVENTO CORPORATIVO") ||
            text.contains(" BONOS ") ||
            text.contains(" BONO ") ||
            text.contains("FCI") ||
            text.contains("BROKER") ||
            (text.contains("TRANSFERENCIA") && text.contains(" LINK "))
        ) {
            return ExpenseCategory.INVESTMENTS
        }

        // Credit cards.
        if (text.contains("TARJETA") ||
            text.contains("TARJ ") ||
            text.contains(" CENCOSUD") ||
            text.contains(" VISA") ||
            text.contains("MASTERCARD") ||
            text.contains(" AMEX")
        ) {
            return ExpenseCategory.CARDS
        }

        // Insurance (ALBIERO SEG, STATUS SEG, SEGURO...).
        if (text.contains("SEGURO") ||
            text.contains("ALBIERO") ||
            text.contains("STATUS SEG") ||
            text.contains(" SEG ") ||
            text.endsWith(" SEG")
        ) {
            return ExpenseCategory.INSURANCE
        }

        // Taxes, municipal fees and rent-related charges.
        if (text.contains("DGR") ||
            text.contains("INMOB") ||
            text.contains("IMPUESTO") ||
            text.contains("RENTAS") ||
            text.contains("MUNICIPALIDAD") ||
            text.contains("PATENTE") ||
            text.contains("ARBA")
        ) {
            return ExpenseCategory.TAXES
        }

        // Utilities and home services.
        if (text.contains("PAGO DE SERVICIO") ||
            text.contains("EDET") ||
            text.contains("NATURGY") ||
            text.contains("SAT SAPEM") ||
            text.contains("SMTUC") ||
            text.contains("VALLEMEDIOS") ||
            text.contains("AGUA") ||
            text.contains(" GAS ") ||
            text.contains(" LUZ ") ||
            text.contains("ELECTRIC") ||
            text.contains("INTERNET") ||
            text.contains("TELEFON") ||
            text.contains("CABLE") ||
            text.contains("EXPENSA") ||
            text.contains("ALQUILER")
        ) {
            return ExpenseCategory.SERVICES
        }

        // Retail and food.
        if (text.contains("MOSTAZA") ||
            text.contains("CASAPAN") ||
            text.contains("TIENDA") ||
            text.contains("SUPERMERCADO") ||
            text.contains(" HIPER") ||
            text.contains("CAFE") ||
            text.contains("RESTAURANT") ||
            text.contains("MCDONALD") ||
            text.contains("HAVANNA") ||
            text.contains("PANADERIA") ||
            text.contains("KIOSCO")
        ) {
            return ExpenseCategory.FOOD
        }

        // Bank fees.
        if (text.contains("COMISION") ||
            text.contains("MANTENIMIENTO") ||
            text.contains("SELLADO") ||
            text.contains("PERCEPCION")
        ) {
            return ExpenseCategory.FEES
        }

        if (text.contains("TRANSFERENCIA")) {
            return if (isOutflow) ExpenseCategory.TRANSFERS else ExpenseCategory.INCOME
        }

        return if (isOutflow) ExpenseCategory.OTHER else ExpenseCategory.INCOME
    }

    private fun normalize(raw: String): String {
        val spaced = raw
            .replace('\u00A0', ' ')
            .replace('#', 'N')
        val stripped = Normalizer.normalize(spaced, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .uppercase(Locale.ROOT)
        val collapsed = stripped.replace(Regex("\\s+"), " ").trim()
        return " $collapsed "
    }
}
