package com.smartinvest.domain.repository

import com.smartinvest.domain.model.FxRate
import com.smartinvest.domain.model.InstrumentQuote
import com.smartinvest.domain.model.MacroMarketSnapshot
import com.smartinvest.domain.model.ManualPosition
import com.smartinvest.domain.model.StoredBrokerMovement
import kotlinx.coroutines.flow.Flow

data class MarketSyncResult(
    val syncedCount: Int,
    val skippedCount: Int,
    val errors: List<String>,
)

interface InvestmentRepository {
    fun observeMovements(symbol: String? = null): Flow<List<StoredBrokerMovement>>
    fun observeAllQuotes(): Flow<List<InstrumentQuote>>
    fun observeQuotesForMarket(marketKey: String): Flow<List<InstrumentQuote>>
    fun observeFxRates(): Flow<List<FxRate>>
    fun observeManualPositions(): Flow<List<ManualPosition>>
    suspend fun addManualPosition(position: ManualPosition): Result<ManualPosition>
    suspend fun deleteManualPosition(id: Long)
    suspend fun syncMarketQuotes(): MarketSyncResult
    suspend fun refreshDollarRates(): Result<List<FxRate>>
    suspend fun refreshMacroMarket(force: Boolean = false): Result<MacroMarketSnapshot>
    suspend fun clearAllMovements()
}
