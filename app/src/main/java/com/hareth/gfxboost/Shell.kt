package com.hareth.gfxboost

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.lang.reflect.Method
import kotlin.concurrent.thread

/** ينفّذ أوامر بصلاحية shell (Shizuku) أو root. */
object Shell {
    enum class Mode { ROOT, SHIZUKU, NONE }

    @Volatile var mode = Mode.NONE
        private set

    data class Result(val code: Int, val out: String, val err: String) {
        val ok get() = code == 0
    }

    fun shizukuAlive(): Boolean = try { Shizuku.pingBinder() } catch (_: Throwable) { false }

    fun shizukuGranted(): Boolean = try {
        shizukuAlive() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    /** لازم تنطلب من ثريد خلفي (طلب الروت ممكن يوكف). */
    fun detect(tryRoot: Boolean): Mode {
        mode = when {
            shizukuGranted() -> Mode.SHIZUKU
            tryRoot && hasRoot() -> Mode.ROOT
            else -> Mode.NONE
        }
        return mode
    }

    private fun hasRoot(): Boolean = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out.contains("uid=0")
    } catch (_: Throwable) { false }

    private val newProcess: Method by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
    }

    private fun start(cmd: String): Process = when (mode) {
        Mode.ROOT -> Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
        Mode.SHIZUKU -> newProcess.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        Mode.NONE -> throw IllegalStateException("ماكو صلاحية — فعّل Shizuku أو الروت أولاً")
    }

    fun run(cmd: String): Result {
        val p = start(cmd)
        try { p.outputStream.close() } catch (_: Throwable) {}
        var err = ""
        val t = thread { err = try { p.errorStream.bufferedReader().readText() } catch (_: Throwable) { "" } }
        val out = p.inputStream.bufferedReader().readText()
        t.join()
        return Result(p.waitFor(), out.trim(), err.trim())
    }

    fun readBytes(path: String): ByteArray? {
        val p = start("cat ${q(path)}")
        try { p.outputStream.close() } catch (_: Throwable) {}
        val t = thread { try { p.errorStream.readBytes() } catch (_: Throwable) {} }
        val bytes = p.inputStream.readBytes()
        t.join()
        return if (p.waitFor() == 0 && bytes.isNotEmpty()) bytes else null
    }

    fun writeBytes(path: String, data: ByteArray): Boolean {
        val p = start("cat > ${q(path)}")
        val t = thread { try { p.inputStream.readBytes(); p.errorStream.readBytes() } catch (_: Throwable) {} }
        p.outputStream.use { it.write(data); it.flush() }
        t.join()
        return p.waitFor() == 0
    }

    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
