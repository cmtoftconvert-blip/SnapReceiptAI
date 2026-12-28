package com.example.data.remote.firebase

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.annotation.Keep
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.example.domain.model.Budget
import com.example.domain.model.ExtractionStatus
import com.example.domain.model.Receipt
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Keep
@IgnoreExtraProperties
data class FirestoreReceiptDto(
    @com.google.firebase.firestore.DocumentId val id: String = "",
    val userId: String = "",
    val merchantName: String = "",
    val purchaseDateEpochDay: Long = 0L,
    val subtotalCents: Long? = null,
    val taxCents: Long? = null,
    val tipCents: Long? = null,
    val totalCents: Long = 0L,
    val currencyCode: String = "USD",
    val categoryId: String = "other",
    val notes: String? = null,
    val imageHash: String? = null,
    val extractionStatus: String = ExtractionStatus.CONFIRMED.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreBudgetDto(
    @com.google.firebase.firestore.DocumentId val id: String = "",
    val userId: String = "",
    val categoryId: String = "",
    val monthlyLimitCents: Long = 0L,
    val year: Int = 2026,
    val month: Int = 1,
    val alertThresholdPercent: Int? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreSettingsDto(
    @com.google.firebase.firestore.DocumentId val id: String = "",
    val userId: String = "",
    val currencyCode: String = "USD",
    val cloudBackupEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

class CloudBackupRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    fun observeAuthUser(): Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser)
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    fun currentUser(): FirebaseUser? = auth.currentUser

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google before accessing cloud backup.")

    fun attemptAutoSignIn(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onAuthSuccess: () -> Unit,
        onUnauthenticated: () -> Unit
    ) {
        if (auth.currentUser != null) {
            onAuthSuccess()
            return
        }
        val activity = context.findActivity() ?: run {
            onUnauthenticated()
            return
        }
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onUnauthenticated()
            return
        }
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onUnauthenticated()
            }
        }
    }

    fun launchGoogleSignIn(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit,
        onAuthCancelled: () -> Unit
    ) {
        val activity = context.findActivity() ?: run {
            onAuthError("Unable to launch Google Sign-In without an Activity context.")
            return
        }
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onAuthError("Google Sign-In configuration missing.")
            return
        }
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()
        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onAuthError("Unexpected credential type returned.")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w("Auth", "Google Sign-In cancelled or dismissed: ${e.message}", e)
                onAuthCancelled()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Auth", "Google Sign-In failed", e)
                onAuthError(e.localizedMessage ?: "Google Sign-In failed.")
            }
        }
    }

    suspend fun signOut(credentialManager: CredentialManager) {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                auth.signOut()
            }
        }
    }

    fun observeCloudReceiptsCount(userId: String): Flow<Int> =
        db.collection("users").document(userId).collection("receipts")
            .snapshots()
            .map { it.size() }

    suspend fun backupReceipt(receipt: Receipt): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/receipts/${receipt.id}"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeFirestoreId(receipt.id)
            val docRef = db.collection("users").document(uid).collection("receipts").document(safeId)
            path = docRef.path

            val existingDoc = docRef.get().await()
            val merchant = receipt.merchantName?.take(150)?.ifBlank { "Receipt" } ?: "Receipt"
            val dateDay = (receipt.purchaseDateEpochDay ?: 0L).coerceIn(0L, 100_000L)
            val totalCents = (receipt.totalCents ?: 0L).coerceIn(0L, 100_000_000L)

            if (existingDoc.exists()) {
                val updates = mutableMapOf<String, Any?>(
                    "merchantName" to merchant,
                    "purchaseDateEpochDay" to dateDay,
                    "subtotalCents" to receipt.subtotalCents?.coerceIn(0L, 100_000_000L),
                    "taxCents" to receipt.taxCents?.coerceIn(0L, 100_000_000L),
                    "tipCents" to receipt.tipCents?.coerceIn(0L, 100_000_000L),
                    "totalCents" to totalCents,
                    "currencyCode" to receipt.currencyCode.take(3).ifBlank { "USD" },
                    "categoryId" to receipt.categoryId.take(40).ifBlank { "other" },
                    "notes" to receipt.notes?.take(1000),
                    "imageHash" to receipt.imageHash?.take(128),
                    "extractionStatus" to receipt.extractionStatus.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.update(updates).await()
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "merchantName" to merchant,
                    "purchaseDateEpochDay" to dateDay,
                    "subtotalCents" to receipt.subtotalCents?.coerceIn(0L, 100_000_000L),
                    "taxCents" to receipt.taxCents?.coerceIn(0L, 100_000_000L),
                    "tipCents" to receipt.tipCents?.coerceIn(0L, 100_000_000L),
                    "totalCents" to totalCents,
                    "currencyCode" to receipt.currencyCode.take(3).ifBlank { "USD" },
                    "categoryId" to receipt.categoryId.take(40).ifBlank { "other" },
                    "notes" to receipt.notes?.take(1000),
                    "imageHash" to receipt.imageHash?.take(128),
                    "extractionStatus" to receipt.extractionStatus.name,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteReceiptFromCloud(receiptId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/receipts/$receiptId"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeFirestoreId(receiptId)
            val docRef = db.collection("users").document(uid).collection("receipts").document(safeId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun backupBudget(budget: Budget): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/budgets/${budget.id}"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeFirestoreId(budget.id)
            val docRef = db.collection("users").document(uid).collection("budgets").document(safeId)
            path = docRef.path
            val existing = docRef.get().await()
            val limit = budget.monthlyLimitCents.coerceIn(1L, 100_000_000L)
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "categoryId" to budget.categoryId.take(40),
                        "monthlyLimitCents" to limit,
                        "year" to budget.year,
                        "month" to budget.month,
                        "alertThresholdPercent" to budget.alertThresholdPercent.coerceIn(50, 100),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "categoryId" to budget.categoryId.take(40),
                        "monthlyLimitCents" to limit,
                        "year" to budget.year,
                        "month" to budget.month,
                        "alertThresholdPercent" to budget.alertThresholdPercent.coerceIn(50, 100),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteBudgetFromCloud(budgetId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/budgets/$budgetId"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeFirestoreId(budgetId)
            val docRef = db.collection("users").document(uid).collection("budgets").document(safeId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun backupAllToCloud(
        receipts: List<Receipt>,
        budgets: List<Budget>,
        cloudBackupEnabled: Boolean
    ): Result<Int> {
        return try {
            val uid = requireUserId()
            saveBackupSettings(uid, cloudBackupEnabled).getOrThrow()
            var count = 0
            for (receipt in receipts) {
                backupReceipt(receipt).getOrThrow()
                count++
            }
            for (budget in budgets) {
                backupBudget(budget).getOrThrow()
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreFromCloud(): Result<Pair<List<Receipt>, List<Budget>>> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        return try {
            val receiptsSnapshot = db.collection("users").document(uid).collection("receipts").get().await()
            val restoredReceipts = receiptsSnapshot.documents.mapNotNull { doc ->
                val dto = doc.toObject(FirestoreReceiptDto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: return@mapNotNull null
                Receipt(
                    id = doc.id,
                    merchantName = dto.merchantName.ifBlank { null },
                    purchaseDateEpochDay = dto.purchaseDateEpochDay,
                    subtotalCents = dto.subtotalCents,
                    taxCents = dto.taxCents,
                    tipCents = dto.tipCents,
                    totalCents = dto.totalCents,
                    currencyCode = dto.currencyCode,
                    imagePaths = emptyList(),
                    imageHash = dto.imageHash,
                    rawOcrText = null,
                    extractionStatus = ExtractionStatus.fromRaw(dto.extractionStatus),
                    categoryId = dto.categoryId,
                    notes = dto.notes,
                    createdAtMillis = dto.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                    updatedAtMillis = dto.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                )
            }

            val budgetsSnapshot = db.collection("users").document(uid).collection("budgets").get().await()
            val restoredBudgets = budgetsSnapshot.documents.mapNotNull { doc ->
                val dto = doc.toObject(FirestoreBudgetDto::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: return@mapNotNull null
                Budget(
                    id = doc.id,
                    categoryId = dto.categoryId,
                    monthlyLimitCents = dto.monthlyLimitCents,
                    year = dto.year,
                    month = dto.month,
                    alertThresholdPercent = dto.alertThresholdPercent ?: 80,
                    createdAtMillis = dto.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                    updatedAtMillis = dto.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                )
            }

            Result.success(restoredReceipts to restoredBudgets)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$uid/receipts")
            Result.failure(e)
        }
    }

    suspend fun deleteAllCloudData(): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        return try {
            val receipts = db.collection("users").document(uid).collection("receipts").get().await()
            for (doc in receipts.documents) {
                doc.reference.delete().await()
            }
            val budgets = db.collection("users").document(uid).collection("budgets").get().await()
            for (doc in budgets.documents) {
                doc.reference.delete().await()
            }
            db.collection("users").document(uid).collection("profile").document("settings").delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$uid")
            Result.failure(e)
        }
    }

    suspend fun deleteFirebaseAccount(credentialManager: CredentialManager): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in."))
        return try {
            deleteAllCloudData().getOrThrow()
            user.delete().await()
            signOut(credentialManager)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun saveBackupSettings(userId: String, enabled: Boolean): Result<Unit> {
        val docRef = db.collection("users").document(userId).collection("profile").document("settings")
        return try {
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "currencyCode" to "USD",
                        "cloudBackupEnabled" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to userId,
                        "currencyCode" to "USD",
                        "cloudBackupEnabled" to enabled,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    private fun sanitizeFirestoreId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128).ifBlank { "item" }
}
