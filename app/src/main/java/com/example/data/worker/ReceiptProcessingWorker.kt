package com.example.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.SnapReceiptApplication

class ReceiptProcessingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val receiptId = inputData.getString(KEY_RECEIPT_ID) ?: return Result.failure()
        val app = applicationContext as? SnapReceiptApplication ?: return Result.failure()
        val result = app.container.receiptRepository.processReceipt(receiptId)
        return if (result.isSuccess) {
            Result.success()
        } else {
            // Keep FAILED status stored in Room so user can retry or edit manually
            Result.success()
        }
    }

    companion object {
        const val KEY_RECEIPT_ID = "receipt_id"

        fun enqueue(context: Context, receiptId: String) {
            val request = OneTimeWorkRequestBuilder<ReceiptProcessingWorker>()
                .setInputData(Data.Builder().putString(KEY_RECEIPT_ID, receiptId).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "process_receipt_$receiptId",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
