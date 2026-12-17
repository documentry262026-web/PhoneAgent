package com.phoneagent

import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder

object WebResearch {
    private val client = OkHttpClient()

    fun search(query: String): String {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://html.duckduckgo.com/html/?q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
                .build()
            val body = client.newCall(req).execute().use { it.body?.string().orEmpty() }
            val doc = Jsoup.parse(body)
            val results = doc.select(".result").take(4)
            if (results.isEmpty()) return "No search results found."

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