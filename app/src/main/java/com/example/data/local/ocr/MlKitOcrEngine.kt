package com.example.data.local.ocr

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MlKitOcrEngine(private val context: Context) {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun extractTextFromImages(imagePaths: List<String>): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (imagePaths.isEmpty()) {
                throw IllegalArgumentException("No receipt images provided for OCR.")
            }
            val pageTexts = mutableListOf<String>()
            for ((index, path) in imagePaths.withIndex()) {
                val file = File(path)
                if (!file.exists()) continue
                val inputImage = InputImage.fromFilePath(context, Uri.fromFile(file))
                val recognized = suspendCancellableCoroutine<String> { cont ->
                    recognizer.process(inputImage)
                        .addOnSuccessListener { visionText ->
                            cont.resume(visionText.text)
                        }
                        .addOnFailureListener { error ->
                            cont.resumeWithException(error)
                        }
                }
                if (recognized.isNotBlank()) {
                    if (imagePaths.size > 1) {
                        pageTexts.add("--- PAGE ${index + 1} ---\n$recognized")
                    } else {
                        pageTexts.add(recognized)
                    }
                }
            }
            pageTexts.joinToString("\n\n").trim()
        }
    }
}
