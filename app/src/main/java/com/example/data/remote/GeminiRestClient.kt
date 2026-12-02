package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Lightweight direct Gemini REST API client (zero Firebase dependency).
 * Uses `BuildConfig.GEMINI_API_KEY` provisioned via the Secrets panel in AI Studio.
 */
class GeminiRestClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun resolvedApiKey(): String =
        BuildConfig.GEMINI_API_KEY.trim()
            .takeIf { it.isNotEmpty() && it != PLACEHOLDER_KEY }
            .orEmpty()

    val isConfigured: Boolean
        get() = resolvedApiKey().isNotEmpty()

    suspend fun generateText(
        prompt: String,
        systemInstruction: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = resolvedApiKey()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Gemini Direct API key सेट नहीं है। कृपया AI Studio Secrets में GEMINI_API_KEY जोड़ें या n8n Webhook मोड उपयोग करें।")
            )
        }
        try {
            val payload = buildRequestPayload(
                prompt = prompt,
                systemInstruction = systemInstruction,
                jsonMode = false,
                responseSchema = null
            )
            val raw = executeGenerateContent(apiKey, payload)
            val text = extractTextFromResponse(raw)
            if (text.isBlank()) {
                Result.failure(IllegalStateException("Gemini ने खाली जवाब भेजा।"))
            } else {
                Result.success(text)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Gemini REST text request failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateJson(
        prompt: String,
        responseSchema: JSONObject? = null,
        systemInstruction: String? = null
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        val apiKey = resolvedApiKey()
        if (apiKey.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Gemini Direct API key सेट नहीं है।")
            )
        }
        try {
            val payload = buildRequestPayload(
                prompt = prompt,
                systemInstruction = systemInstruction,
                jsonMode = true,
                responseSchema = responseSchema
            )
            val raw = executeGenerateContent(apiKey, payload)
            val text = extractTextFromResponse(raw)
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            if (text.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Gemini ने खाली JSON भेजा।"))
            }
            Result.success(JSONObject(text))
        } catch (e: Exception) {
            Log.e(TAG, "Gemini REST JSON request failed", e)
            Result.failure(e)
        }
    }

    private fun buildRequestPayload(
        prompt: String,
        systemInstruction: String?,
        jsonMode: Boolean,
        responseSchema: JSONObject?
    ): JSONObject = JSONObject().apply {
        if (!systemInstruction.isNullOrBlank()) {
            put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction))
                )
            )
        }
        put(
            "contents",
            JSONArray().put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            )
        )
        if (jsonMode) {
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseMimeType", "application/json")
                    if (responseSchema != null) {
                        put("responseSchema", responseSchema)
                    }
                }
            )
        }
    }

    private fun executeGenerateContent(apiKey: String, payload: JSONObject): String {
        var lastError: IllegalStateException? = null
        for (modelId in MODEL_CANDIDATES) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$apiKey"
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    return body
                }
                val errMsg = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Gemini HTTP ${response.code}"
                val shouldTryNextModel = response.code in listOf(400, 404, 410) &&
                    (errMsg.contains("model", ignoreCase = true) ||
                        errMsg.contains("not found", ignoreCase = true) ||
                        errMsg.contains("no longer available", ignoreCase = true))
                val err = IllegalStateException(errMsg)
                lastError = err
                if (!shouldTryNextModel) {
                    throw err
                }
            }
        }
        throw lastError ?: IllegalStateException("Gemini मॉडल उपलब्ध नहीं है।")
    }

    private fun extractTextFromResponse(rawBody: String): String {
        val root = JSONObject(rawBody)
        val candidates = root.optJSONArray("candidates") ?: return ""
        val firstCandidate = candidates.optJSONObject(0) ?: return ""
        val content = firstCandidate.optJSONObject("content") ?: return ""
        val parts = content.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val partText = parts.optJSONObject(i)?.optString("text").orEmpty()
            if (partText.isNotEmpty()) sb.append(partText)
        }
        return sb.toString().trim()
    }

    private companion object {
        const val TAG = "GeminiRestClient"
        const val MODEL_ID = "gemini-3.5-flash-lite"
        val MODEL_CANDIDATES = listOf(
            MODEL_ID,
            "gemini-3-flash-preview"
        )
        const val PLACEHOLDER_KEY = "GEMINI_API_KEY_DEFAULT_VALUE"
    }
}
