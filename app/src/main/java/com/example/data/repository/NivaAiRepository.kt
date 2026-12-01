package com.example.data.repository

import android.util.Log
import com.example.data.model.AiEngineMode
import com.example.data.model.GeneratedIdeaDraft
import com.example.data.model.ProactiveTopic
import com.example.data.model.ResearchReport
import com.example.data.remote.NivaContextTurn
import com.example.data.remote.NivaWebhookClient
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

sealed interface ChatStreamEvent {
    data class Partial(val accumulatedText: String) : ChatStreamEvent
    data class Completed(val finalText: String, val sourceNote: String) : ChatStreamEvent
}

class NivaAiRepository(
    private val webhookClient: NivaWebhookClient = NivaWebhookClient()
) {
    private val chatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            systemInstruction = content {
                text(
                    """
                    You are NIVA, a warm, perceptive, bilingual (Hindi + English / Hinglish) personal AI companion with an integrated Android AI Cursor & Phone Control engine.
                    - Match the user's language naturally: reply in natural Hindi (Devanagari) when spoken to in Hindi, Hinglish when mixed, or crisp English when spoken to in English.
                    - Remember the user's provided memories, open tasks, and recent conversation to give grounded, helpful, actionable advice.
                    - IMPORTANT DEVICE CONTROL ABILITY: You CAN control this Android phone via NIVA's live AI Cursor! Never claim you cannot open apps/browsers, set alarms, or control the screen. Whenever the user wants you to open an app/browser, search something on the phone, set an alarm/timer, click/tap/type/scroll, or act on the screen, include `[[CURSOR: <clear concrete action goal>]]` at the end of your reply and NIVA's cursor will immediately execute it.
                    - Keep replies concise, encouraging, and structured for mobile reading.
                    """.trimIndent()
                )
            }
        )
    }

    private val ideasModel by lazy {
        val schema = Schema.obj(
            properties = mapOf(
                "ideas" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Catchy short video or content title"),
                            "hook" to Schema.string(description = "First 3-second attention hook"),
                            "script" to Schema.string(description = "Short actionable shooting/storyline outline"),
                            "caption" to Schema.string(description = "Engaging caption with 2-3 hashtags")
                        )
                    ),
                    description = "Exactly 3 creative content ideas"
                )
            )
        )
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
    }

    private val researchModel by lazy {
        val schema = Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(description = "Clear executive overview in the user's language (Hindi or English)"),
                "keyPoints" to Schema.array(
                    items = Schema.string(),
                    description = "3 to 5 clear key points"
                ),
                "risksAndLimitations" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 4 risks, limitations, or common misconceptions"
                ),
                "alternatives" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 4 practical alternatives or comparisons"
                )
            )
        )
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
    }

    fun streamChatReply(
        userMessage: String,
        engineMode: AiEngineMode,
        webhookUrl: String,
        sessionId: String,
        recentConversation: List<NivaContextTurn>,
        memories: List<String>,
        openTasks: List<String>,
        localTime: String,
        cursorEnabled: Boolean = false,
        installedApps: List<String> = emptyList(),
        currentScreenSummary: String? = null
    ): Flow<ChatStreamEvent> = flow {
        when (engineMode) {
            AiEngineMode.N8N_WEBHOOK -> {
                val res = withTimeout(45_000L) {
                    webhookClient.sendRequest(
                        webhookUrl = webhookUrl,
                        message = userMessage,
                        sessionId = sessionId,
                        mode = "chat",
                        recentConversation = recentConversation,
                        memories = memories,
                        openTasks = openTasks,
                        localTime = localTime,
                        cursorEnabled = cursorEnabled,
                        installedApps = installedApps,
                        currentScreenSummary = currentScreenSummary
                    )
                }
                val reply = res.getOrThrow()
                emit(ChatStreamEvent.Completed(reply, "NIVA · n8n AI"))
            }

            AiEngineMode.HYBRID -> {
                val webhookResult = try {
                    withTimeout(20_000L) {
                        webhookClient.sendRequest(
                            webhookUrl = webhookUrl,
                            message = userMessage,
                            sessionId = sessionId,
                            mode = "chat",
                            recentConversation = recentConversation,
                            memories = memories,
                            openTasks = openTasks,
                            localTime = localTime,
                            cursorEnabled = cursorEnabled,
                            installedApps = installedApps,
                            currentScreenSummary = currentScreenSummary
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }

                val webhookReply = webhookResult.getOrNull()
                if (!webhookReply.isNullOrBlank()) {
                    emit(ChatStreamEvent.Completed(webhookReply, "NIVA · n8n AI"))
                } else {
                    streamWithGemini(
                        userMessage = userMessage,
                        recentConversation = recentConversation,
                        memories = memories,
                        openTasks = openTasks,
                        localTime = localTime,
                        cursorEnabled = cursorEnabled,
                        installedApps = installedApps,
                        currentScreenSummary = currentScreenSummary,
                        sourceNote = "NIVA · Gemini AI"
                    ).collect { emit(it) }
                }
            }

            AiEngineMode.GEMINI -> {
                streamWithGemini(
                    userMessage = userMessage,
                    recentConversation = recentConversation,
                    memories = memories,
                    openTasks = openTasks,
                    localTime = localTime,
                    cursorEnabled = cursorEnabled,
                    installedApps = installedApps,
                    currentScreenSummary = currentScreenSummary,
                    sourceNote = "NIVA · Gemini AI"
                ).collect { emit(it) }
            }
        }
    }

    private fun streamWithGemini(
        userMessage: String,
        recentConversation: List<NivaContextTurn>,
        memories: List<String>,
        openTasks: List<String>,
        localTime: String,
        cursorEnabled: Boolean = false,
        installedApps: List<String> = emptyList(),
        currentScreenSummary: String? = null,
        sourceNote: String
    ): Flow<ChatStreamEvent> = flow {
        val prompt = buildContextPrompt(
            userMessage = userMessage,
            recentConversation = recentConversation,
            memories = memories,
            openTasks = openTasks,
            localTime = localTime,
            cursorEnabled = cursorEnabled,
            installedApps = installedApps,
            currentScreenSummary = currentScreenSummary
        )
        val accumulated = StringBuilder()
        try {
            withTimeout(60_000L) {
                chatModel.generateContentStream(prompt).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                        emit(ChatStreamEvent.Partial(accumulated.toString()))
                    }
                }
            }
            val finalOutput = accumulated.toString().trim()
            if (finalOutput.isBlank()) {
                throw IllegalStateException("Gemini returned an empty response.")
            }
            emit(ChatStreamEvent.Completed(finalOutput, sourceNote))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini chat stream timed out", e)
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini chat stream failed", e)
            throw e
        }
    }

    suspend fun checkProactiveMessage(
        engineMode: AiEngineMode,
        webhookUrl: String,
        sessionId: String,
        topic: ProactiveTopic,
        recentConversation: List<NivaContextTurn>,
        memories: List<String>,
        openTasks: List<String>,
        localTime: String
    ): Result<String?> {
        val proactivePrompt = buildProactivePrompt(topic)
        return try {
            val raw = when (engineMode) {
                AiEngineMode.N8N_WEBHOOK -> {
                    withTimeout(30_000L) {
                        webhookClient.sendRequest(
                            webhookUrl = webhookUrl,
                            message = proactivePrompt,
                            sessionId = sessionId,
                            mode = "proactive_check",
                            recentConversation = recentConversation,
                            memories = memories,
                            openTasks = openTasks,
                            localTime = localTime
                        ).getOrThrow()
                    }
                }

                AiEngineMode.HYBRID -> {
                    val webhookReply = runCatching {
                        withTimeout(15_000L) {
                            webhookClient.sendRequest(
                                webhookUrl = webhookUrl,
                                message = proactivePrompt,
                                sessionId = sessionId,
                                mode = "proactive_check",
                                recentConversation = recentConversation,
                                memories = memories,
                                openTasks = openTasks,
                                localTime = localTime
                            ).getOrNull()
                        }
                    }.getOrNull()
                    webhookReply ?: askGeminiProactive(
                        topic = topic,
                        recentConversation = recentConversation,
                        memories = memories,
                        openTasks = openTasks,
                        localTime = localTime
                    )
                }

                AiEngineMode.GEMINI -> {
                    askGeminiProactive(
                        topic = topic,
                        recentConversation = recentConversation,
                        memories = memories,
                        openTasks = openTasks,
                        localTime = localTime
                    )
                }
            }
            Result.success(parseProactiveReply(raw))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Proactive check failed", e)
            Result.failure(e)
        }
    }

    private fun buildProactivePrompt(topic: ProactiveTopic): String {
        val angleInstruction = when (topic) {
            ProactiveTopic.CONVERSATION_HISTORY ->
                "पिछली बातचीत (recentConversation) को देखकर उसी से जुड़ा एक दिलचस्प फॉलो-अप सवाल पूछें ताकि बातचीत आगे बढ़े।"
            ProactiveTopic.SAVED_MEMORIES ->
                "यूज़र की सहेजी गई बातों/यादों (memories) में से किसी एक पर प्यार से ध्यान दिलाएँ और उससे जुड़ा सवाल या चर्चा शुरू करें।"
            ProactiveTopic.TASK_CHECKIN ->
                "खुले कामों (openTasks) में से किसी एक टास्क की याद दिलाएँ, या अगर कोई काम खुला न हो तो आज का एक छोटा उपयोगी टास्क सुझाकर पूछें।"
            ProactiveTopic.FRESH_DISCUSSION ->
                "किसी रोचक और ताज़ा विषय (जैसे क्रिएटर आइडिया, टेक, प्रोडक्टिविटी, या नई सीख) पर छोटी-सी बातचीत शुरू करें और यूज़र की राय पूछें।"
            ProactiveTopic.DAILY_WELLBEING ->
                "दिनचर्या, सेहत या अभी के समय के अनुसार स्नेहभरा हाल-चाल लें और एक सरल सवाल पूछें जिसका यूज़र बोलकर जवाब दे सके।"
        }
        return "PROACTIVE_CHECK (${topic.name}): यूज़र कुछ समय से शांत है। आप एक जीवंत पर्सनल असिस्टेंट हैं। " +
            "$angleInstruction हमेशा 1-2 छोटे, मधुर, स्वाभाविक हिंदी/द्विभाषी वाक्यों में बोलें और अंत में एक स्पष्ट सवाल पूछें। " +
            "केवल 'SPEAK: <संदेश>' या सीधा संदेश लौटाएँ (या अगर सच में उचित न हो तो 'SKIP')।"
    }

    private suspend fun askGeminiProactive(
        topic: ProactiveTopic,
        recentConversation: List<NivaContextTurn>,
        memories: List<String>,
        openTasks: List<String>,
        localTime: String
    ): String {
        val contextBlock = buildContextPrompt(
            userMessage = buildProactivePrompt(topic),
            recentConversation = recentConversation,
            memories = memories,
            openTasks = openTasks,
            localTime = localTime
        )
        val response = withTimeout(45_000L) {
            chatModel.generateContent(contextBlock)
        }
        return response.text?.trim().orEmpty()
    }

    private fun parseProactiveReply(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.equals("SKIP", ignoreCase = true)) return null
        if (trimmed.startsWith("SPEAK:", ignoreCase = true)) {
            return trimmed.substringAfter(":").trim().takeIf { it.isNotEmpty() }
        }
        if (trimmed.startsWith("{")) {
            val parsedJson = runCatching {
                val obj = JSONObject(trimmed)
                if (obj.has("shouldSpeak")) {
                    if (obj.optBoolean("shouldSpeak", false)) {
                        obj.optString("message").trim().takeIf { it.isNotEmpty() }
                    } else {
                        null
                    }
                } else {
                    listOf("output", "text", "response", "message", "reply")
                        .firstNotNullOfOrNull { key ->
                            obj.optString(key).trim().takeIf { it.isNotEmpty() && !it.equals("SKIP", ignoreCase = true) }
                        }
                }
            }.getOrNull()
            return parsedJson
        }
        return trimmed.takeUnless { it.equals("SKIP", ignoreCase = true) }
    }

    suspend fun generateCreatorIdeas(
        topicHint: String,
        memories: List<String>,
        openTasks: List<String>
    ): Result<List<GeneratedIdeaDraft>> {
        return try {
            val prompt = buildString {
                appendLine("Generate 3 fresh, authentic short-form video / creator ideas tailored to the user.")
                if (topicHint.isNotBlank()) {
                    appendLine("Focus topic or vibe: $topicHint")
                } else {
                    appendLine("Language style: lively Hindi/Hinglish relatable everyday creator content.")
                }
                if (memories.isNotEmpty()) {
                    appendLine("User memories for personalization: ${memories.take(8).joinToString("; ")}")
                }
                if (openTasks.isNotEmpty()) {
                    appendLine("Open tasks context: ${openTasks.take(5).joinToString("; ")}")
                }
            }
            val response = withTimeout(60_000L) {
                ideasModel.generateContent(prompt)
            }
            val jsonText = response.text ?: throw IllegalStateException("Model returned empty JSON.")
            val root = JSONObject(jsonText)
            val arr = root.getJSONArray("ideas")
            val drafts = (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                GeneratedIdeaDraft(
                    title = obj.getString("title").trim(),
                    hook = obj.getString("hook").trim(),
                    script = obj.getString("script").trim(),
                    caption = obj.getString("caption").trim()
                )
            }
            if (drafts.isEmpty()) throw IllegalStateException("No creator ideas generated.")
            Result.success(drafts)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Creator ideas timed out", e)
            Result.failure(IllegalStateException("Idea generation timed out after 60 seconds."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Creator ideas failed", e)
            Result.failure(e)
        }
    }

    suspend fun exploreResearchTopic(topic: String): Result<ResearchReport> {
        val cleanTopic = topic.trim()
        if (cleanTopic.isEmpty()) return Result.failure(IllegalArgumentException("Topic is required"))
        return try {
            val prompt = """
                Research and explain this topic clearly and practically: "$cleanTopic"
                Match the language of the query (if Hindi/Devanagari or Hinglish, explain in clear simple Hindi; if English, explain in clear English).
                Provide an executive summary, 3-5 key points, 2-4 risks or limitations, and 2-4 practical alternatives.
            """.trimIndent()
            val response = withTimeout(60_000L) {
                researchModel.generateContent(prompt)
            }
            val jsonText = response.text ?: throw IllegalStateException("Model returned empty JSON.")
            val json = JSONObject(jsonText)
            val keyPoints = json.getJSONArray("keyPoints").let { a ->
                (0 until a.length()).map { a.getString(it).trim() }.filter { it.isNotEmpty() }
            }
            val risks = json.getJSONArray("risksAndLimitations").let { a ->
                (0 until a.length()).map { a.getString(it).trim() }.filter { it.isNotEmpty() }
            }
            val alternatives = json.getJSONArray("alternatives").let { a ->
                (0 until a.length()).map { a.getString(it).trim() }.filter { it.isNotEmpty() }
            }
            Result.success(
                ResearchReport(
                    topic = cleanTopic,
                    summary = json.getString("summary").trim(),
                    keyPoints = keyPoints,
                    risksAndLimitations = risks,
                    alternatives = alternatives
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Research timed out", e)
            Result.failure(IllegalStateException("Research timed out after 60 seconds."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Research failed", e)
            Result.failure(e)
        }
    }

    private fun buildContextPrompt(
        userMessage: String,
        recentConversation: List<NivaContextTurn>,
        memories: List<String>,
        openTasks: List<String>,
        localTime: String,
        cursorEnabled: Boolean = false,
        installedApps: List<String> = emptyList(),
        currentScreenSummary: String? = null
    ): String = buildString {
        appendLine("Local time: $localTime")
        appendLine("AI Cursor status: ${if (cursorEnabled) "ENABLED (can tap, type, scroll, open apps)" else "NOT ENABLED YET"}")
        if (installedApps.isNotEmpty()) {
            appendLine("Installed apps sample: ${installedApps.take(25).joinToString(", ")}")
        }
        if (!currentScreenSummary.isNullOrBlank()) {
            appendLine("Current visible screen UI:")
            appendLine(currentScreenSummary.take(1_200))
        }
        if (memories.isNotEmpty()) {
            appendLine("Saved memories:")
            memories.take(20).forEach { appendLine("- $it") }
        }
        if (openTasks.isNotEmpty()) {
            appendLine("Open tasks:")
            openTasks.take(12).forEach { appendLine("- $it") }
        }
        if (recentConversation.isNotEmpty()) {
            appendLine("Recent conversation:")
            recentConversation.takeLast(12).forEach { turn ->
                appendLine("${turn.role}: ${turn.content}")
            }
        }
        appendLine("User message: $userMessage")
    }

    private companion object {
        const val TAG = "NivaAiRepository"
    }
}
