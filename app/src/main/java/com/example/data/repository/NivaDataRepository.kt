package com.example.data.repository

import android.content.Context
import com.example.data.local.LocalDevNivaStore
import com.example.data.model.CreatorIdea
import com.example.data.model.DEV_BYPASS_GOOGLE_SIGN_IN
import com.example.data.model.GeneratedIdeaDraft
import com.example.data.model.NivaMemory
import com.example.data.model.NivaMessage
import com.example.data.model.NivaTask
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.coroutines.cancellation.CancellationException

class NivaDataRepository(
    private val db: FirebaseFirestore,
    private val localStore: LocalDevNivaStore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = run {
            val appContext = context.applicationContext
            val databaseIdRes = appContext.resources.getIdentifier(
                "firestore_database_id",
                "string",
                appContext.packageName
            )
            val databaseId = if (databaseIdRes != 0) {
                appContext.getString(databaseIdRes).trim()
            } else {
                ""
            }
            if (databaseId.isBlank() || databaseId == "(default)") {
                FirebaseFirestore.getInstance()
            } else {
                FirebaseFirestore.getInstance(databaseId)
            }
        },
        localStore = LocalDevNivaStore(context.applicationContext)
    )

    private fun activeCloudUid(): String? {
        if (DEV_BYPASS_GOOGLE_SIGN_IN) return null
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() && it != LocalDevNivaStore.DEV_USER_ID }
    }

    private fun isCloudUser(userId: String): Boolean {
        if (DEV_BYPASS_GOOGLE_SIGN_IN) return false
        return userId != LocalDevNivaStore.DEV_USER_ID && auth.currentUser?.uid == userId
    }

    fun observeMemories(userId: String): Flow<List<NivaMemory>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        if (!isCloudUser(userId)) {
            emitAll(localStore.observeMemories())
            return@flow
        }
        val path = "users/$userId/memories"
        emitAll(
            db.collection("users").document(userId).collection("memories")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        NivaMemory::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeTasks(userId: String): Flow<List<NivaTask>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        if (!isCloudUser(userId)) {
            emitAll(localStore.observeTasks())
            return@flow
        }
        val path = "users/$userId/tasks"
        emitAll(
            db.collection("users").document(userId).collection("tasks")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        NivaTask::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMessages(userId: String): Flow<List<NivaMessage>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        if (!isCloudUser(userId)) {
            emitAll(localStore.observeMessages())
            return@flow
        }
        val path = "users/$userId/messages"
        emitAll(
            db.collection("users").document(userId).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        NivaMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeCreatorIdeas(userId: String): Flow<List<CreatorIdea>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        if (!isCloudUser(userId)) {
            emitAll(localStore.observeCreatorIdeas())
            return@flow
        }
        val path = "users/$userId/creator_ideas"
        emitAll(
            db.collection("users").document(userId).collection("creator_ideas")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CreatorIdea::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addMemory(text: String, category: String): Result<Unit> {
        val cleanText = text.trim()
        val cleanCategory = category.trim().ifEmpty { "Personal note" }.take(60)
        val uid = activeCloudUid()
        if (uid == null) {
            return runCatching {
                require(cleanText.isNotEmpty() && cleanText.length <= 2000) {
                    "Memory must be between 1 and 2000 characters"
                }
                localStore.addMemory(cleanText, cleanCategory)
            }
        }
        var docPath = "users/$uid/memories"
        return try {
            require(cleanText.isNotEmpty() && cleanText.length <= 2000) {
                "Memory must be between 1 and 2000 characters"
            }
            val docRef = db.collection("users").document(uid).collection("memories").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "text" to cleanText,
                "category" to cleanCategory,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> {
        val uid = activeCloudUid()
        if (uid == null) {
            return runCatching {
                require(memoryId.isNotBlank()) { "Memory ID must not be blank" }
                localStore.deleteMemory(memoryId)
            }
        }
        var docPath = "users/$uid/memories/$memoryId"
        return try {
            require(memoryId.isNotBlank()) { "Memory ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("memories").document(memoryId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addTask(text: String, reminder: String = ""): Result<Unit> {
        val cleanText = text.trim()
        val cleanReminder = reminder.trim().take(120)
        val uid = activeCloudUid()
        if (uid == null) {
            return runCatching {
                require(cleanText.isNotEmpty() && cleanText.length <= 500) {
                    "Task must be between 1 and 500 characters"
                }
                localStore.addTask(cleanText, cleanReminder)
            }
        }
        var docPath = "users/$uid/tasks"
        return try {
            require(cleanText.isNotEmpty() && cleanText.length <= 500) {
                "Task must be between 1 and 500 characters"
            }
            val docRef = db.collection("users").document(uid).collection("tasks").document()
            docPath = docRef.path
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "text" to cleanText,
                "completed" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanReminder.isNotEmpty()) {
                payload["reminder"] = cleanReminder
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleTask(taskId: String, completed: Boolean): Result<Unit> {
        val uid = activeCloudUid()
        if (uid == null) {
            return runCatching {
                require(taskId.isNotBlank()) { "Task ID must not be blank" }
                localStore.toggleTask(taskId, completed)
            }
        }
        var docPath = "users/$uid/tasks/$taskId"
        return try {
            require(taskId.isNotBlank()) { "Task ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("tasks").document(taskId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "completed" to completed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteTask(taskId: String): Result<Unit> {
        val uid = activeCloudUid()
        if (uid == null) {
            return runCatching {
                require(taskId.isNotBlank()) { "Task ID must not be blank" }
                localStore.deleteTask(taskId)
            }
        }
        var docPath = "users/$uid/tasks/$taskId"
        return try {
            require(taskId.isNotBlank()) { "Task ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("tasks").document(taskId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addMessage(sender: String, text: String, note: String = ""): Result<Unit> {
        val cleanSender = if (sender == "user") "user" else "ai"
        val cleanText = text.trim().take(8000)
        val cleanNote = note.trim().take(120)
        val uid = activeCloudUid()
        if (uid == null) {
            return runCatching {
                require(cleanText.isNotEmpty()) { "Message text must not be empty" }
                localStore.addMessage(cleanSender, cleanText, cleanNote)
            }
        }
        var docPath = "users/$uid/messages"
        return try {
            require(cleanText.isNotEmpty()) { "Message text must not be empty" }
            val docRef = db.collection("users").document(uid).collection("messages").document()
            docPath = docRef.path
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "sender" to cleanSender,
                "text" to cleanText,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanNote.isNotEmpty()) {
                payload["note"] = cleanNote
            }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveCreatorIdeas(ideas: List<GeneratedIdeaDraft>): Result<Unit> {
        val uid = activeCloudUid()
        if (uid == null) {
            return runCatching { localStore.saveCreatorIdeas(ideas) }
        }
        var docPath = "users/$uid/creator_ideas"
        return try {
            val col = db.collection("users").document(uid).collection("creator_ideas")
            val batch = db.batch()
            ideas.forEach { idea ->
                val title = idea.title.trim().take(200)
                val hook = idea.hook.trim().take(400)
                val script = idea.script.trim().take(2000)
                val caption = idea.caption.trim().take(500)
                if (title.isNotEmpty() && hook.isNotEmpty() && script.isNotEmpty() && caption.isNotEmpty()) {
                    val ref = col.document()
                    docPath = ref.path
                    batch.set(
                        ref,
                        mapOf(
                            "userId" to uid,
                            "title" to title,
                            "hook" to hook,
                            "script" to script,
                            "caption" to caption,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCreatorIdea(ideaId: String): Result<Unit> {
        val uid = activeCloudUid()
        if (uid == null) {
            return runCatching {
                require(ideaId.isNotBlank()) { "Idea ID must not be blank" }
                localStore.deleteCreatorIdea(ideaId)
            }
        }
        var docPath = "users/$uid/creator_ideas/$ideaId"
        return try {
            require(ideaId.isNotBlank()) { "Idea ID must not be blank" }
            val docRef = db.collection("users").document(uid).collection("creator_ideas").document(ideaId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearAllUserData(): Result<Unit> {
        val uid = activeCloudUid()
        if (uid == null) {
            return runCatching { localStore.clearAll() }
        }
        val collections = listOf("memories", "tasks", "messages", "creator_ideas")
        return try {
            for (name in collections) {
                val snapshot = db.collection("users").document(uid).collection(name).get().await()
                if (!snapshot.isEmpty) {
                    val chunks = snapshot.documents.chunked(400)
                    for (chunk in chunks) {
                        val batch = db.batch()
                        chunk.forEach { batch.delete(it.reference) }
                        batch.commit().await()
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$uid")
            Result.failure(e)
        }
    }
}
