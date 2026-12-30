package com.smartinvest.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.smartinvest.data.local.dao.BankDao
import com.smartinvest.data.local.dao.BrokerMovementDao
import com.smartinvest.data.local.dao.FxRateDao
import com.smartinvest.data.local.dao.InstrumentQuoteDao
import com.smartinvest.data.local.dao.ManualPositionDao
import com.smartinvest.data.local.entity.BankMovementEntity
import com.smartinvest.data.local.entity.BankStatementEntity
import com.smartinvest.data.local.entity.BrokerMovementEntity
import com.smartinvest.data.local.entity.FxRateEntity
import com.smartinvest.data.local.entity.InstrumentQuoteEntity
import com.smartinvest.data.local.entity.ManualPositionEntity

@Database(
    entities = [
        BrokerMovementEntity::class,
        InstrumentQuoteEntity::class,
        FxRateEntity::class,
        ManualPositionEntity::class,
        BankMovementEntity::class,
        BankStatementEntity::class,
    ],
    version = 15,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun brokerMovementDao(): BrokerMovementDao
    abstract fun instrumentQuoteDao(): InstrumentQuoteDao
    abstract fun fxRateDao(): FxRateDao
    abstract fun manualPositionDao(): ManualPositionDao
    abstract fun bankDao(): BankDao
}
