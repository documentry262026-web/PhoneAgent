package com.phoneagent

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.MediaStore

object PhoneActions {

    fun openAppByName(context: Context, name: String): String {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
        val match = apps.firstOrNull {
            it.loadLabel(pm).toString().contains(name, ignoreCase = true)
        } ?: return "App '$name' not found."

        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return "Cannot launch '${match.loadLabel(pm)}'."
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return "Opened ${match.loadLabel(pm)}"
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