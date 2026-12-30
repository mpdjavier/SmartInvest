package com.smartinvest.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartinvest.data.local.entity.BankMovementEntity
import com.smartinvest.data.local.entity.BankStatementEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BankDao {
    @Query("SELECT * FROM bank_movements ORDER BY dateEpochDay ASC, id ASC")
    fun observeMovements(): Flow<List<BankMovementEntity>>

    @Query("SELECT * FROM bank_statements ORDER BY periodStartEpochDay ASC, id ASC")
    fun observeStatements(): Flow<List<BankStatementEntity>>

    @Query("SELECT fingerprint FROM bank_movements")
    suspend fun getMovementFingerprints(): List<String>

    @Query("SELECT fingerprint FROM bank_statements")
    suspend fun getStatementFingerprints(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMovements(items: List<BankMovementEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertStatements(items: List<BankStatementEntity>): List<Long>

    @Query("DELETE FROM bank_movements")
    suspend fun deleteAllMovements()

    @Query("DELETE FROM bank_statements")
    suspend fun deleteAllStatements()
}
