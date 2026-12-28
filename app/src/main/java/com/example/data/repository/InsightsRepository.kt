package com.example.data.repository

import com.example.core.common.DateFormatter
import com.example.core.common.MoneyFormatter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.local.db.AiInsightDao
import com.example.data.local.db.ReceiptDao
import com.example.data.mapper.toDomain
import com.example.data.mapper.toEntity
import com.example.data.remote.ai.GeminiAiService
import com.example.domain.model.AiInsight
import com.example.domain.model.DefaultCategories
import com.example.domain.model.Receipt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf

class InsightsRepository(
    private val receiptDao: ReceiptDao,
    private val aiInsightDao: AiInsightDao,
    private val aiService: GeminiAiService,
    private val settingsDataStore: SettingsDataStore
) {
    /**
     * Generates or returns a cached period summary insight.
     * Only calls Gemini when records changed and AI insights are enabled.
     */
    suspend fun getOrGeneratePeriodInsight(
        startEpochDay: Long,
        endEpochDay: Long,
        periodLabel: String,
        prevStartEpochDay: Long?,
        prevEndEpochDay: Long?,
        prevLabel: String?
    ): Result<AiInsight?> {
        return try {
            val allReceipts = receiptDao.getConfirmedReceiptsOnce().map { it.toDomain() }
            val currentReceipts = allReceipts.filter { r ->
                val day = r.purchaseDateEpochDay ?: return@filter false
                day in startEpochDay..endEpochDay
            }
            if (currentReceipts.isEmpty()) {
                return Result.success(null)
            }

            val dataVersion = computeDataVersion(allReceipts)
            val cached = aiInsightDao.getInsightForPeriod(startEpochDay, endEpochDay)?.toDomain()
            if (cached != null && cached.dataVersion == dataVersion) {
                return Result.success(cached)
            }

            val settings = settingsDataStore.settingsFlow.first()
            val prevReceipts = if (prevStartEpochDay != null && prevEndEpochDay != null) {
                allReceipts.filter { r ->
                    val day = r.purchaseDateEpochDay ?: return@filter false
                    day in prevStartEpochDay..prevEndEpochDay
                }
            } else {
                emptyList()
            }

            if (!settings.aiInsightsEnabled) {
                return Result.success(
                    buildDeterministicInsight(
                        startEpochDay, endEpochDay, periodLabel,
                        currentReceipts, prevReceipts, prevLabel, dataVersion
                    )
                )
            }

            val totalCents = currentReceipts.sumOf { it.totalCents ?: 0L }
            val categoryText = currentReceipts
                .groupBy { it.categoryId }
                .entries
                .sortedByDescending { it.value.sumOf { r -> r.totalCents ?: 0L } }
                .joinToString(", ") { (catId, list) ->
                    "${DefaultCategories.byId(catId).name}: ${MoneyFormatter.formatCents(list.sumOf { r -> r.totalCents ?: 0L })}"
                }

            val prevText = if (prevReceipts.isNotEmpty() && prevLabel != null) {
                val prevTotal = prevReceipts.sumOf { it.totalCents ?: 0L }
                "$prevLabel (${prevReceipts.size} receipts, total ${MoneyFormatter.formatCents(prevTotal)})"
            } else {
                null
            }

            val aiSummary = aiService.generateMonthlyInsightSummary(
                periodLabel = periodLabel,
                receiptCount = currentReceipts.size,
                totalCents = totalCents,
                categorySummaryText = categoryText,
                previousPeriodSummaryText = prevText
            )
            settingsDataStore.incrementAiRequestCount()

            val summaryText = aiSummary.getOrElse {
                // Honest deterministic fallback based solely on stored numbers if network is offline
                buildDeterministicInsight(
                    startEpochDay, endEpochDay, periodLabel,
                    currentReceipts, prevReceipts, prevLabel, dataVersion
                ).summary
            }

            val insight = AiInsight(
                id = "insight_${startEpochDay}_$endEpochDay",
                periodStartEpochDay = startEpochDay,
                periodEndEpochDay = endEpochDay,
                summary = summaryText,
                createdAtMillis = System.currentTimeMillis(),
                sourceRecordCount = currentReceipts.size,
                dataVersion = dataVersion
            )
            aiInsightDao.upsertInsight(insight.toEntity())
            Result.success(insight)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun askAssistantStream(
        question: String,
        history: List<Pair<Boolean, String>>
    ): Flow<String> {
        val settings = settingsDataStore.settingsFlow.first()
        if (!settings.aiInsightsEnabled) {
            return flowOf(
                "AI Assistant is currently turned off in Settings > AI Settings. Enable AI Insights & Assistant to ask questions about your saved receipts."
            )
        }
        val receipts = receiptDao.getConfirmedReceiptsOnce().map { it.toDomain() }
        settingsDataStore.incrementAiRequestCount()
        return aiService.askAssistantStream(question, receipts, history)
    }

    suspend fun clearCachedInsights() {
        aiInsightDao.deleteAllInsights()
    }

    private fun computeDataVersion(receipts: List<Receipt>): Long {
        var acc = receipts.size.toLong()
        receipts.forEach { acc = acc * 31L + it.updatedAtMillis + (it.totalCents ?: 0L) }
        return acc
    }

    private fun buildDeterministicInsight(
        startEpochDay: Long,
        endEpochDay: Long,
        periodLabel: String,
        currentReceipts: List<Receipt>,
        prevReceipts: List<Receipt>,
        prevLabel: String?,
        dataVersion: Long
    ): AiInsight {
        val total = currentReceipts.sumOf { it.totalCents ?: 0L }
        val topCategory = currentReceipts
            .groupBy { it.categoryId }
            .maxByOrNull { (_, list) -> list.sumOf { it.totalCents ?: 0L } }
        val topCatText = topCategory?.let {
            val catName = DefaultCategories.byId(it.key).name
            val catTotal = MoneyFormatter.formatCents(it.value.sumOf { r -> r.totalCents ?: 0L })
            "$catName leads your recorded spending at $catTotal."
        } ?: ""

        val comparisonText = if (prevReceipts.isNotEmpty() && prevLabel != null) {
            val prevTotal = prevReceipts.sumOf { it.totalCents ?: 0L }
            val diff = total - prevTotal
            when {
                diff > 0L -> " That is ${MoneyFormatter.formatCents(diff)} more than $prevLabel."
                diff < 0L -> " That is ${MoneyFormatter.formatCents(-diff)} less than $prevLabel."
                else -> " That matches your recorded spending from $prevLabel."
            }
        } else {
            ""
        }

        val summary = "Across ${currentReceipts.size} saved receipts in $periodLabel, you recorded ${MoneyFormatter.formatCents(total)}. $topCatText$comparisonText".trim()
        return AiInsight(
            id = "insight_${startEpochDay}_$endEpochDay",
            periodStartEpochDay = startEpochDay,
            periodEndEpochDay = endEpochDay,
            summary = summary,
            createdAtMillis = System.currentTimeMillis(),
            sourceRecordCount = currentReceipts.size,
            dataVersion = dataVersion
        )
    }
}
