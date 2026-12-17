package com.phoneagent

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var outputView: TextView
    private var selectedModelUri: Uri? = null

    private val pickModelLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedModelUri = uri
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            outputView.text = "Model selected & saved!\nURI: $uri"
        } else {
            outputView.text = "No model file selected."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 40)
            setBackgroundColor(Color.parseColor("#0D1117"))
        }

        val title = TextView(this).apply {
            text = "PhoneAgent Control Panel"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 24)
        }

        val input = EditText(this).apply {
            hint = "App name or search query (e.g. Instagram / Lucknow)"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
        }

        val btnAccessibility = Button(this).apply {
            text = "1. Enable Accessibility Service"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }

        val btnTelemetry = Button(this).apply {
            text = "2. Check Phone Telemetry (RAM / Storage / Temp)"
            setOnClickListener { outputView.text = DeviceTelemetry.getReport(this@MainActivity) }
        }

        val btnDumpScreen = Button(this).apply {
            text = "3. Read Current Screen Elements"
            setOnClickListener {
                outputView.text = PhoneAgentAccessibilityService.instance?.dumpScreen()
                    ?: "Accessibility Service not enabled yet!"
            }
        }

        val btnSearch = Button(this).apply {
            text = "4. Free Live Web Search"
            setOnClickListener {
                val q = input.text.toString().ifBlank { "current temperature in Lucknow" }
                outputView.text = "Searching: $q ..."
                thread {
                    val res = WebResearch.search(q)
                    runOnUiThread { outputView.text = res }
                }
            }
        }

        val btnOpenApp = Button(this).apply {
            text = "5. Open App by Name"
            setOnClickListener {
                val name = input.text.toString().ifBlank { "YouTube" }
                outputView.text = PhoneActions.openAppByName(this@MainActivity, name)
            }
        }

        val btnTimer = Button(this).apply {
            text = "6. Set 1-Minute Test Timer"
            setOnClickListener {
                outputView.text = PhoneActions.setTimer(this@MainActivity, 60, "PhoneAgent Test")
            }
        }

        val btnYtUpload = Button(this).apply {
            text = "7. Share Latest Gallery Video to YouTube"
            setOnClickListener {
                outputView.text = PhoneActions.shareLatestVideoToYouTube(this@MainActivity)
            }
        }

        val btnPickModel = Button(this).apply {
            text = "8. Select Local AI Model (.gguf)"
            setOnClickListener {
                pickModelLauncher.launch(arrayOf("*/*"))
            }
        }

        outputView = TextView(this).apply {
            text = "Ready. Tap any button above to test."
            setTextColor(Color.parseColor("#C9D1D9"))
            textSize = 14f
            setPadding(0, 32, 0, 0)
        }

        listOf(title, input, btnAccessibility, btnTelemetry, btnDumpScreen, btnSearch, btnOpenApp, btnTimer, btnYtUpload, btnPickModel, outputView)
            .forEach { root.addView(it) }

        setContentView(ScrollView(this).apply { addView(root) })
    }
}