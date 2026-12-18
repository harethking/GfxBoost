package com.hareth.gfxboost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlin.concurrent.thread

/** عداد فريمات يقرأ عدّاد إطارات SurfaceFlinger كل ثانية. */
class FpsOverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var tv: TextView
    @Volatile private var running = true
    @Volatile private var pkg = "com.tencent.ig"
    private var useLatency = false
    private var failCount = 0
    private var layer: String? = null
    private var layerCheckedAt = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra("pkg")?.let { pkg = it; layer = null }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        tv = TextView(this).apply {
            text = "FPS --"
            textSize = 13f
            setTextColor(Color.GREEN)
            setBackgroundColor(0x99000000.toInt())
            setPadding(14, 4, 14, 4)
        }
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24; y = 24
        }
        wm.addView(tv, lp)

        thread {
            var last = -1L
            var lastT = 0L
            while (running) {
                var fps: Long? = null
                if (!useLatency) {
                    val c = frameCounter()
                    val now = System.currentTimeMillis()
                    if (c < 0) {
                        if (++failCount >= 2) useLatency = true // أندرويد 14+ غالباً
                    } else if (last >= 0 && c >= last && now > lastT) {
                        fps = (c - last) * 1000 / (now - lastT)
                    }
                    last = c; lastT = now
                } else {
                    fps = layerFps()?.toLong()
                }
                val temp = DeviceInfo.batteryTemp(this)
                val tTxt = if (temp != null) String.format(java.util.Locale.US, "  %.0f°C", temp) else ""
                val f = fps
                tv.post {
                    if (f != null) {
                        tv.text = "FPS $f$tTxt"
                        tv.setTextColor(if (f >= 55) Color.GREEN else if (f >= 30) Color.YELLOW else Color.RED)
                    } else {
                        tv.text = "FPS --$tTxt"
                        tv.setTextColor(Color.LTGRAY)
                    }
                    if (temp != null && temp >= 45) tv.setTextColor(Color.RED)
                }
                try { Thread.sleep(1000) } catch (_: InterruptedException) { break }
            }
        }
    }

    /** الطريقة الثانية: يحسب إطارات طبقة اللعبة خلال آخر ثانية. */
    private fun layerFps(): Int? = try {
        val now = System.currentTimeMillis()
        if (layer == null || now - layerCheckedAt > 5000) {
            layerCheckedAt = now
            val list = Shell.run("dumpsys SurfaceFlinger --list").out.lines().map { it.trim() }
            layer = list.firstOrNull { it.contains(pkg) && it.contains("SurfaceView") && !it.contains("Background") }
                ?: list.firstOrNull { it.contains(pkg) }
        }
        val l = layer
        if (l == null) null else {
            val ts = Shell.run("dumpsys SurfaceFlinger --latency ${Shell.q(l)}").out.lines().drop(1)
                .mapNotNull { it.trim().split(Regex("\\s+")).getOrNull(1)?.toLongOrNull() }
                .filter { it in 1 until Long.MAX_VALUE }
            val nowNs = System.nanoTime() // نفس ساعة CLOCK_MONOTONIC
            ts.count { it > nowNs - 1_000_000_000L }
        }
    } catch (_: Throwable) { null }

    private fun frameCounter(): Long = try {
        val out = Shell.run("service call SurfaceFlinger 1013").out
        Regex("Parcel\\(\\s*([0-9a-fA-F]+)").find(out)?.groupValues?.get(1)?.toLong(16) ?: -1
    } catch (_: Throwable) { -1 }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("fps", "عداد الفريمات", NotificationManager.IMPORTANCE_LOW))
        }
        val n: Notification = NotificationCompat.Builder(this, "fps")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("عداد الفريمات شغال")
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, 1, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
    }

    override fun onDestroy() {
        running = false
        try { wm.removeView(tv) } catch (_: Throwable) {}
        super.onDestroy()
    }
}
