package com.example.feature.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.domain.model.ThemeMode

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenAccountBackup: () -> Unit,
    onOpenExportReports: () -> Unit,
    onOpenBudgets: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var infoDialogTitle by remember { mutableStateOf<String?>(null) }
    var infoDialogBody by remember { mutableStateOf("") }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            title = { Text("Delete All Personal Data?") },
            text = {
                Text("This permanently deletes all saved receipts, photos, budgets, and AI insights stored on this device. Cloud backups, if enabled, are managed under Cloud Backup & Account.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteAllPersonalData()
                        showDeleteAllDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("settings_confirm_delete_all")
                ) {
                    Text("Delete Everything")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) { Text("Cancel") }
            }
        )
    }

    infoDialogTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { infoDialogTitle = null },
            title = { Text(title) },
            text = { Text(infoDialogBody) },
            confirmButton = {
                TextButton(onClick = { infoDialogTitle = null }) { Text("Close") }
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .testTag("settings_screen"),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            state.statusMessage?.let { msg ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(msg, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSecondaryContainer)
                            TextButton(onClick = { viewModel.dismissStatus() }) { Text("OK") }
                        }
                    }
                }
            }

            // General Preferences
            item {
                SettingsSectionCard(title = "Preferences") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Currency", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text("US Consumer Default", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(state.settings.currencyCode, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Text("Date Format", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("MM/dd/yyyy", "yyyy-MM-dd").forEach { pattern ->
                            FilterChip(
                                selected = state.settings.datePattern == pattern,
                                onClick = { viewModel.setDatePattern(pattern) },
                                label = { Text(pattern) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                )
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Text("Theme", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("settings_theme_${mode.name.lowercase()}")
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingsToggleRow(
                        title = "Budget & Review Notifications",
                        subtitle = "Remind about pending receipt reviews and budget alerts",
                        checked = state.settings.notificationsEnabled,
                        onCheckedChange = viewModel::setNotificationsEnabled
                    )
                }
            }

            // AI & Privacy Settings
            item {
                SettingsSectionCard(title = "AI Settings & Privacy") {
                    SettingsToggleRow(
                        title = "AI Receipt Field Assist",
                        subtitle = "Use Gemini AI when on-device OCR needs help parsing merchant or totals",
                        checked = state.settings.aiExtractionEnabled,
                        onCheckedChange = viewModel::setAiExtractionEnabled,
                        testTag = "settings_ai_extraction_toggle"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingsToggleRow(
                        title = "AI Insights & Assistant",
                        subtitle = "Enable Ask SnapReceipt AI and spending summaries",
                        checked = state.settings.aiInsightsEnabled,
                        onCheckedChange = viewModel::setAiInsightsEnabled,
                        testTag = "settings_ai_insights_toggle"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Text(
                        text = "AI Usage This Month: ${state.settings.aiRequestsThisMonth} request(s)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Privacy Note: AI insights send structured spending summaries and OCR text only—never raw receipt photos or ad tracking profiles.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingsToggleRow(
                        title = "Show Sponsored Placements",
                        subtitle = "Non-personalized AdMob slots on Home, Receipts, and Insights",
                        checked = state.settings.adConsentGranted,
                        onCheckedChange = viewModel::setAdConsentGranted
                    )
                }
            }

            // Data, Cloud & Budgets
            item {
                SettingsSectionCard(title = "Data & Backup") {
                    SettingsNavigationRow(
                        icon = Icons.Outlined.CloudUpload,
                        title = "Cloud Backup & Account",
                        subtitle = if (state.settings.cloudBackupEnabled) "Enabled (Google Sign-In)" else "Optional encrypted cloud sync",
                        onClick = onOpenAccountBackup,
                        testTag = "settings_account_backup_row"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingsNavigationRow(
                        icon = Icons.Outlined.FileDownload,
                        title = "Export & Reports",
                        subtitle = "Generate PDF reports, CSV spreadsheets, or share images",
                        onClick = onOpenExportReports,
                        testTag = "settings_export_row"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingsNavigationRow(
                        icon = Icons.Outlined.Description,
                        title = "Monthly Budgets",
                        subtitle = "Manage category spending limits",
                        onClick = onOpenBudgets
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingsNavigationRow(
                        icon = Icons.Outlined.DeleteForever,
                        title = "Delete All Personal Data",
                        subtitle = "Erase all local receipts, photos, and budgets",
                        isDestructive = true,
                        onClick = { showDeleteAllDialog = true },
                        testTag = "settings_delete_all_row"
                    )
                }
            }

            // Legal & Support
            item {
                SettingsSectionCard(title = "About & Support") {
                    SettingsNavigationRow(
                        icon = Icons.Outlined.PrivacyTip,
                        title = "Privacy Policy",
                        subtitle = "How SnapReceipt AI protects your receipts",
                        onClick = {
                            infoDialogTitle = "Privacy Policy"
                            infoDialogBody = "SnapReceipt AI stores your receipt images and purchase records privately on your device by default. Cloud backup is strictly optional and gated behind Google Sign-In. Receipt contents are never used for personalized advertising."
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingsNavigationRow(
                        icon = Icons.Outlined.Description,
                        title = "Terms of Use",
                        subtitle = "Service terms & disclaimers",
                        onClick = {
                            infoDialogTitle = "Terms of Use"
                            infoDialogBody = "SnapReceipt AI helps organize personal purchase receipts. Automated OCR and AI extraction may occasionally misread printed text; please review amounts before saving. Spending insights are informational and do not constitute tax, legal, or financial advice."
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingsNavigationRow(
                        icon = Icons.Outlined.HelpOutline,
                        title = "Help & Feedback",
                        subtitle = "Send feedback or troubleshooting tips",
                        onClick = {
                            val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                data = Uri.parse("mailto:support@snapreceipt.app")
                                putExtra(Intent.EXTRA_SUBJECT, "SnapReceipt AI Feedback (v${BuildConfig.VERSION_NAME})")
                            }
                            runCatching { context.startActivity(emailIntent) }.onFailure {
                                infoDialogTitle = "Help & Feedback"
                                infoDialogBody = "For help or feedback, contact support@snapreceipt.app. Tips: Ensure bright, even lighting when scanning faded thermal receipts."
                            }
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Text(
                        text = "SnapReceipt AI v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SettingsNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    isDestructive: Boolean = false,
    testTag: String? = null
) {
    val tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .let { if (testTag != null) it.testTag(testTag) else it },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
