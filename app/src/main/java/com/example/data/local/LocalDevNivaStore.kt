package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.data.model.CreatorIdea
import com.example.data.model.GeneratedIdeaDraft
import com.example.data.model.NivaMemory
import com.example.data.model.NivaMessage
import com.example.data.model.NivaTask
import com.google.firebase.Timestamp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Date
import java.util.UUID

class LocalDevNivaStore(context: Context) {
    private val storeFile = File(context.applicationContext.filesDir, "niva_dev_data.json")
    private val mutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _memories = MutableStateFlow<List<NivaMemory>>(emptyList())
    private val _tasks = MutableStateFlow<List<NivaTask>>(emptyList())
    private val _messages = MutableStateFlow<List<NivaMessage>>(emptyList())
    private val _creatorIdeas = MutableStateFlow<List<CreatorIdea>>(emptyList())

    @Volatile
    private var loaded = false

    init {
        ioScope.launch {
            ensureLoaded()
        }
    }

    fun observeMemories(): Flow<List<NivaMemory>> = _memories.asStateFlow()
    fun observeTasks(): Flow<List<NivaTask>> = _tasks.asStateFlow()
    fun observeMessages(): Flow<List<NivaMessage>> = _messages.asStateFlow()
    fun observeCreatorIdeas(): Flow<List<CreatorIdea>> = _creatorIdeas.asStateFlow()

    private suspend fun ensureLoaded() {
        if (loaded) return
        mutex.withLock {
            if (loaded) return
            withContext(Dispatchers.IO) {
                if (storeFile.exists()) {
                    runCatching {
                        val root = JSONObject(storeFile.readText())
                        _memories.value = parseMemories(root.optJSONArray("memories"))
                        _tasks.value = parseTasks(root.optJSONArray("tasks"))
                        _messages.value = parseMessages(root.optJSONArray("messages"))
                        _creatorIdeas.value = parseCreatorIdeas(root.optJSONArray("creator_ideas"))
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to read local dev store", err)
                    }
                }
                loaded = true
            }
        }
    }

    private suspend fun persistLocked() = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject().apply {
                put("memories", JSONArray().apply {
                    _memories.value.forEach { m ->
                        put(JSONObject().apply {
                            put("id", m.id)
                            put("userId", m.userId)
                            put("text", m.text)
                            put("category", m.category)
                            put("createdAtMs", m.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                        })
                    }
                })
                put("tasks", JSONArray().apply {
                    _tasks.value.forEach { t ->
                        put(JSONObject().apply {
                            put("id", t.id)
                            put("userId", t.userId)
                            put("text", t.text)
                            put("completed", t.completed)
                            put("reminder", t.reminder)
                            put("createdAtMs", t.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                        })
                    }
                })
                put("messages", JSONArray().apply {
                    _messages.value.forEach { msg ->
                        put(JSONObject().apply {
                            put("id", msg.id)
                            put("userId", msg.userId)
                            put("sender", msg.sender)
                            put("text", msg.text)
                            put("note", msg.note)
                            put("createdAtMs", msg.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                        })
                    }
                })
                put("creator_ideas", JSONArray().apply {
                    _creatorIdeas.value.forEach { idea ->
                        put(JSONObject().apply {
                            put("id", idea.id)
                            put("userId", idea.userId)
                            put("title", idea.title)
                            put("hook", idea.hook)
                            put("script", idea.script)
                            put("caption", idea.caption)
                            put("createdAtMs", idea.createdAt?.toDate()?.time ?: System.currentTimeMillis())
                        })
                    }
                })
            }
            storeFile.writeText(root.toString())
        }.onFailure { err ->
            Log.w(TAG, "Failed to persist local dev store", err)
        }
    }

    suspend fun addMemory(text: String, category: String) {
        ensureLoaded()
        mutex.withLock {
            val now = Timestamp(Date())
            val item = NivaMemory(
                id = UUID.randomUUID().toString(),
                userId = DEV_USER_ID,
                text = text,
                category = category,
                createdAt = now,
                updatedAt = now
            )
            _memories.value = listOf(item) + _memories.value
            persistLocked()
        }
    }

    suspend fun deleteMemory(memoryId: String) {
        ensureLoaded()
        mutex.withLock {
            _memories.value = _memories.value.filterNot { it.id == memoryId }
            persistLocked()
        }
    }

    suspend fun addTask(text: String, reminder: String) {
        ensureLoaded()
        mutex.withLock {
            val now = Timestamp(Date())
            val item = NivaTask(
                id = UUID.randomUUID().toString(),
                userId = DEV_USER_ID,
                text = text,
                completed = false,
                reminder = reminder,
                createdAt = now,
                updatedAt = now
            )
            _tasks.value = listOf(item) + _tasks.value
            persistLocked()
        }
    }

    suspend fun toggleTask(taskId: String, completed: Boolean) {
        ensureLoaded()
        mutex.withLock {
            val now = Timestamp(Date())
            _tasks.value = _tasks.value.map { task ->
                if (task.id == taskId) task.copy(completed = completed, updatedAt = now) else task
            }
            persistLocked()
        }
    }

    suspend fun deleteTask(taskId: String) {
        ensureLoaded()
        mutex.withLock {
            _tasks.value = _tasks.value.filterNot { it.id == taskId }
            persistLocked()
        }
    }

    suspend fun addMessage(sender: String, text: String, note: String) {
        ensureLoaded()
        mutex.withLock {
            val now = Timestamp(Date())
            val item = NivaMessage(
                id = UUID.randomUUID().toString(),
                userId = DEV_USER_ID,
                sender = sender,
                text = text,
                note = note,
                createdAt = now,
                updatedAt = now
            )
            _messages.value = _messages.value + item
            persistLocked()
        }
    }

    suspend fun saveCreatorIdeas(ideas: List<GeneratedIdeaDraft>) {
        ensureLoaded()
        mutex.withLock {
            val now = Timestamp(Date())
            val newItems = ideas.mapNotNull { idea ->
                val title = idea.title.trim().take(200)
                val hook = idea.hook.trim().take(400)
                val script = idea.script.trim().take(2000)
                val caption = idea.caption.trim().take(500)
                if (title.isNotEmpty() && hook.isNotEmpty() && script.isNotEmpty() && caption.isNotEmpty()) {
                    CreatorIdea(
                        id = UUID.randomUUID().toString(),
                        userId = DEV_USER_ID,
                        title = title,
                        hook = hook,
                        script = script,
                        caption = caption,
                        createdAt = now,
                        updatedAt = now
                    )
                } else null
            }
            _creatorIdeas.value = newItems + _creatorIdeas.value
            persistLocked()
        }
    }

    suspend fun deleteCreatorIdea(ideaId: String) {
        ensureLoaded()
        mutex.withLock {
            _creatorIdeas.value = _creatorIdeas.value.filterNot { it.id == ideaId }
            persistLocked()
        }
    }

    suspend fun clearAll() {
        ensureLoaded()
        mutex.withLock {
            _memories.value = emptyList()
            _tasks.value = emptyList()
            _messages.value = emptyList()
            _creatorIdeas.value = emptyList()
            persistLocked()
        }
    }

    private fun parseMemories(arr: JSONArray?): List<NivaMemory> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val ts = Timestamp(Date(o.optLong("createdAtMs", System.currentTimeMillis())))
            NivaMemory(
                id = o.optString("id"),
                userId = o.optString("userId", DEV_USER_ID),
                text = o.optString("text"),
                category = o.optString("category", "Personal note"),
                createdAt = ts,
                updatedAt = ts
            )
        }
    }

    private fun parseTasks(arr: JSONArray?): List<NivaTask> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val ts = Timestamp(Date(o.optLong("createdAtMs", System.currentTimeMillis())))
            NivaTask(
                id = o.optString("id"),
                userId = o.optString("userId", DEV_USER_ID),
                text = o.optString("text"),
                completed = o.optBoolean("completed", false),
                reminder = o.optString("reminder"),
                createdAt = ts,
                updatedAt = ts
            )
        }
    }

    private fun parseMessages(arr: JSONArray?): List<NivaMessage> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val ts = Timestamp(Date(o.optLong("createdAtMs", System.currentTimeMillis())))
            NivaMessage(
                id = o.optString("id"),
                userId = o.optString("userId", DEV_USER_ID),
                sender = o.optString("sender", "ai"),
                text = o.optString("text"),
                note = o.optString("note"),
                createdAt = ts,
                updatedAt = ts
            )
        }
    }

    private fun parseCreatorIdeas(arr: JSONArray?): List<CreatorIdea> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val ts = Timestamp(Date(o.optLong("createdAtMs", System.currentTimeMillis())))
            CreatorIdea(
                id = o.optString("id"),
                userId = o.optString("userId", DEV_USER_ID),
                title = o.optString("title"),
                hook = o.optString("hook"),
                script = o.optString("script"),
                caption = o.optString("caption"),
                createdAt = ts,
                updatedAt = ts
            )
        }
    }

    companion object {
        const val DEV_USER_ID = "local_dev_user"
        private const val TAG = "LocalDevNivaStore"
    }
}
