package com.smartinvest.domain.engine

import com.smartinvest.domain.model.OfficialDollarPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class DollarSeasonalityEngineTest {

    @Test
    fun `monthly seasonality identifies cheap and expensive months`() {
        // 3 años cerrados: febrero siempre quieto (+0,5 %) y diciembre siempre salta (+8 %).
        val points = mutableListOf<OfficialDollarPoint>()
        var price = 100.0
        val start = YearMonth.of(2023, 11)
        val end = YearMonth.of(2026, 11)
        var cursor = start
        while (!cursor.isAfter(end)) {
            if (cursor != start) {
                val monthlyMove = when (cursor.monthValue) {
                    2 -> 0.005
                    12 -> 0.08
                    else -> 0.02
                }
                price *= (1.0 + monthlyMove)
            }
            points += OfficialDollarPoint(
                date = cursor.atEndOfMonth(),
                sell = price,
            )
            cursor = cursor.plusMonths(1)
        }

        val report = DollarSeasonalityEngine.analyze(
            points = points,
            period = SeasonalityPeriod.MONTH,
            years = 3,
            today = LocalDate.of(2026, 11, 24),
        )
        assertNotNull(report)
        report!!

        assertEquals(2, report.bestBuy?.index)
        assertEquals(SeasonalityBias.BUY, report.bestBuy?.bias)
        assertEquals(12, report.bestSell?.index)
        assertEquals(SeasonalityBias.SELL, report.bestSell?.bias)
        // El mes en curso (noviembre 2026) no entra en el promedio histórico, pero sí se informa.
        assertEquals(11, report.currentIndex)
        assertNotNull(report.currentChangePercent)
    }

    @Test
    fun `weekly seasonality groups consecutive iso weeks`() {
        val base = LocalDate.of(2026, 1, 5) // lunes
        val points = (0..20).map { week ->
            val factor = if (week % 2 == 0) 1.0 else 1.03
            OfficialDollarPoint(
                date = base.plusWeeks(week.toLong()),
                sell = 1_000.0 * Math.pow(1.01, week.toDouble()) * factor,
            )
        }

        val report = DollarSeasonalityEngine.analyze(
            points = points,
            period = SeasonalityPeriod.WEEK,
            years = 1,
            today = base.plusWeeks(20),
        )
        assertNotNull(report)
        assertTrue(report!!.stats.isNotEmpty())
        assertTrue(report.observations >= 15)
    }
}
