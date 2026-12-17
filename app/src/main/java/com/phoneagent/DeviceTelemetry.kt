package com.phoneagent

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import java.io.File
import java.util.Locale

object DeviceTelemetry {
    fun getReport(context: Context): String {
        val sb = StringBuilder()
        sb.appendLine("=== DEVICE TELEMETRY ===")

        // Phone info
        sb.appendLine("Model: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")

        // RAM
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val totalRamGb = mi.totalMem / (1024.0 * 1024.0 * 1024.0)
            val freeRamGb = mi.availMem / (1024.0 * 1024.0 * 1024.0)
            sb.appendLine(String.format(Locale.US, "RAM: %.2f GB free / %.2f GB total", freeRamGb, totalRamGb))
        } catch (e: Exception) {
            sb.appendLine("RAM: unavailable (${e.javaClass.simpleName})")
        }

        // Storage
        try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val totalStorageGb = (stat.blockCountLong * stat.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)
            val freeStorageGb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)
            sb.appendLine(String.format(Locale.US, "Storage: %.2f GB free / %.2f GB total", freeStorageGb, totalStorageGb))
        } catch (e: Exception) {
            sb.appendLine("Storage: unavailable (${e.javaClass.simpleName})")
        }

        // Battery & Temperature
        try {
            val bm = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = bm?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val tempC = (bm?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
            val rawVoltage = bm?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
            val voltage = if (rawVoltage in 1..100) rawVoltage * 1000 else rawVoltage
            val status = bm?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = if (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL) "Charging" else "Not charging"
            sb.appendLine(String.format(Locale.US, "Battery: %d%% (%s) | %.1f°C | %dmV", level, charging, tempC, voltage))
        } catch (e: Exception) {
            sb.appendLine("Battery: unavailable (${e.javaClass.simpleName})")
        }

        // CPU & Thermal
        val cpuCores = Runtime.getRuntime().availableProcessors()
        sb.appendLine("CPU Cores: $cpuCores | ${readCpuThermal(context)}")

        return sb.toString()
    }

    private fun readCpuThermal(context: Context): String {
        try {
            val dir = File("/sys/class/thermal")
            if (dir.exists() && dir.canRead()) {
                val zones = dir.listFiles { f -> f.name.startsWith("thermal_zone") }
                val temps = zones?.mapNotNull {
                    try {
                        File(it, "temp").readText().trim().toDoubleOrNull()
                    } catch (_: Exception) { null }
                }?.filter { it in 1000.0..120000.0 }?.map { it / 1000.0 }

                if (!temps.isNullOrEmpty()) {
                    return String.format(Locale.US, "Thermal Peak: %.1f°C", temps.max())
                }
            }
        } catch (_: Exception) {}

        // Safe fallback using Android PowerManager thermal status
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                val state = when (pm.currentThermalStatus) {
                    PowerManager.THERMAL_STATUS_NONE -> "Normal"
                    PowerManager.THERMAL_STATUS_LIGHT -> "Warm (Light)"
                    PowerManager.THERMAL_STATUS_MODERATE -> "Warm (Moderate)"
                    PowerManager.THERMAL_STATUS_SEVERE -> "Hot (Severe)"
                    else -> "Status ${pm.currentThermalStatus}"
                }
                "Thermal: $state"
            } catch (_: Exception) {
                "Thermal: battery sensor only"
            }
        } else {
            "Thermal: battery sensor only"
        }
    }
}