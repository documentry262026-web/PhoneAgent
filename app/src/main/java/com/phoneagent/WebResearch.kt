package com.phoneagent

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder

object WebResearch {
    private val client = OkHttpClient()

    fun getWeather(rawCity: String): String {
        return try {
            val city = rawCity
                .replace(Regex("(?i)(what is|the|current|today|today's|temperature|temp|weather|mausam|in|at|of|please|\\?)"), " ")
                .trim()
                .replace(Regex("\\s+"), " ")
                .ifBlank { "Lucknow" }

            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(city, "UTF-8")}&count=1"
            val geoBody = client.newCall(Request.Builder().url(geoUrl).build()).execute().use { it.body?.string().orEmpty() }
            val geoJson = JSONObject(geoBody)
            val results = geoJson.optJSONArray("results")
            if (results == null || results.length() == 0) {
                return "Could not find weather location for \"$city\"."
            }

            val place = results.getJSONObject(0)
            val name = place.optString("name", city)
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