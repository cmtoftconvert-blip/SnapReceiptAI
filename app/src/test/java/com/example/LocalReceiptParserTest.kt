package com.example

import com.example.core.common.DateFormatter
import com.example.core.common.MoneyFormatter
import com.example.data.local.ocr.LocalReceiptParser
import com.example.domain.model.ReviewField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalReceiptParserTest {

    @Test
    fun `parses clean US grocery receipt`() {
        val raw = """
            TRADER JOE'S
            04/12/2026
            BANANAS $1.49
            MILK $4.29
            SUBTOTAL $5.78
            TAX $0.00
            TOTAL $5.78
        """.trimIndent()

        val result = LocalReceiptParser.parse(raw)
        assertEquals("TRADER JOE'S", result.merchantName)
        assertEquals(DateFormatter.calendarToEpochDay(2026, 4, 12), result.purchaseDateEpochDay)
        assertEquals(578L, result.subtotalCents)
        assertEquals(0L, result.taxCents)
        assertEquals(578L, result.totalCents)
        assertEquals("groceries", result.suggestedCategoryId)
        assertFalse(LocalReceiptParser.needsAiAssistance(result, raw))
    }

    @Test
    fun `parses restaurant receipt with tip and selects final total`() {
        val raw = """
            Bistro Grill
            05/03/2026
            Subtotal $42.00
            Sales Tax $3.36
            Tip $8.00
            Total $53.36
        """.trimIndent()

        val result = LocalReceiptParser.parse(raw)
        assertEquals("Bistro Grill", result.merchantName)
        assertEquals(4200L, result.subtotalCents)
        assertEquals(336L, result.taxCents)
        assertEquals(800L, result.tipCents)
        assertEquals(5336L, result.totalCents)
        assertEquals("dining", result.suggestedCategoryId)
    }

    @Test
    fun `parses fuel station receipt into fuel category`() {
        val raw = """
            SHELL SERVICE STATION
            04/20/2026
            UNLEADED 12.40 GALLONS
            TOTAL $46.80
        """.trimIndent()

        val result = LocalReceiptParser.parse(raw)
        assertEquals("fuel", result.suggestedCategoryId)
        assertEquals(4680L, result.totalCents)
    }

    @Test
    fun `parses pharmacy receipt into health category`() {
        val raw = """
            CVS PHARMACY
            04/18/2026
            Subtotal $19.99
            Tax $1.60
            Total $21.59
        """.trimIndent()

        val result = LocalReceiptParser.parse(raw)
        assertEquals("health", result.suggestedCategoryId)
        assertEquals(2159L, result.totalCents)
    }

    @Test
    fun `flags missing date and missing total without fabricating values`() {
        val raw = """
            CORNER MARKET
            COFFEE $3.50
        """.trimIndent()

        val result = LocalReceiptParser.parse(raw)
        assertNull(result.purchaseDateEpochDay)
        assertNull(result.totalCents)
        assertTrue(ReviewField.PURCHASE_DATE in result.uncertainFields)
        assertTrue(ReviewField.TOTAL in result.uncertainFields)
        assertTrue(LocalReceiptParser.needsAiAssistance(result, raw))
    }

    @Test
    fun `flags subtotal tax mismatch when discount changes total`() {
        val raw = """
            TARGET
            04/10/2026
            Subtotal $50.00
            Member Discount $10.00
            Tax $3.20
            Total $43.20
        """.trimIndent()

        val result = LocalReceiptParser.parse(raw)
        assertEquals("shopping", result.suggestedCategoryId)
        assertEquals(4320L, result.totalCents)
        assertTrue(ReviewField.SUBTOTAL in result.uncertainFields || ReviewField.TOTAL in result.uncertainFields)
    }

    @Test
    fun `detects non-USD currency and flags total for verification`() {
        val raw = """
            CAFE PARIS
            2026-04-02
            TOTAL €24.50
        """.trimIndent()

        val result = LocalReceiptParser.parse(raw)
        assertEquals("EUR", result.currencyCode)
        assertEquals(2450L, result.totalCents)
        assertTrue(ReviewField.TOTAL in result.uncertainFields)
    }

    @Test
    fun `handles empty OCR input gracefully`() {
        val result = LocalReceiptParser.parse("")
        assertNull(result.merchantName)
        assertNull(result.purchaseDateEpochDay)
        assertNull(result.totalCents)
        assertFalse(LocalReceiptParser.needsAiAssistance(result, ""))
    }

    @Test
    fun `money formatter preserves exact integer cents`() {
        assertEquals("$42.50", MoneyFormatter.formatCents(4250L, "USD"))
        assertEquals(4250L, MoneyFormatter.parseDollarsToCents("$42.50"))
        assertEquals(123456L, MoneyFormatter.parseDollarsToCents("1,234.56"))
        assertNull(MoneyFormatter.parseDollarsToCents("abc"))
    }
}
