package com.example.data.repository

import com.example.core.common.DateFormatter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.local.db.BudgetDao
import com.example.data.local.db.ReceiptDao
import com.example.data.mapper.toDomain
import com.example.data.mapper.toEntity
import com.example.data.remote.firebase.CloudBackupRepository
import com.example.domain.model.Budget
import com.example.domain.model.BudgetProgress
import com.example.domain.model.DefaultCategories
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class BudgetRepository(
    private val budgetDao: BudgetDao,
    private val receiptDao: ReceiptDao,
    private val settingsDataStore: SettingsDataStore,
    private val cloudBackupRepository: CloudBackupRepository
) {
    fun observeAllBudgets(): Flow<List<Budget>> =
        budgetDao.observeAllBudgets().map { list -> list.map { it.toDomain() } }

    fun observeBudgetProgressForMonth(year: Int, month: Int): Flow<List<BudgetProgress>> {
        val (startDay, endDay) = DateFormatter.monthBoundsEpochDays(year, month)
        return combine(
            budgetDao.observeBudgetsForMonth(year, month),
            receiptDao.observeConfirmedReceipts()
        ) { budgets, receipts ->
            val monthReceipts = receipts.filter { entity ->
                val day = entity.purchaseDateEpochDay ?: return@filter false
                day in startDay..endDay
            }
            budgets.map { budgetEntity ->
                val budget = budgetEntity.toDomain()
                val spent = monthReceipts
                    .filter { it.categoryId == budget.categoryId }
                    .sumOf { it.totalCents ?: 0L }
                BudgetProgress(
                    budget = budget,
                    category = DefaultCategories.byId(budget.categoryId),
                    spentCents = spent
                )
            }
        }
    }

    suspend fun saveBudget(
        categoryId: String,
        monthlyLimitCents: Long,
        year: Int,
        month: Int,
        alertThresholdPercent: Int = 80
    ): Result<Budget> {
        return try {
            require(monthlyLimitCents > 0L) { "Budget amount must be greater than $0.00." }
            val id = "budget_${year}_${month}_$categoryId"
            val now = System.currentTimeMillis()
            val budget = Budget(
                id = id,
                categoryId = categoryId,
                monthlyLimitCents = monthlyLimitCents,
                year = year,
                month = month,
                alertThresholdPercent = alertThresholdPercent.coerceIn(50, 100),
                createdAtMillis = now,
                updatedAtMillis = now
            )
            budgetDao.upsertBudget(budget.toEntity())
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.cloudBackupEnabled && cloudBackupRepository.currentUser() != null) {
                cloudBackupRepository.backupBudget(budget)
            }
            Result.success(budget)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteBudget(budgetId: String): Result<Unit> {
        return try {
            budgetDao.deleteBudgetById(budgetId)
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.cloudBackupEnabled && cloudBackupRepository.currentUser() != null) {
                cloudBackupRepository.deleteBudgetFromCloud(budgetId)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAllBudgetsOnce(): List<Budget> =
        budgetDao.getAllBudgetsOnce().map { it.toDomain() }

    suspend fun restoreBudgetsFromCloud(budgets: List<Budget>) {
        budgets.forEach { budgetDao.upsertBudget(it.toEntity()) }
    }

    suspend fun deleteAllBudgets() {
        budgetDao.deleteAllBudgets()
    }
}
