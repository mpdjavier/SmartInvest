package com.smartinvest.domain.engine

import com.smartinvest.domain.model.AssetType
import com.smartinvest.domain.model.CurrencyCode
import com.smartinvest.domain.model.Holding
import com.smartinvest.domain.model.Wallet
import com.smartinvest.domain.model.WalletType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquiditySourcesTest {

    private val mep = 1_000.0

    @Test
    fun `emergency liquidity keeps wallets and immediate funds`() {
        val wallets = listOf(
            wallet(1, "Mercado Pago", WalletType.WALLET, 1_000_000),
            wallet(2, "Banco", WalletType.BANK, 500_000),
            wallet(3, "Bróker", WalletType.BROKER, 700_000),
            wallet(4, "Inactiva", WalletType.WALLET, 100_000, active = false),
            // 10 USD = 1.000 cents, converted at the MEP rate.
            wallet(5, "Dólares", WalletType.WALLET, 1_000, currency = CurrencyCode.USD),
        )
        val holdings = listOf(
            holding(10, "MP-ARS", AssetType.FCI, 300_000, isWallet = true),
            holding(11, "FCI T+0", AssetType.FCI, 200_000, settlementDays = 0),
            holding(12, "LECAP", AssetType.LECAP, 400_000),
        )

        val sources = LiquiditySources.build(wallets, holdings, mep)
        val emergency = LiquiditySources.emergencySources(sources)

        assertEquals(5, emergency.size)
        assertEquals(3_000_000L, LiquiditySources.liquidForEmergency(sources))
    }

    @Test
    fun `build ignores accounts without balance`() {
        val wallets = listOf(
            wallet(1, "Vacía", WalletType.WALLET, 0),
        )
        val holdings = listOf(
            holding(10, "FCI vacío", AssetType.FCI, 0, isWallet = true),
        )

        assertTrue(LiquiditySources.build(wallets, holdings, mep).isEmpty())
    }

    private fun wallet(
        id: Long,
        name: String,
        type: WalletType,
        balanceCents: Long,
        active: Boolean = true,
        currency: CurrencyCode = CurrencyCode.ARS,
    ) = Wallet(
        id = id,
        name = name,
        institution = name,
        type = type,
        currency = currency,
        balanceCents = balanceCents,
        tnaPercent = 0.0,
        remuneratedCapCents = 0L,
        isActive = active,
        rateSource = "manual",
        rateUpdatedAt = null,
        liquidityPriority = 1,
        notes = "",
    )

    private fun holding(
        id: Long,
        symbol: String,
        assetType: AssetType,
        valueCents: Long,
        isWallet: Boolean = false,
        settlementDays: Int = 1,
    ) = Holding(
        id = id,
        symbol = symbol,
        name = symbol,
        assetType = assetType,
        currency = CurrencyCode.ARS,
        currentValueCents = valueCents,
        costCents = valueCents,
        tnaPercent = null,
        maturityDate = null,
        notes = "",
        isWallet = isWallet,
        settlementDays = settlementDays,
    )
}
