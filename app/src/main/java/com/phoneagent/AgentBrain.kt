package com.phoneagent

import android.content.Context

object AgentBrain {

    fun processCommand(context: Context, userText: String): String {
        val text = userText.trim()
        val low = text.lowercase()

        return when {
            // Telemetry
            low.contains("ram") || low.contains("storage") || low.contains("temp") ||
            low.contains("battery") || low.contains("cpu") || low.contains("phone info") -> {
                DeviceTelemetry.getReport(context)
            }

            // Timer
            low.contains("timer") -> {
                val mins = Regex("(\\d+)\\s*(min|minute)").find(low)?.groupValues?.get(1)?.toIntOrNull()
                val secs = Regex("(\\d+)\\s*(sec|second)").find(low)?.groupValues?.get(1)?.toIntOrNull()
                val totalSeconds = when {
                    mins != null -> mins * 60
                    secs != null -> secs
                    else -> 60
                }
                PhoneActions.setTimer(context, totalSeconds, "PhoneAgent Timer")
            }

            // Latest gallery video to YouTube
            low.contains("youtube") && (low.contains("video") || low.contains("upload") || low.contains("last")) -> {
                PhoneActions.shareLatestVideoToYouTube(context)
            }

            // Open any app by name
            low.startsWith("open ") -> {
                val appName = text.substringAfter("open ", "").trim()
                PhoneActions.openAppByName(context, appName)
            }

            // Read screen
            low.contains("screen") || low.contains("what is on") -> {
                PhoneAgentAccessibilityService.instance?.dumpScreen()
                    ?: "Accessibility Service not enabled yet! Tap 'Enable Accessibility' first."
            }

            // Live Web Search
            low.contains("weather") || low.contains("temperature in") || low.contains("search ") ||
            low.contains("news") || low.contains("score") || low.contains("who is") || low.contains("what is") -> {
                val query = text.removePrefix("search ").trim()
                WebResearch.search(query)
            }

            else -> {
                "Command received: \"$text\"\n\n" +
                "Currently active commands:\n" +
                "• \"open Instagram\" / \"open WhatsApp\"\n" +
                "• \"set a 5 minute timer\"\n" +
                "• \"check ram / storage / temp\"\n" +
                "• \"upload last video to youtube\"\n" +
                "• \"read screen\"\n" +
                "• \"weather in Lucknow\"\n\n" +
                "(Next step: plug in llama.cpp C++ engine so your Qwen 2.5 3B GGUF model handles ANY freeform task automatically!)"
            }
        }
    }
}