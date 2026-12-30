package com.smartinvest.ui.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.domain.repository.BrokerFilePayload
import com.smartinvest.domain.repository.ImportRepository
import com.smartinvest.domain.repository.InvestmentRepository
import com.smartinvest.domain.repository.MovementImportPreview
import com.smartinvest.domain.repository.MovementImportReport
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class ImportUiState(
    val isLoading: Boolean = false,
    val replaceExisting: Boolean = false,
    val selectedPayloads: List<BrokerFilePayload> = emptyList(),
    val preview: MovementImportPreview? = null,
    val report: MovementImportReport? = null,
    val error: String? = null,
    val isSyncingQuotes: Boolean = false,
)

@HiltViewModel
class ImportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val importRepository: ImportRepository,
    private val investmentRepository: InvestmentRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ImportUiState())
    val uiState: StateFlow<ImportUiState> = _uiState.asStateFlow()

    fun onFilesSelected(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, report = null) }
            try {
                val payloads = withContext(Dispatchers.IO) {
                    uris.mapNotNull { uri -> readPayload(uri) }
                }
                if (payloads.isEmpty()) {
                    _uiState.update {
                        it.copy(isLoading = false, error = "No pude leer los archivos seleccionados.")
                    }
                    return@launch
                }
                val replace = _uiState.value.replaceExisting
                val preview = importRepository.previewMovements(payloads, replaceExisting = replace)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        selectedPayloads = payloads,
                        preview = preview,
                        error = null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = e.message ?: "Error al analizar archivos.")
                }
            }
        }
    }

    fun setReplaceExisting(replace: Boolean) {
        _uiState.update { it.copy(replaceExisting = replace) }
        val payloads = _uiState.value.selectedPayloads
        if (payloads.isNotEmpty()) {
            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true) }
                val preview = runCatching {
                    importRepository.previewMovements(payloads, replaceExisting = replace)
                }.getOrNull()
                _uiState.update { it.copy(isLoading = false, preview = preview) }
            }
        }
    }

    fun confirmImport() {
        val currentPreview = _uiState.value.preview ?: return
        val replace = _uiState.value.replaceExisting
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val report = importRepository.importMovements(currentPreview, replaceExisting = replace)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        preview = null,
                        selectedPayloads = emptyList(),
                        report = report,
                        isSyncingQuotes = true,
                    )
                }
                // Refresh live quotes and FX immediately after import.
                runCatching { investmentRepository.refreshDollarRates() }
                runCatching { investmentRepository.syncMarketQuotes() }
                _uiState.update { it.copy(isSyncingQuotes = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isSyncingQuotes = false,
                        error = e.message ?: "Error al guardar movimientos.",
                    )
                }
            }
        }
    }

    fun clearPreview() {
        _uiState.update {
            it.copy(selectedPayloads = emptyList(), preview = null, report = null, error = null)
        }
    }

    private fun readPayload(uri: Uri): BrokerFilePayload? {
        val name = resolveFileName(uri)
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        return BrokerFilePayload(fileName = name, bytes = bytes)
    }

    private fun resolveFileName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
                    }
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "resumen"
    }
}
