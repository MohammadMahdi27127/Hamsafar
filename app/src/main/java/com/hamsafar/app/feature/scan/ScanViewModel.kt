package com.hamsafar.app.feature.scan

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ScanViewModel(
    private val repository: ScanRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(ScanUiState())
    val uiState: StateFlow<ScanUiState> = _uiState.asStateFlow()

    private var selectedTreeUri: Uri? = null

    fun scanDevice() {
        if (_uiState.value.isScanning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, error = null, notice = null) }
            try {
                val report = repository.scanDevice()
                _uiState.update { it.copy(isScanning = false, report = report, error = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(isScanning = false, error = "بررسی دستگاه انجام نشد. دوباره تلاش کن.")
                }
            }
        }
    }

    fun scanFolder(uri: Uri) {
        if (_uiState.value.isScanningFolder) return
        selectedTreeUri = uri
        viewModelScope.launch {
            _uiState.update {
                it.copy(isScanningFolder = true, error = null, notice = null, scannedFiles = emptyList())
            }
            try {
                val files = repository.scanSelectedFolder(uri)
                _uiState.update {
                    it.copy(
                        isScanningFolder = false,
                        scannedFiles = files,
                        selectedFolderName = "پوشه انتخاب‌شده",
                        error = null
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isScanningFolder = false,
                        error = "خواندن پوشه ممکن نشد. دسترسی پوشه را دوباره انتخاب کن."
                    )
                }
            }
        }
    }

    fun requestDeleteFile(file: ScannedFile) {
        _uiState.update { it.copy(pendingDeleteFile = file) }
    }

    fun cancelDeleteFile() {
        _uiState.update { it.copy(pendingDeleteFile = null) }
    }

    fun confirmDeleteFile() {
        val file = _uiState.value.pendingDeleteFile ?: return
        viewModelScope.launch {
            try {
                val deleted = repository.deleteSelectedFile(file.documentUri)
                if (deleted) {
                    _uiState.update {
                        it.copy(
                            pendingDeleteFile = null,
                            scannedFiles = it.scannedFiles.filterNot { item ->
                                item.documentUri == file.documentUri
                            },
                            notice = "فایل «${file.name}» حذف شد.",
                            error = null
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            pendingDeleteFile = null,
                            error = "حذف فایل انجام نشد. ممکن است ارائه‌دهنده فایل اجازه حذف ندهد."
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(pendingDeleteFile = null, error = "حذف فایل انجام نشد.")
                }
            }
        }
    }

    fun hasUsageAccess(): Boolean = repository.hasUsageAccess()

    fun clearMessages() {
        _uiState.update { it.copy(error = null, notice = null) }
    }
}
