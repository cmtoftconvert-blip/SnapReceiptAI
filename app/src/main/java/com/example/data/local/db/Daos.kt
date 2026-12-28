package com.example.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM receipts WHERE extractionStatus = 'CONFIRMED' ORDER BY purchaseDateEpochDay DESC, createdAtMillis DESC")
    fun observeConfirmedReceipts(): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE extractionStatus != 'DISCARDED' ORDER BY updatedAtMillis DESC")
    fun observeAllActiveReceipts(): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE extractionStatus IN ('CAPTURED', 'OCR_PROCESSING', 'EXTRACTION_PENDING', 'AI_PROCESSING', 'REVIEW_REQUIRED', 'FAILED') ORDER BY updatedAtMillis DESC")
    fun observePendingReceipts(): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE id = :id LIMIT 1")
    fun observeReceiptById(id: String): Flow<ReceiptEntity?>

    @Query("SELECT * FROM receipts WHERE id = :id LIMIT 1")
    suspend fun getReceiptById(id: String): ReceiptEntity?

    @Query("SELECT * FROM receipts WHERE extractionStatus = 'CONFIRMED'")
    suspend fun getConfirmedReceiptsOnce(): List<ReceiptEntity>

    @Query("SELECT * FROM receipts WHERE extractionStatus = 'CONFIRMED' AND (imageHash = :imageHash OR (LOWER(merchantName) = LOWER(:merchant) AND purchaseDateEpochDay = :dateEpochDay AND totalCents = :totalCents))")
    suspend fun findPotentialDuplicates(
        imageHash: String?,
        merchant: String?,
        dateEpochDay: Long?,
        totalCents: Long?
    ): List<ReceiptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReceipt(receipt: ReceiptEntity)

    @Query("DELETE FROM receipts WHERE id = :id")
    suspend fun deleteReceiptById(id: String)

    @Query("DELETE FROM receipts")
    suspend fun deleteAllReceipts()
}

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses ORDER BY createdAtMillis DESC")
    fun observeAllExpenses(): Flow<List<ExpenseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpense(expense: ExpenseEntity)

    @Query("DELETE FROM expenses WHERE receiptId = :receiptId")
    suspend fun deleteByReceiptId(receiptId: String)

    @Query("DELETE FROM expenses")
    suspend fun deleteAllExpenses()

    @Transaction
    suspend fun saveReceiptAndExpense(
        receiptDao: ReceiptDao,
        receipt: ReceiptEntity,
        expense: ExpenseEntity
    ) {
        receiptDao.upsertReceipt(receipt)
        upsertExpense(expense)
    }
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY isDefault DESC, name ASC")
    fun observeCategories(): Flow<List<CategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(categories: List<CategoryEntity>)
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets WHERE year = :year AND month = :month ORDER BY categoryId ASC")
    fun observeBudgetsForMonth(year: Int, month: Int): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets ORDER BY year DESC, month DESC")
    fun observeAllBudgets(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets")
    suspend fun getAllBudgetsOnce(): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBudget(budget: BudgetEntity)

    @Query("DELETE FROM budgets WHERE id = :id")
    suspend fun deleteBudgetById(id: String)

    @Query("DELETE FROM budgets")
    suspend fun deleteAllBudgets()
}

@Dao
interface AiInsightDao {
    @Query("SELECT * FROM ai_insights WHERE periodStartEpochDay = :startEpochDay AND periodEndEpochDay = :endEpochDay LIMIT 1")
    fun observeInsightForPeriod(startEpochDay: Long, endEpochDay: Long): Flow<AiInsightEntity?>

    @Query("SELECT * FROM ai_insights WHERE periodStartEpochDay = :startEpochDay AND periodEndEpochDay = :endEpochDay LIMIT 1")
    suspend fun getInsightForPeriod(startEpochDay: Long, endEpochDay: Long): AiInsightEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInsight(insight: AiInsightEntity)

    @Query("DELETE FROM ai_insights")
    suspend fun deleteAllInsights()
}
