package com.smartinvest.domain.model

import java.time.LocalDate

/** Operation kind for broker movements parsed from statements or spreadsheets. */
object BrokerOperation {
    const val INICIO = "INICIO"
    const val COMPRA = "COMPRA"
    const val VENTA = "VENTA"
    const val SSMF = "SSMF"
    const val LRSM = "LRSM"
    const val AMORT = "AMORT"
    const val DIV = "DIV"
    const val RENTA = "RENTA"

    fun isOpening(op: String): Boolean = op.equals(INICIO, ignoreCase = true)
    fun isDividendOrCoupon(op: String): Boolean =
        op.equals(DIV, ignoreCase = true) || op.equals(RENTA, ignoreCase = true)

    fun isBuyLike(op: String): Boolean = op.uppercase() in setOf(INICIO, COMPRA, "CPRA", SSMF, "LSFW")
    fun isSellLike(op: String): Boolean = op.uppercase() in setOf(VENTA, "VTAS", LRSM, "LRFW", AMORT)

    fun displayLabel(op: String): String = when (op.uppercase()) {
        INICIO -> "Posición inicial"
        COMPRA, "CPRA" -> "Compra"
        VENTA, "VTAS" -> "Venta"
        SSMF, "LSFW" -> "Suscripción FCI"
        LRSM, "LRFW" -> "Rescate FCI"
        AMORT -> "Amortización"
        DIV -> "Dividendo"
        RENTA -> "Renta / Cupón"
        else -> op
    }
}

data class BrokerMovementInput(
    val symbol: String,
    val speciesName: String,
    val date: LocalDate,
    val operationCode: String,
    val signedAmountCents: Long,
    val quantity: Double?,
    val price: Double?,
    val currency: CurrencyCode,
    val source: String,
    val fileName: String,
)
