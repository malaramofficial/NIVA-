package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AiEngineMode
import com.example.data.model.CompanionSettings
import com.example.data.model.CreatorGoal
import com.example.data.model.KokoroVoicePreset
import com.example.data.model.VoiceEngineMode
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
        val VOICE_ENGINE_MODE = stringPreferencesKey("voice_engine_mode")
        val KOKORO_VOICE_ID = stringPreferencesKey("kokoro_voice_id")
        val KOKORO_SERVER_URL = stringPreferencesKey("kokoro_server_url")
        val KOKORO_SPEECH_SPEED = floatPreferencesKey("kokoro_speech_speed")
        val MORNING_BRIEF_ENABLED = booleanPreferencesKey("morning_brief_enabled")
        val MORNING_BRIEF_HOUR = intPreferencesKey("morning_brief_hour")
        val MORNING_BRIEF_MINUTE = intPreferencesKey("morning_brief_minute")
        val CREATOR_TARGET_VIDEOS = intPreferencesKey("creator_target_videos")
        val CREATOR_DONE_VIDEOS = intPreferencesKey("creator_done_videos")
        val CREATOR_NICHE = stringPreferencesKey("creator_niche")
        val CREATOR_FOCUS = stringPreferencesKey("creator_focus")
    }

    val settingsFlow: Flow<CompanionSettings> = dataStore.data.map { prefs ->
        val modeName = prefs[Keys.AI_ENGINE_MODE] ?: AiEngineMode.N8N_WEBHOOK.name
        val mode = AiEngineMode.entries.firstOrNull { it.name == modeName } ?: AiEngineMode.N8N_WEBHOOK
        val voiceModeName = prefs[Keys.VOICE_ENGINE_MODE] ?: VoiceEngineMode.KOKORO_ON_DEVICE.name
        val voiceMode = VoiceEngineMode.entries.firstOrNull { it.name == voiceModeName }
            ?: VoiceEngineMode.KOKORO_ON_DEVICE
        val voiceId = prefs[Keys.KOKORO_VOICE_ID]
            ?.takeIf { id -> KokoroVoicePreset.entries.any { it.id == id } }
            ?: KokoroVoicePreset.HF_ALPHA.id
        CompanionSettings(
            voiceRepliesEnabled = prefs[Keys.VOICE_REPLIES] ?: true,
            proactiveEnabled = prefs[Keys.PROACTIVE_ENABLED] ?: true,
            autoListenAfterQuestion = prefs[Keys.AUTO_LISTEN_AFTER_QUESTION] ?: true,
            idleMinutes = (prefs[Keys.IDLE_MINUTES] ?: 2).coerceIn(1, 1440),
            aiEngineMode = mode,
            webhookUrl = prefs[Keys.WEBHOOK_URL]?.takeIf { it.isNotBlank() }
                ?: CompanionSettings.DEFAULT_NIVA_WEBHOOK_URL,
            sessionId = prefs[Keys.SESSION_ID]?.takeIf { it.isNotBlank() } ?: "",
            lastProactiveTimestamp = prefs[Keys.LAST_PROACTIVE_TS] ?: 0L,
            voiceEngineMode = voiceMode,
            kokoroVoiceId = voiceId,
            kokoroServerUrl = prefs[Keys.KOKORO_SERVER_URL]?.trim().orEmpty(),
            kokoroSpeechSpeed = (prefs[Keys.KOKORO_SPEECH_SPEED] ?: 1.0f).coerceIn(0.75f, 1.35f),
            morningBriefEnabled = prefs[Keys.MORNING_BRIEF_ENABLED] ?: false,
            morningBriefHour = (prefs[Keys.MORNING_BRIEF_HOUR] ?: 9).coerceIn(0, 23),
            morningBriefMinute = (prefs[Keys.MORNING_BRIEF_MINUTE] ?: 0).coerceIn(0, 59),
            creatorGoal = CreatorGoal(
                targetVideosPerWeek = (prefs[Keys.CREATOR_TARGET_VIDEOS] ?: 3).coerceIn(1, 30),
                videosDoneThisWeek = (prefs[Keys.CREATOR_DONE_VIDEOS] ?: 0).coerceIn(0, 60),
                channelNiche = prefs[Keys.CREATOR_NICHE]?.trim().orEmpty(),
                monetizationFocus = prefs[Keys.CREATOR_FOCUS]?.trim().orEmpty()
            )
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
        val cleaned = url.trim()
        val resolved = if (cleaned.isEmpty()) {
            CompanionSettings.DEFAULT_NIVA_WEBHOOK_URL
        } else {
            require(isValidHttpUrl(cleaned)) { "कृपया मान्य http:// या https:// URL दर्ज करें" }
            cleaned
        }
        dataStore.edit { it[Keys.WEBHOOK_URL] = resolved }
    }

    suspend fun setLastProactiveTimestamp(timestampMs: Long) {
        dataStore.edit { it[Keys.LAST_PROACTIVE_TS] = timestampMs }
    }

    suspend fun setVoiceEngineMode(mode: VoiceEngineMode) {
        dataStore.edit { it[Keys.VOICE_ENGINE_MODE] = mode.name }
    }

    suspend fun setKokoroVoiceId(voiceId: String) {
        dataStore.edit { it[Keys.KOKORO_VOICE_ID] = voiceId }
    }

    suspend fun setKokoroServerUrl(url: String) {
        val cleaned = url.trim()
        if (cleaned.isNotEmpty()) {
            require(isValidHttpUrl(cleaned)) { "कृपया मान्य http:// या https:// Kokoro URL दर्ज करें" }
        }
        dataStore.edit { it[Keys.KOKORO_SERVER_URL] = cleaned }
    }

    suspend fun setKokoroSpeechSpeed(speed: Float) {
        dataStore.edit { it[Keys.KOKORO_SPEECH_SPEED] = speed.coerceIn(0.75f, 1.35f) }
    }

    suspend fun setMorningBriefSchedule(enabled: Boolean, hour: Int, minute: Int) {
        dataStore.edit {
            it[Keys.MORNING_BRIEF_ENABLED] = enabled
            it[Keys.MORNING_BRIEF_HOUR] = hour.coerceIn(0, 23)
            it[Keys.MORNING_BRIEF_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setCreatorGoal(goal: CreatorGoal) {
        dataStore.edit {
            it[Keys.CREATOR_TARGET_VIDEOS] = goal.targetVideosPerWeek.coerceIn(1, 30)
            it[Keys.CREATOR_DONE_VIDEOS] = goal.videosDoneThisWeek.coerceIn(0, 60)
            it[Keys.CREATOR_NICHE] = goal.channelNiche.trim().take(80)
            it[Keys.CREATOR_FOCUS] = goal.monetizationFocus.trim().take(120)
        }
    }

    companion object {
        fun isValidHttpUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return false
            return trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true)
        }
    }
}
