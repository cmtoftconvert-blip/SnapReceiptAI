package com.example.feature.budgets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.DateFormatter
import com.example.core.common.MoneyFormatter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.repository.BudgetRepository
import com.example.domain.model.BudgetProgress
import com.example.domain.model.UserSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

data class BudgetsUiState(
    val year: Int = Calendar.getInstance().get(Calendar.YEAR),
    val month: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val monthLabel: String = "",
    val budgets: List<BudgetProgress> = emptyList(),
    val totalBudgetCents: Long = 0L,
    val totalSpentCents: Long = 0L,
    val errorMessage: String? = null,
    val settings: UserSettings = UserSettings()
)

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetsViewModel(
    private val budgetRepository: BudgetRepository,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val currentCal = Calendar.getInstance()
    private val selectedMonth = MutableStateFlow(
        currentCal.get(Calendar.YEAR) to (currentCal.get(Calendar.MONTH) + 1)
    )
    private val errorMessage = MutableStateFlow<String?>(null)

    private val progressFlow = selectedMonth.flatMapLatest { (y, m) ->
        budgetRepository.observeBudgetProgressForMonth(y, m)
    }

    val uiState: StateFlow<BudgetsUiState> = combine(
        selectedMonth,
        progressFlow,
        settingsDataStore.settingsFlow,
        errorMessage
    ) { (y, m), progressList, settings, err ->
        BudgetsUiState(
            year = y,
            month = m,
            monthLabel = DateFormatter.formatMonthYear(y, m),
            budgets = progressList,
            totalBudgetCents = progressList.sumOf { it.budget.monthlyLimitCents },
            totalSpentCents = progressList.sumOf { it.spentCents },
            errorMessage = err,
            settings = settings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = BudgetsUiState(
            monthLabel = DateFormatter.formatMonthYear(
                currentCal.get(Calendar.YEAR),
                currentCal.get(Calendar.MONTH) + 1
            )
        )
    )

    fun previousMonth() {
        val (y, m) = selectedMonth.value
        selectedMonth.value = DateFormatter.previousMonth(y, m)
    }

    fun nextMonth() {
        val (y, m) = selectedMonth.value
        selectedMonth.value = if (m == 12) (y + 1) to 1 else y to (m + 1)
    }

    fun dismissError() {
        errorMessage.value = null
    }

    fun saveBudget(
        categoryId: String,
        limitInput: String,
        thresholdPercent: Int,
        onSuccess: () -> Unit
    ) {
        val limitCents = MoneyFormatter.parseDollarsToCents(limitInput)
        if (limitCents == null || limitCents <= 0L) {
            errorMessage.value = "Please enter a monthly budget greater than $0.00."
            return
        }
        val (y, m) = selectedMonth.value
        viewModelScope.launch {
            budgetRepository.saveBudget(
                categoryId = categoryId,
                monthlyLimitCents = limitCents,
                year = y,
                month = m,
                alertThresholdPercent = thresholdPercent
            ).onSuccess {
                errorMessage.value = null
                onSuccess()
            }.onFailure { err ->
                errorMessage.value = err.localizedMessage ?: "Failed to save budget."
            }
        }
    }

    fun deleteBudget(budgetId: String) {
        viewModelScope.launch {
            budgetRepository.deleteBudget(budgetId)
        }
    }
}
