package com.example.core.analytics

import android.util.Log

/**
 * Privacy-safe event logger that records only coarse operational milestones
 * without merchant names, purchase totals, OCR text, or personal notes.
 */
object PrivacySafeAnalytics {
    private const val TAG = "SnapReceiptTelemetry"

    fun logEvent(eventName: String, metadata: Map<String, String> = emptyMap()) {
        val allowedKeys = setOf("source", "format", "status", "category_id", "page_count")
        val sanitized = metadata.filterKeys { it in allowedKeys }
        Log.d(TAG, "event=$eventName params=$sanitized")
    }
}
