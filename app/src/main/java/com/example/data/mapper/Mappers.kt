package com.example.data.mapper

import com.example.data.local.db.AiInsightEntity
import com.example.data.local.db.BudgetEntity
import com.example.data.local.db.CategoryEntity
import com.example.data.local.db.ExpenseEntity
import com.example.data.local.db.ReceiptEntity
import com.example.domain.model.AiInsight
import com.example.domain.model.Budget
import com.example.domain.model.Category
import com.example.domain.model.Expense
import com.example.domain.model.ExtractionStatus
import com.example.domain.model.Receipt
import com.example.domain.model.ReviewField
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

fun ReceiptEntity.toDomain(): Receipt {
    val paths = runCatching {
        if (imagePathsSerialized.isBlank()) emptyList()
        else json.decodeFromString<List<String>>(imagePathsSerialized)
    }.getOrDefault(emptyList())

    val uncertain = runCatching {
        if (uncertainFieldsSerialized.isBlank()) emptySet()
        else json.decodeFromString<List<String>>(uncertainFieldsSerialized)
            .mapNotNull { name -> ReviewField.entries.firstOrNull { it.name == name } }
            .toSet()
    }.getOrDefault(emptySet())

    return Receipt(
        id = id,
        merchantName = merchantName,
        purchaseDateEpochDay = purchaseDateEpochDay,
        subtotalCents = subtotalCents,
        taxCents = taxCents,
        tipCents = tipCents,
        totalCents = totalCents,
        currencyCode = currencyCode,
        imagePaths = paths,
        imageHash = imageHash,
        rawOcrText = rawOcrText,
        extractionStatus = ExtractionStatus.fromRaw(extractionStatus),
        categoryId = categoryId,
        notes = notes,
        uncertainFields = uncertain,
        extractionError = extractionError,
        usedAiExtraction = usedAiExtraction,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis
    )
}

fun Receipt.toEntity(): ReceiptEntity = ReceiptEntity(
    id = id,
    merchantName = merchantName,
    purchaseDateEpochDay = purchaseDateEpochDay,
    subtotalCents = subtotalCents,
    taxCents = taxCents,
    tipCents = tipCents,
    totalCents = totalCents,
    currencyCode = currencyCode,
    imagePathsSerialized = json.encodeToString(imagePaths),
    imageHash = imageHash,
    rawOcrText = rawOcrText,
    extractionStatus = extractionStatus.name,
    categoryId = categoryId,
    notes = notes,
    uncertainFieldsSerialized = json.encodeToString(uncertainFields.map { it.name }),
    extractionError = extractionError,
    usedAiExtraction = usedAiExtraction,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis
)

fun ExpenseEntity.toDomain(): Expense = Expense(
    id = id,
    receiptId = receiptId,
    categoryId = categoryId,
    amountCents = amountCents,
    currencyCode = currencyCode,
    notes = notes,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis
)

fun Expense.toEntity(): ExpenseEntity = ExpenseEntity(
    id = id,
    receiptId = receiptId,
    categoryId = categoryId,
    amountCents = amountCents,
    currencyCode = currencyCode,
    notes = notes,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis
)

fun CategoryEntity.toDomain(): Category = Category(
    id = id,
    name = name,
    iconName = iconName,
    colorHex = colorHex,
    isDefault = isDefault
)

fun BudgetEntity.toDomain(): Budget = Budget(
    id = id,
    categoryId = categoryId,
    monthlyLimitCents = monthlyLimitCents,
    year = year,
    month = month,
    alertThresholdPercent = alertThresholdPercent,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis
)

fun Budget.toEntity(): BudgetEntity = BudgetEntity(
    id = id,
    categoryId = categoryId,
    monthlyLimitCents = monthlyLimitCents,
    year = year,
    month = month,
    alertThresholdPercent = alertThresholdPercent,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis
)

fun AiInsightEntity.toDomain(): AiInsight = AiInsight(
    id = id,
    periodStartEpochDay = periodStartEpochDay,
    periodEndEpochDay = periodEndEpochDay,
    summary = summary,
    createdAtMillis = createdAtMillis,
    sourceRecordCount = sourceRecordCount,
    dataVersion = dataVersion
)

fun AiInsight.toEntity(): AiInsightEntity = AiInsightEntity(
    id = id,
    periodStartEpochDay = periodStartEpochDay,
    periodEndEpochDay = periodEndEpochDay,
    summary = summary,
    createdAtMillis = createdAtMillis,
    sourceRecordCount = sourceRecordCount,
    dataVersion = dataVersion
)
