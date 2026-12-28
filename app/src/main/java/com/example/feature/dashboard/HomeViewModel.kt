package com.example.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.DateFormatter
import com.example.core.common.MoneyFormatter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.repository.InsightsRepository
import com.example.data.repository.ReceiptRepository
import com.example.domain.model.Category
import com.example.domain.model.DefaultCategories
import com.example.domain.model.Receipt
import com.example.domain.model.UserSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

enum class DashboardPeriod(val label: String) {
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
    ALL_TIME("All Recorded")
}

data class CategorySpendSummary(
    val category: Category,
    val totalCents: Long,
    val receiptCount: Int,
    val shareFraction: Float
)

data class HomeUiState(
    val isLoading: Boolean = true,
    val greeting: String = "Welcome back",
    val selectedPeriod: DashboardPeriod = DashboardPeriod.THIS_MONTH,
    val periodDisplayTitle: String = "",
    val totalSpendingCents: Long = 0L,
    val receiptCount: Int = 0,
    val comparisonText: String? = null,
    val topCategories: List<CategorySpendSummary> = emptyList(),
    val recentReceipts: List<Receipt> = emptyList(),
    val pendingReceipts: List<Receipt> = emptyList(),
    val aiInsightPreview: String? = null,
    val hasAnySavedReceipts: Boolean = false,
    val settings: UserSettings = UserSettings()
)

class HomeViewModel(
    private val receiptRepository: ReceiptRepository,
    private val insightsRepository: InsightsRepository,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val selectedPeriod = MutableStateFlow(DashboardPeriod.THIS_MONTH)
    private val aiInsightSummary = MutableStateFlow<String?>(null)

    val uiState: StateFlow<HomeUiState> = combine(
        receiptRepository.observeConfirmedReceipts(),
        receiptRepository.observePendingReceipts(),
        settingsDataStore.settingsFlow,
        selectedPeriod,
        aiInsightSummary
    ) { confirmed, pending, settings, period, cachedInsight ->
        val cal = Calendar.getInstance()
        val curYear = cal.get(Calendar.YEAR)
        val curMonth = cal.get(Calendar.MONTH) + 1
        val (prevYear, prevMonth) = DateFormatter.previousMonth(curYear, curMonth)

        val (periodTitle, filteredReceipts, previousReceipts) = when (period) {
            DashboardPeriod.THIS_MONTH -> {
                val (s, e) = DateFormatter.monthBoundsEpochDays(curYear, curMonth)
                val (ps, pe) = DateFormatter.monthBoundsEpochDays(prevYear, prevMonth)
                Triple(
                    "${DateFormatter.formatMonthYear(curYear, curMonth)} Spending",
                    confirmed.filter { (it.purchaseDateEpochDay ?: -1L) in s..e },
                    confirmed.filter { (it.purchaseDateEpochDay ?: -1L) in ps..pe }
                )
            }
            DashboardPeriod.LAST_MONTH -> {
                val (s, e) = DateFormatter.monthBoundsEpochDays(prevYear, prevMonth)
                val (ppY, ppM) = DateFormatter.previousMonth(prevYear, prevMonth)
                val (ps, pe) = DateFormatter.monthBoundsEpochDays(ppY, ppM)
                Triple(
                    "${DateFormatter.formatMonthYear(prevYear, prevMonth)} Spending",
                    confirmed.filter { (it.purchaseDateEpochDay ?: -1L) in s..e },
                    confirmed.filter { (it.purchaseDateEpochDay ?: -1L) in ps..pe }
                )
            }
            DashboardPeriod.ALL_TIME -> {
                Triple("All Recorded Spending", confirmed, emptyList())
            }
        }

        val totalCents = filteredReceipts.sumOf { it.totalCents ?: 0L }
        val prevTotalCents = previousReceipts.sumOf { it.totalCents ?: 0L }

        val comparisonText = if (
            period != DashboardPeriod.ALL_TIME &&
            filteredReceipts.isNotEmpty() &&
            previousReceipts.isNotEmpty() &&
            prevTotalCents > 0L
        ) {
            val diff = totalCents - prevTotalCents
            when {
                diff > 0L -> "${MoneyFormatter.formatCents(diff)} higher than previous month"
                diff < 0L -> "${MoneyFormatter.formatCents(-diff)} lower than previous month"
                else -> "Same total as previous month"
            }
        } else {
            null
        }

        val categorySummaries = filteredReceipts
            .groupBy { it.categoryId }
            .map { (catId, list) ->
                val sum = list.sumOf { it.totalCents ?: 0L }
                CategorySpendSummary(
                    category = DefaultCategories.byId(catId),
                    totalCents = sum,
                    receiptCount = list.size,
                    shareFraction = if (totalCents > 0L) (sum.toFloat() / totalCents.toFloat()).coerceIn(0f, 1f) else 0f
                )
            }
            .sortedByDescending { it.totalCents }
            .take(5)

        HomeUiState(
            isLoading = false,
            greeting = timeOfDayGreeting(),
            selectedPeriod = period,
            periodDisplayTitle = periodTitle,
            totalSpendingCents = totalCents,
            receiptCount = filteredReceipts.size,
            comparisonText = comparisonText,
            topCategories = categorySummaries,
            recentReceipts = confirmed.take(5),
            pendingReceipts = pending,
            aiInsightPreview = if (confirmed.isNotEmpty()) cachedInsight else null,
            hasAnySavedReceipts = confirmed.isNotEmpty(),
            settings = settings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = HomeUiState(isLoading = true)
    )

    init {
        refreshPeriodInsight()
    }

    fun selectPeriod(period: DashboardPeriod) {
        selectedPeriod.value = period
        refreshPeriodInsight()
    }

    fun refreshPeriodInsight() {
        viewModelScope.launch {
            val cal = Calendar.getInstance()
            val curYear = cal.get(Calendar.YEAR)
            val curMonth = cal.get(Calendar.MONTH) + 1
            val (prevYear, prevMonth) = DateFormatter.previousMonth(curYear, curMonth)
            val (s, e) = when (selectedPeriod.value) {
                DashboardPeriod.THIS_MONTH -> DateFormatter.monthBoundsEpochDays(curYear, curMonth)
                DashboardPeriod.LAST_MONTH -> DateFormatter.monthBoundsEpochDays(prevYear, prevMonth)
                DashboardPeriod.ALL_TIME -> DateFormatter.monthBoundsEpochDays(curYear, curMonth)
            }
            val (ps, pe) = DateFormatter.monthBoundsEpochDays(prevYear, prevMonth)
            val label = DateFormatter.formatMonthYear(curYear, curMonth)
            val prevLabel = DateFormatter.formatMonthYear(prevYear, prevMonth)
            insightsRepository.getOrGeneratePeriodInsight(s, e, label, ps, pe, prevLabel)
                .onSuccess { insight ->
                    aiInsightSummary.value = insight?.summary
                }
        }
    }

    private fun timeOfDayGreeting(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            else -> "Good evening"
        }
    }
}
