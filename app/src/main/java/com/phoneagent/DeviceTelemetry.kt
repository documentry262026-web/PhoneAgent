package com.phoneagent

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import java.io.File

object DeviceTelemetry {
    fun getReport(context: Context): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val totalRamGb = mi.totalMem / (1024.0 * 1024.0 * 1024.0)
        val freeRamGb = mi.availMem / (1024.0 * 1024.0 * 1024.0)

        val stat = StatFs(Environment.getDataDirectory().path)
        val totalStorageGb = (stat.blockCountLong * stat.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)
        val freeStorageGb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)

        val bm = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bm?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val tempC = (bm?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0

        val cpuCores = Runtime.getRuntime().availableProcessors()
        val thermalNote = readCpuThermal()

        return buildString {
            appendLine("=== DEVICE TELEMETRY ===")
            appendLine("RAM: %.2f GB free / %.2f GB total".format(freeRamGb, totalRamGb))
            appendLine("Storage: %.2f GB free / %.2f GB total".format(freeStorageGb, totalStorageGb))
            appendLine("Battery: $level% | Temp: %.1f°C".format(tempC))
            appendLine("CPU Cores: $cpuCores | $thermalNote")
        }
    }

    private fun readCpuThermal(): String {
        return try {
            val zones = File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") }
            val temps = zones?.mapNotNull {
                runCatching { File(it, "temp").readText().trim().toDouble() }.getOrNull()
            }?.filter { it in 1000.0..120000.0 }?.map { it / 1000.0 }
            if (!temps.isNullOrEmpty()) "Thermal Peak: %.1f°C".format(temps.max()) else "Thermal: battery sensor only"
        } catch (_: Exception) {
            "Thermal: restricted by Android"
        }
    }
}