package com.example.feature.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.DateFormatter
import com.example.core.common.MoneyFormatter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.repository.BudgetRepository
import com.example.data.repository.InsightsRepository
import com.example.data.repository.ReceiptRepository
import com.example.domain.model.BudgetProgress
import com.example.domain.model.DefaultCategories
import com.example.domain.model.UserSettings
import com.example.feature.dashboard.CategorySpendSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

enum class InsightsPeriod(val label: String) {
    CURRENT_MONTH("This Month"),
    PREVIOUS_MONTH("Last Month"),
    THREE_MONTHS("3 Months"),
    SIX_MONTHS("6 Months"),
    CUSTOM("Custom")
}

data class MerchantSpendSummary(
    val merchantName: String,
    val totalCents: Long,
    val visitCount: Int
)

data class InsightsUiState(
    val selectedPeriod: InsightsPeriod = InsightsPeriod.CURRENT_MONTH,
    val periodRangeLabel: String = "",
    val customStartEpochDay: Long? = null,
    val customEndEpochDay: Long? = null,
    val totalSpentCents: Long = 0L,
    val receiptCount: Int = 0,
    val averageReceiptCents: Long = 0L,
    val comparisonText: String? = null,
    val categoryBreakdowns: List<CategorySpendSummary> = emptyList(),
    val topMerchants: List<MerchantSpendSummary> = emptyList(),
    val budgetProgress: List<BudgetProgress> = emptyList(),
    val aiMonthlySummary: String? = null,
    val isRefreshingAi: Boolean = false,
    val settings: UserSettings = UserSettings()
)

class InsightsViewModel(
    private val receiptRepository: ReceiptRepository,
    private val budgetRepository: BudgetRepository,
    private val insightsRepository: InsightsRepository,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val selectedPeriod = MutableStateFlow(InsightsPeriod.CURRENT_MONTH)
    private val customRange = MutableStateFlow<Pair<Long, Long>?>(null)
    private val aiSummaryText = MutableStateFlow<String?>(null)
    private val isRefreshingAi = MutableStateFlow(false)

    private val curCal = Calendar.getInstance()
    private val curYear = curCal.get(Calendar.YEAR)
    private val curMonth = curCal.get(Calendar.MONTH) + 1

    val uiState: StateFlow<InsightsUiState> = combine(
        combine(
            receiptRepository.observeConfirmedReceipts(),
            budgetRepository.observeBudgetProgressForMonth(curYear, curMonth),
            settingsDataStore.settingsFlow
        ) { receipts, budgets, settings ->
            Triple(receipts, budgets, settings)
        },
        selectedPeriod,
        customRange,
        aiSummaryText,
        isRefreshingAi
    ) { (allReceipts, budgets, settings), period, custom, aiSummary, refreshing ->
        val (startDay, endDay, rangeLabel, prevBounds) = resolvePeriodBounds(period, custom)

        val periodReceipts = allReceipts.filter { r ->
            val day = r.purchaseDateEpochDay ?: return@filter false
            day in startDay..endDay
        }

        val totalCents = periodReceipts.sumOf { it.totalCents ?: 0L }
        val count = periodReceipts.size
        val averageCents = if (count > 0) totalCents / count else 0L

        val comparisonText = prevBounds?.let { (ps, pe, prevLabel) ->
            val prevReceipts = allReceipts.filter { r ->
                val day = r.purchaseDateEpochDay ?: return@filter false
                day in ps..pe
            }
            val prevTotal = prevReceipts.sumOf { it.totalCents ?: 0L }
            if (periodReceipts.isEmpty() || prevReceipts.isEmpty() || prevTotal <= 0L) {
                null
            } else {
                val diff = totalCents - prevTotal
                when {
                    diff > 0L -> "${MoneyFormatter.formatCents(diff)} more than $prevLabel"
                    diff < 0L -> "${MoneyFormatter.formatCents(-diff)} less than $prevLabel"
                    else -> "Matches recorded spending in $prevLabel"
                }
            }
        }

        val categories = periodReceipts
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

        val topMerchants = periodReceipts
            .groupBy { it.merchantName?.trim()?.ifBlank { "Unknown Merchant" } ?: "Unknown Merchant" }
            .map { (merchant, list) ->
                MerchantSpendSummary(
                    merchantName = merchant,
                    totalCents = list.sumOf { it.totalCents ?: 0L },
                    visitCount = list.size
                )
            }
            .sortedByDescending { it.totalCents }
            .take(5)

        InsightsUiState(
            selectedPeriod = period,
            periodRangeLabel = rangeLabel,
            customStartEpochDay = custom?.first ?: startDay,
            customEndEpochDay = custom?.second ?: endDay,
            totalSpentCents = totalCents,
            receiptCount = count,
            averageReceiptCents = averageCents,
            comparisonText = comparisonText,
            categoryBreakdowns = categories,
            topMerchants = topMerchants,
            budgetProgress = budgets,
            aiMonthlySummary = if (count > 0) aiSummary else null,
            isRefreshingAi = refreshing,
            settings = settings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = InsightsUiState()
    )

    init {
        refreshAiSummary()
    }

    fun selectPeriod(period: InsightsPeriod) {
        selectedPeriod.value = period
        refreshAiSummary()
    }

    fun setCustomRange(startEpochDay: Long, endEpochDay: Long) {
        val orderedStart = minOf(startEpochDay, endEpochDay)
        val orderedEnd = maxOf(startEpochDay, endEpochDay)
        customRange.value = orderedStart to orderedEnd
        selectedPeriod.value = InsightsPeriod.CUSTOM
        refreshAiSummary()
    }

    fun refreshAiSummary() {
        viewModelScope.launch {
            isRefreshingAi.value = true
            val (start, end, label, prev) = resolvePeriodBounds(selectedPeriod.value, customRange.value)
            insightsRepository.getOrGeneratePeriodInsight(
                startEpochDay = start,
                endEpochDay = end,
                periodLabel = label,
                prevStartEpochDay = prev?.first,
                prevEndEpochDay = prev?.second,
                prevLabel = prev?.third
            ).onSuccess { insight ->
                aiSummaryText.value = insight?.summary
            }
            isRefreshingAi.value = false
        }
    }

    private data class PeriodBounds(
        val start: Long,
        val end: Long,
        val label: String,
        val prev: Triple<Long, Long, String>?
    )

    private fun resolvePeriodBounds(period: InsightsPeriod, custom: Pair<Long, Long>?): PeriodBounds {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val (prevY, prevM) = DateFormatter.previousMonth(year, month)
        return when (period) {
            InsightsPeriod.CURRENT_MONTH -> {
                val (s, e) = DateFormatter.monthBoundsEpochDays(year, month)
                val (ps, pe) = DateFormatter.monthBoundsEpochDays(prevY, prevM)
                PeriodBounds(
                    s, e, DateFormatter.formatMonthYear(year, month),
                    Triple(ps, pe, DateFormatter.formatMonthYear(prevY, prevM))
                )
            }
            InsightsPeriod.PREVIOUS_MONTH -> {
                val (s, e) = DateFormatter.monthBoundsEpochDays(prevY, prevM)
                val (ppY, ppM) = DateFormatter.previousMonth(prevY, prevM)
                val (ps, pe) = DateFormatter.monthBoundsEpochDays(ppY, ppM)
                PeriodBounds(
                    s, e, DateFormatter.formatMonthYear(prevY, prevM),
                    Triple(ps, pe, DateFormatter.formatMonthYear(ppY, ppM))
                )
            }
            InsightsPeriod.THREE_MONTHS -> {
                val end = DateFormatter.monthBoundsEpochDays(year, month).second
                var sy = year
                var sm = month
                repeat(2) {
                    val p = DateFormatter.previousMonth(sy, sm)
                    sy = p.first
                    sm = p.second
                }
                val start = DateFormatter.monthBoundsEpochDays(sy, sm).first
                PeriodBounds(start, end, "Last 3 Months", null)
            }
            InsightsPeriod.SIX_MONTHS -> {
                val end = DateFormatter.monthBoundsEpochDays(year, month).second
                var sy = year
                var sm = month
                repeat(5) {
                    val p = DateFormatter.previousMonth(sy, sm)
                    sy = p.first
                    sm = p.second
                }
                val start = DateFormatter.monthBoundsEpochDays(sy, sm).first
                PeriodBounds(start, end, "Last 6 Months", null)
            }
            InsightsPeriod.CUSTOM -> {
                val fallback = DateFormatter.monthBoundsEpochDays(year, month)
                val s = custom?.first ?: fallback.first
                val e = custom?.second ?: fallback.second
                PeriodBounds(
                    s, e,
                    "${DateFormatter.formatEpochDay(s)} – ${DateFormatter.formatEpochDay(e)}",
                    null
                )
            }
        }
    }
}
