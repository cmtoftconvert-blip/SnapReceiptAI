package com.example.navigation

import kotlinx.serialization.Serializable

@Serializable
data object SplashRoute

@Serializable
data object OnboardingRoute

@Serializable
data object HomeRoute

@Serializable
data class ReceiptsRoute(val initialCategoryId: String? = null)

@Serializable
data class ScannerRoute(val retakeForReceiptId: String? = null)

@Serializable
data class ProcessingRoute(val receiptId: String)

@Serializable
data class ReviewRoute(val receiptId: String)

@Serializable
data class SavedConfirmationRoute(val receiptId: String)

@Serializable
data class ReceiptDetailsRoute(val receiptId: String)

@Serializable
data object InsightsRoute

@Serializable
data object AskAiRoute

@Serializable
data object BudgetsRoute

@Serializable
data class ExportReportsRoute(val preselectedIdsCsv: String? = null)

@Serializable
data object SettingsRoute

@Serializable
data object AccountBackupRoute
