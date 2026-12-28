package com.example.feature.scanner

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.ImageStorageManager
import com.example.data.repository.ReceiptRepository
import com.example.domain.model.Receipt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class ScannerPage(
    val path: String,
    val version: Int = 0,
    val warningMessage: String? = null
)

data class ScannerUiState(
    val pages: List<ScannerPage> = emptyList(),
    val selectedPageIndex: Int = 0,
    val isFlashOn: Boolean = false,
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val isCropMode: Boolean = false,
    val retakeForReceiptId: String? = null
) {
    val canAddMorePages: Boolean get() = pages.size < 5
    val currentPage: ScannerPage? get() = pages.getOrNull(selectedPageIndex)
}

class ScannerViewModel(
    private val retakeForReceiptId: String?,
    private val imageStorageManager: ImageStorageManager,
    private val receiptRepository: ReceiptRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScannerUiState(retakeForReceiptId = retakeForReceiptId))
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    fun toggleFlash() {
        _uiState.update { it.copy(isFlashOn = !it.isFlashOn) }
    }

    fun selectPage(index: Int) {
        _uiState.update { state ->
            if (index in state.pages.indices) state.copy(selectedPageIndex = index, isCropMode = false)
            else state
        }
    }

    fun toggleCropMode() {
        _uiState.update { it.copy(isCropMode = !it.isCropMode) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun createTempCaptureFile(): File = imageStorageManager.createTempCaptureFile()

    fun onPhotoCaptured(file: File) {
        if (!_uiState.value.canAddMorePages) {
            _uiState.update { it.copy(errorMessage = "Maximum of 5 pages per receipt reached.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val uri = Uri.fromFile(file)
            imageStorageManager.importAndSavePrivateImage(uri)
                .onSuccess { savedPath ->
                    file.delete()
                    val assessment = imageStorageManager.assessQuality(savedPath)
                    addSavedPage(savedPath, assessment.warningMessage)
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = error.localizedMessage ?: "Failed to save capture.")
                    }
                }
        }
    }

    fun onUrisImported(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val remainingSlots = 5 - _uiState.value.pages.size
            if (remainingSlots <= 0) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Maximum of 5 pages per receipt reached.") }
                return@launch
            }
            var firstError: String? = null
            uris.take(remainingSlots).forEach { uri ->
                imageStorageManager.importAndSavePrivateImage(uri)
                    .onSuccess { savedPath ->
                        val assessment = imageStorageManager.assessQuality(savedPath)
                        addSavedPage(savedPath, assessment.warningMessage)
                    }
                    .onFailure { err ->
                        if (firstError == null) firstError = err.localizedMessage
                    }
            }
            _uiState.update { state ->
                state.copy(
                    isBusy = false,
                    errorMessage = firstError ?: state.errorMessage
                )
            }
        }
    }

    fun rotateCurrentPage() {
        val page = _uiState.value.currentPage ?: return
        val idx = _uiState.value.selectedPageIndex
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            imageStorageManager.rotateImage90(page.path)
                .onSuccess {
                    _uiState.update { state ->
                        val updated = state.pages.toMutableList()
                        if (idx in updated.indices) {
                            updated[idx] = updated[idx].copy(version = updated[idx].version + 1)
                        }
                        state.copy(pages = updated, isBusy = false)
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, errorMessage = err.localizedMessage) }
                }
        }
    }

    fun enhanceCurrentPage() {
        val page = _uiState.value.currentPage ?: return
        val idx = _uiState.value.selectedPageIndex
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            imageStorageManager.enhanceReadability(page.path)
                .onSuccess {
                    val assessment = imageStorageManager.assessQuality(page.path)
                    _uiState.update { state ->
                        val updated = state.pages.toMutableList()
                        if (idx in updated.indices) {
                            updated[idx] = updated[idx].copy(
                                version = updated[idx].version + 1,
                                warningMessage = assessment.warningMessage
                            )
                        }
                        state.copy(pages = updated, isBusy = false)
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, errorMessage = err.localizedMessage) }
                }
        }
    }

    fun cropCurrentPage(left: Float, top: Float, right: Float, bottom: Float) {
        val page = _uiState.value.currentPage ?: return
        val idx = _uiState.value.selectedPageIndex
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            imageStorageManager.cropNormalized(page.path, left, top, right, bottom)
                .onSuccess {
                    val assessment = imageStorageManager.assessQuality(page.path)
                    _uiState.update { state ->
                        val updated = state.pages.toMutableList()
                        if (idx in updated.indices) {
                            updated[idx] = updated[idx].copy(
                                version = updated[idx].version + 1,
                                warningMessage = assessment.warningMessage
                            )
                        }
                        state.copy(pages = updated, isBusy = false, isCropMode = false)
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBusy = false, errorMessage = err.localizedMessage) }
                }
        }
    }

    fun removeCurrentPage() {
        val page = _uiState.value.currentPage ?: return
        val idx = _uiState.value.selectedPageIndex
        viewModelScope.launch {
            imageStorageManager.deleteImages(listOf(page.path))
            _uiState.update { state ->
                val remaining = state.pages.toMutableList().apply {
                    if (idx in indices) removeAt(idx)
                }
                state.copy(
                    pages = remaining,
                    selectedPageIndex = (idx - 1).coerceAtLeast(0).coerceAtMost((remaining.size - 1).coerceAtLeast(0)),
                    isCropMode = false
                )
            }
        }
    }

    fun confirmAndStartProcessing(onReceiptReady: (String) -> Unit) {
        val paths = _uiState.value.pages.map { it.path }
        if (paths.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Capture or import at least one receipt page first.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val result: Result<Receipt> = if (retakeForReceiptId != null) {
                receiptRepository.updateReceiptImages(retakeForReceiptId, paths)
            } else {
                receiptRepository.createCapturedReceipt(paths)
            }
            result.onSuccess { receipt ->
                _uiState.update { it.copy(isBusy = false) }
                onReceiptReady(receipt.id)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = err.localizedMessage ?: "Unable to create receipt draft.")
                }
            }
        }
    }

    private fun addSavedPage(path: String, warning: String?) {
        _uiState.update { state ->
            val updated = state.pages + ScannerPage(path = path, warningMessage = warning)
            state.copy(
                pages = updated,
                selectedPageIndex = updated.lastIndex,
                isBusy = false,
                isCropMode = false
            )
        }
    }
}
