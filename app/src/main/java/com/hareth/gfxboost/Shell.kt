package com.hareth.gfxboost

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Base64
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.lang.reflect.Method
import kotlin.concurrent.thread

/** ينفّذ أوامر بصلاحية shell: ربط لاسلكي داخلي، أو Shizuku، أو روت. */
object Shell {
    enum class Mode { ADB, SHIZUKU, ROOT, NONE }

    @Volatile var mode = Mode.NONE
        private set

    private lateinit var app: Context
    var onChanged: (() -> Unit)? = null

    data class Result(val code: Int, val out: String, val err: String) {
        val ok get() = code == 0
    }

    fun init(ctx: Context) {
        if (!::app.isInitialized) app = ctx.applicationContext
    }

    fun notifyChanged() {
        detect(false)
        onChanged?.invoke()
    }

    // ---------- الفحص والربط ----------

    fun shizukuAlive(): Boolean = try { Shizuku.pingBinder() } catch (_: Throwable) { false }

    fun shizukuGranted(): Boolean = try {
        shizukuAlive() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    private fun adbConnected(): Boolean =
        Build.VERSION.SDK_INT >= 30 && try { AdbManager.get(app).isConnected } catch (_: Throwable) { false }

    fun adbPaired() = app.getSharedPreferences("gfx", Context.MODE_PRIVATE).getBoolean("adb_paired", false)

    /** لازم تنطلب من ثريد خلفي. */
    fun detect(tryRoot: Boolean): Mode {
        mode = when {
            adbConnected() -> Mode.ADB
            shizukuGranted() -> Mode.SHIZUKU
            tryRoot && hasRoot() -> Mode.ROOT
            mode == Mode.ROOT -> Mode.ROOT
            else -> Mode.NONE
        }
        return mode
    }

    private fun canWriteSecure() =
        app.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /**
     * يتصل بالتصحيح اللاسلكي. إذا التطبيق عنده صلاحية WRITE_SECURE_SETTINGS
     * (ياخذها بنفسه بعد أول ربط) يشغّل التصحيح اللاسلكي بروحه بعد إعادة التشغيل.
     */
    fun connectAdb(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        return try {
            if (canWriteSecure()) {
                val on = Settings.Global.getInt(app.contentResolver, "adb_wifi_enabled", 0) == 1
                if (!on) {
                    Settings.Global.putInt(app.contentResolver, Settings.Global.ADB_ENABLED, 1)
                    Settings.Global.putInt(app.contentResolver, "adb_wifi_enabled", 1)
                    Thread.sleep(2500)
                }
            }
            val m = AdbManager.get(app)
            val ok = m.isConnected || m.autoConnect(app, 10_000)
            if (ok) {
                mode = Mode.ADB
                if (!canWriteSecure()) {
                    run("pm grant ${app.packageName} android.permission.WRITE_SECURE_SETTINGS")
                }
            }
            ok
        } catch (_: Throwable) { false }
    }

    private fun hasRoot(): Boolean = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out.contains("uid=0")
    } catch (_: Throwable) { false }

    // ---------- التنفيذ ----------

    private val newProcess: Method by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        ).apply { isAccessible = true }
    }

    private fun start(cmd: String): Process = when (mode) {
        Mode.ROOT -> Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
        Mode.SHIZUKU -> newProcess.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        else -> throw IllegalStateException("التطبيق مو مربوط — اضغط «ربط الآن»")
    }

    private fun adbExec(cmd: String): ByteArray {
        val s = AdbManager.get(app).openStream("exec:$cmd")
        val out = ByteArrayOutputStream()
        try {
            val input = s.openInputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
        } catch (_: java.io.IOException) {
            // الطرف الثاني سكّر الاتصال = انتهى الأمر
        } finally {
            try { s.close() } catch (_: Throwable) {}
        }
        return out.toByteArray()
    }

    fun run(cmd: String): Result {
        if (mode == Mode.ADB) {
            val raw = String(adbExec("( $cmd ) 2>&1; echo __RC=\$?"))
            val idx = raw.lastIndexOf("__RC=")
            val code = if (idx >= 0) raw.substring(idx + 5).trim().toIntOrNull() ?: 1 else 1
            val out = if (idx >= 0) raw.substring(0, idx) else raw
            return Result(code, out.trim(), if (code != 0) out.trim() else "")
        }
        val p = start(cmd)
        try { p.outputStream.close() } catch (_: Throwable) {}
        var err = ""
        val t = thread { err = try { p.errorStream.bufferedReader().readText() } catch (_: Throwable) { "" } }
        val out = p.inputStream.bufferedReader().readText()
        t.join()
        return Result(p.waitFor(), out.trim(), err.trim())
    }

    fun readBytes(path: String): ByteArray? {
        if (mode == Mode.ADB) {
            val b = adbExec("cat ${q(path)} 2>/dev/null")
            return if (b.isNotEmpty()) b else null
        }
        val p = start("cat ${q(path)}")
        try { p.outputStream.close() } catch (_: Throwable) {}
        val t = thread { try { p.errorStream.readBytes() } catch (_: Throwable) {} }
        val bytes = p.inputStream.readBytes()
        t.join()
        return if (p.waitFor() == 0 && bytes.isNotEmpty()) bytes else null
    }

    fun writeBytes(path: String, data: ByteArray): Boolean {
        if (mode == Mode.ADB) {
            // نكتب على دفعات base64 لأن قناة exec ما تمرر stdin بشكل مضمون
            val b64 = Base64.encodeToString(data, Base64.NO_WRAP)
            val tmp = "$path.gfxtmp"
            if (!run(": > ${q(tmp)}").ok) return false
            var i = 0
            while (i < b64.length) {
                val chunk = b64.substring(i, minOf(i + 60_000, b64.length))
                if (!run("echo '$chunk' | base64 -d >> ${q(tmp)}").ok) return false
                i += 60_000
            }
            return run("cat ${q(tmp)} > ${q(path)} && rm ${q(tmp)}").ok
        }
        val p = start("cat > ${q(path)}")
        val t = thread { try { p.inputStream.readBytes(); p.errorStream.readBytes() } catch (_: Throwable) {} }
        p.outputStream.use { it.write(data); it.flush() }
        t.join()
        return p.waitFor() == 0
    }

    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
