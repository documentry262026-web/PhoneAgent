package com.phoneagent

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var outputView: TextView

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
            hint = "Type search query (e.g. temperature in Lucknow)"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
        }

        val btnAccessibility = Button(this).apply {
            text = "1. Enable Accessibility Service"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnTelemetry = Button(this).apply {
            text = "2. Check Phone Telemetry (RAM / Storage / Temp)"
            setOnClickListener {
                outputView.text = DeviceTelemetry.getReport(this@MainActivity)
            }
        }

        val btnDumpScreen = Button(this).apply {
            text = "3. Read Current Screen Elements"
            setOnClickListener {
                val svc = PhoneAgentAccessibilityService.instance
                outputView.text = svc?.dumpScreen()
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

        outputView = TextView(this).apply {
            text = "Ready. Tap any button above to test."
            setTextColor(Color.parseColor("#C9D1D9"))
            textSize = 14f
            setPadding(0, 32, 0, 0)
        }

        root.addView(title)
        root.addView(input)
        root.addView(btnAccessibility)
        root.addView(btnTelemetry)
        root.addView(btnDumpScreen)
        root.addView(btnSearch)
        root.addView(outputView)

        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
    }
}