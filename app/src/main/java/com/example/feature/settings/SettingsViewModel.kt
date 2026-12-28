package com.example.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.repository.BudgetRepository
import com.example.data.repository.InsightsRepository
import com.example.data.repository.ReceiptRepository
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val statusMessage: String? = null
)

class SettingsViewModel(
    private val settingsDataStore: SettingsDataStore,
    private val receiptRepository: ReceiptRepository,
    private val budgetRepository: BudgetRepository,
    private val insightsRepository: InsightsRepository
) : ViewModel() {

    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsDataStore.settingsFlow,
        statusMessage
    ) { settings, msg ->
        SettingsUiState(settings = settings, statusMessage = msg)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = SettingsUiState()
    )

    fun setDatePattern(pattern: String) {
        viewModelScope.launch { settingsDataStore.setDatePattern(pattern) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setNotificationsEnabled(enabled) }
    }

    fun setAiExtractionEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setAiExtractionEnabled(enabled) }
    }

    fun setAiInsightsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setAiInsightsEnabled(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsDataStore.setThemeMode(mode) }
    }

    fun setAdConsentGranted(granted: Boolean) {
        viewModelScope.launch { settingsDataStore.setAdConsentGranted(granted) }
    }

    fun deleteAllPersonalData() {
        viewModelScope.launch {
            receiptRepository.deleteAllLocalData()
            budgetRepository.deleteAllBudgets()
            insightsRepository.clearCachedInsights()
            settingsDataStore.resetUserDataPreferences()
            statusMessage.value = "All local receipts, budgets, and receipt photos have been deleted."
        }
    }

    fun dismissStatus() {
        statusMessage.value = null
    }
}
