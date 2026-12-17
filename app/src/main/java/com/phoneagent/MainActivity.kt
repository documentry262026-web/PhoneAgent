package com.phoneagent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var chatLog: TextView
    private lateinit var chatInput: EditText
    private lateinit var scrollView: ScrollView
    private var selectedModelUri: Uri? = null

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val denied = results.filterValues { !it }.keys
        if (denied.isEmpty()) {
            appendChat("System", "All permissions (media, storage & contacts) granted!")
        } else {
            appendChat("System", "Some permissions denied: ${denied.joinToString()}")
        }
    }

    private val pickModelLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedModelUri = uri
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            getSharedPreferences("phoneagent", MODE_PRIVATE)
                .edit().putString("model_uri", uri.toString()).apply()
            appendChat("System", "Model saved!\n$uri\nNow send any prompt or automation!")
        } else {
            appendChat("System", "No model file selected.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val saved = getSharedPreferences("phoneagent", MODE_PRIVATE).getString("model_uri", null)
        if (saved != null) selectedModelUri = Uri.parse(saved)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 56, 36, 36)
            setBackgroundColor(Color.parseColor("#0D1117"))
        }

        val title = TextView(this).apply {
            text = "PhoneAgent AI"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 12)
        }

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val btnAcc = Button(this).apply {
            text = "Access"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }

        val btnModel = Button(this).apply {
            text = "Model"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { pickModelLauncher.launch(arrayOf("*/*")) }
        }

        val btnPerms = Button(this).apply {
            text = "Perms"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { askAllRuntimePermissions() }
        }

        btnRow.addView(btnAcc)
        btnRow.addView(btnModel)
        btnRow.addView(btnPerms)

        chatLog = TextView(this).apply {
            text = "Ready! Try typing:\n• open whatsapp chat for aditya and send him hello\n• set 25 dec as christmas party\n• send an email to example@gmail.com for not getting parcel\n• save note buy milk tomorrow\n• kya kal chutti hai lucknow me\n"
            setTextColor(Color.parseColor("#C9D1D9"))
            textSize = 14f
            setPadding(16, 24, 16, 24)
        }
        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(chatLog)
        }

        val inputRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chatInput = EditText(this).apply {
            hint = "Ask PhoneAgent anything..."
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnSend = Button(this).apply {
            text = "Send"
            setOnClickListener {
                val msg = chatInput.text.toString().trim()
                if (msg.isNotEmpty()) {
                    chatInput.setText("")
                    appendChat("You", msg)
                    thread {
                        val reply = AgentBrain.processCommand(
                            context = this@MainActivity,
                            userText = msg,
                            onStatus = { status ->
                                runOnUiThread { appendChat("System", status) }
                            }
                        )
                        runOnUiThread { appendChat("Agent", reply) }
                    }
                }
            }
        }
        inputRow.addView(chatInput)
        inputRow.addView(btnSend)

        root.addView(title)
        root.addView(btnRow)
        root.addView(scrollView)
        root.addView(inputRow)
        setContentView(root)

        askAllRuntimePermissions()
    }

    private fun askAllRuntimePermissions() {
        val perms = mutableListOf(Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            requestPermissionsLauncher.launch(missing.toTypedArray())
        }
    }

    private fun appendChat(sender: String, msg: String) {
        chatLog.append("\n[$sender]: $msg\n")
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }
}