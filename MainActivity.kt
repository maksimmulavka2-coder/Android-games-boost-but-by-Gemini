package com.zerogame

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import rikka.shizuku.Shizuku

class MainActivity : LogicActivity() {
    private class AppItem(val pkg: String, val label: String, val icon: Drawable)

    private val apps: List<AppItem> by lazy {
        val pm = packageManager
        pm.getInstalledApplications(0)
            .filter { (it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0 }
            .filter { it.packageName != packageName && pm.getLaunchIntentForPackage(it.packageName) != null }
            .map { AppItem(it.packageName, pm.getApplicationLabel(it).toString(), pm.getApplicationIcon(it)) }
            .sortedBy { it.label.lowercase() }
    }

    private lateinit var root: ScrollView
    private var screen = 0
    private var searchQuery = ""

    private fun put(col: LinearLayout, v: View) {
        (v.parent as? ViewGroup)?.removeView(v)
        col.addView(v)
    }

    private fun title(t: String) = TextView(this).apply {
        text = t
        textSize = 16f
        setTextColor(Color.WHITE)
        setPadding(0, dp(16), 0, dp(4))
    }

    private fun page(): LinearLayout {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(32), dp(16), dp(24))
        }
        root.removeAllViews()
        root.addView(col, ViewGroup.LayoutParams(-1, -2))
        root.scrollTo(0, 0)
        return col
    }

    private fun appRow(icon: Drawable, name: String, sub: String?) =
        LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.parseColor("#1A1D24"))
            addView(
                ImageView(context).apply { setImageDrawable(icon) },
                LinearLayout.LayoutParams(dp(44), dp(44))
            )
            val tx = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            tx.addView(TextView(context).apply {
                text = name
                textSize = 16f
                setTextColor(Color.WHITE)
            })
            if (sub != null) {
                tx.addView(TextView(context).apply {
                    text = sub
                    textSize = 11f
                    setTextColor(Color.GRAY)
                })
            }
            addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        }

    private fun applyPreset(idx: Int) {
        when (idx) {
            1 -> { // Максимум FPS и плавность
                cb90.isChecked = true
                cbAnim.isChecked = true
                cbGm.isChecked = true
                cbKill.isChecked = true
                cbBg.isChecked = true
                cbScan.isChecked = true
                cbKeepScreen.isChecked = true
                cbBrightLock.isChecked = false
                cbBtOff.isChecked = false
                cbDnd.isChecked = false
                cbFps.isChecked = true
            }
            2 -> { // Баланс (без жёсткого запрета фона и отключения модулей)
                cb90.isChecked = true
                cbAnim.isChecked = true
                cbGm.isChecked = true
                cbKill.isChecked = false
                cbBg.isChecked = false
                cbScan.isChecked = true
                cbKeepScreen.isChecked = true
                cbBrightLock.isChecked = false
                cbBtOff.isChecked = false
                cbDnd.isChecked = false
                cbFps.isChecked = true
            }
            3 -> { // Тихий сеанс (DND + экран + минимум лишнего)
                cb90.isChecked = false
                cbAnim.isChecked = true
                cbGm.isChecked = true
                cbKill.isChecked = true
                cbBg.isChecked = false
                cbScan.isChecked = true
                cbKeepScreen.isChecked = true
                cbBrightLock.isChecked = true
                cbBtOff.isChecked = false
                cbDnd.isChecked = true
                cbFps.isChecked = true
            }
        }
    }

    private fun showHome() {
        screen = 0
        current = null
        val col = page()

        col.addView(TextView(this).apply {
            text = "ZeroGame Gemini"
            textSize = 26f
            setTextColor(green)
            setTypeface(null, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "Shizuku-профили · Helio G85 / Unisoc · честный статус"
            setTextColor(Color.GRAY)
        })

        put(col, status)

        col.addView(btn("Открыть Shizuku", Color.DKGRAY) {
            val i = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (i != null) startActivity(i) else log("[ОТКАЗ] Shizuku не установлен")
        })
        col.addView(btn("Дать доступ Shizuku", Color.DKGRAY) {
            if (!Shizuku.pingBinder()) log("[ОТКАЗ] Сначала запусти Shizuku")
            else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) log("[OK] Доступ Shizuku уже выдан")
            else Shizuku.requestPermission(1)
        })
        put(col, btnFps)
        col.addView(btn("ВЕРНУТЬ ВСЁ", red) { restore() })

        col.addView(title("Выбери игру (${apps.size}):"))

        val searchBox = EditText(this).apply {
            hint = "Поиск по названию или пакету..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.parseColor("#1A1D24"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setText(searchQuery)
            setSelection(text.length)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(4) }
        }

        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun renderApps(query: String) {
            listContainer.removeAllViews()
            val q = query.trim().lowercase()
            val filtered = if (q.isEmpty()) apps else apps.filter {
                it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q)
            }
            if (filtered.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = "Ничего не найдено по запросу «$query»"
                    setTextColor(Color.GRAY)
                    setPadding(0, dp(8), 0, dp(8))
                })
                return
            }
            filtered.forEach { a ->
                val row = appRow(a.icon, a.label, a.pkg)
                row.setOnClickListener { showGame(a.pkg) }
                listContainer.addView(row)
            }
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString() ?: ""
                renderApps(searchQuery)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        col.addView(searchBox)
        renderApps(searchQuery)
        col.addView(listContainer)

        col.addView(title("Журнал:"))
        put(col, logScroll)
        col.addView(btn("Очистить журнал", Color.DKGRAY) {
            logView.text = ""
            log("[OK] Журнал очищен")
        })
        col.addView(btn("ДИАГНОСТИКА (копирует в буфер)", Color.DKGRAY) { diag() })
        col.addView(btn("ДИАГНОСТИКА FPS (открой игру за 10 с)", Color.DKGRAY) { diagFps() })
        refresh()
    }

    private fun showGame(pkg: String) {
        screen = 1
        current = pkg
        val a = apps.firstOrNull { it.pkg == pkg }
        val col = page()

        col.addView(btn("◀ Назад к списку игр", Color.DKGRAY) { showHome() })
        if (a != null) {
            col.addView(appRow(a.icon, a.label, a.pkg))
        }
        put(col, status)

        col.addView(btn("▶ ВКЛЮЧИТЬ РЕЖИМ И ЗАПУСТИТЬ", green) { enable(true) })
        col.addView(btn("Только включить режим", blue) { enable(false) })

        col.addView(title("Пресет и инструменты:"))
        put(col, spPreset)

        listOf(
            cb90,
            cbAnim,
            cbGm,
            cbKill,
            cbBg,
            cbScan,
            cbKeepScreen,
            cbBrightLock,
            cbBtOff,
            cbDnd,
            cbDex,
            cbFps
        ).forEach { put(col, it) }

        put(col, spDriver)
        put(col, spScale)

        col.addView(btn("ВЕРНУТЬ ВСЁ", red) { restore() })
        col.addView(title("Журнал:"))
        put(col, logScroll)
        refresh()
    }

    @Deprecated("back")
    override fun onBackPressed() {
        if (screen == 1) showHome() else super.onBackPressed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        cb90 = check("Постоянные 90 Гц (system / режим дисплея)", true)
        cbAnim = check("Выключить анимации (шкалы = 0)", true)
        cbGm = check("Game Mode: performance", true)
        cbKill = check("Закрыть фоновые приложения", true)
        cbBg = check("Запретить фон приложениям (до отката)", true)
        cbScan = check("Выкл. фоновый поиск Wi-Fi / BLE", true)
        cbKeepScreen = check("Держать экран дольше (тайм-аут 10 мин)", true)
        cbBrightLock = check("Отключить автояркость на сеанс", false)
        cbBtOff = check("Выключать Bluetooth на время игры", false)
        cbDnd = check("Режим «Не беспокоить»", false)
        cbDex = check("Оптимизировать код игры (dexopt)", false)
        cbFps = check("Счётчик FPS поверх игры", true)

        spPreset = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "Пресет: ручная настройка",
                    "Пресет: Максимум FPS и плавность",
                    "Пресет: Баланс (без запрета фона)",
                    "Пресет: Тихий сеанс (DND + экран)"
                )
            )
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (position > 0) applyPreset(position)
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }

        spDriver = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Драйвер: не менять", "Драйвер: ANGLE (через Vulkan)", "Драйвер: нативный GLES")
            )
        }

        spScale = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "Разрешение игры: не менять",
                    "Разрешение игры: 0.9x",
                    "Разрешение игры: 0.8x",
                    "Разрешение игры: 0.7x",
                    "Разрешение игры: 0.6x"
                )
            )
        }

        status = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(8), 0, dp(8))
        }

        logView = TextView(this).apply {
            setTextColor(green)
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        logScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#060708"))
            addView(logView)
            layoutParams = LinearLayout.LayoutParams(-1, dp(190))
        }

        btnFps = btn(
            if (FpsService.active) "СЧЁТЧИК FPS: ВЫКЛЮЧИТЬ" else "СЧЁТЧИК FPS: ВКЛЮЧИТЬ",
            blue
        ) { toggleFps() }

        root = ScrollView(this).apply { setBackgroundColor(bg) }
        setContentView(root)
        showHome()

        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 2)
        }
        refresh()
        if (prefs.contains("saved")) {
            log("[OK] Обнаружен активный снимок — нажми «ВЕРНУТЬ ВСЁ», чтобы откатить")
        }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        super.onDestroy()
    }
}
