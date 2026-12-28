package com.example.domain.model

enum class ExtractionStatus {
    CAPTURED,
    OCR_PROCESSING,
    EXTRACTION_PENDING,
    AI_PROCESSING,
    REVIEW_REQUIRED,
    CONFIRMED,
    FAILED,
    DISCARDED;

    companion object {
        fun fromRaw(raw: String?): ExtractionStatus =
            entries.firstOrNull { it.name == raw } ?: REVIEW_REQUIRED
    }
}

enum class ReviewField {
    MERCHANT,
    PURCHASE_DATE,
    SUBTOTAL,
    TAX,
    TIP,
    TOTAL,
    CATEGORY
}

data class Receipt(
    val id: String,
    val merchantName: String?,
    val purchaseDateEpochDay: Long?,
    val subtotalCents: Long?,
    val taxCents: Long?,
    val tipCents: Long?,
    val totalCents: Long?,
    val currencyCode: String = "USD",
    val imagePaths: List<String> = emptyList(),
    val imageHash: String? = null,
    val rawOcrText: String? = null,
    val extractionStatus: ExtractionStatus = ExtractionStatus.CAPTURED,
    val categoryId: String = "other",
    val notes: String? = null,
    val uncertainFields: Set<ReviewField> = emptySet(),
    val extractionError: String? = null,
    val usedAiExtraction: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class Expense(
    val id: String,
    val receiptId: String?,
    val categoryId: String,
    val amountCents: Long,
    val currencyCode: String = "USD",
    val notes: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class Category(
    val id: String,
    val name: String,
    val iconName: String,
    val colorHex: Long,
    val isDefault: Boolean = true
)

data class Budget(
    val id: String,
    val categoryId: String,
    val monthlyLimitCents: Long,
    val year: Int,
    val month: Int,
    val alertThresholdPercent: Int = 80,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class BudgetProgress(
    val budget: Budget,
    val category: Category,
    val spentCents: Long
) {
    val remainingCents: Long get() = budget.monthlyLimitCents - spentCents
    val percentUsed: Int
        get() = if (budget.monthlyLimitCents <= 0L) 0
        else ((spentCents * 100L) / budget.monthlyLimitCents).toInt().coerceAtLeast(0)
    val isOverBudget: Boolean get() = spentCents > budget.monthlyLimitCents
    val isNearThreshold: Boolean get() = percentUsed >= budget.alertThresholdPercent
}

data class AiInsight(
    val id: String,
    val periodStartEpochDay: Long,
    val periodEndEpochDay: Long,
    val summary: String,
    val createdAtMillis: Long,
    val sourceRecordCount: Int,
    val dataVersion: Long
)

enum class ThemeMode {
    LIGHT,
    DARK,
    SYSTEM
}

data class UserSettings(
    val onboardingCompleted: Boolean = false,
    val currencyCode: String = "USD",
    val datePattern: String = "MM/dd/yyyy",
    val notificationsEnabled: Boolean = true,
    val aiExtractionEnabled: Boolean = true,
    val aiInsightsEnabled: Boolean = true,
    val cloudBackupEnabled: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val adConsentGranted: Boolean = true,
    val adsRemoved: Boolean = false,
    val aiRequestsThisMonth: Int = 0,
    val aiQuotaMonthKey: String = ""
)

data class ParsedReceiptResult(
    val merchantName: String?,
    val purchaseDateEpochDay: Long?,
    val subtotalCents: Long?,
    val taxCents: Long?,
    val tipCents: Long?,
    val totalCents: Long?,
    val currencyCode: String = "USD",
    val suggestedCategoryId: String,
    val uncertainFields: Set<ReviewField>,
    val usedAi: Boolean = false
)

data class DuplicateCandidate(
    val existingReceipt: Receipt,
    val reason: String
)

data class AssistantMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val referencedReceiptIds: List<String> = emptyList(),
    val isError: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis()
)
