package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AiEngineMode
import com.example.data.model.CompanionSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.nivaDataStore: DataStore<Preferences> by preferencesDataStore(name = "niva_settings")

class CompanionPreferences(context: Context) {
    private val dataStore = context.applicationContext.nivaDataStore

    private object Keys {
        val VOICE_REPLIES = booleanPreferencesKey("voice_replies")
        val PROACTIVE_ENABLED = booleanPreferencesKey("proactive_enabled")
        val AUTO_LISTEN_AFTER_QUESTION = booleanPreferencesKey("auto_listen_after_question")
        val IDLE_MINUTES = intPreferencesKey("idle_minutes")
        val AI_ENGINE_MODE = stringPreferencesKey("ai_engine_mode")
        val WEBHOOK_URL = stringPreferencesKey("webhook_url")
        val SESSION_ID = stringPreferencesKey("session_id")
        val LAST_PROACTIVE_TS = longPreferencesKey("last_proactive_ts")
    }

    val settingsFlow: Flow<CompanionSettings> = dataStore.data.map { prefs ->
        val modeName = prefs[Keys.AI_ENGINE_MODE] ?: AiEngineMode.N8N_WEBHOOK.name
        val mode = AiEngineMode.entries.firstOrNull { it.name == modeName } ?: AiEngineMode.N8N_WEBHOOK
        CompanionSettings(
            voiceRepliesEnabled = prefs[Keys.VOICE_REPLIES] ?: true,
            proactiveEnabled = prefs[Keys.PROACTIVE_ENABLED] ?: true,
            autoListenAfterQuestion = prefs[Keys.AUTO_LISTEN_AFTER_QUESTION] ?: true,
            idleMinutes = (prefs[Keys.IDLE_MINUTES] ?: 2).coerceIn(1, 1440),
            aiEngineMode = mode,
            webhookUrl = prefs[Keys.WEBHOOK_URL]?.takeIf { it.isNotBlank() }
                ?: CompanionSettings.DEFAULT_NIVA_WEBHOOK_URL,
            sessionId = prefs[Keys.SESSION_ID]?.takeIf { it.isNotBlank() } ?: "",
            lastProactiveTimestamp = prefs[Keys.LAST_PROACTIVE_TS] ?: 0L
        )
    }

    suspend fun ensureSessionId(): String {
        var resolved = ""
        dataStore.edit { prefs ->
            val existing = prefs[Keys.SESSION_ID]
            if (existing.isNullOrBlank()) {
                resolved = "niva-${UUID.randomUUID().toString().take(12)}"
                prefs[Keys.SESSION_ID] = resolved
            } else {
                resolved = existing
            }
        }
        return resolved
    }

    suspend fun setVoiceRepliesEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.VOICE_REPLIES] = enabled }
    }

    suspend fun setProactiveEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.PROACTIVE_ENABLED] = enabled }
    }

    suspend fun setAutoListenAfterQuestion(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_LISTEN_AFTER_QUESTION] = enabled }
    }

    suspend fun setIdleMinutes(minutes: Int) {
        dataStore.edit { it[Keys.IDLE_MINUTES] = minutes.coerceIn(1, 1440) }
    }

    suspend fun setAiEngineMode(mode: AiEngineMode) {
        dataStore.edit { it[Keys.AI_ENGINE_MODE] = mode.name }
    }

    suspend fun setWebhookUrl(url: String) {
        val cleaned = url.trim().ifEmpty { CompanionSettings.DEFAULT_NIVA_WEBHOOK_URL }
        dataStore.edit { it[Keys.WEBHOOK_URL] = cleaned }
    }

    suspend fun setLastProactiveTimestamp(timestampMs: Long) {
        dataStore.edit { it[Keys.LAST_PROACTIVE_TS] = timestampMs }
    }
}
