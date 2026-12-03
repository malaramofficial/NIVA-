package com.example.data.repository

import android.content.Context
import com.example.data.local.LocalDevNivaStore
import com.example.data.model.CreatorIdea
import com.example.data.model.GeneratedIdeaDraft
import com.example.data.model.MeetingCallNote
import com.example.data.model.NivaMemory
import com.example.data.model.NivaMessage
import com.example.data.model.NivaTask
import kotlinx.coroutines.flow.Flow

class NivaDataRepository(
    private val localStore: LocalDevNivaStore
) {
    constructor(context: Context) : this(
        localStore = LocalDevNivaStore(context.applicationContext)
    )

    fun observeMemories(): Flow<List<NivaMemory>> = localStore.observeMemories()

    fun observeTasks(): Flow<List<NivaTask>> = localStore.observeTasks()

    fun observeMessages(): Flow<List<NivaMessage>> = localStore.observeMessages()

    fun observeCreatorIdeas(): Flow<List<CreatorIdea>> = localStore.observeCreatorIdeas()

    fun observeMeetingNotes(): Flow<List<MeetingCallNote>> = localStore.observeMeetingNotes()

    suspend fun addMemory(text: String, category: String): Result<Unit> = runCatching {
        val cleanText = text.trim()
        val cleanCategory = category.trim().ifEmpty { "Personal note" }.take(60)
        require(cleanText.isNotEmpty() && cleanText.length <= 2000) {
            "Memory must be between 1 and 2000 characters"
        }
        localStore.addMemory(cleanText, cleanCategory)
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> = runCatching {
        require(memoryId.isNotBlank()) { "Memory ID must not be blank" }
        localStore.deleteMemory(memoryId)
    }

    suspend fun addTask(text: String, reminder: String = ""): Result<Unit> = runCatching {
        val cleanText = text.trim()
        val cleanReminder = reminder.trim().take(120)
        require(cleanText.isNotEmpty() && cleanText.length <= 500) {
            "Task must be between 1 and 500 characters"
        }
        localStore.addTask(cleanText, cleanReminder)
    }

    suspend fun toggleTask(taskId: String, completed: Boolean): Result<Unit> = runCatching {
        require(taskId.isNotBlank()) { "Task ID must not be blank" }
        localStore.toggleTask(taskId, completed)
    }

    suspend fun deleteTask(taskId: String): Result<Unit> = runCatching {
        require(taskId.isNotBlank()) { "Task ID must not be blank" }
        localStore.deleteTask(taskId)
    }

    suspend fun addMessage(sender: String, text: String, note: String = ""): Result<Unit> = runCatching {
        val cleanSender = if (sender == "user") "user" else "ai"
        val cleanText = text.trim().take(8000)
        val cleanNote = note.trim().take(120)
        require(cleanText.isNotEmpty()) { "Message text must not be empty" }
        localStore.addMessage(cleanSender, cleanText, cleanNote)
    }

    suspend fun saveCreatorIdeas(ideas: List<GeneratedIdeaDraft>): Result<Unit> = runCatching {
        localStore.saveCreatorIdeas(ideas)
    }

    suspend fun deleteCreatorIdea(ideaId: String): Result<Unit> = runCatching {
        require(ideaId.isNotBlank()) { "Idea ID must not be blank" }
        localStore.deleteCreatorIdea(ideaId)
    }

    suspend fun saveMeetingNote(note: MeetingCallNote): Result<Unit> = runCatching {
        require(note.title.isNotBlank() || note.summary.isNotBlank()) {
            "Note content must not be empty"
        }
        localStore.saveMeetingNote(note)
    }

    suspend fun deleteMeetingNote(noteId: String): Result<Unit> = runCatching {
        require(noteId.isNotBlank()) { "Meeting note ID must not be blank" }
        localStore.deleteMeetingNote(noteId)
    }

    suspend fun clearAllUserData(): Result<Unit> = runCatching {
        localStore.clearAll()
    }
}
