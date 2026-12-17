package com.phoneagent

import android.content.Context
import java.math.BigDecimal
import java.math.RoundingMode

object AgentBrain {

    fun processCommand(
        context: Context,
        userText: String,
        onStatus: (String) -> Unit = {}
    ): String {
        val text = userText.trim()
        val low = text.lowercase()

        // 0. Always check explicit language lock commands BEFORE recording reply
        val reply = route(context, text, low, onStatus)

        // Save both turns into persistent numbered memory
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
        // 1. Language override commands (e.g. "I'm talking in hinglish but talk to me in english")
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
            return "Language mode reset to Auto—I will match whatever language you use."
        }

        // 2. Memory management & numbered message recall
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

        // 3. Casual greetings & small talk (Indian English / Hinglish friendly)
        if (low in listOf("hi", "hello", "hey", "hry", "hru", "how are you", "yo", "sup", "namaste", "kaise ho", "kya haal hai")) {
            return when {
                low in listOf("hry", "hru", "how are you") -> "I am doing great! Tell me what you want to do on your phone."
                low in listOf("kaise ho", "kya haal hai") -> "Main badhiya hoon! Bolo aaj phone par kya karna hai?"
                low == "namaste" -> "Namaste! How can I help you today?"
                else -> "Hey! What should we do on your phone?"
            }
        }

        // 4. Universal Math Solver (exact BigDecimal math)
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

    private fun handleNonMath(
        context: Context,
        text: String,
        low: String,
        onStatus: (String) -> Unit
    ): String {
        // 5. Real-time City Weather (exact degrees °C via Open-Meteo)
        if (low.contains("temperature in") || low.contains("temp in") ||
            low.contains("weather") || low.contains("mausam") || low.contains("mosam")) {
            return WebResearch.getWeather(text)
        }

        // 6. Device Telemetry
        val isTelemetry = low.contains("ram") || low.contains("storage") ||
                low.contains("battery") || low.contains("cpu") || low.contains("phone info") ||
                low == "temperature" || low == "temperature?" || low == "temp" ||
                low.contains("phone temp") || low.contains("mobile temp")
        if (isTelemetry) {
            return DeviceTelemetry.getReport(context)
        }

        // 7. Timer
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

        // 8. Latest gallery video to YouTube
        if (low.contains("youtube") && (low.contains("video") || low.contains("upload") || low.contains("last"))) {
            return PhoneActions.shareLatestVideoToYouTube(context)
        }

        // 9. Open any app by name
        if (low.startsWith("open ")) {
            val appName = text.substringAfter("open ", "").trim()
            return PhoneActions.openAppByName(context, appName)
        }

        // 10. Read current screen
        if (low.contains("screen") || low.contains("what is on")) {
            return PhoneAgentAccessibilityService.instance?.dumpScreen()
                ?: "Accessibility Service not enabled yet! Tap 'Access' first."
        }

        // 11. Explicit Web Search (English + Hinglish triggers)
        if (low.startsWith("search ") || low.startsWith("google ") ||
            low.contains("latest news") || low.contains("live score") ||
            low.contains("price of") || low.contains("kaun hai") || low.contains("kab hai")) {
            val query = text.removePrefix("search ").removePrefix("google ").trim()
            return WebResearch.search(query, shortAnswerOnly = true)
        }

        // 12. Everything else goes straight to your offline Qwen 2.5 3B AI (with memory + language lock!)
        return LocalAiEngine.generateReply(context, text, onStatus)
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