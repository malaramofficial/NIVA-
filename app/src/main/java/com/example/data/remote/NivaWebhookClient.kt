package com.example.data.remote

import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.cancellation.CancellationException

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
    ): Result<String> {
        return try {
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

            val request = Request.Builder()
                .url(webhookUrl)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
                .build()

            suspendCancellableCoroutine { continuation ->
                val call = client.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : okhttp3.Callback {
                    override fun onFailure(call: okhttp3.Call, e: IOException) {
                        if (continuation.isActive) {
                            continuation.resume(Result.failure(e))
                        }
                    }

                    override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                        val result = try {
                            response.use {
                                val body = it.body?.string().orEmpty()
                                if (!it.isSuccessful) {
                                    Result.failure(IllegalStateException("Webhook HTTP ${it.code}"))
                                } else {
                                    val extracted = extractReply(body)
                                    if (extracted.isBlank()) {
                                        Result.failure(IllegalStateException("Webhook returned an empty response"))
                                    } else {
                                        Result.success(extracted)
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                        if (continuation.isActive) {
                            continuation.resume(result)
                        }
                    }
                })
            }
        } catch (e: CancellationException) {
            throw e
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
        // A negative shouldSpeak decision must win over any accompanying output/message field.
        if (obj.has("shouldSpeak") && !obj.optBoolean("shouldSpeak", false)) {
            return "SKIP"
        }
        if (obj.optBoolean("shouldSpeak", false)) {
            val proactiveMessage = obj.optString("message").trim()
            if (proactiveMessage.isNotBlank()) return "SPEAK: $proactiveMessage"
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
        return ""
    }

    private companion object {
        const val TAG = "NivaWebhookClient"
    }
}
