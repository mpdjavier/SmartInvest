package com.smartinvest.di

import com.smartinvest.data.repository.BankRepositoryImpl
import com.smartinvest.data.repository.ImportRepositoryImpl
import com.smartinvest.data.repository.InvestmentRepositoryImpl
import com.smartinvest.data.repository.SettingsRepositoryImpl
import com.smartinvest.domain.repository.BankRepository
import com.smartinvest.domain.repository.ImportRepository
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindInvestmentRepository(impl: InvestmentRepositoryImpl): InvestmentRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindImportRepository(impl: ImportRepositoryImpl): ImportRepository

    @Binds
    @Singleton
    abstract fun bindBankRepository(impl: BankRepositoryImpl): BankRepository
}
