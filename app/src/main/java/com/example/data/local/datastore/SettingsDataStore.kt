package com.example.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.common.DateFormatter
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "snapreceipt_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val CURRENCY_CODE = stringPreferencesKey("currency_code")
        val DATE_PATTERN = stringPreferencesKey("date_pattern")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val AI_EXTRACTION_ENABLED = booleanPreferencesKey("ai_extraction_enabled")
        val AI_INSIGHTS_ENABLED = booleanPreferencesKey("ai_insights_enabled")
        val CLOUD_BACKUP_ENABLED = booleanPreferencesKey("cloud_backup_enabled")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AD_CONSENT_GRANTED = booleanPreferencesKey("ad_consent_granted")
        val ADS_REMOVED = booleanPreferencesKey("ads_removed")
        val AI_REQUESTS_THIS_MONTH = intPreferencesKey("ai_requests_this_month")
        val AI_QUOTA_MONTH_KEY = stringPreferencesKey("ai_quota_month_key")
        val LAST_CLOUD_SYNC_MILLIS = stringPreferencesKey("last_cloud_sync_millis")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
        val currentMonthKey = DateFormatter.currentYearMonthKey()
        val storedMonthKey = prefs[Keys.AI_QUOTA_MONTH_KEY] ?: currentMonthKey
        val requests = if (storedMonthKey == currentMonthKey) {
            prefs[Keys.AI_REQUESTS_THIS_MONTH] ?: 0
        } else {
            0
        }
        UserSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            currencyCode = prefs[Keys.CURRENCY_CODE] ?: "USD",
            datePattern = prefs[Keys.DATE_PATTERN] ?: "MM/dd/yyyy",
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            aiExtractionEnabled = prefs[Keys.AI_EXTRACTION_ENABLED] ?: true,
            aiInsightsEnabled = prefs[Keys.AI_INSIGHTS_ENABLED] ?: true,
            cloudBackupEnabled = prefs[Keys.CLOUD_BACKUP_ENABLED] ?: false,
            themeMode = ThemeMode.entries.firstOrNull { it.name == prefs[Keys.THEME_MODE] } ?: ThemeMode.LIGHT,
            adConsentGranted = prefs[Keys.AD_CONSENT_GRANTED] ?: true,
            adsRemoved = prefs[Keys.ADS_REMOVED] ?: false,
            aiRequestsThisMonth = requests,
            aiQuotaMonthKey = currentMonthKey
        )
    }

    val lastCloudSyncFlow: Flow<Long?> = context.settingsDataStore.data.map { prefs ->
        prefs[Keys.LAST_CLOUD_SYNC_MILLIS]?.toLongOrNull()
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.settingsDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setDatePattern(pattern: String) {
        context.settingsDataStore.edit { it[Keys.DATE_PATTERN] = pattern }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setAiExtractionEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AI_EXTRACTION_ENABLED] = enabled }
    }

    suspend fun setAiInsightsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AI_INSIGHTS_ENABLED] = enabled }
    }

    suspend fun setCloudBackupEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.CLOUD_BACKUP_ENABLED] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAdConsentGranted(granted: Boolean) {
        context.settingsDataStore.edit { it[Keys.AD_CONSENT_GRANTED] = granted }
    }

    suspend fun incrementAiRequestCount() {
        val currentMonthKey = DateFormatter.currentYearMonthKey()
        context.settingsDataStore.edit { prefs ->
            val prevKey = prefs[Keys.AI_QUOTA_MONTH_KEY]
            val prevCount = if (prevKey == currentMonthKey) (prefs[Keys.AI_REQUESTS_THIS_MONTH] ?: 0) else 0
            prefs[Keys.AI_QUOTA_MONTH_KEY] = currentMonthKey
            prefs[Keys.AI_REQUESTS_THIS_MONTH] = prevCount + 1
        }
    }

    suspend fun updateLastCloudSync(timestampMillis: Long) {
        context.settingsDataStore.edit { it[Keys.LAST_CLOUD_SYNC_MILLIS] = timestampMillis.toString() }
    }

    suspend fun resetUserDataPreferences() {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.CLOUD_BACKUP_ENABLED] = false
            prefs.remove(Keys.LAST_CLOUD_SYNC_MILLIS)
            prefs[Keys.AI_REQUESTS_THIS_MONTH] = 0
        }
    }
}
