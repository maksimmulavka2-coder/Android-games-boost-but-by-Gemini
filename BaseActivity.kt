package com.zerogame

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.*
import rikka.shizuku.Shizuku

abstract class BaseActivity : Activity() {
    protected val bg = Color.parseColor("#0F1115")
    protected val green = Color.parseColor("#2ECC71")
    protected val red = Color.parseColor("#E74C3C")
    protected val blue = Color.parseColor("#2F6FDE")
    protected val amber = Color.parseColor("#F39C12")

    protected lateinit var status: TextView
    protected lateinit var logView: TextView
    protected lateinit var logScroll: ScrollView
    protected lateinit var cb90: CheckBox
    protected lateinit var cbAnim: CheckBox
    protected lateinit var cbKill: CheckBox
    protected lateinit var cbGm: CheckBox
    protected lateinit var cbFps: CheckBox
    protected lateinit var btnFps: Button
    protected lateinit var cbDnd: CheckBox
    protected lateinit var cbScan: CheckBox
    protected lateinit var cbBg: CheckBox
    protected lateinit var cbDex: CheckBox
    protected lateinit var cbKeepScreen: CheckBox
    protected lateinit var cbBrightLock: CheckBox
    protected lateinit var cbBtOff: CheckBox
    protected lateinit var spScale: Spinner
    protected lateinit var spDriver: Spinner
    protected lateinit var spPreset: Spinner
    protected val prefs by lazy { getSharedPreferences("zg_gemini", MODE_PRIVATE) }

    // Параметры, которые сохраняются в снимок до нажатия «ВЕРНУТЬ ВСЁ»
    protected val settingsKeys = listOf(
        "system min_refresh_rate",
        "system peak_refresh_rate",
        "system user_refresh_rate",
        "system screen_brightness",
        "system screen_brightness_mode",
        "system screen_off_timeout",
        "global angle_gl_driver_selection_pkgs",
        "global angle_gl_driver_selection_values",
        "global window_animation_scale",
        "global transition_animation_scale",
        "global animator_duration_scale",
        "global zen_mode",
        "global unisoc.display_refreshrate",
        "global wifi_scan_always_enabled",
        "global ble_scan_always_enabled"
    )

    protected val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refresh() } }
    protected val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { refresh() } }

    protected fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()

    // Выполнение команды через Shizuku с понятным выводом и обработкой сбоев
    protected fun sh(cmd: String): String = try {
        Shell.run(cmd)
    } catch (e: Exception) {
        "ERR: ${e.message ?: "shizuku_error"}"
    }

    // Честная проверка результата shell-команды
    protected fun runChecked(cmd: String, okText: String, failText: String): Boolean {
        val raw = sh(cmd)
        val lower = raw.lowercase()
        val failed = raw.startsWith("ERR:") ||
            lower.contains("permission") ||
            lower.contains("securityexception") ||
            lower.contains("exception") ||
            lower.contains("error") ||
            lower.contains("unknown") ||
            lower.contains("not found") ||
            lower.contains("no service")

        return if (!failed) {
            log("[OK] $okText" + if (raw.isNotEmpty()) " ($raw)" else "")
            true
        } else {
            val reason = raw.lineSequence().firstOrNull()?.take(90) ?: "команда отклонена"
            log("[ОТКАЗ / БЕЗ ROOT] $failText: $reason")
            false
        }
    }

    protected fun toggleFps() {
        if (FpsService.active) {
            stopService(Intent(this, FpsService::class.java))
            btnFps.text = "СЧЁТЧИК FPS: ВКЛЮЧИТЬ"
            log("[OK] Счётчик FPS остановлен")
            return
        }
        if (!ready()) return
        if (!Settings.canDrawOverlays(this)) {
            log("[ОТКАЗ] Разреши «Поверх других окон» для ZeroGame Gemini и нажми снова")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        startForegroundService(Intent(this, FpsService::class.java))
        btnFps.text = "СЧЁТЧИК FPS: ВЫКЛЮЧИТЬ"
        log("[OK] Счётчик FPS запущен (замер через слои SF / gfxinfo)")
    }

    protected fun diag() {
        if (!ready()) return
        log("[OK] Собираю диагностику устройства и дисплея...")
        Thread {
            try {
                val f = "grep -i -E 'refresh|fps|hz|frame|smooth|screen_rate|mtk|unisoc|game'"
                val sb = StringBuilder()
                sb.append("=== ZeroGame Gemini DIAG ===\n")
                sb.append("${Build.MANUFACTURER} ${Build.MODEL} (${Build.HARDWARE}), Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
                sb.append("${Build.DISPLAY}\n")
                for (ns in listOf("system", "global", "secure")) {
                    sb.append("--- settings $ns\n")
                        .append(sh("settings list $ns | $f | head -40")).append("\n")
                }
                sb.append("--- dumpsys display\n")
                    .append(sh("dumpsys display | grep -i -E 'fps|refreshrate|supportedmodes|mode|active' | head -50")).append("\n")
                sb.append("--- prop\n")
                    .append(sh("getprop | $f | head -35")).append("\n")
                val t = sb.toString()
                runOnUiThread {
                    (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("zerogame_gemini_diag", t))
                    logView.append(t + "\n")
                    logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
                    Toast.makeText(this, "Диагностика скопирована в буфер", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                log("[ОШИБКА] Диагностика не удалась: ${e.message}")
            }
        }.start()
    }

    protected fun diagFps() {
        if (!ready()) return
        warn("Через 10 сек соберу данные SurfaceFlinger/gfxinfo — открой игру!")
        Thread {
            try {
                Thread.sleep(10000)
                val sb = StringBuilder()
                val top = sh("dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity' | head -3")
                sb.append("--- top\n").append(top).append("\n")
                val pkg = Regex("u\\d+ ([\\w.]+)/").find(top)?.groupValues?.get(1)
                sb.append("pkg=$pkg\n")
                if (pkg != null) {
                    val layers = sh("dumpsys SurfaceFlinger --list | grep '$pkg'")
                    sb.append("--- layers\n").append(layers).append("\n")
                    layers.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(4).forEach { l ->
                        sb.append("--- latency $l\n")
                            .append(sh("dumpsys SurfaceFlinger --latency '$l' | head -6")).append("\n")
                    }
                    sb.append("--- gfxinfo framestats\n")
                        .append(sh("dumpsys gfxinfo '$pkg' framestats | head -12")).append("\n")
                }
                val t = sb.toString()
                runOnUiThread {
                    (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("zerogame_gemini_fps", t))
                    logView.append(t + "\n")
                    logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
                    Toast.makeText(this, "FPS-диагностика скопирована в буфер", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                log("[ОШИБКА] FPS-диагностика не удалась: ${e.message}")
            }
        }.start()
    }

    protected fun ready(): Boolean {
        if (!Shizuku.pingBinder()) {
            warn("Shizuku не запущен")
            return false
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            warn("Нет доступа Shizuku — выдай разрешение")
            return false
        }
        return true
    }

    protected fun warn(s: String) {
        log("[ОТКАЗ] $s")
        runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }
    }

    protected fun log(s: String) = runOnUiThread {
        logView.append("> $s\n")
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    protected fun refresh() {
        if (!::status.isInitialized) return
        val on = prefs.contains("saved")
        status.text = when {
            !Shizuku.pingBinder() -> "Shizuku не запущен"
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> "Нет доступа к Shizuku"
            on -> "Игровой режим Gemini: ВКЛ (снимок сохранён)"
            else -> "Готово · режим выключен"
        }
        status.setTextColor(if (on) green else Color.LTGRAY)
    }

    protected fun btn(text: String, color: Int, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setBackgroundColor(color)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
    }

    protected fun check(text: String, on: Boolean) = CheckBox(this).apply {
        this.text = text
        isChecked = on
        setTextColor(Color.WHITE)
    }

    protected var current: String? = null
}
