package com.example.feature.reports

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.DateFormatter
import com.example.core.common.ReportExporter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.repository.ReceiptRepository
import com.example.domain.model.Receipt
import com.example.domain.model.UserSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar

enum class ExportPeriodFilter(val label: String) {
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
    THIS_YEAR("This Year"),
    ALL_TIME("All Recorded"),
    SELECTED_ONLY("Selected Receipts")
}

data class ExportReportsUiState(
    val periodFilter: ExportPeriodFilter = ExportPeriodFilter.THIS_MONTH,
    val selectedCategoryId: String? = null,
    val merchantQuery: String = "",
    val matchingReceipts: List<Receipt> = emptyList(),
    val previewTotalCents: Long = 0L,
    val isExporting: Boolean = false,
    val pendingFileToSave: File? = null,
    val statusMessage: String? = null,
    val settings: UserSettings = UserSettings()
)

class ExportReportsViewModel(
    preselectedIdsCsv: String?,
    private val receiptRepository: ReceiptRepository,
    private val settingsDataStore: SettingsDataStore,
    private val reportExporter: ReportExporter
) : ViewModel() {

    private val preselectedIds: Set<String> = preselectedIdsCsv
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.toSet()
        ?: emptySet()

    private val periodFilter = MutableStateFlow(
        if (preselectedIds.isNotEmpty()) ExportPeriodFilter.SELECTED_ONLY else ExportPeriodFilter.THIS_MONTH
    )
    private val selectedCategoryId = MutableStateFlow<String?>(null)
    private val merchantQuery = MutableStateFlow("")
    private val isExporting = MutableStateFlow(false)
    private val pendingFileToSave = MutableStateFlow<File?>(null)
    private val statusMessage = MutableStateFlow<String?>(null)

    private val filterInputs = combine(
        periodFilter,
        selectedCategoryId,
        merchantQuery
    ) { pf, cat, mq ->
        Triple(pf, cat, mq)
    }

    val uiState: StateFlow<ExportReportsUiState> = combine(
        receiptRepository.observeConfirmedReceipts(),
        settingsDataStore.settingsFlow,
        filterInputs,
        isExporting,
        combine(pendingFileToSave, statusMessage) { f, s -> f to s }
    ) { receipts, settings, (pf, cat, mq), exporting, (pendingFile, msg) ->
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val (prevY, prevM) = DateFormatter.previousMonth(year, month)

        val filtered = receipts.filter { r ->
            val matchesPeriod = when (pf) {
                ExportPeriodFilter.THIS_MONTH -> {
                    val (s, e) = DateFormatter.monthBoundsEpochDays(year, month)
                    (r.purchaseDateEpochDay ?: -1L) in s..e
                }
                ExportPeriodFilter.LAST_MONTH -> {
                    val (s, e) = DateFormatter.monthBoundsEpochDays(prevY, prevM)
                    (r.purchaseDateEpochDay ?: -1L) in s..e
                }
                ExportPeriodFilter.THIS_YEAR -> {
                    val s = DateFormatter.calendarToEpochDay(year, 1, 1)
                    val e = DateFormatter.calendarToEpochDay(year, 12, 31)
                    (r.purchaseDateEpochDay ?: -1L) in s..e
                }
                ExportPeriodFilter.ALL_TIME -> true
                ExportPeriodFilter.SELECTED_ONLY -> r.id in preselectedIds
            }
            val matchesCat = cat == null || r.categoryId == cat
            val matchesMerchant = mq.isBlank() ||
                (r.merchantName?.contains(mq.trim(), ignoreCase = true) == true)
            matchesPeriod && matchesCat && matchesMerchant
        }

        ExportReportsUiState(
            periodFilter = pf,
            selectedCategoryId = cat,
            merchantQuery = mq,
            matchingReceipts = filtered,
            previewTotalCents = filtered.sumOf { it.totalCents ?: 0L },
            isExporting = exporting,
            pendingFileToSave = pendingFile,
            statusMessage = msg,
            settings = settings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ExportReportsUiState()
    )

    val hasPreselectedIds: Boolean get() = preselectedIds.isNotEmpty()

    fun selectPeriod(filter: ExportPeriodFilter) {
        periodFilter.value = filter
    }

    fun selectCategory(categoryId: String?) {
        selectedCategoryId.value = categoryId
    }

    fun onMerchantQueryChange(query: String) {
        merchantQuery.value = query
    }

    fun dismissStatus() {
        statusMessage.value = null
    }

    fun exportCsv(saveToDevice: Boolean, onShareIntent: (Intent) -> Unit, onRequestSafCreate: (String) -> Unit) {
        val state = uiState.value
        if (state.matchingReceipts.isEmpty()) {
            statusMessage.value = "No receipts match the selected filters."
            return
        }
        viewModelScope.launch {
            isExporting.value = true
            reportExporter.generateCsvFile(state.matchingReceipts, state.settings.datePattern)
                .onSuccess { file ->
                    isExporting.value = false
                    if (saveToDevice) {
                        pendingFileToSave.value = file
                        onRequestSafCreate("snapreceipt_expenses_${System.currentTimeMillis()}.csv")
                    } else {
                        onShareIntent(reportExporter.createShareFileIntent(file, "text/csv", "SnapReceipt Expense CSV"))
                    }
                }
                .onFailure { err ->
                    isExporting.value = false
                    statusMessage.value = err.localizedMessage ?: "CSV export failed."
                }
        }
    }

    fun exportPdf(saveToDevice: Boolean, onShareIntent: (Intent) -> Unit, onRequestSafCreate: (String) -> Unit) {
        val state = uiState.value
        if (state.matchingReceipts.isEmpty()) {
            statusMessage.value = "No receipts match the selected filters."
            return
        }
        viewModelScope.launch {
            isExporting.value = true
            reportExporter.generatePdfReport(
                receipts = state.matchingReceipts,
                reportTitle = "SnapReceipt AI Expense Report",
                dateRangeLabel = state.periodFilter.label,
                datePattern = state.settings.datePattern
            ).onSuccess { file ->
                isExporting.value = false
                if (saveToDevice) {
                    pendingFileToSave.value = file
                    onRequestSafCreate("snapreceipt_report_${System.currentTimeMillis()}.pdf")
                } else {
                    onShareIntent(reportExporter.createShareFileIntent(file, "application/pdf", "SnapReceipt Expense Report"))
                }
            }.onFailure { err ->
                isExporting.value = false
                statusMessage.value = err.localizedMessage ?: "PDF export failed."
            }
        }
    }

    fun shareOriginalImages(onShareIntent: (Intent) -> Unit) {
        val paths = uiState.value.matchingReceipts.flatMap { it.imagePaths }
        val intent = reportExporter.createShareImagesIntent(paths, "SnapReceipt Images")
        if (intent == null) {
            statusMessage.value = "No saved receipt images found for the selected records."
        } else {
            onShareIntent(intent)
        }
    }

    fun completeSafWrite(targetUri: Uri?) {
        val file = pendingFileToSave.value ?: return
        pendingFileToSave.value = null
        if (targetUri == null) return
        viewModelScope.launch {
            reportExporter.copyFileToUri(file, targetUri)
                .onSuccess { statusMessage.value = "Report saved to device." }
                .onFailure { err -> statusMessage.value = err.localizedMessage ?: "Failed to save file." }
        }
    }
}
