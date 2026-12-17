package com.phoneagent

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.MediaStore
import kotlin.math.min

object PhoneActions {

    // Common shortcuts & slang
    private val aliases = mapOf(
        "yt" to "youtube",
        "ig" to "instagram",
        "insta" to "instagram",
        "wa" to "whatsapp",
        "wp" to "whatsapp",
        "chrome" to "chrome",
        "google" to "google"
    )

    fun openAppByName(context: Context, rawName: String): String {
        val cleaned = rawName.trim().lowercase().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return "Please type an app name."

        val target = aliases[cleaned] ?: cleaned
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)

        if (apps.isEmpty()) return "No launchable apps found."

        // 1. Exact match first (fixes "google" opening "Google TV")
        val exact = apps.firstOrNull {
            it.loadLabel(pm).toString().trim().lowercase() == target
        }

        // 2. Starts-with match (e.g. "insta" -> "Instagram")
        val startsWith = exact ?: apps.firstOrNull {
            it.loadLabel(pm).toString().trim().lowercase().startsWith(target)
        }

        // 3. Contains match (shortest name wins so "Google" beats "Google TV")
        val contains = startsWith ?: apps
            .filter { it.loadLabel(pm).toString().trim().lowercase().contains(target) }
            .minByOrNull { it.loadLabel(pm).toString().length }

        // 4. Fuzzy typo match (fixes "instargam", "chrom", "whatsap", etc.)
        val best = contains ?: apps
            .map { it to editDistance(target, it.loadLabel(pm).toString().trim().lowercase()) }
            .filter { (info, dist) ->
                val maxAllowed = (info.loadLabel(pm).toString().length / 2).coerceAtLeast(2)
                dist <= maxAllowed
            }
            .minByOrNull { it.second }
            ?.first

        if (best == null) {
            return "App '$rawName' not found."
        }

        val label = best.loadLabel(pm).toString()
        val launch = pm.getLaunchIntentForPackage(best.activityInfo.packageName)
            ?: return "Cannot launch '$label'."
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return "Opened $label"
    }

    private fun editDistance(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = min(
                    min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[a.length][b.length]
    }

    fun setTimer(context: Context, seconds: Int, label: String = "PhoneAgent Timer"): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Timer set for $seconds seconds."
        } catch (e: Exception) {
            "Timer error: ${e.message}"
        }
    }

    fun shareLatestVideoToYouTube(context: Context): String {
        return try {
            val projection = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME)
            val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"
            val cursor = context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection, null, null, sortOrder
            )
            cursor?.use {
                if (it.moveToFirst()) {
                    val id = it.getLong(it.getColumnIndexOrThrow(MediaStore.Video.Media._ID))
                    val name = it.getString(it.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME))
                    val uri = android.content.ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id
                    )
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "video/*"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        setPackage("com.google.android.youtube")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(share)
                    return "Opened YouTube upload with: $name"
                }
            }
            "No videos found in gallery (grant Media permission)."
        } catch (e: Exception) {
            "Video share error: ${e.message}"
        }
    }
}