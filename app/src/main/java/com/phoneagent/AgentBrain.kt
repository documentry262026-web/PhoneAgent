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

        // 1. Casual greetings & small talk (instant reply without waking LLM)
        if (low in listOf("hi", "hello", "hey", "hry", "hru", "how are you", "yo", "sup")) {
            return when (low) {
                "hry", "hru", "how are you" -> "I'm running great! Ready to control your phone, solve math, check stats, search the web, or chat offline with Qwen."
                else -> "Hey! What should we do on your phone?"
            }
        }

        // 2. Universal Math Solver (exact BigDecimal math)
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
        // 3. Real-time City Weather (exact degrees °C via Open-Meteo)
        if (low.contains("temperature in") || low.contains("temp in") ||
            low.contains("weather") || low.contains("mausam")) {
            return WebResearch.getWeather(text)
        }

        // 4. Device Telemetry
        val isTelemetry = low.contains("ram") || low.contains("storage") ||
                low.contains("battery") || low.contains("cpu") || low.contains("phone info") ||
                low == "temperature" || low == "temperature?" || low == "temp" ||
                low.contains("phone temp") || low.contains("mobile temp")
        if (isTelemetry) {
            return DeviceTelemetry.getReport(context)
        }

        // 5. Timer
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

        // 6. Latest gallery video to YouTube
        if (low.contains("youtube") && (low.contains("video") || low.contains("upload") || low.contains("last"))) {
            return PhoneActions.shareLatestVideoToYouTube(context)
        }

        // 7. Open any app by name
        if (low.startsWith("open ")) {
            val appName = text.substringAfter("open ", "").trim()
            return PhoneActions.openAppByName(context, appName)
        }

        // 8. Read current screen
        if (low.contains("screen") || low.contains("what is on")) {
            return PhoneAgentAccessibilityService.instance?.dumpScreen()
                ?: "Accessibility Service not enabled yet! Tap 'Access' first."
        }

        // 9. Explicit Web Search
        if (low.startsWith("search ") || low.startsWith("google ") ||
            low.contains("latest news") || low.contains("live score") || low.contains("price of")) {
            val query = text.removePrefix("search ").removePrefix("google ").trim()
            return WebResearch.search(query, shortAnswerOnly = true)
        }

        // 10. Everything else goes straight to your REAL offline Qwen 2.5 3B AI!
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