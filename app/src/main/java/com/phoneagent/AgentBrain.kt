package com.phoneagent

import android.content.Context
import java.math.BigDecimal
import java.math.RoundingMode

object AgentBrain {

    fun processCommand(context: Context, userText: String): String {
        val text = userText.trim()
        val low = text.lowercase()

        // 1. Casual greetings & small talk
        if (low in listOf("hi", "hello", "hey", "hry", "hru", "how are you", "yo", "sup")) {
            return when (low) {
                "hry", "hru", "how are you" -> "I'm running great! Ready to control your phone, solve math, check stats, or search the web."
                else -> "Hey! What should we do on your phone?"
            }
        }

        // 2. Universal Math Solver (supports words + huge numbers + brackets + multi-step)
        val mathExpr = extractMathExpression(low)
        if (mathExpr != null) {
            return try {
                val ans = evaluateExpression(mathExpr)
                "Answer: ${ans.stripTrailingZeros().toPlainString()}"
            } catch (_: Exception) {
                // Fall through if it wasn't valid math
                handleNonMath(context, text, low)
            }
        }

        return handleNonMath(context, text, low)
    }

    private fun handleNonMath(context: Context, text: String, low: String): String {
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

        // 9. Creative writing / freeform prompts (like "write a paragraph about bird")
        if (low.startsWith("write ") || low.startsWith("explain ") || low.startsWith("tell me a ")) {
            val savedModel = context.getSharedPreferences("phoneagent", Context.MODE_PRIVATE)
                .getString("model_uri", null)
            return if (savedModel != null) {
                "Your Qwen 2.5 3B model is saved, and we are wiring the native llama.cpp C++ engine next so prompts like \"$text\" are generated directly on your phone!"
            } else {
                "Tap 'Model' first to select your downloaded qwen2.5-3b-instruct-q4_k_m.gguf file so I can write offline responses!"
            }
        }

        // 10. Short highlighted Web Search for factual questions
        if (low.startsWith("search ") || low.startsWith("who is") || low.startsWith("what is") ||
            low.startsWith("when is") || low.startsWith("where is") ||
            low.contains("news") || low.contains("score") || low.contains("price")) {
            val query = text.removePrefix("search ").trim()
            return WebResearch.search(query, shortAnswerOnly = true)
        }

        return "Got it: \"$text\"\n\nI can help with:\n• Apps: \"open yt\" / \"open instagram\"\n• Math: \"okay what is 377+277\" or \"25*14+10\"\n• Weather: \"temperature in Lucknow\"\n• Phone stats: \"check ram / battery / temp\"\n• Timers: \"set a 5 minute timer\"\n• Web: \"search latest news\""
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

        // Remove filler words before/after numbers
        s = s.replace(Regex("[a-zA-Z?,]"), " ").trim().replace(Regex("\\s+"), "")

        // Must contain at least one digit and one operator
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