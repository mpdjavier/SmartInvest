package com.smartinvest.domain.repository

import com.smartinvest.domain.model.BankMovement
import com.smartinvest.domain.model.BankStatement
import kotlinx.coroutines.flow.Flow

interface BankRepository {
    fun observeMovements(): Flow<List<BankMovement>>
    fun observeStatements(): Flow<List<BankStatement>>
    suspend fun clearAll()
}
