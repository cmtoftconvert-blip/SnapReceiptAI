package com.example.feature.account

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.remote.firebase.CloudBackupRepository
import com.example.data.repository.BudgetRepository
import com.example.data.repository.ReceiptRepository
import com.example.domain.model.UserSettings
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AccountBackupUiState(
    val user: FirebaseUser? = null,
    val settings: UserSettings = UserSettings(),
    val lastSyncMillis: Long? = null,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class AccountBackupViewModel(
    private val cloudBackupRepository: CloudBackupRepository,
    private val receiptRepository: ReceiptRepository,
    private val budgetRepository: BudgetRepository,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val isBusy = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AccountBackupUiState> = combine(
        cloudBackupRepository.observeAuthUser(),
        settingsDataStore.settingsFlow,
        settingsDataStore.lastCloudSyncFlow,
        isBusy,
        combine(statusMessage, errorMessage) { s, e -> s to e }
    ) { user, settings, lastSync, busy, (status, err) ->
        AccountBackupUiState(
            user = user,
            settings = settings,
            lastSyncMillis = lastSync,
            isBusy = busy,
            statusMessage = status,
            errorMessage = err
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AccountBackupUiState(user = cloudBackupRepository.currentUser())
    )

    fun signInWithGoogle(context: Context) {
        val credentialManager = CredentialManager.create(context)
        isBusy.value = true
        errorMessage.value = null
        statusMessage.value = null
        cloudBackupRepository.launchGoogleSignIn(
            context = context,
            credentialManager = credentialManager,
            scope = viewModelScope,
            onAuthSuccess = {
                isBusy.value = false
                statusMessage.value = "Signed in with Google."
            },
            onAuthError = { msg ->
                isBusy.value = false
                errorMessage.value = msg
            },
            onAuthCancelled = {
                isBusy.value = false
            }
        )
    }

    fun setCloudBackupEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setCloudBackupEnabled(enabled)
            if (enabled && cloudBackupRepository.currentUser() != null) {
                backupNow()
            }
        }
    }

    fun backupNow() {
        if (cloudBackupRepository.currentUser() == null) {
            errorMessage.value = "Sign in with Google first to back up your receipts."
            return
        }
        viewModelScope.launch {
            isBusy.value = true
            errorMessage.value = null
            statusMessage.value = null
            val receipts = receiptRepository.getConfirmedReceiptsOnce()
            val budgets = budgetRepository.getAllBudgetsOnce()
            cloudBackupRepository.backupAllToCloud(
                receipts = receipts,
                budgets = budgets,
                cloudBackupEnabled = true
            ).onSuccess { count ->
                val now = System.currentTimeMillis()
                settingsDataStore.setCloudBackupEnabled(true)
                settingsDataStore.updateLastCloudSync(now)
                statusMessage.value = "Backed up $count receipt(s) and ${budgets.size} budget(s) to cloud."
            }.onFailure { err ->
                errorMessage.value = err.localizedMessage ?: "Cloud backup failed."
            }
            isBusy.value = false
        }
    }

    fun restoreFromCloud() {
        if (cloudBackupRepository.currentUser() == null) {
            errorMessage.value = "Sign in with Google first to restore cloud backups."
            return
        }
        viewModelScope.launch {
            isBusy.value = true
            errorMessage.value = null
            statusMessage.value = null
            cloudBackupRepository.restoreFromCloud()
                .onSuccess { (receipts, budgets) ->
                    receiptRepository.restoreReceiptsFromCloud(receipts)
                    budgetRepository.restoreBudgetsFromCloud(budgets)
                    settingsDataStore.updateLastCloudSync(System.currentTimeMillis())
                    statusMessage.value = "Restored ${receipts.size} receipt(s) and ${budgets.size} budget(s)."
                }
                .onFailure { err ->
                    errorMessage.value = err.localizedMessage ?: "Failed to restore cloud data."
                }
            isBusy.value = false
        }
    }

    fun signOut(context: Context) {
        val credentialManager = CredentialManager.create(context)
        viewModelScope.launch {
            isBusy.value = true
            cloudBackupRepository.signOut(credentialManager)
            settingsDataStore.setCloudBackupEnabled(false)
            statusMessage.value = "Signed out."
            isBusy.value = false
        }
    }

    fun deleteCloudAccountAndData(context: Context) {
        val credentialManager = CredentialManager.create(context)
        viewModelScope.launch {
            isBusy.value = true
            errorMessage.value = null
            cloudBackupRepository.deleteFirebaseAccount(credentialManager)
                .onSuccess {
                    settingsDataStore.setCloudBackupEnabled(false)
                    statusMessage.value = "Cloud backup data and account link deleted."
                }
                .onFailure { err ->
                    errorMessage.value = err.localizedMessage ?: "Unable to delete cloud account."
                }
            isBusy.value = false
        }
    }

    fun dismissMessages() {
        statusMessage.value = null
        errorMessage.value = null
    }
}
