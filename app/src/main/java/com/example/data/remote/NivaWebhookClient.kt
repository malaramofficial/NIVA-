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
        localTime: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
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
            }

            val request = Request.Builder()
                .url(webhookUrl)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Webhook HTTP ${response.code}")
                    )
                }
                val extracted = extractReply(body)
                if (extracted.isBlank()) {
                    Result.failure(IllegalStateException("Webhook returned an empty response"))
                } else {
                    Result.success(extracted)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "n8n webhook call failed", e)
            Result.failure(e)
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
        val keys = listOf("output", "text", "response", "message", "reply")
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.opt(key)
            when (value) {
                is String -> if (value.isNotBlank()) return value.trim()
                is JSONArray -> {
                    val first = value.optJSONObject(0)
                    val nested = first?.optString("text").orEmpty()
                    if (nested.isNotBlank()) return nested.trim()
                }
                is JSONObject -> {
                    if (value.optBoolean("shouldSpeak", false)) {
                        val msg = value.optString("message").trim()
                        if (msg.isNotBlank()) return "SPEAK: $msg"
                    }
                }
            }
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
