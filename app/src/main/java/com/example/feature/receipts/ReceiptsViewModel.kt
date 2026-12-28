package com.example.feature.receipts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.DateFormatter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.repository.ReceiptRepository
import com.example.domain.model.DefaultCategories
import com.example.domain.model.Receipt
import com.example.domain.model.UserSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

enum class ReceiptSortOption(val label: String) {
    NEWEST("Newest First"),
    OLDEST("Oldest First"),
    HIGHEST_AMOUNT("Highest Amount"),
    LOWEST_AMOUNT("Lowest Amount")
}

enum class ReceiptDateFilter(val label: String) {
    ALL("All Dates"),
    THIS_MONTH("This Month"),
    LAST_30_DAYS("Last 30 Days"),
    THIS_YEAR("This Year")
}

data class ReceiptMonthGroup(
    val monthLabel: String,
    val receipts: List<Receipt>,
    val totalCents: Long
)

data class ReceiptsUiState(
    val searchQuery: String = "",
    val selectedCategoryId: String? = null,
    val dateFilter: ReceiptDateFilter = ReceiptDateFilter.ALL,
    val sortOption: ReceiptSortOption = ReceiptSortOption.NEWEST,
    val groupedReceipts: List<ReceiptMonthGroup> = emptyList(),
    val totalFilteredCount: Int = 0,
    val hasAnySavedReceipts: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val settings: UserSettings = UserSettings(),
    val statusMessage: String? = null
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

private data class FilterCriteria(
    val query: String,
    val categoryId: String?,
    val dateFilter: ReceiptDateFilter,
    val sortOption: ReceiptSortOption
)

class ReceiptsViewModel(
    initialCategoryId: String?,
    private val receiptRepository: ReceiptRepository,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val selectedCategoryId = MutableStateFlow(initialCategoryId)
    private val dateFilter = MutableStateFlow(ReceiptDateFilter.ALL)
    private val sortOption = MutableStateFlow(ReceiptSortOption.NEWEST)
    private val selectedIds = MutableStateFlow<Set<String>>(emptySet())
    private val statusMessage = MutableStateFlow<String?>(null)

    private val filterCriteria = combine(
        searchQuery,
        selectedCategoryId,
        dateFilter,
        sortOption
    ) { q, cat, df, sort ->
        FilterCriteria(q, cat, df, sort)
    }

    val uiState: StateFlow<ReceiptsUiState> = combine(
        receiptRepository.observeConfirmedReceipts(),
        settingsDataStore.settingsFlow,
        filterCriteria,
        selectedIds,
        statusMessage
    ) { allReceipts, settings, criteria, selected, msg ->
        val cal = Calendar.getInstance()
        val curYear = cal.get(Calendar.YEAR)
        val curMonth = cal.get(Calendar.MONTH) + 1
        val todayEpoch = DateFormatter.todayEpochDay()

        val filtered = allReceipts.filter { receipt ->
            val matchesQuery = if (criteria.query.isBlank()) {
                true
            } else {
                val q = criteria.query.trim().lowercase()
                (receipt.merchantName?.lowercase()?.contains(q) == true) ||
                    (receipt.notes?.lowercase()?.contains(q) == true) ||
                    (receipt.rawOcrText?.lowercase()?.contains(q) == true) ||
                    DefaultCategories.byId(receipt.categoryId).name.lowercase().contains(q)
            }

            val matchesCategory = criteria.categoryId == null || receipt.categoryId == criteria.categoryId

            val matchesDate = when (criteria.dateFilter) {
                ReceiptDateFilter.ALL -> true
                ReceiptDateFilter.THIS_MONTH -> {
                    val (s, e) = DateFormatter.monthBoundsEpochDays(curYear, curMonth)
                    (receipt.purchaseDateEpochDay ?: -1L) in s..e
                }
                ReceiptDateFilter.LAST_30_DAYS -> {
                    (receipt.purchaseDateEpochDay ?: -1L) >= (todayEpoch - 30L)
                }
                ReceiptDateFilter.THIS_YEAR -> {
                    val startOfYear = DateFormatter.calendarToEpochDay(curYear, 1, 1)
                    val endOfYear = DateFormatter.calendarToEpochDay(curYear, 12, 31)
                    (receipt.purchaseDateEpochDay ?: -1L) in startOfYear..endOfYear
                }
            }

            matchesQuery && matchesCategory && matchesDate
        }

        val sorted = when (criteria.sortOption) {
            ReceiptSortOption.NEWEST -> filtered.sortedByDescending { it.purchaseDateEpochDay ?: 0L }
            ReceiptSortOption.OLDEST -> filtered.sortedBy { it.purchaseDateEpochDay ?: Long.MAX_VALUE }
            ReceiptSortOption.HIGHEST_AMOUNT -> filtered.sortedByDescending { it.totalCents ?: 0L }
            ReceiptSortOption.LOWEST_AMOUNT -> filtered.sortedBy { it.totalCents ?: Long.MAX_VALUE }
        }

        val groups = if (criteria.sortOption == ReceiptSortOption.HIGHEST_AMOUNT ||
            criteria.sortOption == ReceiptSortOption.LOWEST_AMOUNT
        ) {
            if (sorted.isEmpty()) emptyList()
            else listOf(
                ReceiptMonthGroup(
                    monthLabel = "${sorted.size} Matching Receipt${if (sorted.size == 1) "" else "s"}",
                    receipts = sorted,
                    totalCents = sorted.sumOf { it.totalCents ?: 0L }
                )
            )
        } else {
            sorted.groupBy { receipt ->
                receipt.purchaseDateEpochDay?.let { day ->
                    val (y, m) = DateFormatter.epochDayToYearMonth(day)
                    DateFormatter.formatMonthYear(y, m)
                } ?: "Undated"
            }.map { (label, list) ->
                ReceiptMonthGroup(
                    monthLabel = label,
                    receipts = list,
                    totalCents = list.sumOf { it.totalCents ?: 0L }
                )
            }
        }

        ReceiptsUiState(
            searchQuery = criteria.query,
            selectedCategoryId = criteria.categoryId,
            dateFilter = criteria.dateFilter,
            sortOption = criteria.sortOption,
            groupedReceipts = groups,
            totalFilteredCount = sorted.size,
            hasAnySavedReceipts = allReceipts.isNotEmpty(),
            selectedIds = selected.intersect(allReceipts.map { it.id }.toSet()),
            settings = settings,
            statusMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ReceiptsUiState(selectedCategoryId = initialCategoryId)
    )

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun selectCategory(categoryId: String?) {
        selectedCategoryId.value = categoryId
    }

    fun selectDateFilter(filter: ReceiptDateFilter) {
        dateFilter.value = filter
    }

    fun selectSortOption(option: ReceiptSortOption) {
        sortOption.value = option
    }

    fun toggleSelection(receiptId: String) {
        selectedIds.update { current ->
            if (receiptId in current) current - receiptId else current + receiptId
        }
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun dismissStatusMessage() {
        statusMessage.value = null
    }

    fun deleteSelectedReceipts() {
        val ids = selectedIds.value
        if (ids.isEmpty()) return
        val toDelete = uiState.value.groupedReceipts
            .flatMap { it.receipts }
            .filter { it.id in ids }
        viewModelScope.launch {
            receiptRepository.deleteMultipleReceipts(toDelete)
                .onSuccess {
                    selectedIds.value = emptySet()
                    statusMessage.value = "Deleted ${toDelete.size} receipt(s)."
                }
                .onFailure { err ->
                    statusMessage.value = err.localizedMessage ?: "Unable to delete selected receipts."
                }
        }
    }

    fun clearFilters() {
        searchQuery.value = ""
        selectedCategoryId.value = null
        dateFilter.value = ReceiptDateFilter.ALL
    }
}
