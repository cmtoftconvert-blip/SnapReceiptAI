package com.example.data.remote.ai

import android.util.Log
import com.example.core.common.DateFormatter
import com.example.core.common.MoneyFormatter
import com.example.domain.model.DefaultCategories
import com.example.domain.model.ParsedReceiptResult
import com.example.domain.model.Receipt
import com.example.domain.model.ReviewField
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

class GeminiAiService {

    private val categoryIds = DefaultCategories.all.map { it.id }

    private val extractionSchema = Schema.obj(
        properties = mapOf(
            "merchantName" to Schema.string(
                description = "Store or merchant name from the receipt, or null if not identifiable.",
                nullable = true
            ),
            "purchaseDateIso" to Schema.string(
                description = "Purchase date in YYYY-MM-DD format, or null if not printed.",
                nullable = true
            ),
            "subtotalCents" to Schema.integer(
                description = "Subtotal amount in integer cents (e.g. 4250 for $42.50), or null if absent.",
                nullable = true
            ),
            "taxCents" to Schema.integer(
                description = "Sales tax amount in integer cents, or null if absent.",
                nullable = true
            ),
            "tipCents" to Schema.integer(
                description = "Tip or gratuity amount in integer cents, or null if absent.",
                nullable = true
            ),
            "totalCents" to Schema.integer(
                description = "Final total purchase amount in integer cents, or null if unclear.",
                nullable = true
            ),
            "currencyCode" to Schema.string(
                description = "3-letter ISO currency code such as USD, EUR, CAD, GBP."
            ),
            "suggestedCategoryId" to Schema.enumeration(
                values = categoryIds,
                description = "Most appropriate category ID from the allowed list."
            ),
            "uncertainFields" to Schema.array(
                items = Schema.string(),
                description = "List of uncertain fields among: MERCHANT, PURCHASE_DATE, SUBTOTAL, TAX, TIP, TOTAL, CATEGORY."
            )
        ),
        optionalProperties = listOf(
            "merchantName", "purchaseDateIso", "subtotalCents", "taxCents", "tipCents", "totalCents"
        )
    )

    private fun extractionConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = extractionSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun textConfig(level: ThinkingLevel, systemPrompt: String) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryExtractionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = extractionConfig(ThinkingLevel.LOW),
            systemInstruction = content {
                text(
                    "You extract structured purchase details from raw US receipt OCR text. " +
                        "Never invent or guess missing values: return null when a field cannot be reliably determined. " +
                        "Distinguish subtotal, tax, tip, discounts, payment tenders, and final total. " +
                        "All monetary amounts must be integer cents."
                )
            }
        )
    }

    private val fallbackExtractionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = extractionConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content {
                text(
                    "You extract structured purchase details from raw US receipt OCR text. " +
                        "Never invent or guess missing values: return null when a field cannot be reliably determined. " +
                        "Distinguish subtotal, tax, tip, discounts, payment tenders, and final total. " +
                        "All monetary amounts must be integer cents."
                )
            }
        )
    }

    private val assistantSystemInstruction = content {
        text(
            "You are SnapReceipt AI, a helpful personal expense organizer assistant for US consumers. " +
                "Rules: " +
                "1) ONLY use the structured saved receipt records provided in the prompt. Never fabricate expenses or amounts. " +
                "2) Always state the explicit date range and number of saved receipts used when summarizing spending. " +
                "3) Format all USD money cleanly (e.g. $410.00). " +
                "4) Distinguish missing data from $0.00 spending and admit honestly when data is insufficient. " +
                "5) Never claim to know the user's complete spending or bank account activity; remind users summaries reflect saved receipts. " +
                "6) Never provide professional tax, legal, investment, or accounting advice. " +
                "7) When referencing specific receipts, include their receipt ID token like [receipt:ID] if helpful."
        )
    }

    private val primaryAssistantModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            systemInstruction = assistantSystemInstruction
        )
    }

    private val fallbackAssistantModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = assistantSystemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun extractReceiptFields(rawOcrText: String): Result<ParsedReceiptResult> {
        return try {
            val jsonString = runWithFallback(primaryExtractionModel, fallbackExtractionModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(
                    "Extract structured receipt fields from this OCR text. Return null for any missing field:\n\n$rawOcrText"
                ).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) buffer.append(delta)
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return Result.failure(IllegalStateException("AI returned an empty extraction response."))
            }
            val obj = JSONObject(jsonString)
            val merchant = obj.optString("merchantName", "").takeIf { it.isNotBlank() && it != "null" }
            val dateIso = obj.optString("purchaseDateIso", "").takeIf { it.isNotBlank() && it != "null" }
            val epochDay = dateIso?.let { DateFormatter.parseUserDateToEpochDay(it) }
            val subtotal = if (obj.has("subtotalCents") && !obj.isNull("subtotalCents")) obj.getLong("subtotalCents") else null
            val tax = if (obj.has("taxCents") && !obj.isNull("taxCents")) obj.getLong("taxCents") else null
            val tip = if (obj.has("tipCents") && !obj.isNull("tipCents")) obj.getLong("tipCents") else null
            val total = if (obj.has("totalCents") && !obj.isNull("totalCents")) obj.getLong("totalCents") else null
            val currency = obj.optString("currencyCode", "USD").ifBlank { "USD" }
            val catId = obj.optString("suggestedCategoryId", "other").let {
                if (it in categoryIds) it else "other"
            }
            val uncertainArr = obj.optJSONArray("uncertainFields")
            val uncertain = buildSet {
                if (uncertainArr != null) {
                    for (i in 0 until uncertainArr.length()) {
                        val raw = uncertainArr.optString(i)
                        ReviewField.entries.firstOrNull { it.name == raw }?.let { add(it) }
                    }
                }
                if (merchant == null) add(ReviewField.MERCHANT)
                if (epochDay == null) add(ReviewField.PURCHASE_DATE)
                if (total == null) add(ReviewField.TOTAL)
            }
            Result.success(
                ParsedReceiptResult(
                    merchantName = merchant,
                    purchaseDateEpochDay = epochDay,
                    subtotalCents = subtotal,
                    taxCents = tax,
                    tipCents = tip,
                    totalCents = total,
                    currencyCode = currency,
                    suggestedCategoryId = catId,
                    uncertainFields = uncertain,
                    usedAi = true
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI receipt extraction failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateMonthlyInsightSummary(
        periodLabel: String,
        receiptCount: Int,
        totalCents: Long,
        categorySummaryText: String,
        previousPeriodSummaryText: String?
    ): Result<String> {
        return try {
            val prompt = buildString {
                appendLine("Write a concise 1-2 sentence plain-English spending insight for a US consumer.")
                appendLine("Period: $periodLabel")
                appendLine("Saved receipts: $receiptCount")
                appendLine("Total recorded spending: ${MoneyFormatter.formatCents(totalCents)}")
                appendLine("Category breakdown: $categorySummaryText")
                if (previousPeriodSummaryText != null) {
                    appendLine("Comparison period: $previousPeriodSummaryText")
                } else {
                    appendLine("No prior period records exist for comparison—do not invent a comparison.")
                }
                appendLine("Base your summary strictly on these numbers. Do not offer financial or tax advice.")
            }
            val summary = runWithFallback(primaryAssistantModel, fallbackAssistantModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) buffer.append(delta)
                }
                buffer.toString().trim()
            }
            if (summary.isBlank()) {
                Result.failure(IllegalStateException("AI insight summary was empty."))
            } else {
                Result.success(summary)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI insight summary failed", e)
            Result.failure(e)
        }
    }

    fun askAssistantStream(
        question: String,
        receipts: List<Receipt>,
        history: List<Pair<Boolean, String>>
    ): Flow<String> = flow {
        val structuredContext = buildStructuredExpenseContext(receipts)
        val chatHistory: List<Content> = history.takeLast(8).map { (isUser, msg) ->
            content(if (isUser) "user" else "model") { text(msg) }
        }
        val fullPrompt = """
            Saved Expense Records Context (structured data only, no raw receipt images):
            $structuredContext
            
            User Question: $question
        """.trimIndent()

        val finalText = runWithFallback(primaryAssistantModel, fallbackAssistantModel) { model ->
            val chat = model.startChat(history = chatHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(fullPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    emit(buffer.toString())
                }
            }
            buffer.toString()
        }
        if (finalText.isBlank()) {
            throw IllegalStateException("AI assistant returned an empty answer.")
        }
    }

    private fun buildStructuredExpenseContext(receipts: List<Receipt>): String {
        if (receipts.isEmpty()) {
            return "Total saved receipts: 0. There are currently no saved expense records."
        }
        val sorted = receipts.sortedByDescending { it.purchaseDateEpochDay ?: 0L }
        val minDate = sorted.mapNotNull { it.purchaseDateEpochDay }.minOrNull()
        val maxDate = sorted.mapNotNull { it.purchaseDateEpochDay }.maxOrNull()
        val totalCents = sorted.sumOf { it.totalCents ?: 0L }
        val byCategory = sorted.groupBy { it.categoryId }
            .mapValues { (_, list) -> list.sumOf { it.totalCents ?: 0L } to list.size }
            .entries.sortedByDescending { it.value.first }

        return buildString {
            appendLine("Today's date: ${DateFormatter.formatEpochDay(DateFormatter.todayEpochDay())}")
            appendLine("Saved receipt count: ${sorted.size}")
            if (minDate != null && maxDate != null) {
                appendLine("Date span of saved receipts: ${DateFormatter.formatEpochDay(minDate)} to ${DateFormatter.formatEpochDay(maxDate)}")
            }
            appendLine("Total recorded spending across all saved receipts: ${MoneyFormatter.formatCents(totalCents)}")
            appendLine("Category totals:")
            byCategory.forEach { (catId, pair) ->
                val catName = DefaultCategories.byId(catId).name
                appendLine("- $catName: ${MoneyFormatter.formatCents(pair.first)} (${pair.second} receipts)")
            }
            appendLine("Individual receipts (most recent up to 60):")
            sorted.take(60).forEach { r ->
                val catName = DefaultCategories.byId(r.categoryId).name
                val dateStr = DateFormatter.formatEpochDay(r.purchaseDateEpochDay)
                val totalStr = MoneyFormatter.formatCents(r.totalCents ?: 0L, r.currencyCode)
                appendLine("- [receipt:${r.id}] $dateStr | ${r.merchantName ?: "Unknown"} | $catName | $totalStr")
            }
        }
    }
}
