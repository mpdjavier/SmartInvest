package com.smartinvest.domain.repository

import com.smartinvest.domain.model.AppSettings
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun currentSettings(): AppSettings
    suspend fun update(transform: (AppSettings) -> AppSettings)
}
