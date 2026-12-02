package com.example.data.remote

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class NivaContextTurn(
    val role: String,
    val content: String
)

class NivaWebhookClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun sendRequest(
        webhookUrl: String,
        message: String,
        sessionId: String,
        mode: String,
        recentConversation: List<NivaContextTurn>,
        memories: List<String>,
        openTasks: List<String>,
        localTime: String,
        cursorEnabled: Boolean = false,
        installedApps: List<String> = emptyList(),
        currentScreenSummary: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val fullPayload = buildPayload(
                message = message,
                sessionId = sessionId,
                mode = mode,
                recentConversation = recentConversation,
                memories = memories,
                openTasks = openTasks,
                localTime = localTime,
                includeCursorMeta = true,
                cursorEnabled = cursorEnabled,
                installedApps = installedApps,
                currentScreenSummary = currentScreenSummary
            )

            var result = executePost(webhookUrl, fullPayload)
            if (result.shouldRetryWithCompactPayload) {
                kotlinx.coroutines.delay(550L)
                val compactPayload = buildPayload(
                    message = message,
                    sessionId = sessionId,
                    mode = mode,
                    recentConversation = recentConversation.takeLast(6),
                    memories = memories.take(10),
                    openTasks = openTasks.take(8),
                    localTime = localTime,
                    includeCursorMeta = false,
                    cursorEnabled = cursorEnabled,
                    installedApps = emptyList(),
                    currentScreenSummary = null
                )
                result = executePost(webhookUrl, compactPayload)
            }

            if (result.errorMessage != null) {
                Result.failure(IllegalStateException(result.errorMessage))
            } else if (result.reply.isBlank()) {
                Result.failure(IllegalStateException("Webhook returned an empty response"))
            } else {
                Result.success(result.reply)
            }
        } catch (e: Exception) {
            Log.w(TAG, "n8n webhook call failed: ${e.localizedMessage}")
            Result.failure(e)
        }
    }

    private data class WebhookAttemptResult(
        val reply: String = "",
        val errorMessage: String? = null,
        val shouldRetryWithCompactPayload: Boolean = false
    )

    private fun buildPayload(
        message: String,
        sessionId: String,
        mode: String,
        recentConversation: List<NivaContextTurn>,
        memories: List<String>,
        openTasks: List<String>,
        localTime: String,
        includeCursorMeta: Boolean,
        cursorEnabled: Boolean,
        installedApps: List<String>,
        currentScreenSummary: String?
    ): JSONObject = JSONObject().apply {
        put("message", message)
        put("sessionId", sessionId)
        put("mode", mode)
        put(
            "recentConversation",
            JSONArray().apply {
                recentConversation.forEach { turn ->
                    put(JSONObject().apply {
                        put("role", turn.role)
                        put("content", turn.content)
                    })
                }
            }
        )
        put("memories", JSONArray(memories))
        put("openTasks", JSONArray(openTasks))
        put("localTime", localTime)
        if (includeCursorMeta) {
            put(
                "cursorCapabilities",
                JSONObject().apply {
                    put("supported", true)
                    put("accessibilityEnabled", cursorEnabled)
                    put("tagFormat", "[[CURSOR: <goal>]]")
                    if (installedApps.isNotEmpty()) {
                        put("installedApps", JSONArray(installedApps.take(25)))
                    }
                    if (!currentScreenSummary.isNullOrBlank()) {
                        put("currentScreen", currentScreenSummary.take(1_500))
                    }
                }
            )
        }
    }

    private fun executePost(webhookUrl: String, payload: JSONObject): WebhookAttemptResult {
        val request = Request.Builder()
            .url(webhookUrl)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching {
                    val obj = JSONObject(body)
                    obj.optString("message").ifBlank { obj.optString("error") }
                }.getOrNull()?.trim().orEmpty()
                val errText = if (detail.isNotEmpty()) {
                    "Webhook HTTP ${response.code}: ${detail.take(140)}"
                } else {
                    "Webhook HTTP ${response.code}"
                }
                val retryable = response.code in 500..599
                return WebhookAttemptResult(
                    errorMessage = errText,
                    shouldRetryWithCompactPayload = retryable
                )
            }
            val extracted = extractReply(body)
            return WebhookAttemptResult(reply = extracted)
        }
    }

    private fun extractReply(rawBody: String): String {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("SPEAK:") || trimmed == "SKIP") return trimmed

        return try {
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                val first = arr.opt(0)
                when (first) {
                    is JSONObject -> extractFromJsonObject(first)
                    is String -> first.trim()
                    else -> trimmed
                }
            } else if (trimmed.startsWith("{")) {
                extractFromJsonObject(JSONObject(trimmed))
            } else {
                trimmed
            }
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun extractFromJsonObject(obj: JSONObject): String {
        if (obj.has("action") || obj.has("actionType")) {
            return obj.toString()
        }
        val cursorGoal = listOf("cursorAction", "cursor_action", "deviceGoal")
            .firstNotNullOfOrNull { key ->
                obj.optString(key).trim().takeIf { it.isNotEmpty() }
            }
        val keys = listOf("output", "text", "response", "message", "reply")
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.opt(key)
            when (value) {
                is String -> if (value.isNotBlank()) {
                    val base = value.trim()
                    return if (cursorGoal != null && !base.contains("[[CURSOR:", ignoreCase = true)) {
                        "$base\n[[CURSOR: $cursorGoal]]"
                    } else {
                        base
                    }
                }
                is JSONArray -> {
                    val first = value.optJSONObject(0)
                    val nested = first?.optString("text").orEmpty()
                    if (nested.isNotBlank()) {
                        val base = nested.trim()
                        return if (cursorGoal != null && !base.contains("[[CURSOR:", ignoreCase = true)) {
                            "$base\n[[CURSOR: $cursorGoal]]"
                        } else {
                            base
                        }
                    }
                }
                is JSONObject -> {
                    if (value.optBoolean("shouldSpeak", false)) {
                        val msg = value.optString("message").trim()
                        if (msg.isNotBlank()) return "SPEAK: $msg"
                    }
                }
            }
        }
        if (cursorGoal != null) {
            return "[[CURSOR: $cursorGoal]]"
        }
        if (obj.has("shouldSpeak")) {
            return if (obj.optBoolean("shouldSpeak", false)) {
                val msg = obj.optString("message").trim()
                if (msg.isNotBlank()) "SPEAK: $msg" else "SKIP"
            } else {
                "SKIP"
            }
        }
        return ""
    }

    private companion object {
        const val TAG = "NivaWebhookClient"
    }
}
