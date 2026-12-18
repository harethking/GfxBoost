package com.hareth.gfxboost

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import java.io.File

/** معلومات الجهاز والحرارة واقتراح أنسب إعداد. كلها بدون صلاحيات خاصة. */
object DeviceInfo {

    data class Rec(val fpsLevel: Int, val graphics: String, val note: String)

    fun soc(): String {
        val s = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}".trim() else ""
        return s.ifBlank { Build.HARDWARE }
    }

    fun ramGb(ctx: Context): Double {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return mi.totalMem / 1024.0 / 1024.0 / 1024.0
    }

    /** أعلى سرعة نواة بالجيجاهيرتز (0 إذا ما انقرت). */
    fun maxGhz(): Double {
        var best = 0L
        for (i in 0 until Runtime.getRuntime().availableProcessors()) {
            try {
                val v = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
                if (v > best) best = v
            } catch (_: Throwable) {}
        }
        return best / 1_000_000.0
    }

    fun batteryTemp(ctx: Context): Double? {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        return if (t == Int.MIN_VALUE) null else t / 10.0
    }

    /** حالة الحرارة من النظام (أندرويد 10+). */
    fun thermalText(ctx: Context): String? {
        if (Build.VERSION.SDK_INT < 29) return null
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "طبيعية"
            PowerManager.THERMAL_STATUS_LIGHT -> "دافي شوية"
            PowerManager.THERMAL_STATUS_MODERATE -> "حار — الأداء بدأ ينزل"
            PowerManager.THERMAL_STATUS_SEVERE -> "حار جداً — خفّض الإعدادات"
            else -> "خطر — وكّف اللعب"
        }
    }

    /**
     * تقدير تقريبي حسب سرعة المعالج والرام وتردد الشاشة.
     * ما يضمن الثبات؛ الهدف أعلى فريمات يكدر الجهاز يثبت عليها.
     */
    fun recommend(ctx: Context, maxHz: Float): Rec {
        val ghz = maxGhz()
        val ram = ramGb(ctx)
        var level = when {
            ghz >= 3.1 && ram >= 7.5 -> 7
            ghz >= 2.8 && ram >= 5.5 -> 6
            ghz >= 2.3 && ram >= 3.5 -> 5
            ghz >= 2.0 && ram >= 2.8 -> 4
            ghz > 0 -> 3
            else -> 4 // ما انقرت السرعة
        }
        // فريمات أعلى من تردد الشاشة ما تبين، بس تسخّن
        val screenCap = when {
            maxHz >= 119f -> 7
            maxHz >= 89f -> 6
            else -> 5
        }
        val cappedByScreen = level > screenCap
        level = minOf(level, screenCap)
        val graphics = when (level) {
            7, 6 -> "سلس (Smooth) + بدون ظلال"
            5 -> if (ghz >= 2.6) "متوازن (Balanced)" else "سلس (Smooth)"
            else -> "سلس (Smooth) + دقة منخفضة"
        }
        val note = buildString {
            append("تقدير تقريبي — جرّب وراقب الحرارة.")
            if (cappedByScreen) append(" شاشتك ${maxHz.toInt()}Hz فما ينفع أعلى من هيج.")
        }
        return Rec(level, graphics, note)
    }
}
