package com.smartinvest.data.repository

import com.smartinvest.data.local.dao.BankDao
import com.smartinvest.data.mapper.toDomain
import com.smartinvest.domain.model.BankMovement
import com.smartinvest.domain.model.BankStatement
import com.smartinvest.domain.repository.BankRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BankRepositoryImpl @Inject constructor(
    private val bankDao: BankDao,
) : BankRepository {

    override fun observeMovements(): Flow<List<BankMovement>> =
        bankDao.observeMovements().map { list -> list.map { it.toDomain() } }

    override fun observeStatements(): Flow<List<BankStatement>> =
        bankDao.observeStatements().map { list -> list.map { it.toDomain() } }

    override suspend fun clearAll() {
        bankDao.deleteAllMovements()
        bankDao.deleteAllStatements()
    }
}
