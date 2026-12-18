package com.hareth.gfxboost

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.tabs.TabLayout
import rikka.shizuku.Shizuku
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var txtStatus: TextView
    private lateinit var txtLog: TextView
    private lateinit var spGame: Spinner
    private lateinit var spFps: Spinner

    private var games: List<String> = emptyList()
    private val levels = SaveEditor.LEVELS.keys.toList()
    private val prefs by lazy { getSharedPreferences("gfx", MODE_PRIVATE) }
    private val logLines = ArrayDeque<String>()

    private val binderListener = Shizuku.OnBinderReceivedListener { refreshMode(false) }
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refreshMode(false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Shell.init(this)
        Shell.onChanged = { runOnUiThread { updateStatus() } }

        txtStatus = findViewById(R.id.txtStatus)
        txtLog = findViewById(R.id.txtLog)
        spGame = findViewById(R.id.spGame)
        spFps = findViewById(R.id.spFps)

        setupGames()
        setupTabs()
        spFps.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            levels.map { SaveEditor.LEVELS[it] })
        showDevice()
        if (!BuildConfig.FILE_EDIT) findViewById<View>(R.id.cardFps).visibility = View.GONE

        btn(R.id.btnConnect) { showConnectOptions() }
        txtStatus.setOnClickListener { if (Shell.mode == Shell.Mode.NONE) showConnectOptions() }
        btn(R.id.btnBoost) { quickBoost() }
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
        btn(R.id.btnOverlayOff) {
            stopService(Intent(this, FpsOverlayService::class.java)); log("العداد انخفى")
        }

        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addRequestPermissionResultListener(permListener)
        startupConnect()
    }

    override fun onResume() {
        super.onResume()
        showTemp()
        showRam()
        if (Shell.mode == Shell.Mode.NONE && Shell.adbPaired()) startupConnect()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shell.onChanged = null
        super.onDestroy()
    }

    // ---------- أدوات ----------

    private fun btn(id: Int, action: () -> Unit) = findViewById<Button>(id).setOnClickListener { action() }

    private fun log(msg: String) = runOnUiThread {
        logLines.addFirst(msg)
        while (logLines.size > 6) logLines.removeLast()
        txtLog.text = logLines.joinToString("\n")
        txtLog.visibility = View.VISIBLE
    }

    private fun bg(task: () -> Unit) {
        if (Shell.mode == Shell.Mode.NONE) {
            log("❌ التطبيق مو مربوط — اضغط «ربط الآن»")
            showConnectOptions()
            return
        }
        thread {
            try { task() } catch (e: Throwable) { log("❌ خطأ: ${e.message}") }
        }
    }

    private fun currentPkg(): String? = games.getOrNull(spGame.selectedItemPosition)

    private fun setupTabs() {
        val tabs = findViewById<TabLayout>(R.id.tabs)
        val pages = listOf(R.id.tabFps, R.id.tabScreen, R.id.tabPerf)
        listOf("الفريمات", "الشاشة", "الأداء").forEach { tabs.addTab(tabs.newTab().setText(it)) }
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                pages.forEachIndexed { i, id ->
                    findViewById<View>(id).visibility = if (i == tab.position) View.VISIBLE else View.GONE
                }
                if (tab.position == 1) showResolution()
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    // ---------- الربط ----------

    private fun startupConnect() {
        thread {
            if (Shell.adbPaired() && Shell.mode == Shell.Mode.NONE) Shell.connectAdb()
            Shell.detect(false)
            runOnUiThread { updateStatus() }
        }
    }

    private fun refreshMode(tryRoot: Boolean) {
        thread {
            Shell.detect(tryRoot)
            runOnUiThread {
                updateStatus()
                if (tryRoot && Shell.mode == Shell.Mode.NONE) log("❌ ماكو روت على هذا الجهاز")
            }
        }
    }

    private fun updateStatus() {
        val m = Shell.mode
        txtStatus.text = when (m) {
            Shell.Mode.ADB -> "● مربوط"
            Shell.Mode.SHIZUKU -> "● Shizuku"
            Shell.Mode.ROOT -> "● روت"
            Shell.Mode.NONE -> "● غير مربوط"
        }
        txtStatus.setBackgroundResource(if (m == Shell.Mode.NONE) R.drawable.chip_off else R.drawable.chip_on)
        findViewById<View>(R.id.cardConnect).visibility = if (m == Shell.Mode.NONE) View.VISIBLE else View.GONE
        if (m != Shell.Mode.NONE) {
            findViewById<Button>(R.id.btnConnect).text = "ربط الآن"
        } else if (Shell.adbPaired()) {
            findViewById<Button>(R.id.btnConnect).text = "إعادة الاتصال"
        }
    }

    private fun showConnectOptions() {
        val opts = mutableListOf<Pair<String, () -> Unit>>()
        if (Build.VERSION.SDK_INT >= 30) opts += "📶 ربط لاسلكي — بدون روت (موصى به)" to { wirelessConnect() }
        opts += "Shizuku — إذا عندك التطبيق" to { connectShizuku() }
        opts += "روت" to { refreshMode(true) }
        AlertDialog.Builder(this)
            .setTitle("طريقة الربط")
            .setItems(opts.map { it.first }.toTypedArray()) { _, i -> opts[i].second() }
            .show()
    }

    private fun wirelessConnect() {
        if (Shell.adbPaired()) {
            log("جاري الاتصال...")
            thread {
                val ok = Shell.connectAdb()
                runOnUiThread {
                    updateStatus()
                    if (ok) log("✅ انربط") else showReconnectHelp()
                }
            }
            return
        }
        showPairingSteps()
    }

    private fun showReconnectHelp() {
        AlertDialog.Builder(this)
            .setTitle("فعّل التصحيح اللاسلكي")
            .setMessage("التصحيح اللاسلكي مطفي (يطفى بعد إعادة تشغيل الجهاز أو تغيير الواي فاي).\n\nفعّله من خيارات المطور وارجع اضغط «إعادة الاتصال».\n\nإذا ما زبط، سوّ اقتران جديد.")
            .setPositiveButton("فتح خيارات المطور") { _, _ -> openWirelessDebugging() }
            .setNeutralButton("اقتران جديد") { _, _ -> showPairingSteps() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun devOptionsEnabled() =
        Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

    private fun showPairingSteps() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)

        if (!devOptionsEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("فعّل خيارات المطور أولاً")
                .setMessage("الإعدادات ← حول الهاتف ← معلومات البرنامج ← اضغط على «رقم الإصدار» 7 مرات.\n\nبعدها ارجع للتطبيق واضغط «ربط الآن».")
                .setPositiveButton("فتح الإعدادات") { _, _ ->
                    startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
                }
                .setNegativeButton("إلغاء", null)
                .show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("ربط لاسلكي (مرة وحدة)")
            .setMessage(
                "1. تأكد الواي فاي شغال.\n" +
                    "2. فعّل «تصحيح الأخطاء اللاسلكي» ووافق.\n" +
                    "3. ادخل عليه واضغط «إقران الجهاز باستخدام رمز الإقران».\n" +
                    "4. راح يطلعلك إشعار من التطبيق — اسحب الإشعارات، اضغط «اكتب الرمز» واكتب الأرقام الستة.\n\n" +
                    "بعدها التطبيق يتصل بروحه كل مرة."
            )
            .setPositiveButton("ابدأ") { _, _ ->
                ContextCompat.startForegroundService(this, Intent(this, PairingService::class.java))
                openWirelessDebugging()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun openWirelessDebugging() {
        val i = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(i) } catch (_: Throwable) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun connectShizuku() {
        if (Shell.shizukuAlive()) {
            if (Shell.shizukuGranted()) refreshMode(false)
            else if (Shizuku.isPreV11()) log("نسخة Shizuku قديمة، حدّثها")
            else Shizuku.requestPermission(100)
        } else {
            log("Shizuku مو شغال — شغّله أولاً أو استخدم الربط اللاسلكي")
            try {
                startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api")))
            } catch (_: Throwable) {}
        }
    }

    // ---------- الجهاز ----------

    private fun showDevice() {
        val ghz = DeviceInfo.maxGhz()
        val ram = DeviceInfo.ramGb(this)
        val hz = maxHz()
        findViewById<TextView>(R.id.txtDevice).text =
            "📱 ${Build.MODEL} • أندرويد ${Build.VERSION.RELEASE}\n" +
                "⚙️ ${DeviceInfo.soc()}" + (if (ghz > 0) String.format(Locale.US, " • %.1fGHz", ghz) else "") +
                String.format(Locale.US, " • رام %.0fGB • %dHz", ram, hz.toInt())
        val rec = DeviceInfo.recommend(this, hz)
        findViewById<TextView>(R.id.txtRec).text =
            "المقترح لجهازك: ${SaveEditor.LEVELS[rec.fpsLevel]} • جرافيك ${rec.graphics}"
        spFps.setSelection(levels.indexOf(rec.fpsLevel))
        findViewById<TextView>(R.id.txtHz).text = "شاشتك تدعم لحد ${hz.toInt()}Hz"
    }

    private fun showTemp() {
        val b = DeviceInfo.batteryTemp(this)
        val th = DeviceInfo.thermalText(this)
        findViewById<TextView>(R.id.txtTemp).text = "🌡 " +
            (if (b != null) String.format(Locale.US, "%.1f°C", b) else "—") +
            (if (th != null) " • $th" else "")
    }

    private fun showRam() {
        val mi = android.app.ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mi)
        findViewById<TextView>(R.id.txtRam).text = String.format(
            Locale.US, "المتاح: %.1f من %.1fGB", mi.availMem / 1e9, mi.totalMem / 1e9
        )
    }

    /** التعزيز السريع: وضع اللعب + أعلى تردد + الفريمات المقترحة (بالنسخة الكاملة). */
    private fun quickBoost() {
        val rec = DeviceInfo.recommend(this, maxHz())
        spFps.setSelection(levels.indexOf(rec.fpsLevel))
        bg {
            gameBoostNow(true)
            forceMaxHzNow()
            log("✅ التعزيز اشتغل — خلي الجرافيك ${rec.graphics} من داخل اللعبة")
            runOnUiThread { if (BuildConfig.FILE_EDIT) confirmApplyFps() }
        }
    }

    // ---------- اللعبة ----------

    private fun setupGames() {
        val installed = SaveEditor.PACKAGES.keys.filter { isInstalled(it) }
        games = installed.ifEmpty { SaveEditor.PACKAGES.keys.toList() }
        spGame.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            games.map { "🎮 " + SaveEditor.PACKAGES[it] })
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

    private fun setFpsText(t: String) = runOnUiThread { findViewById<TextView>(R.id.txtFps).text = t }

    private fun readFps() = bg {
        val pkg = currentPkg() ?: return@bg
        val data = Shell.readBytes(SaveEditor.savePath(pkg))
        if (data == null) {
            log("❌ ما لكيت ملف الإعدادات — شغّل اللعبة، غيّر أي إعداد جرافيك، وسكّرها")
            return@bg
        }
        val v = SaveEditor.readLevel(data)
        setFpsText(if (v == null) "الحالي بالملف: ما انلكت" else "الحالي بالملف: ${levelName(v)}")
    }

    private fun confirmApplyFps() {
        AlertDialog.Builder(this)
            .setTitle("تعديل الفريمات")
            .setMessage("راح تنسكّر اللعبة ويتعدل ملفها إلى ${SaveEditor.LEVELS[levels[spFps.selectedItemPosition]]}.\n\nتعديل ملفات اللعبة ممكن يسبب حظر الحساب.")
            .setPositiveButton("كمّل") { _, _ -> applyFps(levels[spFps.selectedItemPosition]) }
            .setNegativeButton("لا", null)
            .show()
    }

    private fun applyFps(level: Int) = bg {
        val pkg = currentPkg() ?: return@bg
        val path = SaveEditor.savePath(pkg)
        val bak = SaveEditor.backupPath(pkg)

        Shell.run("am force-stop $pkg")
        val data = Shell.readBytes(path)
        if (data == null) {
            log("❌ ما لكيت ملف الإعدادات — شغّل اللعبة مرة وسكّرها")
            return@bg
        }
        Shell.run("[ -f ${Shell.q(bak)} ] || cp ${Shell.q(path)} ${Shell.q(bak)}")
        val edited = SaveEditor.setLevel(data, level)
        if (edited == null) {
            log("❌ ما لكيت إعداد الفريمات بالملف — غيّر الفريمات من داخل اللعبة مرة وارجع")
            return@bg
        }
        if (!Shell.writeBytes(path, edited)) { log("❌ فشلت الكتابة على الملف"); return@bg }
        val check = Shell.readBytes(path)?.let { SaveEditor.readLevel(it) }
        if (check == level) {
            log("✅ الفريمات صارت ${levelName(level)} — افتح اللعبة وتأكد")
            setFpsText("الحالي بالملف: ${levelName(level)}")
        } else log("⚠ الكتابة صارت بس القراءة رجعت $check")
    }

    private fun restoreFps() = bg {
        val pkg = currentPkg() ?: return@bg
        val bak = SaveEditor.backupPath(pkg)
        Shell.run("am force-stop $pkg")
        val r = Shell.run("[ -f ${Shell.q(bak)} ] && cat ${Shell.q(bak)} > ${Shell.q(SaveEditor.savePath(pkg))}")
        log(if (r.ok) "✅ رجع الملف الأصلي" else "❌ ماكو نسخة احتياطية")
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
        if (Shell.mode == Shell.Mode.NONE) return
        thread {
            val out = try { Shell.run("wm size").out } catch (_: Throwable) { return@thread }
            val phys = Regex("Physical size:\\s*(\\S+)").find(out)?.groupValues?.get(1)
            val ovr = Regex("Override size:\\s*(\\S+)").find(out)?.groupValues?.get(1)
            runOnUiThread {
                findViewById<TextView>(R.id.txtRes).text =
                    "الدقة: ${ovr ?: phys ?: "—"}" + if (ovr != null) " (معدّلة)" else " (الأصلية)"
            }
        }
    }

    private fun applyAspect(longPart: Int, shortPart: Int) = bg {
        val (w, _) = physicalSize() ?: run { log("❌ ما كدرت أقرا دقة الشاشة"); return@bg }
        var h = w * longPart / shortPart
        if (h % 2 == 1) h++
        val r = Shell.run("wm size ${w}x$h")
        if (!r.ok) { log("❌ ${r.err}"); return@bg }
        showResolution()
        runOnUiThread { askKeepResolution() }
    }

    private fun askKeepResolution() {
        var timer: CountDownTimer? = null
        val dlg = AlertDialog.Builder(this)
            .setTitle("تبقي الدقة الجديدة؟")
            .setMessage("ترجع تلقائياً خلال 15 ثانية")
            .setCancelable(false)
            .setPositiveButton("أبقيها") { _, _ -> timer?.cancel(); log("✅ منظور الآيباد اشتغل") }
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
    private fun maxHz(): Float {
        val d = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
        return d?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 60f
    }

    private fun forceMaxHz() = bg { forceMaxHzNow(); log("✅ التردد صار ${maxHz().toInt()}Hz") }

    private fun forceMaxHzNow() {
        val max = maxHz()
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

    // ---------- الأداء ----------

    private fun gameBoost(on: Boolean) = bg {
        gameBoostNow(on)
        log(if (on) "✅ وضع اللعب اشتغل" else "✅ وضع اللعب انطفى")
    }

    private fun gameBoostNow(on: Boolean) {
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
    }

    private fun cleanRam() = bg {
        val before = Shell.run("grep MemAvailable /proc/meminfo").out
        Shell.run("am kill-all")
        if (Shell.mode == Shell.Mode.ROOT) Shell.run("sync; echo 3 > /proc/sys/vm/drop_caches")
        val after = Shell.run("grep MemAvailable /proc/meminfo").out
        fun mb(s: String) = Regex("(\\d+)").find(s)?.value?.toLongOrNull()?.div(1024) ?: 0L
        log("✅ تنظف الرام: صار متاح ${mb(after)}MB (كان ${mb(before)}MB)")
        runOnUiThread { showRam() }
    }

    // ---------- العداد ----------

    private fun startOverlay() {
        if (Shell.mode == Shell.Mode.NONE) { log("❌ اربط التطبيق أولاً"); showConnectOptions(); return }
        if (!Settings.canDrawOverlays(this)) {
            log("اسمح للتطبيق بالظهور فوق التطبيقات، وارجع اضغط «إظهار»")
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
