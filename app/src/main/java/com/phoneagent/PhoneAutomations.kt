package com.phoneagent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import java.net.URLEncoder
import java.util.Calendar
import kotlin.math.min

object PhoneAutomations {

    data class ContactChoice(val name: String, val phone: String)

    var pendingContacts: List<ContactChoice> = emptyList()
    var pendingMessage: String = ""
    var pendingAutoSend: Boolean = true
    var pendingPlatform: String = "whatsapp"

    // ----- 1. Calendar Event Automation -----
    fun addCalendarEvent(context: Context, title: String, day: Int, monthZeroBased: Int, year: Int): String {
        return try {
            val begin = Calendar.getInstance().apply {
                set(year, monthZeroBased, day, 10, 0, 0)
            }.timeInMillis
            val end = begin + (60 * 60 * 1000)

            val intent = Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, title)
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened Calendar for \"$title\" on $day/${monthZeroBased + 1}/$year."
        } catch (e: Exception) {
            "Calendar error: ${e.message}"
        }
    }

    // ----- 2. Email / Gmail Automation -----
    fun composeEmail(context: Context, toEmail: String, subject: String, body: String): String {
        return try {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:$toEmail")
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened Email draft to $toEmail with subject \"$subject\"."
        } catch (e: Exception) {
            "Email error: ${e.message}"
        }
    }

    // ----- 3. Notes Automation -----
    fun createNote(context: Context, noteText: String): String {
        return try {
            val prefs = context.getSharedPreferences("phoneagent_notes", Context.MODE_PRIVATE)
            val existing = prefs.getString("notes_list", "") ?: ""
            val updated = if (existing.isBlank()) noteText else "$existing\n---\n$noteText"
            prefs.edit().putString("notes_list", updated).apply()

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, noteText)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Save note in...").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            "Saved note locally & opened your Notes share menu."
        } catch (e: Exception) {
            "Note saved inside PhoneAgent: \"$noteText\""
        }
    }

    // ----- 4. Universal Message Dispatcher (WhatsApp, SMS, Telegram, Instagram, Share Sheet) -----
    fun sendMessageByName(
        context: Context,
        platform: String,
        contactName: String,
        message: String,
        autoSend: Boolean
    ): String {
        val cleanPlatform = platform.lowercase()

        // Non-contact platforms (Instagram / Telegram / generic share)
        if (cleanPlatform == "instagram" || cleanPlatform == "telegram" || cleanPlatform == "share") {
            return shareTextToPlatform(context, cleanPlatform, message, autoSend)
        }

        val cleanName = contactName.trim()
        val matches = findContactsByName(context, cleanName)
        if (matches.isEmpty()) {
            return "Could not find \"$cleanName\" in your Contacts. Check that Contacts permission is granted."
        }

        if (matches.size == 1) {
            clearPending()
            return dispatchToContact(context, cleanPlatform, matches[0], message, autoSend)
        }

        // Multiple matches found -> save pending and ask the user
        pendingContacts = matches.take(6)
        pendingMessage = message
        pendingAutoSend = autoSend
        pendingPlatform = cleanPlatform

        val modeLabel = if (autoSend) "auto-send" else "draft"
        val sb = StringBuilder("Found ${pendingContacts.size} contacts for \"$cleanName\":\n")
        pendingContacts.forEachIndexed { idx, c ->
            sb.appendLine("${idx + 1}. ${c.name} (${c.phone})")
        }
        sb.append("Reply with the number (or name) to $modeLabel: \"$message\"")
        return sb.toString()
    }

    fun selectPendingContact(context: Context, choiceIndexOneBased: Int): String {
        val idx = choiceIndexOneBased - 1
        if (idx < 0 || idx >= pendingContacts.size) {
            return "Please reply with a number between 1 and ${pendingContacts.size}."
        }
        val target = pendingContacts[idx]
        val msg = pendingMessage
        val autoSend = pendingAutoSend
        val platform = pendingPlatform
        clearPending()
        return dispatchToContact(context, platform, target, msg, autoSend)
    }

    fun clearPending() {
        pendingContacts = emptyList()
        pendingMessage = ""
        pendingAutoSend = true
        pendingPlatform = "whatsapp"
    }

    private fun dispatchToContact(
        context: Context,
        platform: String,
        contact: ContactChoice,
        message: String,
        autoSend: Boolean
    ): String {
        return when (platform) {
            "sms" -> openSms(context, contact, message, autoSend)
            else -> openWhatsAppChat(context, contact, message, autoSend)
        }
    }

    private fun openWhatsAppChat(
        context: Context,
        contact: ContactChoice,
        message: String,
        autoSend: Boolean
    ): String {
        return try {
            var digits = contact.phone.replace(Regex("[^0-9]"), "")
            if (digits.length == 10) digits = "91$digits"

            if (autoSend) {
                if (PhoneAgentAccessibilityService.instance != null) {
                    PhoneAgentAccessibilityService.armAutoSend("com.whatsapp")
                }
            }

            val encodedMsg = URLEncoder.encode(message, "UTF-8")
            val uri = Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=$encodedMsg")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)

            if (autoSend && PhoneAgentAccessibilityService.instance != null) {
                "Opening WhatsApp for ${contact.name} and auto-sending:\n\"$message\""
            } else if (autoSend) {
                "Opened WhatsApp for ${contact.name} with message typed in. Enable 'Access' for auto-send!"
            } else {
                "Opened WhatsApp DRAFT for ${contact.name}. Tap Send when you're ready!"
            }
        } catch (e: Exception) {
            "WhatsApp open error: ${e.message}"
        }
    }

    private fun openSms(
        context: Context,
        contact: ContactChoice,
        message: String,
        autoSend: Boolean
    ): String {
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${contact.phone}")).apply {
                putExtra("sms_body", message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            if (autoSend) {
                "Opened SMS to ${contact.name} with your message ready."
            } else {
                "Opened SMS DRAFT for ${contact.name}."
            }
        } catch (e: Exception) {
            "SMS error: ${e.message}"
        }
    }

    private fun shareTextToPlatform(
        context: Context,
        platform: String,
        message: String,
        autoSend: Boolean
    ): String {
        return try {
            val pkg = when (platform) {
                "instagram" -> "com.instagram.android"
                "telegram" -> "org.telegram.messenger"
                else -> null
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
                if (pkg != null) setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (autoSend && pkg != null && PhoneAgentAccessibilityService.instance != null) {
                PhoneAgentAccessibilityService.armAutoSend(pkg)
            }
            val targetIntent = if (pkg != null) intent else Intent.createChooser(intent, "Send via...").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(targetIntent)
            val label = platform.replaceFirstChar { it.uppercaseChar() }
            if (autoSend) "Opened $label with message ready!" else "Opened $label DRAFT with message ready!"
        } catch (e: Exception) {
            // Fallback to generic share sheet if specific app isn't installed
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(fallback, "Send via...").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            "Opened share menu with your message ready."
        }
    }

    // Fuzzy contact search (fixes typos like "adiya" / "adityaa" -> "Aditya")
    private fun findContactsByName(context: Context, query: String): List<ContactChoice> {
        val all = mutableListOf<ContactChoice>()
        val seen = mutableSetOf<String>()
        try {
            val cursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )
            cursor?.use {
                while (it.moveToNext()) {
                    val name = it.getString(0)?.trim().orEmpty()
                    val num = it.getString(1)?.trim().orEmpty()
                    val key = "$name|${num.replace(Regex("[^0-9]"), "")}"
                    if (name.isNotEmpty() && num.isNotEmpty() && seen.add(key)) {
                        all.add(ContactChoice(name, num))
                    }
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }

        val qLow = query.lowercase().trim()
        val qWords = qLow.split(Regex("\\s+")).filter { it.length >= 2 }

        // 1. Direct substring match
        val exact = all.filter { it.name.lowercase().contains(qLow) }
        if (exact.isNotEmpty()) return exact

        // 2. Multi-word match (e.g. "adiya kumar new" matches "Aditya Kumar New")
        val scored = all.map { c ->
            val cLow = c.name.lowercase()
            val cWords = cLow.split(Regex("\\s+")).filter { it.length >= 2 }
            val wordHits = qWords.count { qw ->
                cWords.any { cw -> cw == qw || editDistance(qw, cw) <= 2 }
            }
            c to wordHits
        }.filter { it.second > 0 }
            .sortedByDescending { it.second }

        return scored.map { it.first }
    }

    private fun editDistance(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = min(min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost)
            }
        }
        return dp[a.length][b.length]
    }
}