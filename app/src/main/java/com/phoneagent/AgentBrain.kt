package com.phoneagent

import android.content.Context
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar

object AgentBrain {

    private var lastGeneratedContent: String = ""

    private val monthMap = mapOf(
        "jan" to 0, "january" to 0, "feb" to 1, "february" to 1,
        "mar" to 2, "march" to 2, "apr" to 3, "april" to 3,
        "may" to 4, "jun" to 5, "june" to 5, "jul" to 6, "july" to 6,
        "aug" to 7, "august" to 7, "sep" to 8, "sept" to 8, "september" to 8,
        "oct" to 9, "october" to 9, "nov" to 10, "november" to 10,
        "dec" to 11, "december" to 11
    )

    fun processCommand(
        context: Context,
        userText: String,
        onStatus: (String) -> Unit = {}
    ): String {
        val text = userText.trim()
        val low = text.lowercase()

        val reply = route(context, text, low, onStatus)

        LocalAiEngine.recordTurn(context, "user", text)
        LocalAiEngine.recordTurn(context, "assistant", reply)
        return reply
    }

    private fun route(
        context: Context,
        text: String,
        low: String,
        onStatus: (String) -> Unit
    ): String {
        // 0. Pending multi-contact selection (number OR natural name phrase)
        if (PhoneAutomations.pendingContacts.isNotEmpty()) {
            if (low in listOf("cancel", "no", "stop", "nahi", "mat bhejo")) {
                PhoneAutomations.clearPending()
                return "Cancelled message."
            }

            val numMatch = Regex("^(?:number|no\\.?|option|choice)?\\s*(\\d+)\\s*\\.?$").find(low)
            if (numMatch != null) {
                val choice = numMatch.groupValues[1].toIntOrNull()
                if (choice != null) {
                    return PhoneAutomations.selectPendingContact(context, choice)
                }
            }

            val scored = PhoneAutomations.pendingContacts.mapIndexed { idx, contact ->
                val cWords = contact.name.lowercase().split(Regex("\\s+")).filter { it.length >= 2 }
                val score = cWords.count { word -> low.contains(word) }
                Triple(idx + 1, score, contact.name.length)
            }.filter { it.second > 0 }
                .sortedWith(compareByDescending<Triple<Int, Int, Int>> { it.second }.thenByDescending { it.third })

            if (scored.isNotEmpty()) {
                return PhoneAutomations.selectPendingContact(context, scored.first().first)
            }
        }

        // 1. Multi-Platform Messaging Automation (WhatsApp, Instagram, SMS, Telegram)
        // Detects DRAFT vs AUTO-SEND!
        val platform = when {
            Regex("\\b(whatsapp|whtaapp|whstapp|whatapp|whatsap|wtsapp|wa|व्हाट्सएप|व्हाट्सऐप)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "whatsapp"
            Regex("\\b(instagram|insta|ig|dm)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "instagram"
            Regex("\\b(telegram|tg)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "telegram"
            Regex("\\b(sms|text message)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "sms"
            else -> null
        }

        val isDraft = Regex("\\b(draft|type|prepare|likh ke rakh|ready rakh)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val hasSendWord = Regex("\\b(send|sent|msg|message|bhejo|bhej|forward|share|लिखो|भेजो|भेज)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val autoSend = !isDraft

        if (platform != null && (hasSendWord || isDraft)) {
            // Special case: "send the above lines to aditya kumar new on whatsapp"
            if (low.contains("above") || low.contains("previous") || low.contains("that poem") || low.contains("this message") || low.contains("upar wali")) {
                val targetName = extractTargetNameAfterTo(text)
                val content = lastGeneratedContent.ifBlank {
                    LocalAiEngine.getMessageFromEnd(context, 1)
                }
                return PhoneAutomations.sendMessageByName(context, platform, targetName, content, autoSend)
            }

            // Try to extract (recipientName, rawPayload)
            val (targetName, rawPayload) = extractRecipientAndMessage(text)
            if (targetName.isNotBlank() && rawPayload.isNotBlank()) {
                // If user asked the AI to WRITE/SEARCH a poem, paragraph, wish, etc. to send:
                val needsAiGeneration = Regex("\\b(poem|paragraph|essay|story|wish|joke|quote|shayari|letter|search the)\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(rawPayload)

                val finalMessage = if (needsAiGeneration) {
                    onStatus("Generating your message first...")
                    val aiPrompt = "Write ONLY the message text to send (no intro, no quotes, no explanation): $rawPayload"
                    val generated = LocalAiEngine.generateReply(context, aiPrompt, onStatus = onStatus)
                    lastGeneratedContent = generated
                    generated
                } else {
                    rawPayload
                }

                return PhoneAutomations.sendMessageByName(context, platform, targetName, finalMessage, autoSend)
            }
        }

        // 2. Calendar Event Automation
        val calRegex = Regex("(?:set|add|create)\\s+(\\d{1,2})\\s+(jan|january|feb|february|mar|march|apr|april|may|jun|june|jul|july|aug|august|sep|sept|september|oct|october|nov|november|dec|december)(?:\\s+(\\d{4}))?\\s+(?:as|for|to)?\\s*(.+)", RegexOption.IGNORE_CASE)
        val calMatch = calRegex.find(text)
        if (calMatch != null) {
            val day = calMatch.groupValues[1].toIntOrNull() ?: 1
            val monthStr = calMatch.groupValues[2].lowercase()
            val month = monthMap[monthStr] ?: 0
            val year = calMatch.groupValues[3].toIntOrNull() ?: Calendar.getInstance().get(Calendar.YEAR)
            val title = calMatch.groupValues[4].trim().ifBlank { "Event" }
            return PhoneAutomations.addCalendarEvent(context, title, day, month, year)
        }

        // 3. Email / Gmail Automation
        if ((low.contains("email") || low.contains("mail")) && low.contains("@")) {
            val emailMatch = Regex("[a-zA-Z0-9._%+\\-]+@[a-zA-Z0-9.\\-]+\\.[a-zA-Z]{2,}").find(text)
            if (emailMatch != null) {
                val toEmail = emailMatch.value
                val reason = text.substringAfter(toEmail).trim()
                    .replace(Regex("^(?:for|about|regarding|saying|that|from my this gmail account)\\s+", RegexOption.IGNORE_CASE), "")
                    .trim()
                    .ifBlank { "Inquiry" }
                val subject = reason.replaceFirstChar { it.uppercaseChar() }.take(60)
                val body = "Hello,\n\nI am writing regarding: $reason.\nPlease look into this and let me know as soon as possible.\n\nThank you."
                return PhoneAutomations.composeEmail(context, toEmail, subject, body)
            }
        }

        // 4. Notes Automation
        if (low.startsWith("note ") || low.startsWith("save note ") || low.startsWith("add note ")) {
            val noteBody = text
                .replace(Regex("^(?:save note|add note|note)\\s*:?\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            if (noteBody.isNotEmpty()) {
                return PhoneAutomations.createNote(context, noteBody)
            }
        }

        // 5. Language override commands
        val wantsEnglishReply = (low.contains("talk to me in english") ||
                low.contains("reply in english") || low.contains("speak in english") ||
                low.contains("english me baat") || low.contains("english mein baat"))
        if (wantsEnglishReply) {
            LocalAiEngine.setLanguageLock(context, "english")
            return "Got it! Even if you write in Hinglish or Hindi, I will reply in simple Indian English."
        }
        val wantsHindiReply = (low.contains("reply in hindi") || low.contains("speak in hindi") ||
                low.contains("talk to me in hindi"))
        if (wantsHindiReply) {
            LocalAiEngine.setLanguageLock(context, "hindi")
            return "ठीक है! अब से मैं सरल हिंदी में जवाब दूँगा।"
        }
        val wantsHinglishReply = (low.contains("reply in hinglish") || low.contains("speak in hinglish") ||
                low.contains("talk to me in hinglish"))
        if (wantsHinglishReply) {
            LocalAiEngine.setLanguageLock(context, "hinglish")
            return "Theek hai bhai! Ab se main simple Hinglish me reply karunga."
        }
        if (low.contains("auto language") || low.contains("reset language")) {
            LocalAiEngine.setLanguageLock(context, "auto")
            return "Language mode reset to Auto. I will match whatever language you use."
        }

        // 6. Memory management & numbered message recall
        if (low.contains("clear memory") || low.contains("forget history") || low.contains("reset memory")) {
            LocalAiEngine.clearHistory(context)
            return "Memory cleared! All saved chat history has been removed."
        }
        if (low.contains("how many message") || low.contains("memory count")) {
            return "I currently have ${LocalAiEngine.getHistoryCount(context)} message(s) saved in memory."
        }
        val msgNumberMatch = Regex("(?:message|msg)\\s*(?:no\\.?|number|#)?\\s*(\\d+)|(\\d+)(?:st|nd|rd|th)\\s*(?:message|msg)").find(low)
        if (msgNumberMatch != null) {
            val num = (msgNumberMatch.groupValues[1].ifBlank { msgNumberMatch.groupValues[2] }).toIntOrNull()
            if (num != null) {
                return if (low.contains("last") || low.contains("ago") || low.contains("back")) {
                    LocalAiEngine.getMessageFromEnd(context, num)
                } else {
                    LocalAiEngine.getMessageAt(context, num)
                }
            }
        }
        if (low == "last message" || low.contains("what was my last message")) {
            return LocalAiEngine.getMessageFromEnd(context, 1)
        }

        // 7. Casual greetings & small talk
        if (low in listOf("hi", "hello", "hey", "hry", "hru", "how are you", "yo", "sup", "namaste", "kaise ho", "kya haal hai")) {
            return when {
                low in listOf("hry", "hru", "how are you") -> "I am doing great! Tell me what you want to do on your phone."
                low in listOf("kaise ho", "kya haal hai") -> "Main badhiya hoon! Bolo aaj phone par kya karna hai?"
                low == "namaste" -> "Namaste! How can I help you today?"
                else -> "Hey! What should we do on your phone?"
            }
        }

        // 8. Universal Math Solver
        val mathExpr = extractMathExpression(low)
        if (mathExpr != null) {
            return try {
                val ans = evaluateExpression(mathExpr)
                "Answer: ${ans.stripTrailingZeros().toPlainString()}"
            } catch (_: Exception) {
                handleNonMath(context, text, low, onStatus)
            }
        }

        return handleNonMath(context, text, low, onStatus)
    }

    private fun extractRecipientAndMessage(text: String): Pair<String, String> {
        // Pattern 1: "open whatsapp chat for <name> and send/draft (him/her) <msg>"
        val p1 = Regex("(?:for|to|with|ko)\\s+([a-zA-Z ]+?)\\s+(?:and\\s+)?(?:send|sent|draft|type|msg|message|bhejo|bhej)(?:\\s+(?:him|her|them))?\\s+(.+)", RegexOption.IGNORE_CASE).find(text)
        if (p1 != null) return p1.groupValues[1].trim() to p1.groupValues[2].trim()

        // Pattern 2: "send/draft <msg> to <name> on/in <platform>"
        val p2 = Regex("(?:send|sent|draft|type|msg|message)\\s+(.+?)\\s+(?:to|ko)\\s+([a-zA-Z ]+?)\\s+(?:on|in|pe|par)\\s+\\w+", RegexOption.IGNORE_CASE).find(text)
        if (p2 != null) return p2.groupValues[2].trim() to p2.groupValues[1].trim()

        // Pattern 3: "send/draft <msg> to <name>"
        val p3 = Regex("(?:send|sent|draft|type|msg|message)\\s+(.+?)\\s+(?:to|ko)\\s+([a-zA-Z ]+)$", RegexOption.IGNORE_CASE).find(text)
        if (p3 != null) return p3.groupValues[2].trim() to p3.groupValues[1].trim()

        // Pattern 4: Hinglish "<name> ko <msg> bhejo"
        val p4 = Regex("([a-zA-Z ]+?)\\s+ko\\s+(.+?)\\s+(?:bhejo|bhej|send)", RegexOption.IGNORE_CASE).find(text)
        if (p4 != null) return p4.groupValues[1].trim() to p4.groupValues[2].trim()

        return "" to ""
    }

    private fun extractTargetNameAfterTo(text: String): String {
        val cleaned = text.replace(Regex("\\b(on|in|pe|par|whatsapp|whtaapp|whstapp|whatapp|whatsap|wtsapp|instagram|insta|telegram|sms|one)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val m = Regex("(?:to|for|ko)\\s+([a-zA-Z ]+)$", RegexOption.IGNORE_CASE).find(cleaned)
        return m?.groupValues?.get(1)?.trim().orEmpty()
    }

    private fun handleNonMath(
        context: Context,
        text: String,
        low: String,
        onStatus: (String) -> Unit
    ): String {
        // 9. Real-time City Weather
        if (low.contains("temperature in") || low.contains("temp in") ||
            low.contains("weather") || low.contains("mausam") || low.contains("mosam")) {
            return WebResearch.getWeather(text)
        }

        // 10. Device Telemetry
        val isTelemetry = low.contains("ram") || low.contains("storage") ||
                low.contains("battery") || low.contains("cpu") || low.contains("phone info") ||
                low == "temperature" || low == "temperature?" || low == "temp" ||
                low.contains("phone temp") || low.contains("mobile temp")
        if (isTelemetry) {
            return DeviceTelemetry.getReport(context)
        }

        // 11. Timer
        if (low.contains("timer")) {
            val mins = Regex("(\\d+)\\s*(min|minute)").find(low)?.groupValues?.get(1)?.toIntOrNull()
            val secs = Regex("(\\d+)\\s*(sec|second)").find(low)?.groupValues?.get(1)?.toIntOrNull()
            val totalSeconds = when {
                mins != null -> mins * 60
                secs != null -> secs
                else -> 60
            }
            return PhoneActions.setTimer(context, totalSeconds, "PhoneAgent Timer")
        }

        // 12. Latest gallery video to YouTube
        if (low.contains("youtube") && (low.contains("video") || low.contains("upload") || low.contains("last"))) {
            return PhoneActions.shareLatestVideoToYouTube(context)
        }

        // 13. Open any app by name
        if (low.startsWith("open ") && !low.contains(" and ")) {
            val appName = text.substringAfter("open ", "").trim()
            return PhoneActions.openAppByName(context, appName)
        }

        // 14. Read current screen
        if (low.contains("screen") || low.contains("what is on")) {
            return PhoneAgentAccessibilityService.instance?.dumpScreen()
                ?: "Accessibility Service not enabled yet! Tap 'Access' first."
        }

        // 15. Auto-Browser Search for live/local/date questions
        val needsLiveSearch = low.startsWith("search ") || low.startsWith("google ") ||
                low.contains("latest news") || low.contains("live score") ||
                low.contains("price of") || low.contains("holiday") ||
                low.contains("chutti") || low.contains("chut ") ||
                low.contains("school band") || low.contains("tomorrow") ||
                low.contains("today news") || low.contains("aaj ki") ||
                low.contains("kal ") || low.contains("kaun hai") || low.contains("kab hai")

        if (needsLiveSearch) {
            val query = text.removePrefix("search ").removePrefix("google ").trim()
            onStatus("Searching the web for: $query ...")
            val webResults = WebResearch.search(query, shortAnswerOnly = false)
            val ans = LocalAiEngine.generateReply(context, text, webContext = webResults, onStatus = onStatus)
            lastGeneratedContent = ans
            return ans
        }

        // 16. Everything else goes to Qwen 2.5 3B
        val ans = LocalAiEngine.generateReply(context, text, onStatus = onStatus)
        lastGeneratedContent = ans
        return ans
    }

    private fun extractMathExpression(input: String): String? {
        var s = input
            .replace("multiply by", "*")
            .replace("multiplied by", "*")
            .replace("multiply", "*")
            .replace("times", "*")
            .replace("divide by", "/")
            .replace("divided by", "/")
            .replace("divide", "/")
            .replace("plus", "+")
            .replace("minus", "-")
            .replace("add", "+")
            .replace("subtract", "-")
            .replace("×", "*")
            .replace("÷", "/")
            .replace("x", "*")

        s = s.replace(Regex("[a-zA-Z?,]"), " ").trim().replace(Regex("\\s+"), "")

        if (s.matches(Regex("[0-9.+\\-*/()]+")) && s.any { it.isDigit() } && s.any { it in "+-*/" }) {
            return s
        }
        return null
    }

    private fun evaluateExpression(expr: String): BigDecimal {
        return object {
            var pos = -1
            var ch = 0

            fun nextChar() {
                ch = if (++pos < expr.length) expr[pos].code else -1
            }

            fun eat(charToEat: Int): Boolean {
                while (ch == ' '.code) nextChar()
                if (ch == charToEat) {
                    nextChar()
                    return true
                }
                return false
            }

            fun parse(): BigDecimal {
                nextChar()
                val x = parseExpression()
                if (pos < expr.length) throw RuntimeException("Unexpected: ${ch.toChar()}")
                return x
            }

            fun parseExpression(): BigDecimal {
                var x = parseTerm()
                while (true) {
                    x = when {
                        eat('+'.code) -> x.add(parseTerm())
                        eat('-'.code) -> x.subtract(parseTerm())
                        else -> return x
                    }
                }
            }

            fun parseTerm(): BigDecimal {
                var x = parseFactor()
                while (true) {
                    x = when {
                        eat('*'.code) -> x.multiply(parseFactor())
                        eat('/'.code) -> x.divide(parseFactor(), 8, RoundingMode.HALF_UP)
                        else -> return x
                    }
                }
            }

            fun parseFactor(): BigDecimal {
                if (eat('+'.code)) return parseFactor()
                if (eat('-'.code)) return parseFactor().negate()

                val startPos = pos
                val x: BigDecimal
                if (eat('('.code)) {
                    x = parseExpression()
                    eat(')'.code)
                } else if (ch in '0'.code..'9'.code || ch == '.'.code) {
                    while (ch in '0'.code..'9'.code || ch == '.'.code) nextChar()
                    x = BigDecimal(expr.substring(startPos, pos))
                } else {
                    throw RuntimeException("Unexpected: ${ch.toChar()}")
                }
                return x
            }
        }.parse()
    }
}