package com.smartinvest.domain.engine

import com.smartinvest.core.money.MoneyMath
import com.smartinvest.domain.model.AllocationBucket
import com.smartinvest.domain.model.AppSettings
import com.smartinvest.domain.model.CarryRiskBand
import com.smartinvest.domain.model.SalaryAllocationLine
import com.smartinvest.domain.model.SalaryPlan
import java.time.YearMonth

/**
 * Salary flow:
 * net salary − liquidity reserve = investable remainder.
 *
 * The liquidity reserve is the larger of the configured 24/7 reserve and the
 * monthly fixed-expense cushion estimated from imported bank statements (when
 * [AppSettings.useExpenseCushion] is enabled).
 *
 * The remainder follows the 5-line scheme. The peso sleeve is split between the
 * carry FCI (T+1) and fixed-rate letters; the dollar sleeve between direct MEP
 * and sovereign bonds as the floor. The peso/dollar split comes from the
 * risk-adjusted target of the carry semaphore when available.
 */
object SalaryAllocationPlanner {

    fun plan(
        month: YearMonth,
        netSalaryCents: Long,
        settings: AppSettings,
        targetPesoPercent: Double = settings.rebalanceTargetPesoPercent.toDouble(),
        band: CarryRiskBand? = null,
        fixedExpenseCushionCents: Long = 0L,
    ): SalaryPlan {
        val salary = netSalaryCents.coerceAtLeast(0L)
        val configuredLiquidity = settings.salaryLiquidityCents.coerceAtLeast(0L)
        val cushion = fixedExpenseCushionCents.coerceAtLeast(0L)
        val effectiveCushion = if (settings.useExpenseCushion) cushion else 0L
        val liquidity = maxOf(configuredLiquidity, effectiveCushion).coerceAtMost(salary)
        val usesCushion = effectiveCushion > configuredLiquidity && effectiveCushion > 0L
        val investable = (salary - liquidity).coerceAtLeast(0L)

        val pesoPercent = targetPesoPercent.coerceIn(0.0, 100.0)
        val pesoCents = (investable * pesoPercent / 100.0).toLong().coerceIn(0L, investable)
        val dollarCents = investable - pesoCents

        val pesoWeights = safeWeights(settings.salaryFciPercent, settings.salaryLecapPercent)
        val dollarWeights = safeWeights(settings.salaryMepPercent, settings.salaryBondPercent)
        val pesoParts = MoneyMath.allocateByWeights(pesoCents, pesoWeights)
        val dollarParts = MoneyMath.allocateByWeights(dollarCents, dollarWeights)

        val pesoDisplay = displayPercents(pesoWeights, pesoCents, investable)
        val dollarDisplay = displayPercents(dollarWeights, dollarCents, investable)

        val lines = listOf(
            SalaryAllocationLine(
                bucket = AllocationBucket.LIQUIDITY,
                percent = percentOf(liquidity, salary),
                amountCents = liquidity,
                isFixedAmount = true,
            ),
            SalaryAllocationLine(
                bucket = AllocationBucket.CARRY_FCI,
                percent = pesoDisplay[0],
                amountCents = pesoParts[0],
            ),
            SalaryAllocationLine(
                bucket = AllocationBucket.FIXED_RATE,
                percent = pesoDisplay[1],
                amountCents = pesoParts[1],
            ),
            SalaryAllocationLine(
                bucket = AllocationBucket.MEP,
                percent = dollarDisplay[0],
                amountCents = dollarParts[0],
            ),
            SalaryAllocationLine(
                bucket = AllocationBucket.SOVEREIGN_BOND,
                percent = dollarDisplay[1],
                amountCents = dollarParts[1],
            ),
        )

        return SalaryPlan(
            month = month,
            netSalaryCents = salary,
            liquidityCents = liquidity,
            investableCents = investable,
            toPesosCents = pesoCents,
            toDollarsCents = dollarCents,
            pesoPercentOfIncome = percentOf(pesoCents, investable),
            dollarPercentOfIncome = percentOf(dollarCents, investable),
            targetPesoPercent = pesoPercent,
            band = band,
            fixedExpenseCushionCents = cushion,
            liquidityUsesCushion = usesCushion,
            allocations = lines,
        )
    }

    private fun safeWeights(first: Int, second: Int): List<Int> {
        val clean = listOf(first.coerceAtLeast(0), second.coerceAtLeast(0))
        return if (clean.sum() > 0) clean else listOf(1, 1)
    }

    /** Shows each line as a share of the investable remainder (sums to ~100%). */
    private fun displayPercents(weights: List<Int>, sleeveCents: Long, investable: Long): List<Int> {
        if (investable <= 0L) return weights.map { 0 }
        val total = weights.sum().coerceAtLeast(1)
        return weights.map { weight -> percentOf(sleeveCents * weight, investable.toLong() * total) }
    }

    private fun percentOf(partCents: Long, totalCents: Long): Int =
        if (totalCents <= 0L) 0 else ((partCents * 100.0 / totalCents) + 0.5).toInt().coerceIn(0, 100)
}
