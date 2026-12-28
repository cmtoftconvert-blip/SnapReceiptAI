package com.example.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "receipts",
    indices = [
        Index("purchaseDateEpochDay"),
        Index("categoryId"),
        Index("imageHash"),
        Index("extractionStatus")
    ]
)
data class ReceiptEntity(
    @PrimaryKey val id: String,
    val merchantName: String?,
    val purchaseDateEpochDay: Long?,
    val subtotalCents: Long?,
    val taxCents: Long?,
    val tipCents: Long?,
    val totalCents: Long?,
    val currencyCode: String,
    val imagePathsSerialized: String,
    val imageHash: String?,
    val rawOcrText: String?,
    val extractionStatus: String,
    val categoryId: String,
    val notes: String?,
    val uncertainFieldsSerialized: String,
    val extractionError: String?,
    val usedAiExtraction: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "expenses",
    indices = [Index("receiptId"), Index("categoryId")]
)
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val receiptId: String?,
    val categoryId: String,
    val amountCents: Long,
    val currencyCode: String,
    val notes: String?,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val iconName: String,
    val colorHex: Long,
    val isDefault: Boolean
)

@Entity(
    tableName = "budgets",
    indices = [Index(value = ["categoryId", "year", "month"], unique = true)]
)
data class BudgetEntity(
    @PrimaryKey val id: String,
    val categoryId: String,
    val monthlyLimitCents: Long,
    val year: Int,
    val month: Int,
    val alertThresholdPercent: Int,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(tableName = "ai_insights")
data class AiInsightEntity(
    @PrimaryKey val id: String,
    val periodStartEpochDay: Long,
    val periodEndEpochDay: Long,
    val summary: String,
    val createdAtMillis: Long,
    val sourceRecordCount: Int,
    val dataVersion: Long
)
