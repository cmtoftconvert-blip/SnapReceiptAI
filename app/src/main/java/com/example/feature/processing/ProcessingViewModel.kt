package com.example.feature.processing

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.ReceiptRepository
import com.example.data.worker.ReceiptProcessingWorker
import com.example.domain.model.ExtractionStatus
import com.example.domain.model.Receipt
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ProcessingViewModel(
    private val receiptId: String,
    private val appContext: Context,
    private val receiptRepository: ReceiptRepository
) : ViewModel() {

    val receiptState: StateFlow<Receipt?> = receiptRepository
        .observeReceiptById(receiptId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    private var workerStarted = false

    fun startProcessingIfNeeded() {
        if (workerStarted) return
        workerStarted = true
        ReceiptProcessingWorker.enqueue(appContext, receiptId)
    }

    fun retryProcessing() {
        ReceiptProcessingWorker.enqueue(appContext, receiptId)
    }

    fun discardDraft(onDone: () -> Unit) {
        val current = receiptState.value ?: run {
            onDone()
            return
        }
        viewModelScope.launch {
            receiptRepository.discardDraftReceipt(current)
            onDone()
        }
    }

    fun isReadyForReview(status: ExtractionStatus?): Boolean =
        status == ExtractionStatus.REVIEW_REQUIRED || status == ExtractionStatus.CONFIRMED
}
