package com.example.feature.receipts

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.common.DateFormatter
import com.example.core.common.MoneyFormatter
import com.example.core.common.ReportExporter
import com.example.core.designsystem.CategoryIconBadge
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.repository.ReceiptRepository
import com.example.domain.model.DefaultCategories
import com.example.domain.model.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptDetailsScreen(
    receiptId: String,
    receiptRepository: ReceiptRepository,
    settingsDataStore: SettingsDataStore,
    reportExporter: ReportExporter,
    onBack: () -> Unit,
    onEditReceipt: (String) -> Unit,
    onExportSingleReceipt: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val receipt by receiptRepository.observeReceiptById(receiptId).collectAsStateWithLifecycle(initialValue = null)
    val settings by settingsDataStore.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())

    var showDeleteDialog by remember { mutableStateOf(false) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var zoomedImagePath by remember { mutableStateOf<String?>(null) }

    zoomedImagePath?.let { imgPath ->
        Dialog(onDismissRequest = { zoomedImagePath = null }) {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(12.dp)) {
                    AsyncImage(
                        model = File(imgPath),
                        contentDescription = "Full receipt image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(440.dp)
                    )
                    TextButton(
                        onClick = { zoomedImagePath = null },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Close")
                    }
                }
            }
        }
    }

    if (showDeleteDialog && receipt != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Receipt?") },
            text = { Text("Remove ${receipt?.merchantName ?: "this receipt"} and delete its saved receipt images?") },
            confirmButton = {
                Button(
                    onClick = {
                        val current = receipt ?: return@Button
                        scope.launch {
                            receiptRepository.deleteConfirmedReceipt(current)
                            withContext(Dispatchers.Main.immediate) {
                                showDeleteDialog = false
                                onBack()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("details_confirm_delete_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showCategoryDialog && receipt != null) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("Change Category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DefaultCategories.all.forEach { cat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    val current = receipt ?: return@clickable
                                    scope.launch {
                                        receiptRepository.confirmAndSaveReceipt(current.copy(categoryId = cat.id))
                                        showCategoryDialog = false
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryIconBadge(category = cat, sizeDp = 28)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(cat.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCategoryDialog = false }) { Text("Close") }
            }
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Receipt Details") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("details_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onEditReceipt(receiptId) },
                        modifier = Modifier.testTag("details_edit_button")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit receipt")
                    }
                    IconButton(
                        onClick = { showDeleteDialog = true },
                        modifier = Modifier.testTag("details_delete_button")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete receipt", tint = MaterialTheme.colorScheme.error)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        val current = receipt
        if (current == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        val category = DefaultCategories.byId(current.categoryId)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    .testTag("receipt_details_screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header Summary Card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CategoryIconBadge(category = category, sizeDp = 46)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = current.merchantName ?: "Untitled Receipt",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = category.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = MoneyFormatter.formatCents(current.totalCents ?: 0L, current.currencyCode),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        DetailKeyValueRow(
                            "Purchase Date",
                            DateFormatter.formatEpochDay(current.purchaseDateEpochDay, settings.datePattern)
                        )
                        current.subtotalCents?.let {
                            DetailKeyValueRow("Subtotal", MoneyFormatter.formatCents(it, current.currencyCode))
                        }
                        current.taxCents?.let {
                            DetailKeyValueRow("Tax", MoneyFormatter.formatCents(it, current.currencyCode))
                        }
                        current.tipCents?.let {
                            DetailKeyValueRow("Tip", MoneyFormatter.formatCents(it, current.currencyCode))
                        }
                        DetailKeyValueRow(
                            "Total",
                            MoneyFormatter.formatCents(current.totalCents ?: 0L, current.currencyCode)
                        )
                        current.notes?.takeIf { it.isNotBlank() }?.let { note ->
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Text("Notes", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(note, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                // Multi-page Receipt Photos
                if (current.imagePaths.isNotEmpty()) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "Receipt Images (Tap to Zoom)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                items(current.imagePaths) { path ->
                                    AsyncImage(
                                        model = File(path),
                                        contentDescription = "Receipt image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 140.dp, height = 190.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { zoomedImagePath = path }
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showCategoryDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("details_change_category_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Category, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Category")
                    }

                    OutlinedButton(
                        onClick = {
                            val shareText = buildString {
                                appendLine("${current.merchantName ?: "Receipt"} - ${MoneyFormatter.formatCents(current.totalCents ?: 0L, current.currencyCode)}")
                                appendLine("Date: ${DateFormatter.formatEpochDay(current.purchaseDateEpochDay, settings.datePattern)}")
                                appendLine("Category: ${category.name}")
                                current.notes?.let { appendLine("Notes: $it") }
                            }
                            val imageIntent = reportExporter.createShareImagesIntent(
                                current.imagePaths,
                                current.merchantName ?: "Receipt"
                            )
                            val intent = imageIntent ?: Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Receipt"))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("details_share_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share")
                    }
                }

                Button(
                    onClick = { onExportSingleReceipt(current.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("details_export_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Filled.FileDownload, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Export Receipt Report")
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun DetailKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
