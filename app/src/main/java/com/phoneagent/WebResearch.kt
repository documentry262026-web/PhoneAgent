package com.phoneagent

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder

object WebResearch {
    private val client = OkHttpClient()

    private val weatherNoiseRegex = Regex(
        "\\b(what|is|the|current|today|todays|today's|temperature|temp|weather|mausam|mosam|" +
                "in|at|of|for|please|bro|bhai|kya|kyaa|sahi|se|likho|likhoo|batao|btaao|btaaoo|" +
                "hindi|english|hinglish|me|mein|ka|ki|ke|aaj|kaunsa|kitna|hai|bata|tell|me|" +
                "give|show|check|now)\\b",
        RegexOption.IGNORE_CASE
    )

    fun getWeather(rawQuery: String): String {
        return try {
            val cleaned = rawQuery
                .replace("?", " ")
                .replace(weatherNoiseRegex, " ")
                .trim()
                .replace(Regex("\\s+"), " ")
                .ifBlank { "Lucknow" }

            // Try cleaned text first, then fall back to the last word if multiple words remain
            val candidates = mutableListOf(cleaned)
            val words = cleaned.split(" ").filter { it.length >= 3 }
            if (words.size > 1) {
                candidates.add(words.last())
                candidates.add(words.first())
            }

            var place: JSONObject? = null
            var usedCity = cleaned

            for (candidate in candidates) {
                val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(candidate, "UTF-8")}&count=1"
                val geoBody = client.newCall(Request.Builder().url(geoUrl).build()).execute().use { it.body?.string().orEmpty() }
                val geoJson = JSONObject(geoBody)
                val results = geoJson.optJSONArray("results")
                if (results != null && results.length() > 0) {
                    place = results.getJSONObject(0)
                    usedCity = candidate
                    break
                }
            }

            if (place == null) {
                return "Could not find weather location for \"$cleaned\". Try typing just the city name, e.g. \"weather in Lucknow\"."
            }

            val name = place.optString("name", usedCity)
            val region = place.optString("admin1", "")
            val lat = place.getDouble("latitude")
            val lon = place.getDouble("longitude")

            val wxUrl = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,wind_speed_10m"
            val wxBody = client.newCall(Request.Builder().url(wxUrl).build()).execute().use { it.body?.string().orEmpty() }
            val current = JSONObject(wxBody).getJSONObject("current")
            val temp = current.getDouble("temperature_2m")
            val humidity = current.optInt("relative_humidity_2m", -1)
            val wind = current.optDouble("wind_speed_10m", 0.0)

            val placeLabel = if (region.isNotBlank()) "$name, $region" else name
            "Current temperature in $placeLabel is ${temp}°C (Humidity: $humidity%, Wind: $wind km/h)."
        } catch (e: Exception) {
            "Weather error: ${e.message}"
        }
    }

    fun search(query: String, shortAnswerOnly: Boolean = true): String {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://html.duckduckgo.com/html/?q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
                .build()
            val body = client.newCall(req).execute().use { it.body?.string().orEmpty() }
            val doc = Jsoup.parse(body)
            val results = doc.select(".result").take(3)
            if (results.isEmpty()) return "No web results found for \"$query\"."

            if (shortAnswerOnly) {
                val top = results.first()!!
                val title = top.select(".result__a").text().trim()
                val snippet = top.select(".result__snippet").text().trim()
                if (snippet.isNotEmpty()) {
                    return "$snippet\n(Source: $title)"
                }
            }

            buildString {
                appendLine("=== WEB RESULTS: $query ===")
                results.forEachIndexed { i, el ->
                    val title = el.select(".result__a").text()
                    val snippet = el.select(".result__snippet").text()
                    appendLine("${i + 1}. $title\n   $snippet")
                }
            }
        } catch (e: Exception) {
            "Search error: ${e.message}"
        }
    }
}