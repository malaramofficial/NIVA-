package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.data.model.CreatorIdea
import com.example.data.model.GeneratedIdeaDraft
import com.example.data.model.MeetingCallNote
import com.example.data.model.NivaMemory
import com.example.data.model.NivaMessage
import com.example.data.model.NivaTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class LocalDevNivaStore(context: Context) {
    private val storeFile = File(context.applicationContext.filesDir, "niva_dev_data.json")
    private val mutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _memories = MutableStateFlow<List<NivaMemory>>(emptyList())
    private val _tasks = MutableStateFlow<List<NivaTask>>(emptyList())
    private val _messages = MutableStateFlow<List<NivaMessage>>(emptyList())
    private val _creatorIdeas = MutableStateFlow<List<CreatorIdea>>(emptyList())
    private val _meetingNotes = MutableStateFlow<List<MeetingCallNote>>(emptyList())

    @Volatile
    private var loaded = false

    init {
        ioScope.launch {
            ensureLoaded()
        }
    }

    fun observeMemories(): Flow<List<NivaMemory>> = flow {
        ensureLoaded()
        emitAll(_memories.asStateFlow())
    }

    fun observeTasks(): Flow<List<NivaTask>> = flow {
        ensureLoaded()
        emitAll(_tasks.asStateFlow())
    }

    fun observeMessages(): Flow<List<NivaMessage>> = flow {
        ensureLoaded()
        emitAll(_messages.asStateFlow())
    }

    fun observeCreatorIdeas(): Flow<List<CreatorIdea>> = flow {
        ensureLoaded()
        emitAll(_creatorIdeas.asStateFlow())
    }

    fun observeMeetingNotes(): Flow<List<MeetingCallNote>> = flow {
        ensureLoaded()
        emitAll(_meetingNotes.asStateFlow())
    }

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
                        _meetingNotes.value = parseMeetingNotes(root.optJSONArray("meeting_notes"))
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to read local store", err)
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
                            put("createdAtMs", m.createdAtMs)
                            put("updatedAtMs", m.updatedAtMs)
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
                            put("createdAtMs", t.createdAtMs)
                            put("updatedAtMs", t.updatedAtMs)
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
                            put("createdAtMs", msg.createdAtMs)
                            put("updatedAtMs", msg.updatedAtMs)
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
                            put("createdAtMs", idea.createdAtMs)
                            put("updatedAtMs", idea.updatedAtMs)
                        })
                    }
                })
                put("meeting_notes", JSONArray().apply {
                    _meetingNotes.value.forEach { note ->
                        put(JSONObject().apply {
                            put("id", note.id)
                            put("title", note.title)
                            put("category", note.category)
                            put("summary", note.summary)
                            put("budget", note.budget)
                            put("deadline", note.deadline)
                            put("deliverables", note.deliverables)
                            put("actionItems", JSONArray(note.actionItems))
                            put("rawInput", note.rawInput)
                            put("createdAtMs", note.createdAtMs)
                        })
                    }
                })
            }
            val tmpFile = File(storeFile.parentFile, "${storeFile.name}.tmp")
            tmpFile.writeText(root.toString())
            if (storeFile.exists()) storeFile.delete()
            if (!tmpFile.renameTo(storeFile)) {
                tmpFile.copyTo(storeFile, overwrite = true)
                tmpFile.delete()
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to persist local store", err)
        }
    }

    suspend fun addMemory(text: String, category: String) {
        ensureLoaded()
        mutex.withLock {
            val now = System.currentTimeMillis()
            val item = NivaMemory(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_USER_ID,
                text = text,
                category = category,
                createdAtMs = now,
                updatedAtMs = now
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
            val now = System.currentTimeMillis()
            val item = NivaTask(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_USER_ID,
                text = text,
                completed = false,
                reminder = reminder,
                createdAtMs = now,
                updatedAtMs = now
            )
            _tasks.value = listOf(item) + _tasks.value
            persistLocked()
        }
    }

    suspend fun toggleTask(taskId: String, completed: Boolean) {
        ensureLoaded()
        mutex.withLock {
            val now = System.currentTimeMillis()
            _tasks.value = _tasks.value.map { task ->
                if (task.id == taskId) task.copy(completed = completed, updatedAtMs = now) else task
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
            val now = System.currentTimeMillis()
            val item = NivaMessage(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_USER_ID,
                sender = sender,
                text = text,
                note = note,
                createdAtMs = now,
                updatedAtMs = now
            )
            _messages.value = _messages.value + item
            persistLocked()
        }
    }

    suspend fun saveCreatorIdeas(ideas: List<GeneratedIdeaDraft>) {
        ensureLoaded()
        mutex.withLock {
            val now = System.currentTimeMillis()
            val newItems = ideas.mapNotNull { idea ->
                val title = idea.title.trim().take(200)
                val hook = idea.hook.trim().take(400)
                val script = idea.script.trim().take(2000)
                val caption = idea.caption.trim().take(500)
                if (title.isNotEmpty() && hook.isNotEmpty() && script.isNotEmpty() && caption.isNotEmpty()) {
                    CreatorIdea(
                        id = UUID.randomUUID().toString(),
                        userId = LOCAL_USER_ID,
                        title = title,
                        hook = hook,
                        script = script,
                        caption = caption,
                        createdAtMs = now,
                        updatedAtMs = now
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

    suspend fun saveMeetingNote(note: MeetingCallNote) {
        ensureLoaded()
        mutex.withLock {
            val resolved = note.copy(
                id = note.id.ifBlank { UUID.randomUUID().toString() },
                createdAtMs = if (note.createdAtMs > 0L) note.createdAtMs else System.currentTimeMillis()
            )
            _meetingNotes.value = listOf(resolved) + _meetingNotes.value
            persistLocked()
        }
    }

    suspend fun deleteMeetingNote(noteId: String) {
        ensureLoaded()
        mutex.withLock {
            _meetingNotes.value = _meetingNotes.value.filterNot { it.id == noteId }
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
            _meetingNotes.value = emptyList()
            persistLocked()
        }
    }

    private fun parseMemories(arr: JSONArray?): List<NivaMemory> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val created = o.optLong("createdAtMs", System.currentTimeMillis())
            NivaMemory(
                id = o.optString("id"),
                userId = o.optString("userId", LOCAL_USER_ID),
                text = o.optString("text"),
                category = o.optString("category", "Personal note"),
                createdAtMs = created,
                updatedAtMs = o.optLong("updatedAtMs", created)
            )
        }
    }

    private fun parseTasks(arr: JSONArray?): List<NivaTask> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val created = o.optLong("createdAtMs", System.currentTimeMillis())
            NivaTask(
                id = o.optString("id"),
                userId = o.optString("userId", LOCAL_USER_ID),
                text = o.optString("text"),
                completed = o.optBoolean("completed", false),
                reminder = o.optString("reminder"),
                createdAtMs = created,
                updatedAtMs = o.optLong("updatedAtMs", created)
            )
        }
    }

    private fun parseMessages(arr: JSONArray?): List<NivaMessage> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val created = o.optLong("createdAtMs", System.currentTimeMillis())
            NivaMessage(
                id = o.optString("id"),
                userId = o.optString("userId", LOCAL_USER_ID),
                sender = o.optString("sender", "ai"),
                text = o.optString("text"),
                note = o.optString("note"),
                createdAtMs = created,
                updatedAtMs = o.optLong("updatedAtMs", created)
            )
        }
    }

    private fun parseCreatorIdeas(arr: JSONArray?): List<CreatorIdea> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val created = o.optLong("createdAtMs", System.currentTimeMillis())
            CreatorIdea(
                id = o.optString("id"),
                userId = o.optString("userId", LOCAL_USER_ID),
                title = o.optString("title"),
                hook = o.optString("hook"),
                script = o.optString("script"),
                caption = o.optString("caption"),
                createdAtMs = created,
                updatedAtMs = o.optLong("updatedAtMs", created)
            )
        }
    }

    private fun parseMeetingNotes(arr: JSONArray?): List<MeetingCallNote> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val actionArr = o.optJSONArray("actionItems")
            val actions = if (actionArr != null) {
                (0 until actionArr.length()).mapNotNull { idx ->
                    actionArr.optString(idx).trim().takeIf { it.isNotEmpty() }
                }
            } else {
                emptyList()
            }
            MeetingCallNote(
                id = o.optString("id"),
                title = o.optString("title"),
                category = o.optString("category", "Call / Brand Deal"),
                summary = o.optString("summary"),
                budget = o.optString("budget"),
                deadline = o.optString("deadline"),
                deliverables = o.optString("deliverables"),
                actionItems = actions,
                rawInput = o.optString("rawInput"),
                createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis())
            )
        }
    }

    companion object {
        const val LOCAL_USER_ID = "local_dev_user"
        private const val TAG = "LocalDevNivaStore"
    }
}
