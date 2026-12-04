package com.smartinvest.ui.importer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartinvest.domain.importer.StatementFile
import com.smartinvest.domain.importer.StatementImportPreview
import com.smartinvest.domain.importer.StatementImportReport
import com.smartinvest.domain.repository.ImportRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StatementImportUiState(
    val files: List<StatementFile> = emptyList(),
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val preview: StatementImportPreview? = null,
    val report: StatementImportReport? = null,
    val error: String? = null,
) {
    val canImport: Boolean
        get() = preview?.canImport == true && report == null && !isLoading
}

@HiltViewModel
class StatementImportViewModel @Inject constructor(
    private val repository: ImportRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StatementImportUiState())
    val uiState: StateFlow<StatementImportUiState> = _uiState.asStateFlow()

    fun onFilesPicked(files: List<StatementFile>) {
        if (files.isEmpty()) return
        val empty = files.firstOrNull { it.bytes.isEmpty() }
        if (empty != null) {
            _uiState.update { it.copy(error = "El archivo ${empty.fileName} está vacío.") }
            return
        }
        val tooLarge = files.firstOrNull { it.bytes.size > MAX_FILE_BYTES }
        if (tooLarge != null) {
            _uiState.update { it.copy(error = "El archivo ${tooLarge.fileName} supera los 20 MB.") }
            return
        }

        _uiState.update {
            it.copy(
                files = files,
                isLoading = true,
                isImporting = false,
                preview = null,
                report = null,
                error = null,
            )
        }

        viewModelScope.launch {
            runCatching { repository.previewStatements(files) }
                .onSuccess { preview ->
                    _uiState.update {
                        it.copy(preview = preview, isLoading = false, error = preview.errors.firstOrNull())
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = error.message ?: "No pude leer los reportes.",
                        )
                    }
                }
        }
    }

    fun importNow() {
        val preview = _uiState.value.preview ?: return
        if (!_uiState.value.canImport) return
        _uiState.update { it.copy(isLoading = true, isImporting = true, error = null) }
        viewModelScope.launch {
            runCatching { repository.importStatements(preview) }
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            report = report,
                            isLoading = false,
                            isImporting = false,
                            error = null,
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isImporting = false,
                            error = error.message ?: "No pude importar los reportes.",
                        )
                    }
                }
        }
    }

    fun fileError(message: String) {
        _uiState.update { it.copy(error = message, isLoading = false) }
    }

    fun reset() {
        _uiState.value = StatementImportUiState()
    }

    private companion object {
        const val MAX_FILE_BYTES = 20 * 1024 * 1024
    }
}
