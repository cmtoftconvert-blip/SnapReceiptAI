package com.example

import android.app.Application
import com.example.core.common.ImageStorageManager
import com.example.core.common.ReportExporter
import com.example.data.local.datastore.SettingsDataStore
import com.example.data.local.db.SnapReceiptDatabase
import com.example.data.local.ocr.MlKitOcrEngine
import com.example.data.remote.ai.GeminiAiService
import com.example.data.remote.firebase.CloudBackupRepository
import com.example.data.repository.BudgetRepository
import com.example.data.repository.InsightsRepository
import com.example.data.repository.ReceiptRepository

class AppContainer(application: Application) {
    val database: SnapReceiptDatabase by lazy {
        SnapReceiptDatabase.build(application)
    }

    val settingsDataStore: SettingsDataStore by lazy {
        SettingsDataStore(application)
    }

    val imageStorageManager: ImageStorageManager by lazy {
        ImageStorageManager(application)
    }

    val ocrEngine: MlKitOcrEngine by lazy {
        MlKitOcrEngine(application)
    }

    val aiService: GeminiAiService by lazy {
        GeminiAiService()
    }

    val cloudBackupRepository: CloudBackupRepository by lazy {
        CloudBackupRepository(application)
    }

    val receiptRepository: ReceiptRepository by lazy {
        ReceiptRepository(
            receiptDao = database.receiptDao(),
            expenseDao = database.expenseDao(),
            categoryDao = database.categoryDao(),
            imageStorageManager = imageStorageManager,
            ocrEngine = ocrEngine,
            aiService = aiService,
            settingsDataStore = settingsDataStore,
            cloudBackupRepository = cloudBackupRepository
        )
    }

    val budgetRepository: BudgetRepository by lazy {
        BudgetRepository(
            budgetDao = database.budgetDao(),
            receiptDao = database.receiptDao(),
            settingsDataStore = settingsDataStore,
            cloudBackupRepository = cloudBackupRepository
        )
    }

    val insightsRepository: InsightsRepository by lazy {
        InsightsRepository(
            receiptDao = database.receiptDao(),
            aiInsightDao = database.aiInsightDao(),
            aiService = aiService,
            settingsDataStore = settingsDataStore
        )
    }

    val reportExporter: ReportExporter by lazy {
        ReportExporter(application)
    }
}

class SnapReceiptApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
