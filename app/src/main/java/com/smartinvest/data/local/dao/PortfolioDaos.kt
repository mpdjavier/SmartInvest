package com.smartinvest.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartinvest.data.local.entity.BrokerMovementEntity
import com.smartinvest.data.local.entity.FxRateEntity
import com.smartinvest.data.local.entity.InstrumentQuoteEntity
import com.smartinvest.data.local.entity.ManualPositionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BrokerMovementDao {
    @Query("SELECT * FROM broker_movements ORDER BY dateEpochDay ASC, id ASC")
    fun observeAll(): Flow<List<BrokerMovementEntity>>

    @Query("SELECT * FROM broker_movements WHERE symbol = :symbol ORDER BY dateEpochDay DESC, id DESC")
    fun observeBySymbol(symbol: String): Flow<List<BrokerMovementEntity>>

    @Query("SELECT * FROM broker_movements ORDER BY dateEpochDay ASC, id ASC")
    suspend fun getAll(): List<BrokerMovementEntity>

    @Query("SELECT fingerprint FROM broker_movements")
    suspend fun getExistingFingerprints(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(items: List<BrokerMovementEntity>): List<Long>

    @Query("DELETE FROM broker_movements")
    suspend fun deleteAll()
}

@Dao
interface InstrumentQuoteDao {
    @Query(
        """
        SELECT q.* FROM instrument_quotes q
        INNER JOIN (
            SELECT marketKey, MAX(dateEpochDay) AS maxDate
            FROM instrument_quotes
            GROUP BY marketKey
        ) latest
        ON q.marketKey = latest.marketKey AND q.dateEpochDay = latest.maxDate
        ORDER BY q.marketKey ASC
        """,
    )
    fun observeLatestPerMarket(): Flow<List<InstrumentQuoteEntity>>

    @Query("SELECT * FROM instrument_quotes ORDER BY marketKey ASC, dateEpochDay ASC")
    fun observeAll(): Flow<List<InstrumentQuoteEntity>>

    @Query("SELECT * FROM instrument_quotes WHERE marketKey = :marketKey ORDER BY dateEpochDay ASC")
    fun observeForMarket(marketKey: String): Flow<List<InstrumentQuoteEntity>>

    @Query("SELECT * FROM instrument_quotes WHERE marketKey = :marketKey ORDER BY dateEpochDay ASC")
    suspend fun getForMarket(marketKey: String): List<InstrumentQuoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<InstrumentQuoteEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(items: List<InstrumentQuoteEntity>)

    @Query("DELETE FROM instrument_quotes WHERE marketKey = :marketKey")
    suspend fun deleteForMarket(marketKey: String)

    @Query("DELETE FROM instrument_quotes WHERE marketKey = :marketKey AND dateEpochDay > :maxEpochDay")
    suspend fun deleteForMarketAfter(marketKey: String, maxEpochDay: Long)

    @Query("DELETE FROM instrument_quotes WHERE dateEpochDay < :minEpochDay")
    suspend fun deleteOlderThan(minEpochDay: Long)
}

@Dao
interface FxRateDao {
    @Query("SELECT * FROM fx_rates ORDER BY house ASC")
    fun observeAll(): Flow<List<FxRateEntity>>

    @Query("SELECT * FROM fx_rates")
    suspend fun getAll(): List<FxRateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FxRateEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(items: List<FxRateEntity>)
}

@Dao
interface ManualPositionDao {
    @Query("SELECT * FROM manual_positions ORDER BY entryDateEpochDay DESC, id DESC")
    fun observeAll(): Flow<List<ManualPositionEntity>>

    @Query("SELECT * FROM manual_positions ORDER BY entryDateEpochDay DESC, id DESC")
    suspend fun getAll(): List<ManualPositionEntity>

    @Query("SELECT * FROM manual_positions WHERE id = :id")
    suspend fun getById(id: Long): ManualPositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ManualPositionEntity): Long

    @Query("UPDATE manual_positions SET entryPrice = :entryPrice, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateEntryPrice(id: Long, entryPrice: Double, updatedAt: Long)

    @Query("DELETE FROM manual_positions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM manual_positions")
    suspend fun deleteAll()
}
