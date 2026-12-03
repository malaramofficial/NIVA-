package com.example.data.repository

import android.util.Log
import com.example.data.model.AiEngineMode
import com.example.data.model.GeneratedIdeaDraft
import com.example.data.model.MarketHeadline
import com.example.data.model.MeetingCallNote
import com.example.data.model.PreMarketBrief
import com.example.data.model.ProactiveTopic
import com.example.data.model.ResearchReport
import com.example.data.remote.GeminiRestClient
import com.example.data.remote.NivaContextTurn
import com.example.data.remote.NivaWebhookClient
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

sealed interface ChatStreamEvent {
    data class Partial(val accumulatedText: String) : ChatStreamEvent
    data class Completed(val finalText: String, val sourceNote: String) : ChatStreamEvent
}

class NivaAiRepository(
    private val webhookClient: NivaWebhookClient = NivaWebhookClient(),
    private val geminiClient: GeminiRestClient = GeminiRestClient()
) {
    private val chatSystemInstruction = """
        You are NIVA, a warm, perceptive, bilingual (Hindi + English / Hinglish) personal AI companion with an integrated Android AI Cursor & Phone Control engine.
        - Match the user's language naturally: reply in natural Hindi (Devanagari) when spoken to in Hindi, Hinglish when mixed, or crisp English when spoken to in English.
        - Remember the user's provided memories, open tasks, and recent conversation to give grounded, helpful, actionable advice.
        - IMPORTANT DEVICE CONTROL ABILITY: You CAN control this Android phone via NIVA's live AI Cursor! Never claim you cannot open apps/browsers, set alarms, or control the screen. Whenever the user wants you to open an app/browser, search something on the phone, set an alarm/timer, click/tap/type/scroll, or act on the screen, include `[[CURSOR: <clear concrete action goal>]]` at the end of your reply and NIVA's cursor will immediately execute it.
        - Keep replies concise, encouraging, and structured for mobile reading.
    """.trimIndent()

    private val ideasSchema by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().put(
                    "ideas",
                    JSONObject().apply {
                        put("type", "ARRAY")
                        put(
                            "items",
                            JSONObject().apply {
                                put("type", "OBJECT")
                                put(
                                    "properties",
                                    JSONObject().apply {
                                        put("title", JSONObject().put("type", "STRING"))
                                        put("hook", JSONObject().put("type", "STRING"))
                                        put("script", JSONObject().put("type", "STRING"))
                                        put("caption", JSONObject().put("type", "STRING"))
                                    }
                                )
                                put("required", JSONArray(listOf("title", "hook", "script", "caption")))
                            }
                        )
                    }
                )
            )
            put("required", JSONArray(listOf("ideas")))
        }
    }

    private val researchSchema by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("summary", JSONObject().put("type", "STRING"))
                    put(
                        "keyPoints",
                        JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING"))
                    )
                    put(
                        "risksAndLimitations",
                        JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING"))
                    )
                    put(
                        "alternatives",
                        JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING"))
                    )
                }
            )
            put("required", JSONArray(listOf("summary", "keyPoints", "risksAndLimitations", "alternatives")))
        }
    }

    private val meetingNoteSchema by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("title", JSONObject().put("type", "STRING"))
                    put("category", JSONObject().put("type", "STRING"))
                    put("summary", JSONObject().put("type", "STRING"))
                    put("budget", JSONObject().put("type", "STRING"))
                    put("deadline", JSONObject().put("type", "STRING"))
                    put("deliverables", JSONObject().put("type", "STRING"))
                    put(
                        "actionItems",
                        JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING"))
                    )
                }
            )
            put("required", JSONArray(listOf("title", "category", "summary", "budget", "deadline", "deliverables", "actionItems")))
        }
    }

    private val preMarketSchema by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("aiSummary", JSONObject().put("type", "STRING"))
                    put(
                        "themes",
                        JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING"))
                    )
                    put(
                        "watchpoints",
                        JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING"))
                    )
                }
            )
            put("required", JSONArray(listOf("aiSummary", "themes", "watchpoints")))
        }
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
                val res = runCatching {
                    withTimeout(45_000L) {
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
                }.fold(
                    onSuccess = { it },
                    onFailure = { err ->
                        if (err is CancellationException) throw err
                        Result.failure(err)
                    }
                )
                val reply = res.getOrNull()
                if (!reply.isNullOrBlank()) {
                    emit(ChatStreamEvent.Completed(reply, "NIVA · n8n AI"))
                } else if (geminiClient.isConfigured) {
                    Log.w(TAG, "n8n webhook unavailable (${res.exceptionOrNull()?.localizedMessage}), switching to Gemini fallback")
                    val geminiReply = callDirectGeminiChat(
                        userMessage = userMessage,
                        recentConversation = recentConversation,
                        memories = memories,
                        openTasks = openTasks,
                        localTime = localTime,
                        cursorEnabled = cursorEnabled,
                        installedApps = installedApps,
                        currentScreenSummary = currentScreenSummary
                    )
                    emit(ChatStreamEvent.Completed(geminiReply, "NIVA · Gemini Fallback"))
                } else {
                    res.getOrThrow()
                }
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
                    val geminiReply = callDirectGeminiChat(
                        userMessage = userMessage,
                        recentConversation = recentConversation,
                        memories = memories,
                        openTasks = openTasks,
                        localTime = localTime,
                        cursorEnabled = cursorEnabled,
                        installedApps = installedApps,
                        currentScreenSummary = currentScreenSummary
                    )
                    emit(ChatStreamEvent.Completed(geminiReply, "NIVA · Gemini Direct"))
                }
            }

            AiEngineMode.GEMINI -> {
                val geminiReply = callDirectGeminiChat(
                    userMessage = userMessage,
                    recentConversation = recentConversation,
                    memories = memories,
                    openTasks = openTasks,
                    localTime = localTime,
                    cursorEnabled = cursorEnabled,
                    installedApps = installedApps,
                    currentScreenSummary = currentScreenSummary
                )
                emit(ChatStreamEvent.Completed(geminiReply, "NIVA · Gemini Direct"))
            }
        }
    }

    private suspend fun callDirectGeminiChat(
        userMessage: String,
        recentConversation: List<NivaContextTurn>,
        memories: List<String>,
        openTasks: List<String>,
        localTime: String,
        cursorEnabled: Boolean,
        installedApps: List<String>,
        currentScreenSummary: String?
    ): String {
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
        return withTimeout(50_000L) {
            geminiClient.generateText(
                prompt = prompt,
                systemInstruction = chatSystemInstruction
            ).getOrThrow()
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
                    val webhookReply = runCatching {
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
                    }.getOrElse { err ->
                        if (err is CancellationException) throw err
                        null
                    }
                    webhookReply ?: if (geminiClient.isConfigured) {
                        askGeminiProactive(
                            topic = topic,
                            recentConversation = recentConversation,
                            memories = memories,
                            openTasks = openTasks,
                            localTime = localTime
                        )
                    } else {
                        localProactiveFallback(topic, memories, openTasks)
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
                    webhookReply ?: if (geminiClient.isConfigured) {
                        askGeminiProactive(
                            topic = topic,
                            recentConversation = recentConversation,
                            memories = memories,
                            openTasks = openTasks,
                            localTime = localTime
                        )
                    } else {
                        localProactiveFallback(topic, memories, openTasks)
                    }
                }

                AiEngineMode.GEMINI -> {
                    if (geminiClient.isConfigured) {
                        askGeminiProactive(
                            topic = topic,
                            recentConversation = recentConversation,
                            memories = memories,
                            openTasks = openTasks,
                            localTime = localTime
                        )
                    } else {
                        localProactiveFallback(topic, memories, openTasks)
                    }
                }
            }
            Result.success(parseProactiveReply(raw))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Proactive check failed, using gentle local starter", e)
            Result.success(localProactiveFallback(topic, memories, openTasks))
        }
    }

    private fun localProactiveFallback(
        topic: ProactiveTopic,
        memories: List<String>,
        openTasks: List<String>
    ): String {
        return when (topic) {
            ProactiveTopic.SAVED_MEMORIES -> {
                val mem = memories.firstOrNull()?.take(80)
                if (mem != null) "आपने पहले \"$mem\" सहेजा था — क्या इस बारे में कोई अपडेट या मदद चाहिए?"
                else "क्या आज कोई नई बात या आइडिया है जिसे मैं आपकी यादों में सहेज लूँ?"
            }
            ProactiveTopic.TASK_CHECKIN -> {
                val task = openTasks.firstOrNull()?.take(80)
                if (task != null) "आपका एक काम \"$task\" अभी खुला है — क्या हम इस पर अभी काम शुरू करें?"
                else "आज के लिए आपका सबसे जरूरी काम कौन सा है जिसे मैं ट्रैक करूँ?"
            }
            ProactiveTopic.CONVERSATION_HISTORY -> "हमारी पिछली बातचीत को आगे बढ़ाएँ? बताइए अभी आपके दिमाग में क्या चल रहा है?"
            ProactiveTopic.FRESH_DISCUSSION -> "क्या आज हम किसी नए क्रिएटर आइडिया या दिलचस्प टॉपिक पर थोड़ी चर्चा करें?"
            ProactiveTopic.DAILY_WELLBEING -> "सब ठीक चल रहा है न? अगर किसी काम में मेरी या कर्सर की मदद चाहिए तो बस बोलिए!"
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
        return withTimeout(45_000L) {
            geminiClient.generateText(
                prompt = contextBlock,
                systemInstruction = chatSystemInstruction
            ).getOrThrow()
        }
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
        openTasks: List<String>,
        engineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK,
        webhookUrl: String = "",
        sessionId: String = ""
    ): Result<List<GeneratedIdeaDraft>> {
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
            appendLine("Respond strictly as JSON: {\"ideas\":[{\"title\":...,\"hook\":...,\"script\":...,\"caption\":...}]}")
        }

        return try {
            val root = if (engineMode != AiEngineMode.N8N_WEBHOOK && geminiClient.isConfigured) {
                withTimeout(50_000L) {
                    geminiClient.generateJson(prompt = prompt, responseSchema = ideasSchema).getOrThrow()
                }
            } else if (webhookUrl.isNotBlank()) {
                val rawWebhook = runCatching {
                    withTimeout(45_000L) {
                        webhookClient.sendRequest(
                            webhookUrl = webhookUrl,
                            message = prompt,
                            sessionId = sessionId,
                            mode = "creator_ideas",
                            recentConversation = emptyList(),
                            memories = memories,
                            openTasks = openTasks,
                            localTime = ""
                        ).getOrThrow()
                    }
                }.getOrElse { err ->
                    if (err is CancellationException) throw err
                    if (geminiClient.isConfigured) null else throw err
                }
                if (rawWebhook != null) {
                    parseIdeasJsonOrFallback(rawWebhook, topicHint)
                } else {
                    withTimeout(50_000L) {
                        geminiClient.generateJson(prompt = prompt, responseSchema = ideasSchema).getOrThrow()
                    }
                }
            } else if (geminiClient.isConfigured) {
                withTimeout(50_000L) {
                    geminiClient.generateJson(prompt = prompt, responseSchema = ideasSchema).getOrThrow()
                }
            } else {
                throw IllegalStateException("Ideas के लिए n8n Webhook URL या AI Studio Secrets में GEMINI_API_KEY सेट करें।")
            }

            val arr = root.optJSONArray("ideas") ?: JSONArray()
            val drafts = (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val title = obj.optString("title").trim()
                val hook = obj.optString("hook").trim()
                val script = obj.optString("script").trim()
                val caption = obj.optString("caption").trim()
                if (title.isNotEmpty() && script.isNotEmpty()) {
                    GeneratedIdeaDraft(
                        title = title,
                        hook = hook.ifEmpty { title },
                        script = script,
                        caption = caption.ifEmpty { "#NIVA #Creator" }
                    )
                } else {
                    null
                }
            }
            if (drafts.isEmpty()) throw IllegalStateException("No creator ideas generated.")
            Result.success(drafts)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Creator ideas timed out", e)
            Result.failure(IllegalStateException("Idea generation timed out."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Creator ideas failed", e)
            Result.failure(e)
        }
    }

    private fun parseIdeasJsonOrFallback(raw: String, topicHint: String): JSONObject {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        runCatching {
            val json = JSONObject(cleaned)
            if (json.has("ideas")) return json
        }
        val focus = topicHint.ifBlank { "दैनिक क्रिएटर टिप्स" }
        return JSONObject().put(
            "ideas",
            JSONArray().put(
                JSONObject()
                    .put("title", focus.take(80))
                    .put("hook", "क्या आप जानते हैं $focus को आसान कैसे बनाएं?")
                    .put("script", raw.trim().take(1500))
                    .put("caption", "$focus #NIVA #Creator")
            )
        )
    }

    suspend fun exploreResearchTopic(
        topic: String,
        engineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK,
        webhookUrl: String = "",
        sessionId: String = ""
    ): Result<ResearchReport> {
        val cleanTopic = topic.trim()
        if (cleanTopic.isEmpty()) return Result.failure(IllegalArgumentException("Topic is required"))
        val prompt = """
            Research and explain this topic clearly and practically: "$cleanTopic"
            Match the language of the query (if Hindi/Devanagari or Hinglish, explain in clear simple Hindi; if English, explain in clear English).
            Provide an executive summary, 3-5 key points, 2-4 risks or limitations, and 2-4 practical alternatives.
            Respond strictly as JSON with keys: summary, keyPoints, risksAndLimitations, alternatives.
        """.trimIndent()

        return try {
            val json = if (engineMode != AiEngineMode.N8N_WEBHOOK && geminiClient.isConfigured) {
                withTimeout(50_000L) {
                    geminiClient.generateJson(prompt = prompt, responseSchema = researchSchema).getOrThrow()
                }
            } else if (webhookUrl.isNotBlank()) {
                val rawWebhook = runCatching {
                    withTimeout(45_000L) {
                        webhookClient.sendRequest(
                            webhookUrl = webhookUrl,
                            message = prompt,
                            sessionId = sessionId,
                            mode = "research",
                            recentConversation = emptyList(),
                            memories = emptyList(),
                            openTasks = emptyList(),
                            localTime = ""
                        ).getOrThrow()
                    }
                }.getOrElse { err ->
                    if (err is CancellationException) throw err
                    if (geminiClient.isConfigured) null else throw err
                }
                if (rawWebhook != null) {
                    parseResearchJsonOrFallback(rawWebhook, cleanTopic)
                } else {
                    withTimeout(50_000L) {
                        geminiClient.generateJson(prompt = prompt, responseSchema = researchSchema).getOrThrow()
                    }
                }
            } else if (geminiClient.isConfigured) {
                withTimeout(50_000L) {
                    geminiClient.generateJson(prompt = prompt, responseSchema = researchSchema).getOrThrow()
                }
            } else {
                throw IllegalStateException("Research के लिए n8n Webhook URL या AI Studio Secrets में GEMINI_API_KEY सेट करें।")
            }

            val keyPoints = json.optJSONArray("keyPoints")?.let { a ->
                (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
            }.orEmpty()
            val risks = json.optJSONArray("risksAndLimitations")?.let { a ->
                (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
            }.orEmpty()
            val alternatives = json.optJSONArray("alternatives")?.let { a ->
                (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
            }.orEmpty()

            Result.success(
                ResearchReport(
                    topic = cleanTopic,
                    summary = json.optString("summary", rawSummaryFallback(json)).trim(),
                    keyPoints = keyPoints,
                    risksAndLimitations = risks,
                    alternatives = alternatives
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Research timed out", e)
            Result.failure(IllegalStateException("Research timed out."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Research failed", e)
            Result.failure(e)
        }
    }

    private fun parseResearchJsonOrFallback(raw: String, topic: String): JSONObject {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        runCatching {
            val json = JSONObject(cleaned)
            if (json.has("summary")) return json
        }
        val lines = raw.lines().map { it.trim().trimStart('-', '*', '•', ' ') }.filter { it.isNotEmpty() }
        return JSONObject().apply {
            put("summary", lines.firstOrNull() ?: "$topic पर जानकारी:")
            put("keyPoints", JSONArray(lines.drop(1).take(5).ifEmpty { listOf(raw.trim().take(500)) }))
            put("risksAndLimitations", JSONArray(listOf("अधिक सटीक परिणाम के लिए मुख्य स्रोत की जाँच करें।")))
            put("alternatives", JSONArray(listOf("संबद्ध विषय पर NIVA चैट में गहराई से पूछें।")))
        }
    }

    suspend fun generateDailyVoicePlan(
        openTasks: List<String>,
        memories: List<String>,
        recentMeetingSummaries: List<String>,
        localTime: String,
        engineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK,
        webhookUrl: String = "",
        sessionId: String = ""
    ): Result<String> {
        val prompt = buildString {
            appendLine("Create a crisp, energetic, spoken Hindi/Hinglish Daily Plan Briefing for the user.")
            appendLine("Local time: $localTime")
            if (openTasks.isNotEmpty()) {
                appendLine("Open Tasks (${openTasks.size}): ${openTasks.take(10).joinToString("; ")}")
            } else {
                appendLine("Open Tasks: None yet.")
            }
            if (recentMeetingSummaries.isNotEmpty()) {
                appendLine("Recent Call/Meeting Notes: ${recentMeetingSummaries.take(3).joinToString(" | ")}")
            }
            if (memories.isNotEmpty()) {
                appendLine("Personal focus/memories: ${memories.take(6).joinToString("; ")}")
            }
            appendLine("Format as 3-5 warm spoken sentences in natural Hindi (no markdown stars/hashes) prioritizing the top 1-3 actions for today.")
        }

        return try {
            val reply = requestTextFromAi(
                prompt = prompt,
                mode = "daily_voice_plan",
                engineMode = engineMode,
                webhookUrl = webhookUrl,
                sessionId = sessionId,
                memories = memories,
                openTasks = openTasks,
                localTime = localTime
            ) ?: buildLocalDailyPlanFallback(openTasks, recentMeetingSummaries, memories)
            Result.success(reply.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Daily voice plan falling back to local summary", e)
            Result.success(buildLocalDailyPlanFallback(openTasks, recentMeetingSummaries, memories))
        }
    }

    suspend fun extractMeetingCallNotes(
        rawNotes: String,
        categoryHint: String,
        engineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK,
        webhookUrl: String = "",
        sessionId: String = ""
    ): Result<MeetingCallNote> {
        val clean = rawNotes.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("कृपया कॉल या मीटिंग की बातचीत लिखें या बोलें।"))

        val prompt = """
            Analyze the following call/meeting conversation notes and extract structured executive details.
            Preferred category: "$categoryHint"
            Match Hindi/Hinglish/English naturally. If a field like budget or deadline is not mentioned, return "उल्लेख नहीं" (Not mentioned).
            Notes:
            "$clean"

            Respond strictly as JSON with keys: title, category, summary, budget, deadline, deliverables, actionItems (array of 2-6 concrete next-step tasks).
        """.trimIndent()

        return try {
            val json = requestJsonFromAi(
                prompt = prompt,
                mode = "meeting_call_notes",
                schema = meetingNoteSchema,
                engineMode = engineMode,
                webhookUrl = webhookUrl,
                sessionId = sessionId,
                parseFallback = { raw -> parseMeetingNoteJson(raw, clean, categoryHint) }
            )
            val note = jsonToMeetingCallNote(json, clean, categoryHint)
            Result.success(note)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TimeoutCancellationException) {
            Result.failure(IllegalStateException("Call/Meeting notes extraction timed out."))
        } catch (e: Exception) {
            Log.e(TAG, "Meeting notes extraction failed", e)
            Result.failure(e)
        }
    }

    suspend fun generatePreMarketBrief(
        headlines: List<MarketHeadline>,
        fetchedAtLabel: String,
        engineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK,
        webhookUrl: String = "",
        sessionId: String = ""
    ): Result<PreMarketBrief> {
        if (headlines.isEmpty()) {
            return Result.failure(IllegalStateException("कोई लाइव मार्केट समाचार उपलब्ध नहीं हुआ।"))
        }

        val headlinesText = headlines.take(8).mapIndexed { i, h ->
            "${i + 1}. ${h.title} (${h.source})"
        }.joinToString("\n")

        val prompt = """
            You are preparing a Pre-Market / Business News Briefing strictly grounded in these LIVE headlines (DO NOT invent stock prices, index numbers, or external facts not in the headlines):
            $headlinesText

            Summarize the key market mood in natural Hindi/Hinglish:
            - aiSummary: 2-3 clear sentences summarizing today's live business news mood
            - themes: 3 concise key sector/news themes from these headlines
            - watchpoints: 2-3 objective points to watch today based only on these headlines

            Respond strictly as JSON: {"aiSummary": "...", "themes": ["..."], "watchpoints": ["..."]}
        """.trimIndent()

        return try {
            val json = runCatching {
                requestJsonFromAi(
                    prompt = prompt,
                    mode = "pre_market_brief",
                    schema = preMarketSchema,
                    engineMode = engineMode,
                    webhookUrl = webhookUrl,
                    sessionId = sessionId,
                    parseFallback = { raw -> parsePreMarketJson(raw, headlines) }
                )
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                buildLocalPreMarketFallbackJson(headlines)
            }

            val brief = jsonToPreMarketBrief(json, headlines, fetchedAtLabel)
            Result.success(brief)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Pre-market brief failed", e)
            Result.failure(e)
        }
    }

    private suspend fun requestTextFromAi(
        prompt: String,
        mode: String,
        engineMode: AiEngineMode,
        webhookUrl: String,
        sessionId: String,
        memories: List<String>,
        openTasks: List<String>,
        localTime: String
    ): String? {
        if (engineMode != AiEngineMode.GEMINI && webhookUrl.isNotBlank()) {
            val webhookReply = runCatching {
                withTimeout(30_000L) {
                    webhookClient.sendRequest(
                        webhookUrl = webhookUrl,
                        message = prompt,
                        sessionId = sessionId,
                        mode = mode,
                        recentConversation = emptyList(),
                        memories = memories,
                        openTasks = openTasks,
                        localTime = localTime
                    ).getOrNull()
                }
            }.getOrNull()
            if (!webhookReply.isNullOrBlank()) return webhookReply
        }
        if (geminiClient.isConfigured) {
            return withTimeout(40_000L) {
                geminiClient.generateText(
                    prompt = prompt,
                    systemInstruction = chatSystemInstruction
                ).getOrNull()
            }
        }
        return null
    }

    private suspend fun requestJsonFromAi(
        prompt: String,
        mode: String,
        schema: JSONObject,
        engineMode: AiEngineMode,
        webhookUrl: String,
        sessionId: String,
        parseFallback: (String) -> JSONObject
    ): JSONObject {
        if (engineMode != AiEngineMode.N8N_WEBHOOK && geminiClient.isConfigured) {
            return withTimeout(50_000L) {
                geminiClient.generateJson(prompt = prompt, responseSchema = schema).getOrThrow()
            }
        }
        if (webhookUrl.isNotBlank()) {
            val rawWebhook = runCatching {
                withTimeout(45_000L) {
                    webhookClient.sendRequest(
                        webhookUrl = webhookUrl,
                        message = prompt,
                        sessionId = sessionId,
                        mode = mode,
                        recentConversation = emptyList(),
                        memories = emptyList(),
                        openTasks = emptyList(),
                        localTime = ""
                    ).getOrThrow()
                }
            }.getOrElse { err ->
                if (err is CancellationException) throw err
                if (geminiClient.isConfigured) null else throw err
            }
            if (rawWebhook != null) {
                return parseFallback(rawWebhook)
            }
        }
        if (geminiClient.isConfigured) {
            return withTimeout(50_000L) {
                geminiClient.generateJson(prompt = prompt, responseSchema = schema).getOrThrow()
            }
        }
        throw IllegalStateException("AI विश्लेषण के लिए n8n Webhook URL या AI Studio Secrets में GEMINI_API_KEY सेट करें।")
    }

    private fun buildLocalDailyPlanFallback(
        openTasks: List<String>,
        recentMeetingSummaries: List<String>,
        memories: List<String>
    ): String = buildString {
        append("सुप्रभात! मैं निवा हूँ, आज का आपका डेली प्लान तैयार है। ")
        if (openTasks.isNotEmpty()) {
            append("आपके ${openTasks.size} काम बाकी हैं। सबसे पहले ")
            append(openTasks.take(3).joinToString(", फिर "))
            append(" पूरा करें। ")
        } else {
            append("आज अभी कोई पेंडिंग टास्क नहीं है, तो आज का सबसे जरूरी लक्ष्य तय करके शुरू करें। ")
        }
        if (recentMeetingSummaries.isNotEmpty()) {
            append("कॉल और मीटिंग अपडेट: ${recentMeetingSummaries.first().take(120)}। ")
        } else if (memories.isNotEmpty()) {
            append("याद रखें: ${memories.first().take(100)}।")
        }
    }.trim()

    private fun buildLocalPreMarketFallbackJson(headlines: List<MarketHeadline>): JSONObject {
        return JSONObject().apply {
            put(
                "aiSummary",
                "ताज़ा बिज़नेस और मार्केट सुर्खियाँ लोड हो गई हैं। मुख्य खबर: ${headlines.first().title}"
            )
            put("themes", JSONArray(headlines.take(3).map { "${it.source}: ${it.title.take(70)}" }))
            put(
                "watchpoints",
                JSONArray(
                    listOf(
                        "ऊपर दी गई ताज़ा खबरों से संबंधित सेक्टर और घोषणाओं पर नज़र रखें।",
                        "AI इंजन कनेक्ट होने पर गहन Pre-Market सारांश भी प्राप्त होगा।"
                    )
                )
            )
        }
    }

    private fun rawSummaryFallback(json: JSONObject): String =
        json.optString("output").ifBlank { json.toString() }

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

    companion object {
        private const val TAG = "NivaAiRepository"

        fun parseMeetingNoteJson(raw: String, rawInput: String, categoryHint: String): JSONObject {
            val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) {
                runCatching {
                    val json = JSONObject(cleaned.substring(start, end + 1))
                    if (json.has("summary") || json.has("title")) return json
                }
            }
            val lines = raw.lines().map { it.trim().trimStart('-', '*', '•', ' ') }.filter { it.isNotEmpty() }
            return JSONObject().apply {
                put("title", lines.firstOrNull()?.take(70) ?: "$categoryHint Note")
                put("category", categoryHint)
                put("summary", raw.trim().take(400))
                put("budget", "उल्लेख नहीं")
                put("deadline", "उल्लेख नहीं")
                put("deliverables", rawInput.trim().take(200))
                put("actionItems", JSONArray(lines.drop(1).take(4).ifEmpty { listOf(rawInput.trim().take(120)) }))
            }
        }

        fun jsonToMeetingCallNote(json: JSONObject, rawInput: String, categoryHint: String): MeetingCallNote {
            val actionArr = json.optJSONArray("actionItems")
            val actions = if (actionArr != null) {
                (0 until actionArr.length()).mapNotNull { idx ->
                    actionArr.optString(idx).trim().takeIf { it.isNotEmpty() }
                }
            } else {
                emptyList()
            }
            return MeetingCallNote(
                title = json.optString("title").trim().ifEmpty { "$categoryHint Note" },
                category = json.optString("category").trim().ifEmpty { categoryHint },
                summary = json.optString("summary").trim().ifEmpty { rawInput.take(240) },
                budget = json.optString("budget").trim().ifEmpty { "उल्लेख नहीं" },
                deadline = json.optString("deadline").trim().ifEmpty { "उल्लेख नहीं" },
                deliverables = json.optString("deliverables").trim().ifEmpty { "उल्लेख नहीं" },
                actionItems = actions,
                rawInput = rawInput
            )
        }

        fun parsePreMarketJson(raw: String, headlines: List<MarketHeadline>): JSONObject {
            val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) {
                runCatching {
                    val json = JSONObject(cleaned.substring(start, end + 1))
                    if (json.has("aiSummary") || json.has("themes")) return json
                }
            }
            return JSONObject().apply {
                put("aiSummary", raw.trim().take(500).ifEmpty { headlines.firstOrNull()?.title.orEmpty() })
                put("themes", JSONArray(headlines.take(3).map { it.title.take(70) }))
                put("watchpoints", JSONArray(listOf("ताज़ा खबरों पर आधारित प्रमुख घटनाक्रम पर नज़र रखें।")))
            }
        }

        fun jsonToPreMarketBrief(
            json: JSONObject,
            headlines: List<MarketHeadline>,
            fetchedAtLabel: String
        ): PreMarketBrief {
            val themesArr = json.optJSONArray("themes")
            val themes = if (themesArr != null) {
                (0 until themesArr.length()).mapNotNull { themesArr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
            } else {
                emptyList()
            }
            val watchArr = json.optJSONArray("watchpoints")
            val watchpoints = if (watchArr != null) {
                (0 until watchArr.length()).mapNotNull { watchArr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
            } else {
                emptyList()
            }
            return PreMarketBrief(
                fetchedAtLabel = fetchedAtLabel,
                aiSummary = json.optString("aiSummary").trim().ifEmpty {
                    headlines.firstOrNull()?.title ?: "ताज़ा मार्केट अपडेट तैयार है।"
                },
                themes = themes,
                watchpoints = watchpoints,
                headlines = headlines
            )
        }
    }
}
