package com.hareth.gfxboost

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var txtMode: TextView
    private lateinit var txtFps: TextView
    private lateinit var txtRes: TextView
    private lateinit var txtHz: TextView
    private lateinit var txtLog: TextView
    private lateinit var spGame: Spinner
    private lateinit var spFps: Spinner

    private var games: List<String> = emptyList()
    private val levels = SaveEditor.LEVELS.keys.toList()
    private val prefs by lazy { getSharedPreferences("gfx", MODE_PRIVATE) }

    private val binderListener = Shizuku.OnBinderReceivedListener { refreshMode(false) }
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refreshMode(false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        txtMode = findViewById(R.id.txtMode)
        txtFps = findViewById(R.id.txtFps)
        txtRes = findViewById(R.id.txtRes)
        txtHz = findViewById(R.id.txtHz)
        txtLog = findViewById(R.id.txtLog)
        spGame = findViewById(R.id.spGame)
        spFps = findViewById(R.id.spFps)

        setupGames()
        spFps.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            levels.map { SaveEditor.LEVELS[it] })
        spFps.setSelection(levels.indexOf(6))
        showSupportedHz()
        showDevice()
        if (!BuildConfig.FILE_EDIT) findViewById<android.view.View>(R.id.cardFps).visibility = android.view.View.GONE

        btn(R.id.btnConnect) { connect() }
        btn(R.id.btnApplyRec) { applyRecommended() }
        btn(R.id.btnGetShizuku) {
            startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api")))
        }
        btn(R.id.btnLaunch) { launchGame() }
        btn(R.id.btnReadFps) { readFps() }
        btn(R.id.btnApplyFps) { confirmApplyFps() }
        btn(R.id.btnRestoreFps) { restoreFps() }
        btn(R.id.btnIpad43) { applyAspect(4, 3) }
        btn(R.id.btnIpad1610) { applyAspect(16, 10) }
        btn(R.id.btnResReset) { resetResolution() }
        btn(R.id.btnMaxHz) { forceMaxHz() }
        btn(R.id.btnHzReset) { resetHz() }
        btn(R.id.btnBoostOn) { gameBoost(true) }
        btn(R.id.btnBoostOff) { gameBoost(false) }
        btn(R.id.btnCleanRam) { cleanRam() }
        btn(R.id.btnOverlayOn) { startOverlay() }
        btn(R.id.btnOverlayOff) { stopService(Intent(this, FpsOverlayService::class.java)); log("العداد انخفى") }

        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addRequestPermissionResultListener(permListener)
        refreshMode(true)
    }

    override fun onResume() {
        super.onResume()
        showTemp()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeRequestPermissionResultListener(permListener)
        super.onDestroy()
    }

    // ---------- أدوات ----------

    private fun btn(id: Int, action: () -> Unit) = findViewById<Button>(id).setOnClickListener { action() }

    private fun log(msg: String) = runOnUiThread {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        txtLog.text = "[$t] $msg\n" + txtLog.text.toString().take(3000)
    }

    /** ينفّذ شغلة بالخلفية بعد التأكد من الصلاحية. */
    private fun bg(task: () -> Unit) {
        if (Shell.mode == Shell.Mode.NONE) {
            log("❌ ماكو صلاحية. اضغط «ربط Shizuku / روت» أولاً")
            return
        }
        thread {
            try { task() } catch (e: Throwable) { log("❌ خطأ: ${e.message}") }
        }
    }

    private fun currentPkg(): String? = games.getOrNull(spGame.selectedItemPosition)

    // ---------- الصلاحية ----------

    private fun refreshMode(tryRoot: Boolean) = thread {
        val m = Shell.detect(tryRoot)
        runOnUiThread {
            txtMode.text = when (m) {
                Shell.Mode.SHIZUKU -> "✅ متصل عن طريق Shizuku"
                Shell.Mode.ROOT -> "✅ متصل بالروت"
                Shell.Mode.NONE -> if (Shell.shizukuAlive()) "⚠ Shizuku شغال بس ما انطت الصلاحية"
                else "❌ غير متصل — شغّل Shizuku (تصحيح لاسلكي) أو استخدم روت"
            }
        }
        if (m != Shell.Mode.NONE) showResolution()
    }

    private fun connect() {
        if (Shell.shizukuAlive() && !Shell.shizukuGranted()) {
            if (Shizuku.isPreV11()) log("نسخة Shizuku قديمة، حدّثها")
            else Shizuku.requestPermission(100)
            return
        }
        refreshMode(true)
        if (!Shell.shizukuAlive()) {
            AlertDialog.Builder(this)
                .setTitle("تشغيل Shizuku")
                .setMessage(
                    "1. نزّل تطبيق Shizuku من كوكل بلي.\n" +
                        "2. فعّل خيارات المطور (اضغط 7 مرات على رقم الإصدار).\n" +
                        "3. فعّل «تصحيح الأخطاء اللاسلكي» وخلي الواي فاي شغال.\n" +
                        "4. افتح Shizuku ← اضغط «بدء عبر تصحيح الأخطاء اللاسلكي» واتبع خطوات الاقتران.\n" +
                        "5. ارجع هنا واضغط «ربط» ووافق على الصلاحية.\n\n" +
                        "أندرويد 10 وأقل: شغّل Shizuku مرة وحدة من الكمبيوتر بأمر adb الموجود داخل تطبيق Shizuku، ويبقى شغال لحد ما تطفي الجهاز.\n\n" +
                        "إذا جهازك عليه روت، التطبيق يستخدمه مباشرة."
                )
                .setPositiveButton("تمام", null)
                .show()
        }
    }

    // ---------- الجهاز ----------

    private fun showDevice() {
        val ghz = DeviceInfo.maxGhz()
        val ram = DeviceInfo.ramGb(this)
        val hz = supportedHz().maxOrNull() ?: 60f
        findViewById<TextView>(R.id.txtDevice).text =
            "${Build.MANUFACTURER} ${Build.MODEL} • أندرويد ${Build.VERSION.RELEASE}\n" +
                "المعالج: ${DeviceInfo.soc()} • ${Runtime.getRuntime().availableProcessors()} أنوية" +
                (if (ghz > 0) String.format(Locale.US, " • %.2fGHz", ghz) else "") + "\n" +
                String.format(Locale.US, "الرام: %.1fGB • الشاشة حتى %dHz", ram, hz.toInt())
        val rec = DeviceInfo.recommend(this, hz)
        val fpsTxt = if (BuildConfig.FILE_EDIT) SaveEditor.LEVELS[rec.fpsLevel]
        else SaveEditor.LEVELS[rec.fpsLevel] + " (من داخل اللعبة إذا متاح)"
        findViewById<TextView>(R.id.txtRec).text =
            "الإعداد المقترح: $fpsTxt\nالجرافيك: ${rec.graphics}\n${rec.note}"
    }

    private fun showTemp() {
        val b = DeviceInfo.batteryTemp(this)
        val th = DeviceInfo.thermalText(this)
        findViewById<TextView>(R.id.txtTemp).text = "الحرارة: " +
            (if (b != null) String.format(Locale.US, "البطارية %.1f°C", b) else "—") +
            (if (th != null) " • $th" else "")
    }

    /** يضبط اختيار الفريمات على المقترح ويشغّل وضع اللعب وأعلى تردد. */
    private fun applyRecommended() {
        val rec = DeviceInfo.recommend(this, supportedHz().maxOrNull() ?: 60f)
        spFps.setSelection(levels.indexOf(rec.fpsLevel))
        log("المقترح: ${SaveEditor.LEVELS[rec.fpsLevel]} — خلي الجرافيك ${rec.graphics} من داخل اللعبة")
        if (Shell.mode == Shell.Mode.NONE) { log("للتطبيق الكامل اربط Shizuku أو روت"); return }
        gameBoost(true)
        forceMaxHz()
        if (BuildConfig.FILE_EDIT) confirmApplyFps()
    }

    // ---------- اللعبة ----------

    private fun setupGames() {
        val installed = SaveEditor.PACKAGES.keys.filter { isInstalled(it) }
        games = installed.ifEmpty { SaveEditor.PACKAGES.keys.toList() }
        spGame.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            games.map { SaveEditor.PACKAGES[it] + if (it in installed) " ✓" else "" })
        if (installed.isEmpty()) log("ما لكيت ببجي منصّبة — اختار النسخة يدوياً")
    }

    private fun isInstalled(pkg: String) = try {
        packageManager.getPackageInfo(pkg, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }

    private fun launchGame() {
        val pkg = currentPkg() ?: return
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) startActivity(i) else log("اللعبة مو منصّبة")
    }

    // ---------- الفريمات ----------

    private fun levelName(v: Int) = SaveEditor.LEVELS[v] ?: "قيمة غير معروفة ($v)"

    private fun readFps() = bg {
        val pkg = currentPkg() ?: return@bg
        val data = Shell.readBytes(SaveEditor.savePath(pkg))
        if (data == null) {
            log("❌ ما لكيت Active.sav — شغّل اللعبة، غيّر أي إعداد جرافيك، وسكرها")
            return@bg
        }
        val v = SaveEditor.readLevel(data)
        runOnUiThread {
            txtFps.text = if (v == null) "الفريمات الحالية بالملف: ما انلكت الخاصية"
            else "الفريمات الحالية بالملف: ${levelName(v)} — رقم $v"
        }
        log(if (v == null) "⚠ الملف موجود بس ما بيه FPSLevel" else "القيمة الحالية = $v")
    }

    private fun confirmApplyFps() {
        AlertDialog.Builder(this)
            .setTitle("تأكيد")
            .setMessage("راح تنسكر اللعبة ويتعدل ملفها إلى ${SaveEditor.LEVELS[levels[spFps.selectedItemPosition]]}.\nتعديل ملفات اللعبة ممكن يسبب حظر الحساب. تكمل؟")
            .setPositiveButton("كمّل") { _, _ -> applyFps() }
            .setNegativeButton("لا", null)
            .show()
    }

    private fun applyFps() = bg {
        val pkg = currentPkg() ?: return@bg
        val level = levels[runOnUiThreadResult { spFps.selectedItemPosition }]
        val path = SaveEditor.savePath(pkg)
        val bak = SaveEditor.backupPath(pkg)

        Shell.run("am force-stop $pkg")
        val data = Shell.readBytes(path)
        if (data == null) {
            log("❌ ما لكيت Active.sav — شغّل اللعبة مرة وسكرها")
            return@bg
        }
        Shell.run("[ -f ${Shell.q(bak)} ] || cp ${Shell.q(path)} ${Shell.q(bak)}")

        val edited = SaveEditor.setLevel(data, level)
        if (edited == null) {
            log("❌ ما لكيت FPSLevel بالملف — غيّر الفريمات من داخل اللعبة مرة وارجع")
            return@bg
        }
        if (!Shell.writeBytes(path, edited)) {
            log("❌ فشلت الكتابة على الملف")
            return@bg
        }
        val check = Shell.readBytes(path)?.let { SaveEditor.readLevel(it) }
        if (check == level) {
            log("✅ انطبقت الفريمات: ${levelName(level)}. افتح اللعبة وتأكد من الإعدادات")
            runOnUiThread { txtFps.text = "الفريمات الحالية بالملف: ${levelName(level)} — رقم $level" }
        } else {
            log("⚠ الكتابة صارت بس القراءة رجعت $check")
        }
    }

    private fun restoreFps() = bg {
        val pkg = currentPkg() ?: return@bg
        val bak = SaveEditor.backupPath(pkg)
        Shell.run("am force-stop $pkg")
        val r = Shell.run("[ -f ${Shell.q(bak)} ] && cat ${Shell.q(bak)} > ${Shell.q(SaveEditor.savePath(pkg))}")
        log(if (r.ok) "✅ رجع الملف الأصلي" else "❌ ماكو نسخة احتياطية")
    }

    private fun <T> runOnUiThreadResult(block: () -> T): T {
        var res: T? = null
        val lock = Object()
        var done = false
        runOnUiThread { synchronized(lock) { res = block(); done = true; lock.notifyAll() } }
        synchronized(lock) { while (!done) lock.wait() }
        @Suppress("UNCHECKED_CAST")
        return res as T
    }

    // ---------- منظور آيباد ----------

    private fun physicalSize(): Pair<Int, Int>? {
        val out = Shell.run("wm size").out
        val m = Regex("Physical size:\\s*(\\d+)x(\\d+)").find(out) ?: return null
        val a = m.groupValues[1].toInt()
        val b = m.groupValues[2].toInt()
        return minOf(a, b) to maxOf(a, b)
    }

    private fun showResolution() {
        val out = try { Shell.run("wm size").out } catch (_: Throwable) { return }
        runOnUiThread { txtRes.text = "الدقة: " + out.replace("\n", " | ") }
    }

    private fun applyAspect(longPart: Int, shortPart: Int) = bg {
        val (w, _) = physicalSize() ?: run { log("❌ ما كدرت أقرا دقة الشاشة"); return@bg }
        var h = w * longPart / shortPart
        if (h % 2 == 1) h++
        val r = Shell.run("wm size ${w}x$h")
        if (!r.ok) { log("❌ ${r.err}"); return@bg }
        log("✅ الدقة صارت ${w}x$h ($longPart:$shortPart)")
        showResolution()
        runOnUiThread { askKeepResolution() }
    }

    private fun askKeepResolution() {
        var timer: CountDownTimer? = null
        val dlg = AlertDialog.Builder(this)
            .setTitle("تبقي الدقة الجديدة؟")
            .setMessage("ترجع تلقائياً خلال 15 ثانية")
            .setCancelable(false)
            .setPositiveButton("أبقيها") { _, _ -> timer?.cancel(); log("انحفظت الدقة") }
            .setNegativeButton("رجّعها") { _, _ -> timer?.cancel(); resetResolution() }
            .create()
        dlg.show()
        timer = object : CountDownTimer(15_000, 1_000) {
            override fun onTick(ms: Long) { dlg.setMessage("ترجع تلقائياً خلال ${ms / 1000 + 1} ثانية") }
            override fun onFinish() { if (dlg.isShowing) { dlg.dismiss(); resetResolution() } }
        }.start()
    }

    private fun resetResolution() = bg {
        Shell.run("wm size reset; wm density reset")
        log("✅ الدقة رجعت للأصل")
        showResolution()
    }

    // ---------- تردد الشاشة ----------

    @Suppress("DEPRECATION")
    private fun supportedHz(): List<Float> {
        val d = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
        return d?.supportedModes?.map { it.refreshRate }?.distinct()?.sorted() ?: emptyList()
    }

    private fun showSupportedHz() {
        val list = supportedHz()
        txtHz.text = "الترددات المدعومة: " + if (list.isEmpty()) "—" else list.joinToString(" / ") { "${it.toInt()}Hz" }
    }

    private fun forceMaxHz() = bg {
        val max = supportedHz().maxOrNull() ?: 60f
        if (max <= 61f) log("⚠ شاشتك تدعم 60Hz بس، ما راح يتغير شي")
        if (!prefs.contains("samsung_mode")) {
            prefs.edit().putString("samsung_mode", Shell.run("settings get secure refresh_rate_mode").out).apply()
        }
        val hz = String.format(Locale.US, "%.1f", max)
        Shell.run(
            "settings put system peak_refresh_rate $hz; " +
                "settings put system min_refresh_rate $hz; " +
                "settings put system user_refresh_rate $hz 2>/dev/null; " +
                "settings put secure refresh_rate_mode 2 2>/dev/null; " +
                "settings put system miui_refresh_rate ${max.toInt()} 2>/dev/null; " +
                "settings put global oneplus_screen_refresh_rate 0 2>/dev/null"
        )
        log("✅ التردد انجبر على ${max.toInt()}Hz")
    }

    private fun resetHz() = bg {
        val old = prefs.getString("samsung_mode", "null")
        val samsung = if (old.isNullOrBlank() || old == "null") "settings delete secure refresh_rate_mode"
        else "settings put secure refresh_rate_mode $old"
        Shell.run(
            "settings delete system min_refresh_rate; settings delete system peak_refresh_rate; " +
                "settings delete system user_refresh_rate 2>/dev/null; $samsung 2>/dev/null; " +
                "settings delete system miui_refresh_rate 2>/dev/null; " +
                "settings delete global oneplus_screen_refresh_rate 2>/dev/null"
        )
        prefs.edit().remove("samsung_mode").apply()
        log("✅ التردد رجع افتراضي")
    }

    // ---------- وضع اللعب ----------

    private fun gameBoost(on: Boolean) = bg {
        val pkg = currentPkg() ?: "com.tencent.ig"
        val scale = if (on) "0" else "1"
        Shell.run(
            "settings put global window_animation_scale $scale; " +
                "settings put global transition_animation_scale $scale; " +
                "settings put global animator_duration_scale $scale; " +
                "cmd game mode ${if (on) "performance" else "standard"} $pkg 2>/dev/null; " +
                "cmd power set-fixed-performance-mode-enabled $on 2>/dev/null; " +
                if (on) "am kill-all" else "true"
        )
        log(if (on) "✅ وضع اللعب اشتغل" else "✅ وضع اللعب انطفى")
    }

    private fun cleanRam() = bg {
        val before = Shell.run("grep MemAvailable /proc/meminfo").out
        Shell.run("am kill-all")
        if (Shell.mode == Shell.Mode.ROOT) Shell.run("sync; echo 3 > /proc/sys/vm/drop_caches")
        val after = Shell.run("grep MemAvailable /proc/meminfo").out
        fun mb(s: String) = Regex("(\\d+)").find(s)?.value?.toLongOrNull()?.div(1024) ?: 0L
        log("✅ تنظف الرام: ${mb(before)}MB ← ${mb(after)}MB متاح")
    }

    // ---------- العداد ----------

    private fun startOverlay() {
        if (Shell.mode == Shell.Mode.NONE) { log("❌ لازم صلاحية Shizuku أو روت للعداد"); return }
        if (!Settings.canDrawOverlays(this)) {
            log("اسمح للتطبيق بالظهور فوق التطبيقات الأخرى، وارجع اضغط «إظهار»")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 5)
        ContextCompat.startForegroundService(this,
            Intent(this, FpsOverlayService::class.java).putExtra("pkg", currentPkg() ?: "com.tencent.ig"))
        log("✅ العداد ظهر")
    }
}
