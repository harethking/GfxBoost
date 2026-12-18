package com.hareth.gfxboost

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import io.github.muntashirakon.adb.android.AdbMdns
import kotlin.concurrent.thread

/**
 * يلكى منفذ الاقتران تلقائياً ويطلب الرمز من إشعار،
 * حتى المستخدم يكتبه وهو باقي بنافذة الاقتران بالإعدادات.
 */
class PairingService : Service() {

    companion object {
        private const val CH = "pairing"
        private const val ID = 2
        private const val ACTION_REPLY = "com.hareth.gfxboost.PAIR_REPLY"
        private const val KEY_CODE = "code"
    }

    @Volatile private var port = -1
    private var mdns: AdbMdns? = null
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CH, "ربط التطبيق", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        ServiceCompat.startForeground(
            this, ID, build("افتح «إقران الجهاز باستخدام رمز الإقران»", false),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        mdns = AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { _, p ->
            if (p > 0 && p != port) {
                port = p
                nm.notify(ID, build("لكيت نافذة الاقتران ✅ اكتب الرمز هنا", true))
            }
        }.also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_REPLY) {
            val code = RemoteInput.getResultsFromIntent(intent)
                ?.getCharSequence(KEY_CODE)?.toString()?.filter { it.isDigit() }
            if (!code.isNullOrEmpty()) thread { pair(code) }
        }
        return START_NOT_STICKY
    }

    private fun pair(code: String) {
        if (port <= 0) {
            nm.notify(ID, build("ما لكيت نافذة الاقتران — افتحها وجرّب مرة ثانية", true))
            return
        }
        nm.notify(ID, build("جاري الربط...", false))
        try {
            val m = AdbManager.get(this)
            if (!m.pair("127.0.0.1", port, code)) throw IllegalStateException()
            getSharedPreferences("gfx", MODE_PRIVATE).edit().putBoolean("adb_paired", true).apply()
            Shell.init(this)
            val ok = Shell.connectAdb()
            nm.notify(ID, done(if (ok) "تم الربط ✅ ارجع للتطبيق" else "تم الاقتران ✅ ارجع للتطبيق واضغط «ربط الآن»"))
            Shell.notifyChanged()
            stopSelf()
        } catch (e: Throwable) {
            nm.notify(ID, build("الرمز غلط أو انتهى — اطلب رمز جديد واكتبه", true))
        }
    }

    private fun build(text: String, withInput: Boolean) =
        NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("ربط GFX بوستر")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(!withInput)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .apply { if (withInput) addAction(replyAction()) }
            .build()

    private fun done(text: String) =
        NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("ربط GFX بوستر")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 3, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()

    private fun replyAction(): NotificationCompat.Action {
        val input = RemoteInput.Builder(KEY_CODE).setLabel("رمز الإقران (6 أرقام)").build()
        val flags = if (Build.VERSION.SDK_INT >= 31)
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        else PendingIntent.FLAG_UPDATE_CURRENT
        val pi = PendingIntent.getService(
            this, 1, Intent(this, PairingService::class.java).setAction(ACTION_REPLY), flags
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_stat, "اكتب الرمز", pi)
            .addRemoteInput(input).build()
    }

    override fun onDestroy() {
        try { mdns?.stop() } catch (_: Throwable) {}
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        super.onDestroy()
    }
}
