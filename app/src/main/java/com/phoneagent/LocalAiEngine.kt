package com.phoneagent

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.nehuatl.llamacpp.LlamaHelper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object LocalAiEngine {

    private const val PREFS_NAME = "phoneagent"
    private const val KEY_HISTORY = "chat_history_json"
    private const val KEY_LANG_LOCK = "reply_language_lock"

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val llmFlow = MutableSharedFlow<LlamaHelper.LLMEvent>(
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private var helper: LlamaHelper? = null
    private var loadedUri: String? = null
    @Volatile
    var isModelLoaded: Boolean = false
        private set

    data class ChatMessage(val role: String, val text: String)

    // ----- Persistent Numbered Memory -----

    private fun loadHistory(context: Context): MutableList<ChatMessage> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_HISTORY, null) ?: return mutableListOf()
        val list = mutableListOf<ChatMessage>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(ChatMessage(obj.optString("role"), obj.optString("text")))
            }
        }
        return list
    }

    private fun saveHistory(context: Context, list: List<ChatMessage>) {
        val arr = JSONArray()
        list.forEach { msg ->
            arr.put(JSONObject().apply {
                put("role", msg.role)
                put("text", msg.text)
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun recordTurn(context: Context, role: String, text: String) {
        if (text.isBlank()) return
        val history = loadHistory(context)
        history.add(ChatMessage(role, text.trim()))
        val trimmed = if (history.size > 200) history.takeLast(200) else history
        saveHistory(context, trimmed)
    }

    fun clearHistory(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_HISTORY).apply()
    }

    fun getHistoryCount(context: Context): Int = loadHistory(context).size

    fun getMessageAt(context: Context, oneBasedIndex: Int): String {
        val history = loadHistory(context)
        if (history.isEmpty()) return "No messages saved in memory yet."
        if (oneBasedIndex < 1 || oneBasedIndex > history.size) {
            return "I currently have ${history.size} message(s) saved. Ask for a number between 1 and ${history.size}."
        }
        val msg = history[oneBasedIndex - 1]
        val who = if (msg.role == "user") "You" else "Agent"
        return "Message #$oneBasedIndex ($who): ${msg.text}"
    }

    fun getMessageFromEnd(context: Context, offsetFromEnd: Int): String {
        val history = loadHistory(context)
        if (history.isEmpty()) return "No messages saved in memory yet."
        val idx = history.size - offsetFromEnd
        if (idx < 0 || idx >= history.size) {
            return "I only have ${history.size} message(s) saved right now."
        }
        val msg = history[idx]
        val who = if (msg.role == "user") "You" else "Agent"
        return "That message (#${idx + 1}, $who): ${msg.text}"
    }

    // ----- Reply Language Lock -----

    fun setLanguageLock(context: Context, lang: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LANG_LOCK, lang).apply()
    }

    fun getLanguageLock(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANG_LOCK, "auto") ?: "auto"
    }

    private fun detectLanguageInstruction(context: Context, latestUserText: String): String {
        val lock = getLanguageLock(context)
        if (lock == "english") {
            return "Always reply in simple, clear Indian English with correct spelling and proper punctuation, even if the user writes in Hinglish or Hindi."
        }
        if (lock == "hindi") {
            return "Always reply in simple, natural Hindi (Devanagari script) with correct spelling and punctuation."
        }
        if (lock == "hinglish") {
            return "Always reply in simple, natural Hinglish (Hindi written in English letters) with clean spelling and punctuation."
        }

        val hasDevanagari = latestUserText.any { it in '\u0900'..'\u097F' }
        if (hasDevanagari) {
            return "The user is writing in Hindi. Reply in simple, accurate Hindi (Devanagari script) with correct spelling and punctuation."
        }

        val low = latestUserText.lowercase()
        val hinglishWords = listOf(
            "kya", "kaise", "kaisa", "hai", "hain", "nahi", "nhi", "bhai", "yaar",
            "batao", "btao", "karo", "mera", "tera", "tum", "hum", "aaj", "kal",
            "mausam", "kitna", "kyu", "kyun", "matlab", "accha", "theek", "sahi",
            "baat", "likho", "mujhe", "chutti", "chut", "hindi me", "mein"
        )
        val isHinglish = hinglishWords.any { Regex("\\b$it\\b").containsMatchIn(low) }
        return if (isHinglish) {
            "The user is writing in Hinglish. Reply in simple, clear Hinglish (Hindi written in English letters) with clean spelling and punctuation."
        } else {
            "Reply in simple, clear Indian English with correct spelling, grammar, and proper punctuation marks."
        }
    }

    // ----- Model Loader -----

    fun ensureLoaded(context: Context, modelUriString: String, onStatus: (String) -> Unit): Boolean {
        if (isModelLoaded && loadedUri == modelUriString) return true

        onStatus("Loading Qwen 2.5 3B into RAM... (takes ~10–25 sec on first run)")
        val latch = CountDownLatch(1)
        var ok = false

        try {
            helper?.release()
            val h = LlamaHelper(context.contentResolver, scope, llmFlow)
            helper = h

            h.load(path = modelUriString, contextLength = 2048) { id ->
                ok = (id >= 0)
                loadedUri = if (ok) modelUriString else null
                isModelLoaded = ok
                latch.countDown()
            }

            latch.await(90, TimeUnit.SECONDS)
        } catch (e: Exception) {
            onStatus("Model load error: ${e.message}")
            return false
        }

        if (ok) {
            onStatus("Model loaded & ready offline!")
        } else {
            onStatus("Could not load model. Make sure it is a valid .gguf file and you have ~2.5 GB free RAM.")
        }
        return ok
    }

    // ----- Core Raw Prediction Helper -----

    private fun runInference(h: LlamaHelper, formattedPrompt: String): Pair<String, String?> {
        val output = StringBuilder()
        val doneLatch = CountDownLatch(1)
        var errorMsg: String? = null

        val collectorJob = scope.launch {
            llmFlow.collect { event ->
                when (event) {
                    is LlamaHelper.LLMEvent.Ongoing -> output.append(event.word)
                    is LlamaHelper.LLMEvent.Done -> doneLatch.countDown()
                    is LlamaHelper.LLMEvent.Error -> {
                        errorMsg = event.message
                        doneLatch.countDown()
                    }
                    else -> {}
                }
            }
        }

        try {
            h.predict(formattedPrompt)
            doneLatch.await(120, TimeUnit.SECONDS)
        } catch (e: Exception) {
            errorMsg = e.message
        } finally {
            collectorJob.cancel()
        }

        return output.toString() to errorMsg
    }

    // ----- Grammar & Punctuation Post-Processor -----

    private fun cleanOutput(raw: String): String {
        var s = raw
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .replace("<|im_start|>assistant", "")
            .replace(Regex("\\[SEARCH:.*?\\]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\s+([,.!?;:])"), "$1")
            .trim()

        if (s.isEmpty()) return "I didn't get a proper reply. Please ask again."

        // Capitalize first English letter
        if (s[0] in 'a'..'z') {
            s = s[0].uppercaseChar() + s.substring(1)
        }
        // Ensure reply ends with clean punctuation
        val last = s.last()
        if (last !in listOf('.', '!', '?', '।', '"', '\'', ')')) {
            s += "."
        }
        return s
    }

    // ----- Public Generate Reply (with Automatic AI Browser Search Loop!) -----

    fun generateReply(
        context: Context,
        prompt: String,
        webContext: String? = null,
        onStatus: (String) -> Unit = {}
    ): String {
        val savedUri = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("model_uri", null)
            ?: return "No AI model selected yet. Tap 'Model' at the top and choose your downloaded .gguf file."

        runCatching { Uri.parse(savedUri) }.getOrNull()
            ?: return "Saved model URI is invalid. Please tap 'Model' and re-select your .gguf file."

        if (!ensureLoaded(context, savedUri, onStatus)) {
            return "Failed to load the local AI model."
        }

        val h = helper ?: return "AI engine not initialized."
        val langRule = detectLanguageInstruction(context, prompt)
        val recentTurns = loadHistory(context).takeLast(6)

        val formattedPrompt = buildString {
            append("<|im_start|>system\n")
            append("You are PhoneAgent AI, a smart and accurate offline Android assistant. ")
            append(langRule)
            append(" Always use clean grammar, correct spelling, and proper punctuation marks (commas, full stops, question marks). ")
            append("Keep answers short and clear (2–5 sentences unless asked for more). ")
            if (webContext.isNullOrBlank()) {
                append("If you need live internet information (news, holidays, today/tomorrow events, current prices, schedules, or local updates), reply ONLY with: [SEARCH: short english search query]")
            } else {
                append("Use the LIVE WEB SEARCH RESULTS below to answer the user accurately in their language. Do not invent facts.")
            }
            append("<|im_end|>\n")

            recentTurns.forEach { msg ->
                append("<|im_start|>${msg.role}\n${msg.text}<|im_end|>\n")
            }

            append("<|im_start|>user\n")
            append(prompt)
            if (!webContext.isNullOrBlank()) {
                append("\n\nLIVE WEB SEARCH RESULTS:\n$webContext")
            }
            append("<|im_end|>\n")
            append("<|im_start|>assistant\n")
        }

        val (rawReply, err) = runInference(h, formattedPrompt)
        if (err != null && rawReply.isBlank()) {
            return "AI generation error: $err"
        }

        // Did the AI decide to open the browser tool?
        if (webContext.isNullOrBlank()) {
            val searchTag = Regex("\\[SEARCH:\\s*(.+?)\\]", RegexOption.IGNORE_CASE).find(rawReply)
            if (searchTag != null) {
                val query = searchTag.groupValues[1].trim()
                onStatus("Searching the web for: $query ...")
                val results = WebResearch.search(query, shortAnswerOnly = false)
                return generateReply(context, prompt, webContext = results, onStatus = onStatus)
            }
        }

        return cleanOutput(rawReply)
    }
}