package com.example.data.local.ocr

import com.example.core.common.DateFormatter
import com.example.domain.model.ParsedReceiptResult
import com.example.domain.model.ReviewField
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Deterministic on-device parser for US consumer receipts.
 * Never fabricates missing amounts or dates; flags uncertain fields transparently.
 */
object LocalReceiptParser {

    private val dateRegexes = listOf(
        Regex("""\b(0?[1-9]|1[0-2])[/-](0?[1-9]|[12]\d|3[01])[/-](20\d{2}|\d{2})\b"""),
        Regex("""\b(20\d{2})[/-](0?[1-9]|1[0-2])[/-](0?[1-9]|[12]\d|3[01])\b""")
    )

    private val moneyRegex = Regex("""(?<![\d.])(\$?\s*\d{1,5}(?:,\d{3})*\.\d{2})\b""")

    private val merchantSkipWords = listOf(
        "welcome", "receipt", "customer copy", "merchant copy", "thank you",
        "store #", "reg #", "cashier", "tel:", "phone", "www.", "http", "duplicate"
    )

    private val categoryKeywords = listOf(
        "groceries" to listOf(
            "walmart", "trader joe", "whole foods", "kroger", "safeway", "aldi",
            "publix", "wegmans", "sprouts", "costco", "sam's club", "heb", "h-e-b",
            "meijer", "albertsons", "grocery", "supermarket", "produce", "dairy"
        ),
        "dining" to listOf(
            "starbucks", "mcdonald", "chipotle", "panera", "chick-fil-a", "subway",
            "cafe", "coffee", "bistro", "diner", "grill", "pizza", "restaurant",
            "kitchen", "bakery", "taco", "sushi", "bar & grill", "tip"
        ),
        "fuel" to listOf(
            "shell", "chevron", "exxon", "mobil", "bp ", "arco", "valero", "citgo",
            "sunoco", "marathon", "76 ", "unleaded", "gallons", "fuel", "gas station"
        ),
        "health" to listOf(
            "cvs", "walgreens", "rite aid", "pharmacy", "rx", "clinic", "dental",
            "medical", "urgent care", "hospital", "optometry", "vitamin"
        ),
        "household" to listOf(
            "home depot", "lowe's", "lowes", "ace hardware", "ikea", "bed bath",
            "menards", "hardware", "garden", "cleaning"
        ),
        "shopping" to listOf(
            "target", "amazon", "best buy", "nordstrom", "macy's", "macys",
            "tj maxx", "marshalls", "ross", "old navy", "nike", "apple store",
            "apparel", "electronics"
        ),
        "transportation" to listOf(
            "uber", "lyft", "parking", "metro", "transit", "toll", "car wash",
            "autozone", "jiffy lube", "tire"
        ),
        "entertainment" to listOf(
            "amc", "regal", "cinemark", "cinema", "theater", "tickets", "bowling",
            "arcade", "museum", "spotify", "netflix"
        ),
        "utilities" to listOf(
            "at&t", "verizon", "t-mobile", "comcast", "xfinity", "electric",
            "water bill", "internet", "utility", "pg&e"
        ),
        "travel" to listOf(
            "hotel", "marriott", "hilton", "hyatt", "airbnb", "delta", "united",
            "american airlines", "southwest", "airport", "rental car"
        ),
        "education" to listOf(
            "university", "college", "bookstore", "tuition", "school", "scholastic"
        )
    )

    fun parse(rawText: String): ParsedReceiptResult {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val lowerAll = rawText.lowercase(Locale.US)

        val merchant = extractMerchant(lines)
        val dateEpochDay = extractDate(lines)
        val currencyCode = detectCurrency(rawText)

        var subtotalCents: Long? = null
        var taxCents: Long? = null
        var tipCents: Long? = null
        var totalCents: Long? = null
        var discountDetected = false
        val totalCandidates = mutableListOf<Long>()

        for (line in lines) {
            val lower = line.lowercase(Locale.US)
            val amounts = extractAmountsFromLine(line)
            if (amounts.isEmpty()) continue
            val lastAmount = amounts.last()

            when {
                lower.contains("discount") || lower.contains("savings") || lower.contains("coupon") -> {
                    discountDetected = true
                }
                lower.contains("subtotal") || lower.contains("sub-total") || lower.contains("sub total") -> {
                    subtotalCents = lastAmount
                }
                lower.contains("sales tax") || Regex("""\btax\b""").containsMatchIn(lower) -> {
                    taxCents = (taxCents ?: 0L) + lastAmount
                }
                Regex("""\b(tip|gratuity)\b""").containsMatchIn(lower) &&
                    !lower.contains("suggested") && !lower.contains("guide") -> {
                    tipCents = lastAmount
                }
                (lower.contains("grand total") || lower.contains("balance due") ||
                    lower.contains("amount due") || Regex("""\btotal\b""").containsMatchIn(lower)) &&
                    !lower.contains("subtotal") && !lower.contains("sub-total") && !lower.contains("items") -> {
                    totalCandidates.add(lastAmount)
                    totalCents = lastAmount
                }
            }
        }

        // If no explicit total label found, look for Visa/Mastercard/Debit charge line, without guessing random line items
        if (totalCents == null) {
            for (line in lines) {
                val lower = line.lowercase(Locale.US)
                if (lower.contains("visa") || lower.contains("mastercard") ||
                    lower.contains("amex") || lower.contains("debit") || lower.contains("card purchase")
                ) {
                    val amt = extractAmountsFromLine(line).lastOrNull()
                    if (amt != null) {
                        totalCandidates.add(amt)
                        totalCents = amt
                    }
                }
            }
        }

        // Prefer the largest explicit total when multiple total lines exist (e.g., pre-tip total vs final total)
        if (totalCandidates.size > 1) {
            totalCents = totalCandidates.maxOrNull()
        }

        val suggestedCategory = suggestCategory(merchant.orEmpty(), lowerAll)

        val uncertain = mutableSetOf<ReviewField>()
        if (merchant.isNullOrBlank()) uncertain.add(ReviewField.MERCHANT)
        if (dateEpochDay == null) uncertain.add(ReviewField.PURCHASE_DATE)
        if (totalCents == null) uncertain.add(ReviewField.TOTAL)
        if (totalCandidates.distinct().size > 1) uncertain.add(ReviewField.TOTAL)
        if (currencyCode != "USD") uncertain.add(ReviewField.TOTAL)
        if (discountDetected && subtotalCents != null && totalCents != null) {
            // Check reconciliation when discount is present
            val sum = subtotalCents + (taxCents ?: 0L) + (tipCents ?: 0L)
            if (kotlin.math.abs(sum - totalCents) > 5L) {
                uncertain.add(ReviewField.SUBTOTAL)
            }
        }
        if (subtotalCents != null && taxCents != null && totalCents != null) {
            val expected = subtotalCents + taxCents + (tipCents ?: 0L)
            if (kotlin.math.abs(expected - totalCents) > 5L) {
                uncertain.add(ReviewField.TOTAL)
            }
        }
        if (suggestedCategory == "other") uncertain.add(ReviewField.CATEGORY)

        return ParsedReceiptResult(
            merchantName = merchant,
            purchaseDateEpochDay = dateEpochDay,
            subtotalCents = subtotalCents,
            taxCents = taxCents,
            tipCents = tipCents,
            totalCents = totalCents,
            currencyCode = currencyCode,
            suggestedCategoryId = suggestedCategory,
            uncertainFields = uncertain,
            usedAi = false
        )
    }

    fun needsAiAssistance(parsed: ParsedReceiptResult, rawText: String): Boolean {
        if (rawText.isBlank()) return false
        return parsed.merchantName.isNullOrBlank() ||
            parsed.totalCents == null ||
            parsed.purchaseDateEpochDay == null ||
            parsed.suggestedCategoryId == "other" ||
            ReviewField.TOTAL in parsed.uncertainFields
    }

    private fun extractMerchant(lines: List<String>): String? {
        for (line in lines.take(6)) {
            val lower = line.lowercase(Locale.US)
            if (merchantSkipWords.any { lower.contains(it) }) continue
            if (dateRegexes.any { it.containsMatchIn(line) }) continue
            val digitRatio = line.count { it.isDigit() }.toFloat() / line.length.coerceAtLeast(1)
            if (digitRatio > 0.45f) continue
            if (line.length in 2..60 && line.any { it.isLetter() }) {
                return line.replace(Regex("""[*#=]+"""), "").trim()
            }
        }
        return null
    }

    private fun extractDate(lines: List<String>): Long? {
        for (line in lines) {
            for (regex in dateRegexes) {
                val match = regex.find(line) ?: continue
                val parsed = DateFormatter.parseUserDateToEpochDay(match.value)
                if (parsed != null) return parsed
            }
        }
        return null
    }

    private fun extractAmountsFromLine(line: String): List<Long> {
        return moneyRegex.findAll(line).mapNotNull { match ->
            val raw = match.groupValues[1].replace("$", "").replace(",", "").trim()
            val value = raw.toDoubleOrNull() ?: return@mapNotNull null
            if (value < 0.0 || value > 100_000.0) return@mapNotNull null
            (value * 100.0).roundToLong()
        }.toList()
    }

    private fun detectCurrency(rawText: String): String {
        return when {
            rawText.contains("EUR", ignoreCase = true) || rawText.contains("€") -> "EUR"
            rawText.contains("GBP", ignoreCase = true) || rawText.contains("£") -> "GBP"
            rawText.contains("CAD", ignoreCase = true) -> "CAD"
            else -> "USD"
        }
    }

    private fun suggestCategory(merchant: String, lowerAll: String): String {
        val searchSpace = "${merchant.lowercase(Locale.US)}\n$lowerAll"
        for ((categoryId, keywords) in categoryKeywords) {
            if (keywords.any { searchSpace.contains(it) }) {
                return categoryId
            }
        }
        return "other"
    }
}
