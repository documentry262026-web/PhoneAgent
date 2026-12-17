package com.phoneagent

import android.content.Context
import java.math.BigDecimal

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

        // 2. Built-in exact Math Calculator (fixes 26729197373+11873736363 -> Truecaller)
        val mathMatch = Regex("^\\s*(?:what is|calculate|solve)?\\s*(\\d+(?:\\.\\d+)?)\\s*([+\\-*/x×÷])\\s*(\\d+(?:\\.\\d+)?)\\s*\\??\\s*$")
            .find(low)
        if (mathMatch != null) {
            return try {
                val a = BigDecimal(mathMatch.groupValues[1])
                val op = mathMatch.groupValues[2]
                val b = BigDecimal(mathMatch.groupValues[3])
                val ans = when (op) {
                    "+" -> a.add(b)
                    "-" -> a.subtract(b)
                    "*", "x", "×" -> a.multiply(b)
                    "/", "÷" -> if (b.compareTo(BigDecimal.ZERO) == 0) return "Cannot divide by zero!" else a.divide(b, 6, java.math.RoundingMode.HALF_UP)
                    else -> return "Unsupported operator."
                }
                "Answer: ${ans.stripTrailingZeros().toPlainString()}"
            } catch (e: Exception) {
                "Math error: ${e.message}"
            }
        }

        // 3. City / Weather search MUST come BEFORE device telemetry!
        val isCityTemp = (low.contains("temperature in") || low.contains("temp in") ||
                low.contains("weather") || low.contains("mausam"))
        if (isCityTemp) {
            return WebResearch.search(text)
        }

        // 4. Device Telemetry (only when asking about phone/battery/ram/storage/cpu)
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

        // 9. Live Web Search for general questions
        if (low.startsWith("search ") || low.startsWith("who is") || low.startsWith("what is") ||
            low.startsWith("when is") || low.startsWith("where is") ||
            low.contains("news") || low.contains("score") || low.contains("price")) {
            val query = text.removePrefix("search ").trim()
            return WebResearch.search(query)
        }

        return "Got it: \"$text\"\n\nI can help with:\n• Apps: \"open instagram\"\n• Math: \"26729197373+11873736363\"\n• Weather: \"temperature in Lucknow\"\n• Phone stats: \"check ram / battery / temp\"\n• Timers: \"set a 5 minute timer\"\n• Web: \"search latest news\""
    }
}