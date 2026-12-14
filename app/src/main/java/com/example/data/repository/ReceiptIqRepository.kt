package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.CategoryDoc
import com.example.data.model.EntityGroupDoc
import com.example.data.model.ExtractedFieldDoc
import com.example.data.model.ExtractedItemDoc
import com.example.data.model.ReceiptDoc
import com.example.data.model.TransactionDoc
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.domain.ReceiptDomainLogic
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID
import kotlin.math.abs

class ReceiptIqRepository(context: Context) {

    private val databaseId: String = context.getString(R.string.firestore_database_id)
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(databaseId)

    private fun requireUserId(): String =
        Firebase.auth.currentUser?.uid ?: throw IllegalStateException("User not signed in")

    private fun userDocRef(uid: String) = firestore.collection("users").document(uid)
    private fun categoriesRef(uid: String) = userDocRef(uid).collection("categories")
    private fun entitiesRef(uid: String) = userDocRef(uid).collection("entityGroups")
    private fun receiptsRef(uid: String) = userDocRef(uid).collection("receipts")
    private fun transactionsRef(uid: String) = userDocRef(uid).collection("transactions")

    private fun newSafeId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    private fun unwrapFirestoreException(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    fun observeUserProfile(uid: String): Flow<UiState<UserProfile?>> =
        userDocRef(uid)
            .snapshots()
            .map<DocumentSnapshot, UiState<UserProfile?>> { snap ->
                val profile = if (snap.exists()) {
                    snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else null
                UiState.Success(profile)
            }
            .catch { error ->
                val fsError = unwrapFirestoreException(error)
                if (error is CancellationException && fsError == null) throw error
                val cause = fsError ?: error
                handleFirestoreError(cause, OperationType.GET, "users/$uid")
                emit(UiState.Error(cause.message ?: "Failed to load profile", cause))
            }

    fun observeCategories(uid: String): Flow<UiState<List<CategoryDoc>>> =
        categoriesRef(uid)
            .snapshots()
            .map<_, UiState<List<CategoryDoc>>> { querySnap ->
                val list = querySnap.documents.mapNotNull { doc ->
                    doc.toObject(CategoryDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.sortedBy { it.name.lowercase() }
                UiState.Success(list)
            }
            .catch { error ->
                val fsError = unwrapFirestoreException(error)
                if (error is CancellationException && fsError == null) throw error
                val cause = fsError ?: error
                handleFirestoreError(cause, OperationType.LIST, "users/$uid/categories")
                emit(UiState.Error(cause.message ?: "Failed to load categories", cause))
            }

    fun observeEntityGroups(uid: String): Flow<UiState<List<EntityGroupDoc>>> =
        entitiesRef(uid)
            .snapshots()
            .map<_, UiState<List<EntityGroupDoc>>> { querySnap ->
                val list = querySnap.documents.mapNotNull { doc ->
                    doc.toObject(EntityGroupDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }.sortedBy { it.name.lowercase() }
                UiState.Success(list)
            }
            .catch { error ->
                val fsError = unwrapFirestoreException(error)
                if (error is CancellationException && fsError == null) throw error
                val cause = fsError ?: error
                handleFirestoreError(cause, OperationType.LIST, "users/$uid/entityGroups")
                emit(UiState.Error(cause.message ?: "Failed to load entities", cause))
            }

    fun observeReceipts(uid: String): Flow<UiState<List<ReceiptDoc>>> =
        receiptsRef(uid)
            .orderBy("uploadDateMillis", Query.Direction.DESCENDING)
            .snapshots()
            .map<_, UiState<List<ReceiptDoc>>> { querySnap ->
                val list = querySnap.documents.mapNotNull { doc ->
                    doc.toObject(ReceiptDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                UiState.Success(list)
            }
            .catch { error ->
                val fsError = unwrapFirestoreException(error)
                if (error is CancellationException && fsError == null) throw error
                val cause = fsError ?: error
                handleFirestoreError(cause, OperationType.LIST, "users/$uid/receipts")
                emit(UiState.Error(cause.message ?: "Failed to load receipts", cause))
            }

    fun observeTransactions(uid: String): Flow<UiState<List<TransactionDoc>>> =
        transactionsRef(uid)
            .orderBy("transactionDateMillis", Query.Direction.DESCENDING)
            .snapshots()
            .map<_, UiState<List<TransactionDoc>>> { querySnap ->
                val list = querySnap.documents.mapNotNull { doc ->
                    doc.toObject(TransactionDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                UiState.Success(list)
            }
            .catch { error ->
                val fsError = unwrapFirestoreException(error)
                if (error is CancellationException && fsError == null) throw error
                val cause = fsError ?: error
                handleFirestoreError(cause, OperationType.LIST, "users/$uid/transactions")
                emit(UiState.Error(cause.message ?: "Failed to load transactions", cause))
            }

    suspend fun ensureUserInitialized(user: FirebaseUser): Result<Unit> = runSafe(
        op = OperationType.WRITE,
        path = "users/${user.uid}"
    ) {
        val uid = user.uid
        val profileSnap = userDocRef(uid).get().await()
        if (!profileSnap.exists()) {
            val profile = UserProfile(
                displayName = user.displayName ?: "ReceiptIQ User",
                email = user.email ?: "",
                geminiOcrEnabled = true,
                preferredLanguage = "eng+kan",
                ocrConcurrency = 3
            )
            userDocRef(uid).set(profile.toCreateMap()).await()
        }

        val existingCats = categoriesRef(uid).get().await()
        if (existingCats.isEmpty) {
            val batch = firestore.batch()
            ReceiptDomainLogic.defaultCategories().forEach { cat ->
                val ref = categoriesRef(uid).document(cat.id)
                batch.set(ref, cat.toCreateMap())
            }
            batch.commit().await()
        }
    }

    suspend fun updateUserPreferences(
        geminiOcrEnabled: Boolean? = null,
        preferredLanguage: String? = null,
        ocrConcurrency: Int? = null,
        backendBaseUrl: String? = null
    ): Result<Unit> = runSafe(OperationType.UPDATE, "users/profile") {
        val uid = requireUserId()
        val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
        geminiOcrEnabled?.let { updates["geminiOcrEnabled"] = it }
        preferredLanguage?.takeIf { it in listOf("eng+kan", "eng", "kan") }?.let { updates["preferredLanguage"] = it }
        ocrConcurrency?.let { updates["ocrConcurrency"] = it.coerceIn(1, 6) }
        if (backendBaseUrl != null) {
            updates["backendBaseUrl"] = backendBaseUrl.trim().take(300)
        }
        userDocRef(uid).update(updates).await()
    }

    suspend fun saveCategory(category: CategoryDoc): Result<CategoryDoc> = runSafe(
        op = OperationType.WRITE,
        path = "users/categories"
    ) {
        val uid = requireUserId()
        val isCreate = category.id.isBlank()
        val id = if (isCreate) newSafeId("cat") else category.id
        val ref = categoriesRef(uid).document(id)
        if (isCreate) {
            ref.set(category.toCreateMap()).await()
        } else {
            ref.update(category.toUpdateMap()).await()
        }
        category.copy(id = id)
    }

    suspend fun deleteCategory(categoryId: String): Result<Unit> = runSafe(
        op = OperationType.DELETE,
        path = "users/categories/$categoryId"
    ) {
        val uid = requireUserId()
        categoriesRef(uid).document(categoryId).delete().await()
    }

    suspend fun saveScannedReceiptAndSync(
        draft: ReceiptDoc,
        entityAddress: String?
    ): Result<ReceiptDoc> = runSafe(
        op = OperationType.CREATE,
        path = "users/receipts"
    ) {
        val uid = requireUserId()
        val resolvedCategoryId = draft.categoryId ?: "cat_shopping"
        val resolvedEntity = resolveOrCreateEntityGroup(
            uid = uid,
            categoryId = resolvedCategoryId,
            candidateName = draft.extractedMerchant ?: draft.entityName,
            candidateAddress = entityAddress
        )

        val receiptId = draft.id.ifBlank { newSafeId("rcpt") }
        val finalReceipt = draft.copy(
            id = receiptId,
            categoryId = resolvedCategoryId,
            entityGroupId = resolvedEntity.id,
            entityName = resolvedEntity.name,
            entityMissing = resolvedEntity.missingFlag
        )
        receiptsRef(uid).document(receiptId).set(finalReceipt.toCreateMap()).await()

        // Sync analytics transaction if amount is detected
        if (finalReceipt.extractedAmount != null && finalReceipt.extractedAmount > 0.0) {
            upsertReceiptTransaction(uid, finalReceipt)
        }
        finalReceipt
    }

    suspend fun updateReceiptReviewAndSync(
        receipt: ReceiptDoc,
        updatedFields: List<ExtractedFieldDoc>,
        updatedItems: List<ExtractedItemDoc>,
        updatedEntityName: String?,
        updatedEntityAddress: String?,
        updatedAmount: Double?,
        updatedDateMillis: Long?,
        updatedCategoryId: String?,
        updatedCategoryName: String?,
        updatedPaymentMethod: String?,
        updatedReceiptNumber: String?,
        updatedDonor: String?,
        updatedWarnings: List<String>
    ): Result<ReceiptDoc> = runSafe(
        op = OperationType.UPDATE,
        path = "users/receipts/${receipt.id}"
    ) {
        val uid = requireUserId()
        val targetCatId = updatedCategoryId ?: receipt.categoryId ?: "cat_shopping"
        val resolvedEntity = resolveOrCreateEntityGroup(
            uid = uid,
            categoryId = targetCatId,
            candidateName = updatedEntityName,
            candidateAddress = updatedEntityAddress
        )

        val effectiveDate = updatedDateMillis ?: receipt.extractedDateMillis ?: receipt.uploadDateMillis
        val fy = ReceiptDomainLogic.indianFinancialYearLabel(effectiveDate)

        val updated = receipt.copy(
            categoryId = targetCatId,
            categoryName = updatedCategoryName ?: receipt.categoryName,
            entityGroupId = resolvedEntity.id,
            entityName = resolvedEntity.name,
            entityMissing = resolvedEntity.missingFlag,
            financialYear = fy,
            extractedAmount = updatedAmount,
            extractedDateMillis = updatedDateMillis,
            extractedMerchant = resolvedEntity.name.takeUnless { resolvedEntity.missingFlag },
            extractedDonor = updatedDonor?.trim()?.ifBlank { null },
            extractedReceiptNumber = updatedReceiptNumber?.trim()?.ifBlank { null },
            extractedPaymentMethod = updatedPaymentMethod?.trim()?.ifBlank { "Cash" },
            extractionStatus = if (updatedAmount != null && !resolvedEntity.missingFlag) "success" else "partial",
            fields = updatedFields,
            items = updatedItems,
            warnings = updatedWarnings
        )

        receiptsRef(uid).document(receipt.id).update(updated.toUpdateMap()).await()
        if (updated.extractedAmount != null && updated.extractedAmount > 0.0) {
            upsertReceiptTransaction(uid, updated)
        }
        updated
    }

    suspend fun updateReceiptEntityQuick(
        receipt: ReceiptDoc,
        newEntityName: String,
        newEntityAddress: String?
    ): Result<ReceiptDoc> = runSafe(
        op = OperationType.UPDATE,
        path = "users/receipts/${receipt.id}"
    ) {
        val uid = requireUserId()
        val targetCatId = receipt.categoryId ?: "cat_shopping"
        val resolvedEntity = resolveOrCreateEntityGroup(
            uid = uid,
            categoryId = targetCatId,
            candidateName = newEntityName,
            candidateAddress = newEntityAddress
        )
        val updated = receipt.copy(
            entityGroupId = resolvedEntity.id,
            entityName = resolvedEntity.name,
            entityMissing = resolvedEntity.missingFlag,
            extractedMerchant = resolvedEntity.name.takeUnless { resolvedEntity.missingFlag }
        )
        receiptsRef(uid).document(receipt.id).update(
            mapOf(
                "entityGroupId" to resolvedEntity.id,
                "entityName" to resolvedEntity.name,
                "entityMissing" to resolvedEntity.missingFlag,
                "extractedMerchant" to (resolvedEntity.name.takeUnless { resolvedEntity.missingFlag } ?: ""),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        updated
    }

    suspend fun assignReceiptCategory(
        receipt: ReceiptDoc,
        category: CategoryDoc
    ): Result<Unit> = runSafe(
        op = OperationType.UPDATE,
        path = "users/receipts/${receipt.id}"
    ) {
        val uid = requireUserId()
        val resolvedEntity = resolveOrCreateEntityGroup(
            uid = uid,
            categoryId = category.id,
            candidateName = receipt.extractedMerchant ?: receipt.entityName,
            candidateAddress = null
        )
        receiptsRef(uid).document(receipt.id).update(
            mapOf(
                "categoryId" to category.id,
                "categoryName" to category.name,
                "entityGroupId" to resolvedEntity.id,
                "entityName" to resolvedEntity.name,
                "entityMissing" to resolvedEntity.missingFlag,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()

        val linkedTx = transactionsRef(uid).whereEqualTo("receiptId", receipt.id).get().await()
        for (doc in linkedTx.documents) {
            doc.reference.update(
                mapOf(
                    "categoryId" to category.id,
                    "categoryName" to category.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun deleteReceipt(receiptId: String): Result<Unit> = runSafe(
        op = OperationType.DELETE,
        path = "users/receipts/$receiptId"
    ) {
        val uid = requireUserId()
        receiptsRef(uid).document(receiptId).delete().await()
        val linkedTx = transactionsRef(uid).whereEqualTo("receiptId", receiptId).get().await()
        for (doc in linkedTx.documents) {
            doc.reference.delete().await()
        }
    }

    suspend fun saveTransaction(
        tx: TransactionDoc,
        existingTransactions: List<TransactionDoc>
    ): Result<TransactionDoc> = runSafe(
        op = OperationType.WRITE,
        path = "users/transactions"
    ) {
        val uid = requireUserId()
        val isCreate = tx.id.isBlank()
        val id = if (isCreate) newSafeId("txn") else tx.id
        val fy = ReceiptDomainLogic.indianFinancialYearLabel(tx.transactionDateMillis)

        // Duplicate detection: matching reference/transactionId OR same amount+date+payer
        val duplicate = existingTransactions.any { other ->
            other.id != id && (
                (!tx.transactionIdRef.isNullOrBlank() && other.transactionIdRef.equals(tx.transactionIdRef, ignoreCase = true)) ||
                    (abs(other.amount - tx.amount) < 0.01 &&
                        ReceiptDomainLogic.formatIsoDate(other.transactionDateMillis) == ReceiptDomainLogic.formatIsoDate(tx.transactionDateMillis) &&
                        other.payerName.orEmpty().equals(tx.payerName.orEmpty(), ignoreCase = true))
                )
        }

        val finalTx = tx.copy(
            id = id,
            financialYear = fy,
            duplicateFlag = duplicate
        )
        val ref = transactionsRef(uid).document(id)
        if (isCreate) {
            ref.set(finalTx.toCreateMap()).await()
        } else {
            ref.update(finalTx.toUpdateMap()).await()
        }
        finalTx
    }

    suspend fun deleteTransaction(transactionId: String): Result<Unit> = runSafe(
        op = OperationType.DELETE,
        path = "users/transactions/$transactionId"
    ) {
        val uid = requireUserId()
        transactionsRef(uid).document(transactionId).delete().await()
    }

    private suspend fun resolveOrCreateEntityGroup(
        uid: String,
        categoryId: String,
        candidateName: String?,
        candidateAddress: String?
    ): EntityGroupDoc {
        val existingSnap = entitiesRef(uid).whereEqualTo("categoryId", categoryId).get().await()
        val existing = existingSnap.documents.mapNotNull {
            it.toObject(EntityGroupDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }

        val matched = ReceiptDomainLogic.findMatchingEntityGroup(
            candidateName = candidateName,
            candidateAddress = candidateAddress,
            categoryId = categoryId,
            existingGroups = existing
        )
        if (matched != null) {
            // Enrich address if missing on existing entity
            if (matched.address.isNullOrBlank() && !candidateAddress.isNullOrBlank()) {
                entitiesRef(uid).document(matched.id).update(
                    mapOf(
                        "address" to candidateAddress.take(500),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                return matched.copy(address = candidateAddress.take(500))
            }
            return matched
        }

        val cleanName = candidateName?.trim()?.ifBlank { null }
        val isMissing = cleanName == null || cleanName.equals(ReceiptDomainLogic.UNKNOWN_ENTITY_NAME, ignoreCase = true)
        val displayName = if (isMissing) ReceiptDomainLogic.UNKNOWN_ENTITY_NAME else cleanName
        val normalized = ReceiptDomainLogic.normalizeEntityName(displayName).ifBlank { "unknown entity" }

        val newId = newSafeId("ent")
        val entity = EntityGroupDoc(
            id = newId,
            categoryId = categoryId,
            name = displayName,
            normalizedName = normalized,
            address = candidateAddress?.trim()?.ifBlank { null },
            missingFlag = isMissing
        )
        entitiesRef(uid).document(newId).set(entity.toCreateMap()).await()
        return entity
    }

    private suspend fun upsertReceiptTransaction(uid: String, receipt: ReceiptDoc) {
        val amount = receipt.extractedAmount ?: return
        val existing = transactionsRef(uid).whereEqualTo("receiptId", receipt.id).get().await()
        val txDate = receipt.extractedDateMillis ?: receipt.uploadDateMillis
        val txPayload = TransactionDoc(
            id = existing.documents.firstOrNull()?.id ?: newSafeId("txn"),
            receiptId = receipt.id,
            categoryId = receipt.categoryId,
            categoryName = receipt.categoryName,
            payerName = receipt.extractedDonor ?: receipt.entityName,
            transactionIdRef = receipt.extractedReceiptNumber,
            amount = amount,
            transactionDateMillis = txDate,
            financialYear = receipt.financialYear,
            paymentMethod = receipt.extractedPaymentMethod ?: "Cash",
            referenceNumber = receipt.extractedReceiptNumber,
            duplicateFlag = false
        )
        val ref = transactionsRef(uid).document(txPayload.id)
        if (existing.isEmpty) {
            ref.set(txPayload.toCreateMap()).await()
        } else {
            ref.update(txPayload.toUpdateMap()).await()
        }
    }

    private suspend inline fun <T> runSafe(
        op: OperationType,
        path: String,
        block: () -> T
    ): Result<T> {
        return try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, op, path)
            Result.failure(e)
        }
    }
}
