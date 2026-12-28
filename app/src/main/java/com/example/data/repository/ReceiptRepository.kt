package com.example.data.repository

import com.example.core.analytics.PrivacySafeAnalytics
import com.example.core.common.ImageStorageManager
import com.example.core.common.MoneyFormatter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.local.db.CategoryDao
import com.example.data.local.db.ExpenseDao
import com.example.data.local.db.ExpenseEntity
import com.example.data.local.db.ReceiptDao
import com.example.data.local.ocr.LocalReceiptParser
import com.example.data.local.ocr.MlKitOcrEngine
import com.example.data.mapper.toDomain
import com.example.data.mapper.toEntity
import com.example.data.remote.ai.GeminiAiService
import com.example.data.remote.firebase.CloudBackupRepository
import com.example.domain.model.Category
import com.example.domain.model.DefaultCategories
import com.example.domain.model.DuplicateCandidate
import com.example.domain.model.ExtractionStatus
import com.example.domain.model.Receipt
import com.example.domain.model.ReviewField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

class ReceiptRepository(
    private val receiptDao: ReceiptDao,
    private val expenseDao: ExpenseDao,
    private val categoryDao: CategoryDao,
    private val imageStorageManager: ImageStorageManager,
    private val ocrEngine: MlKitOcrEngine,
    private val aiService: GeminiAiService,
    private val settingsDataStore: SettingsDataStore,
    private val cloudBackupRepository: CloudBackupRepository
) {
    fun observeConfirmedReceipts(): Flow<List<Receipt>> =
        receiptDao.observeConfirmedReceipts().map { list -> list.map { it.toDomain() } }

    fun observePendingReceipts(): Flow<List<Receipt>> =
        receiptDao.observePendingReceipts().map { list -> list.map { it.toDomain() } }

    fun observeReceiptById(id: String): Flow<Receipt?> =
        receiptDao.observeReceiptById(id).map { it?.toDomain() }

    fun observeCategories(): Flow<List<Category>> =
        categoryDao.observeCategories().map { list ->
            if (list.isEmpty()) DefaultCategories.all else list.map { it.toDomain() }
        }

    suspend fun getReceiptById(id: String): Receipt? =
        receiptDao.getReceiptById(id)?.toDomain()

    suspend fun getConfirmedReceiptsOnce(): List<Receipt> =
        receiptDao.getConfirmedReceiptsOnce().map { it.toDomain() }

    suspend fun createCapturedReceipt(imagePaths: List<String>): Result<Receipt> {
        return try {
            val limitedPaths = imagePaths.take(5)
            val hash = imageStorageManager.computeSha256(limitedPaths)
            val now = System.currentTimeMillis()
            val receipt = Receipt(
                id = UUID.randomUUID().toString(),
                merchantName = null,
                purchaseDateEpochDay = null,
                subtotalCents = null,
                taxCents = null,
                tipCents = null,
                totalCents = null,
                currencyCode = "USD",
                imagePaths = limitedPaths,
                imageHash = hash,
                rawOcrText = null,
                extractionStatus = ExtractionStatus.CAPTURED,
                categoryId = "other",
                notes = null,
                uncertainFields = setOf(ReviewField.MERCHANT, ReviewField.PURCHASE_DATE, ReviewField.TOTAL),
                createdAtMillis = now,
                updatedAtMillis = now
            )
            receiptDao.upsertReceipt(receipt.toEntity())
            PrivacySafeAnalytics.logEvent(
                "receipt_captured",
                mapOf("page_count" to limitedPaths.size.toString())
            )
            Result.success(receipt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateReceiptImages(receiptId: String, newImagePaths: List<String>): Result<Receipt> {
        return try {
            val existing = receiptDao.getReceiptById(receiptId)?.toDomain()
                ?: return Result.failure(IllegalArgumentException("Receipt not found."))
            val limited = newImagePaths.take(5)
            val hash = imageStorageManager.computeSha256(limited)
            val updated = existing.copy(
                imagePaths = limited,
                imageHash = hash,
                extractionStatus = ExtractionStatus.CAPTURED,
                extractionError = null,
                updatedAtMillis = System.currentTimeMillis()
            )
            receiptDao.upsertReceipt(updated.toEntity())
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun processReceipt(receiptId: String): Result<Receipt> {
        var current = receiptDao.getReceiptById(receiptId)?.toDomain()
            ?: return Result.failure(IllegalArgumentException("Receipt record not found."))

        // Never overwrite a receipt the user has already confirmed
        if (current.extractionStatus == ExtractionStatus.CONFIRMED) {
            return Result.success(current)
        }

        return try {
            val settings = settingsDataStore.settingsFlow.first()

            // Stage 1: OCR_PROCESSING
            current = current.copy(
                extractionStatus = ExtractionStatus.OCR_PROCESSING,
                extractionError = null,
                updatedAtMillis = System.currentTimeMillis()
            )
            receiptDao.upsertReceipt(current.toEntity())

            val ocrText = if (current.imagePaths.isNotEmpty()) {
                val ocrResult = ocrEngine.extractTextFromImages(current.imagePaths)
                ocrResult.getOrElse { error ->
                    val failed = current.copy(
                        extractionStatus = ExtractionStatus.FAILED,
                        extractionError = error.localizedMessage ?: "Failed to read receipt text.",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    receiptDao.upsertReceipt(failed.toEntity())
                    return Result.failure(error)
                }
            } else {
                current.rawOcrText.orEmpty()
            }

            // Stage 2: EXTRACTION_PENDING (local deterministic parser first for cost & offline support)
            current = current.copy(
                rawOcrText = ocrText,
                extractionStatus = ExtractionStatus.EXTRACTION_PENDING,
                updatedAtMillis = System.currentTimeMillis()
            )
            receiptDao.upsertReceipt(current.toEntity())

            var parsed = LocalReceiptParser.parse(ocrText)
            var aiWarning: String? = null

            // Stage 3: AI_PROCESSING only when needed and enabled
            if (settings.aiExtractionEnabled && LocalReceiptParser.needsAiAssistance(parsed, ocrText)) {
                current = current.copy(
                    extractionStatus = ExtractionStatus.AI_PROCESSING,
                    updatedAtMillis = System.currentTimeMillis()
                )
                receiptDao.upsertReceipt(current.toEntity())

                val aiResult = aiService.extractReceiptFields(ocrText)
                settingsDataStore.incrementAiRequestCount()
                aiResult.onSuccess { aiParsed ->
                    parsed = aiParsed
                }.onFailure { aiError ->
                    aiWarning = "AI extraction unavailable (${aiError.localizedMessage ?: "offline"}). Please review fields manually."
                }
            }

            // Check again that user hasn't already confirmed while processing ran
            val latestOnDisk = receiptDao.getReceiptById(receiptId)?.toDomain()
            if (latestOnDisk?.extractionStatus == ExtractionStatus.CONFIRMED) {
                return Result.success(latestOnDisk)
            }

            val reviewReady = current.copy(
                merchantName = parsed.merchantName,
                purchaseDateEpochDay = parsed.purchaseDateEpochDay,
                subtotalCents = parsed.subtotalCents,
                taxCents = parsed.taxCents,
                tipCents = parsed.tipCents,
                totalCents = parsed.totalCents,
                currencyCode = parsed.currencyCode,
                categoryId = parsed.suggestedCategoryId,
                uncertainFields = parsed.uncertainFields,
                usedAiExtraction = parsed.usedAi,
                extractionError = aiWarning,
                extractionStatus = ExtractionStatus.REVIEW_REQUIRED,
                updatedAtMillis = System.currentTimeMillis()
            )
            receiptDao.upsertReceipt(reviewReady.toEntity())
            PrivacySafeAnalytics.logEvent(
                "receipt_processed",
                mapOf("status" to if (parsed.usedAi) "ai_assisted" else "local_ocr")
            )
            Result.success(reviewReady)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failed = current.copy(
                extractionStatus = ExtractionStatus.FAILED,
                extractionError = e.localizedMessage ?: "Receipt processing failed.",
                updatedAtMillis = System.currentTimeMillis()
            )
            receiptDao.upsertReceipt(failed.toEntity())
            Result.failure(e)
        }
    }

    suspend fun findPotentialDuplicates(receipt: Receipt): List<DuplicateCandidate> {
        val matches = receiptDao.findPotentialDuplicates(
            imageHash = receipt.imageHash,
            merchant = receipt.merchantName,
            dateEpochDay = receipt.purchaseDateEpochDay,
            totalCents = receipt.totalCents
        )
        return matches
            .filter { it.id != receipt.id }
            .map { entity ->
                val candidate = entity.toDomain()
                val reason = when {
                    !receipt.imageHash.isNullOrBlank() && candidate.imageHash == receipt.imageHash ->
                        "Matches an identical receipt image saved earlier."
                    else ->
                        "Matches ${candidate.merchantName ?: "this merchant"} for ${
                            MoneyFormatter.formatCents(candidate.totalCents ?: 0L)
                        } on the same date."
                }
                DuplicateCandidate(candidate, reason)
            }
    }

    suspend fun confirmAndSaveReceipt(receipt: Receipt): Result<Receipt> {
        return try {
            val now = System.currentTimeMillis()
            val confirmed = receipt.copy(
                extractionStatus = ExtractionStatus.CONFIRMED,
                uncertainFields = emptySet(),
                extractionError = null,
                updatedAtMillis = now
            )
            val expense = ExpenseEntity(
                id = "exp_${confirmed.id}",
                receiptId = confirmed.id,
                categoryId = confirmed.categoryId,
                amountCents = confirmed.totalCents ?: 0L,
                currencyCode = confirmed.currencyCode,
                notes = confirmed.notes,
                createdAtMillis = confirmed.createdAtMillis,
                updatedAtMillis = now
            )
            expenseDao.saveReceiptAndExpense(receiptDao, confirmed.toEntity(), expense)
            PrivacySafeAnalytics.logEvent(
                "receipt_saved",
                mapOf("category_id" to confirmed.categoryId)
            )

            // Sync to cloud if user opted in and is signed in
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.cloudBackupEnabled && cloudBackupRepository.currentUser() != null) {
                cloudBackupRepository.backupReceipt(confirmed)
                settingsDataStore.updateLastCloudSync(System.currentTimeMillis())
            }
            Result.success(confirmed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun discardDraftReceipt(receipt: Receipt) {
        val discarded = receipt.copy(
            extractionStatus = ExtractionStatus.DISCARDED,
            updatedAtMillis = System.currentTimeMillis()
        )
        receiptDao.upsertReceipt(discarded.toEntity())
        imageStorageManager.deleteImages(receipt.imagePaths)
        receiptDao.deleteReceiptById(receipt.id)
    }

    suspend fun deleteConfirmedReceipt(receipt: Receipt): Result<Unit> {
        return try {
            expenseDao.deleteByReceiptId(receipt.id)
            receiptDao.deleteReceiptById(receipt.id)
            imageStorageManager.deleteImages(receipt.imagePaths)

            val settings = settingsDataStore.settingsFlow.first()
            if (settings.cloudBackupEnabled && cloudBackupRepository.currentUser() != null) {
                cloudBackupRepository.deleteReceiptFromCloud(receipt.id)
            }
            PrivacySafeAnalytics.logEvent("receipt_deleted")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteMultipleReceipts(receipts: List<Receipt>): Result<Unit> {
        return try {
            receipts.forEach { deleteConfirmedReceipt(it).getOrThrow() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreReceiptsFromCloud(restored: List<Receipt>) {
        val now = System.currentTimeMillis()
        restored.forEach { cloudReceipt ->
            val existing = receiptDao.getReceiptById(cloudReceipt.id)?.toDomain()
            val merged = if (existing != null) {
                cloudReceipt.copy(
                    imagePaths = existing.imagePaths,
                    rawOcrText = existing.rawOcrText
                )
            } else {
                cloudReceipt
            }
            receiptDao.upsertReceipt(merged.toEntity())
            expenseDao.upsertExpense(
                ExpenseEntity(
                    id = "exp_${merged.id}",
                    receiptId = merged.id,
                    categoryId = merged.categoryId,
                    amountCents = merged.totalCents ?: 0L,
                    currencyCode = merged.currencyCode,
                    notes = merged.notes,
                    createdAtMillis = merged.createdAtMillis,
                    updatedAtMillis = now
                )
            )
        }
    }

    suspend fun deleteAllLocalData(): Result<Unit> {
        return try {
            expenseDao.deleteAllExpenses()
            receiptDao.deleteAllReceipts()
            imageStorageManager.clearAllPrivateReceiptImages()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
