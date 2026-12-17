package com.phoneagent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import java.net.URLEncoder
import java.util.Calendar

object PhoneAutomations {

    // Stores pending WhatsApp choices if multiple people share a name (e.g. 2 Adityas)
    data class ContactChoice(val name: String, val phone: String)
    var pendingContacts: List<ContactChoice> = emptyList()
    var pendingWhatsAppMessage: String = ""

    // ----- 1. Calendar Event Automation -----
    fun addCalendarEvent(context: Context, title: String, day: Int, monthZeroBased: Int, year: Int): String {
        return try {
            val begin = Calendar.getInstance().apply {
                set(year, monthZeroBased, day, 10, 0, 0)
            }.timeInMillis
            val end = begin + (60 * 60 * 1000) // 1 hour

            val intent = Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, title)
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened Calendar to add \"$title\" on $day/${monthZeroBased + 1}/$year."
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

    // ----- 3. Notes Automation (opens default note app or shares text) -----
    fun createNote(context: Context, noteText: String): String {
        return try {
            // Also save a backup copy inside PhoneAgent local prefs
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
            "Saved note locally & opened share sheet to save in your Notes app."
        } catch (e: Exception) {
            "Note saved inside PhoneAgent: \"$noteText\""
        }
    }

    // ----- 4. WhatsApp Smart Contact Lookup (handles multiple Adityas!) -----
    fun sendWhatsAppByName(context: Context, contactName: String, message: String): String {
        val matches = findContactsByName(context, contactName)
        if (matches.isEmpty()) {
            return "Could not find \"$contactName\" in your contacts (make sure Contacts permission is granted)."
        }

        if (matches.size == 1) {
            pendingContacts = emptyList()
            pendingWhatsAppMessage = ""
            return openWhatsAppChat(context, matches[0].name, matches[0].phone, message)
        }

        // Multiple matches found! Save them and ask the user which one to message.
        pendingContacts = matches.take(6)
        pendingWhatsAppMessage = message
        val sb = StringBuilder("I found ${pendingContacts.size} contacts matching \"$contactName\":\n")
        pendingContacts.forEachIndexed { idx, c ->
            sb.appendLine("${idx + 1}. ${c.name} (${c.phone})")
        }
        sb.append("Reply with the number (e.g. 1 or 2) to open WhatsApp and send \"$message\".")
        return sb.toString()
    }

    fun selectPendingWhatsAppContact(context: Context, choiceIndexOneBased: Int): String {
        val idx = choiceIndexOneBased - 1
        if (idx < 0 || idx >= pendingContacts.size) {
            return "Invalid choice. Reply with a number between 1 and ${pendingContacts.size}."
        }
        val target = pendingContacts[idx]
        val msg = pendingWhatsAppMessage
        pendingContacts = emptyList()
        pendingWhatsAppMessage = ""
        return openWhatsAppChat(context, target.name, target.phone, msg)
    }

    private fun openWhatsAppChat(context: Context, name: String, rawPhone: String, message: String): String {
        return try {
            var digits = rawPhone.replace(Regex("[^0-9]"), "")
            // If Indian 10-digit number without country code, add 91
            if (digits.length == 10) digits = "91$digits"
            val encodedMsg = URLEncoder.encode(message, "UTF-8")
            val uri = Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=$encodedMsg")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened WhatsApp chat for $name with \"$message\" ready to send!"
        } catch (e: Exception) {
            "WhatsApp error: ${e.message}"
        }
    }

    private fun findContactsByName(context: Context, query: String): List<ContactChoice> {
        val results = mutableListOf<ContactChoice>()
        val seen = mutableSetOf<String>()
        return try {
            val cursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$query%"),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )
            cursor?.use {
                while (it.moveToNext()) {
                    val name = it.getString(0)?.trim().orEmpty()
                    val num = it.getString(1)?.trim().orEmpty()
                    val key = "$name|${num.replace(Regex("[^0-9]"), "")}"
                    if (name.isNotEmpty() && num.isNotEmpty() && seen.add(key)) {
                        results.add(ContactChoice(name, num))
                    }
                }
            }
            results
        } catch (_: Exception) {
            emptyList()
        }
    }
}