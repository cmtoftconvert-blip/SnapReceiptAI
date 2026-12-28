package com.example.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.DateFormatter
import com.example.core.common.MoneyFormatter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.repository.ReceiptRepository
import com.example.domain.model.DuplicateCandidate
import com.example.domain.model.Receipt
import com.example.domain.model.ReviewField
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

data class ReviewUiState(
    val isLoading: Boolean = true,
    val originalReceipt: Receipt? = null,
    val merchantName: String = "",
    val purchaseDateEpochDay: Long? = null,
    val dateInputText: String = "",
    val subtotalText: String = "",
    val taxText: String = "",
    val tipText: String = "",
    val totalText: String = "",
    val categoryId: String = "other",
    val notes: String = "",
    val uncertainFields: Set<ReviewField> = emptySet(),
    val datePattern: String = "MM/dd/yyyy",
    val currencyCode: String = "USD",
    val imagePaths: List<String> = emptyList(),
    val extractionWarning: String? = null,
    val validationError: String? = null,
    val isSaving: Boolean = false,
    val reconciliationWarning: String? = null,
    val duplicateCandidates: List<DuplicateCandidate> = emptyList()
)

class ReviewViewModel(
    private val receiptId: String,
    private val receiptRepository: ReceiptRepository,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReviewUiState())
    val uiState: StateFlow<ReviewUiState> = _uiState.asStateFlow()

    init {
        loadReceipt()
    }

    private fun loadReceipt() {
        viewModelScope.launch {
            val settings = settingsDataStore.settingsFlow.first()
            val receipt = receiptRepository.getReceiptById(receiptId)
            if (receipt == null) {
                _uiState.update { it.copy(isLoading = false, validationError = "Receipt could not be loaded.") }
                return@launch
            }
            _uiState.update {
                ReviewUiState(
                    isLoading = false,
                    originalReceipt = receipt,
                    merchantName = receipt.merchantName.orEmpty(),
                    purchaseDateEpochDay = receipt.purchaseDateEpochDay,
                    dateInputText = receipt.purchaseDateEpochDay?.let { day ->
                        DateFormatter.formatEpochDay(day, settings.datePattern)
                    } ?: "",
                    subtotalText = MoneyFormatter.formatCentsForInput(receipt.subtotalCents),
                    taxText = MoneyFormatter.formatCentsForInput(receipt.taxCents),
                    tipText = MoneyFormatter.formatCentsForInput(receipt.tipCents),
                    totalText = MoneyFormatter.formatCentsForInput(receipt.totalCents),
                    categoryId = receipt.categoryId,
                    notes = receipt.notes.orEmpty(),
                    uncertainFields = receipt.uncertainFields,
                    datePattern = settings.datePattern,
                    currencyCode = receipt.currencyCode.ifBlank { settings.currencyCode },
                    imagePaths = receipt.imagePaths,
                    extractionWarning = receipt.extractionError
                )
            }
        }
    }

    fun onMerchantChange(value: String) {
        _uiState.update { it.copy(merchantName = value, validationError = null) }
    }

    fun onDatePicked(epochDay: Long) {
        _uiState.update { state ->
            state.copy(
                purchaseDateEpochDay = epochDay,
                dateInputText = DateFormatter.formatEpochDay(epochDay, state.datePattern),
                validationError = null
            )
        }
    }

    fun onDateTextChange(value: String) {
        val parsed = DateFormatter.parseUserDateToEpochDay(value)
        _uiState.update {
            it.copy(
                dateInputText = value,
                purchaseDateEpochDay = parsed ?: it.purchaseDateEpochDay,
                validationError = null
            )
        }
    }

    fun onSubtotalChange(value: String) {
        _uiState.update { it.copy(subtotalText = value, validationError = null) }
    }

    fun onTaxChange(value: String) {
        _uiState.update { it.copy(taxText = value, validationError = null) }
    }

    fun onTipChange(value: String) {
        _uiState.update { it.copy(tipText = value, validationError = null) }
    }

    fun onTotalChange(value: String) {
        _uiState.update { it.copy(totalText = value, validationError = null) }
    }

    fun onCategoryChange(categoryId: String) {
        _uiState.update { it.copy(categoryId = categoryId, validationError = null) }
    }

    fun onNotesChange(value: String) {
        _uiState.update { it.copy(notes = value) }
    }

    fun dismissReconciliationWarning() {
        _uiState.update { it.copy(reconciliationWarning = null) }
    }

    fun dismissDuplicateDialog() {
        _uiState.update { it.copy(duplicateCandidates = emptyList()) }
    }

    fun attemptSave(
        bypassReconciliationCheck: Boolean = false,
        bypassDuplicateCheck: Boolean = false,
        onSaved: (String) -> Unit
    ) {
        val state = _uiState.value
        if (state.isSaving) return

        val merchant = state.merchantName.trim()
        if (merchant.isEmpty()) {
            _uiState.update { it.copy(validationError = "Please enter the merchant or store name.") }
            return
        }

        val parsedDate = DateFormatter.parseUserDateToEpochDay(state.dateInputText) ?: state.purchaseDateEpochDay
        if (parsedDate == null) {
            _uiState.update { it.copy(validationError = "Please select or enter a valid purchase date.") }
            return
        }

        val totalCents = MoneyFormatter.parseDollarsToCents(state.totalText)
        if (totalCents == null || totalCents <= 0L) {
            _uiState.update { it.copy(validationError = "Please enter a total amount greater than $0.00.") }
            return
        }

        val subtotalCents = MoneyFormatter.parseDollarsToCents(state.subtotalText)
        val taxCents = MoneyFormatter.parseDollarsToCents(state.taxText)
        val tipCents = MoneyFormatter.parseDollarsToCents(state.tipText)

        if (!bypassReconciliationCheck && subtotalCents != null) {
            val expected = subtotalCents + (taxCents ?: 0L) + (tipCents ?: 0L)
            if (abs(expected - totalCents) > 5L) {
                _uiState.update {
                    it.copy(
                        reconciliationWarning = "Subtotal + tax + tip (${MoneyFormatter.formatCents(expected)}) differs from the total (${MoneyFormatter.formatCents(totalCents)}). Save anyway?"
                    )
                }
                return
            }
        }

        val draftToSave = (state.originalReceipt ?: Receipt(id = receiptId, merchantName = merchant, purchaseDateEpochDay = parsedDate, subtotalCents = subtotalCents, taxCents = taxCents, tipCents = tipCents, totalCents = totalCents)).copy(
            merchantName = merchant,
            purchaseDateEpochDay = parsedDate,
            subtotalCents = subtotalCents,
            taxCents = taxCents,
            tipCents = tipCents,
            totalCents = totalCents,
            currencyCode = state.currencyCode,
            categoryId = state.categoryId,
            notes = state.notes.trim().ifEmpty { null }
        )

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, reconciliationWarning = null) }
            if (!bypassDuplicateCheck) {
                val duplicates = receiptRepository.findPotentialDuplicates(draftToSave)
                if (duplicates.isNotEmpty()) {
                    _uiState.update { it.copy(isSaving = false, duplicateCandidates = duplicates) }
                    return@launch
                }
            }

            receiptRepository.confirmAndSaveReceipt(draftToSave)
                .onSuccess {
                    _uiState.update { it.copy(isSaving = false, duplicateCandidates = emptyList()) }
                    onSaved(draftToSave.id)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            validationError = err.localizedMessage ?: "Failed to save receipt."
                        )
                    }
                }
        }
    }

    fun discardDraft(onDiscarded: () -> Unit) {
        val current = _uiState.value.originalReceipt ?: run {
            onDiscarded()
            return
        }
        viewModelScope.launch {
            receiptRepository.discardDraftReceipt(current)
            onDiscarded()
        }
    }
}
