package com.zerogame

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.Settings
import org.json.JSONObject

abstract class LogicActivity : BaseActivity() {
    protected fun enable(launch: Boolean = false) {
        if (!ready()) return
        val pkg = current
        if (pkg == null) {
            log("[ОТКАЗ] Выбери игру из списка")
            return
        }
        if (prefs.contains("saved")) {
            log("[OK] Игровой режим уже активен — сначала нажми «ВЕРНУТЬ ВСЁ» для нового снимка")
            if (launch) {
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
            }
            return
        }
        if (cbFps.isChecked && !Settings.canDrawOverlays(this)) {
            log("[ОТКАЗ] Разреши «Поверх других окон» для ZeroGame Gemini и нажми ВКЛ снова")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }

        val drv = spDriver.selectedItemPosition
        val d90 = cb90.isChecked
        val anim = cbAnim.isChecked
        val kill = cbKill.isChecked
        val gm = cbGm.isChecked
        val fps = cbFps.isChecked
        val dnd = cbDnd.isChecked
        val scan = cbScan.isChecked
        val bg = cbBg.isChecked
        val dex = cbDex.isChecked
        val keepScreen = cbKeepScreen.isChecked
        val brightLock = cbBrightLock.isChecked
        val btOff = cbBtOff.isChecked
        val preset = spPreset.selectedItemPosition
        val scale = listOf("", "0.9", "0.8", "0.7", "0.6")[spScale.selectedItemPosition]

        Thread {
            try {
                val saved = JSONObject()
                settingsKeys.forEach { key ->
                    saved.put(key, sh("settings get $key"))
                }
                prefs.edit()
                    .putString("saved", saved.toString())
                    .putString("target_pkg", pkg)
                    .putBoolean("dex", dex)
                    .putBoolean("pm", d90)
                    .putBoolean("bt_disabled", false)
                    .apply()
                log("[OK] Снимок настроек сохранён (${settingsKeys.size} ключей)")

                if (preset > 0) {
                    val presetName = spPreset.selectedItem?.toString() ?: "Пресет #$preset"
                    log("[OK] Выбран пресет: $presetName")
                }

                if (d90) {
                    listOf("min_refresh_rate", "peak_refresh_rate", "user_refresh_rate").forEach { k ->
                        runChecked(
                            "settings put system $k 90",
                            "system $k = 90",
                            "не удалось задать $k"
                        )
                    }
                    runChecked(
                        "settings put global unisoc.display_refreshrate 90",
                        "unisoc.display_refreshrate = 90",
                        "ключ unisoc.display_refreshrate отклонён или не нужен на этом чипе"
                    )
                    val wh = Regex("(\\d+)x(\\d+)").find(sh("wm size"))
                    if (wh != null) {
                        runChecked(
                            "cmd display set-user-preferred-display-mode ${wh.groupValues[1]} ${wh.groupValues[2]} 90",
                            "предпочтительный режим ${wh.groupValues[1]}x${wh.groupValues[2]} @ 90Hz",
                            "режим дисплея не принят прошивкой"
                        )
                    }
                    val dispInfo = sh("dumpsys display | grep -i -E 'mActiveModeId|renderFrameRate' | head -2")
                        .replace("\n", " | ")
                    if (dispInfo.isNotEmpty()) log("[OK] Дисплей: $dispInfo")
                }

                if (keepScreen) {
                    runChecked(
                        "settings put system screen_off_timeout 600000",
                        "тайм-аут экрана 10 мин (600000 мс)",
                        "не удалось изменить тайм-аут экрана"
                    )
                }

                if (brightLock) {
                    runChecked(
                        "settings put system screen_brightness_mode 0",
                        "автояркость отключена (ручной режим)",
                        "не удалось отключить автояркость"
                    )
                }

                if (drv > 0) {
                    val modeVal = if (drv == 1) "angle" else "native"
                    val okPkgs = runChecked(
                        "settings put global angle_gl_driver_selection_pkgs $pkg",
                        "драйвер $modeVal назначен для $pkg",
                        "не удалось задать пакет драйвера"
                    )
                    val okVals = runChecked(
                        "settings put global angle_gl_driver_selection_values $modeVal",
                        "значение драйвера $modeVal записано (перезапусти игру)",
                        "не удалось записать значение драйвера"
                    )
                    if (!okPkgs || !okVals) {
                        log("[ОТКАЗ / БЕЗ ROOT] Переопределение драйвера может не поддерживаться на этой сборке Android")
                    }
                }

                if (anim) {
                    val a1 = runChecked("settings put global window_animation_scale 0", "window_animation_scale = 0", "сбой window_animation_scale")
                    val a2 = runChecked("settings put global transition_animation_scale 0", "transition_animation_scale = 0", "сбой transition_animation_scale")
                    val a3 = runChecked("settings put global animator_duration_scale 0", "animator_duration_scale = 0", "сбой animator_duration_scale")
                    if (a1 && a2 && a3) log("[OK] Шкалы анимаций установлены в 0")
                }

                if (gm) {
                    runChecked(
                        "cmd game mode performance $pkg",
                        "Game Mode -> performance для $pkg",
                        "Game Mode performance отклонён или недоступен"
                    )
                }

                if (scale.isNotEmpty()) {
                    runChecked(
                        "cmd game set --mode performance --downscale $scale $pkg",
                        "масштабирование $pkg -> ${scale}x",
                        "downscale ${scale}x не принят системой"
                    )
                }

                if (dnd) {
                    runChecked(
                        "settings put global zen_mode 1",
                        "режим «Не беспокоить» включён",
                        "не удалось включить zen_mode"
                    )
                }

                if (scan) {
                    runChecked(
                        "settings put global wifi_scan_always_enabled 0",
                        "фоновый поиск Wi-Fi выключен",
                        "не удалось отключить wifi_scan_always_enabled"
                    )
                    runChecked(
                        "settings put global ble_scan_always_enabled 0",
                        "фоновый поиск BLE выключен",
                        "не удалось отключить ble_scan_always_enabled"
                    )
                }

                if (btOff) {
                    val btOk = runChecked(
                        "cmd bluetooth_manager disable",
                        "Bluetooth выключен до отката",
                        "не удалось выключить Bluetooth через cmd"
                    )
                    prefs.edit().putBoolean("bt_disabled", btOk).apply()
                }

                if (dex) {
                    log("[OK] Запуск dexopt ($pkg) — может занять до минуты...")
                    runChecked(
                        "cmd package compile -m speed-profile -f $pkg",
                        "dexopt speed-profile выполнен для $pkg",
                        "dexopt не выполнен или пропущен"
                    )
                }

                if (kill || bg) {
                    val keep = HashSet<String>().apply {
                        add(pkg)
                        add(packageName)
                        add("moe.shizuku.privileged.api")
                        packageManager.resolveActivity(
                            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
                        )?.activityInfo?.packageName?.let { add(it) }
                        sh("settings get secure default_input_method")
                            .substringBefore('/')
                            .takeIf { it.isNotBlank() && it != "null" }
                            ?.let { add(it) }
                    }

                    val targets = packageManager.getInstalledApplications(0)
                        .filter { (it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0 }
                        .map { it.packageName }
                        .filter { it !in keep }

                    if (bg) {
                        prefs.edit().putStringSet("bg", targets.toSet()).apply()
                        var blocked = 0
                        targets.forEach { target ->
                            val r = sh("cmd appops set $target RUN_IN_BACKGROUND ignore; cmd appops set $target RUN_ANY_IN_BACKGROUND ignore")
                            if (!r.lowercase().contains("exception") && !r.lowercase().contains("error")) blocked++
                        }
                        log("[OK] Запрет фона применён для $blocked из ${targets.size} пользовательских приложений")
                    }

                    if (kill) {
                        var stopped = 0
                        targets.forEach { target ->
                            val r = sh("am force-stop $target")
                            if (!r.lowercase().contains("exception") && !r.lowercase().contains("error")) stopped++
                        }
                        sh("am kill-all")
                        log("[OK] Остановлено фоновых приложений: $stopped из ${targets.size} (системные, лаунчер, клавиатура и Shizuku защищены)")
                    }
                }

                if (fps) {
                    runOnUiThread {
                        if (!FpsService.active) {
                            startForegroundService(Intent(this, FpsService::class.java))
                            btnFps.text = "СЧЁТЧИК FPS: ВЫКЛЮЧИТЬ"
                        }
                    }
                    log("[OK] Счётчик FPS активен")
                }

                log("[OK] ГОТОВО — профиль для $pkg применён")
                if (launch) {
                    runOnUiThread {
                        packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                    }
                }
            } catch (e: Exception) {
                log("[ОШИБКА] Сбой при включении режима: ${e.message}")
            }
            runOnUiThread { refresh() }
        }.start()
    }

    protected fun restore() {
        if (!ready()) return
        val rawSaved = prefs.getString("saved", null)
        if (rawSaved == null) {
            log("[ОТКАЗ] Снимок не найден — нечего возвращать")
            return
        }

        Thread {
            try {
                runOnUiThread {
                    if (FpsService.active) {
                        stopService(Intent(this, FpsService::class.java))
                        btnFps.text = "СЧЁТЧИК FPS: ВКЛЮЧИТЬ"
                    }
                }

                val saved = JSONObject(rawSaved)
                var restoredKeys = 0
                saved.keys().forEach { key ->
                    val v = saved.getString(key)
                    val ok = if (v == "null" || v.isEmpty()) {
                        runChecked("settings delete $key", "удалён оверрайд $key", "не удалось удалить $key")
                    } else {
                        runChecked("settings put $key $v", "возвращён $key = $v", "не удалось вернуть $key")
                    }
                    if (ok) restoredKeys++
                }

                if (prefs.getBoolean("pm", false)) {
                    runChecked(
                        "cmd display clear-user-preferred-display-mode",
                        "предпочтительный режим дисплея сброшен",
                        "не удалось сбросить режим дисплея"
                    )
                }

                if (prefs.getBoolean("bt_disabled", false)) {
                    runChecked(
                        "cmd bluetooth_manager enable",
                        "Bluetooth включён обратно",
                        "не удалось включить Bluetooth"
                    )
                }

                val dexed = prefs.getBoolean("dex", false)
                val targetPkg = prefs.getString("target_pkg", null)
                if (targetPkg != null) {
                    runChecked("cmd game reset $targetPkg", "сброс игровых настроек $targetPkg", "не удалось выполнить game reset")
                    runChecked("cmd game mode standard $targetPkg", "Game Mode -> standard для $targetPkg", "не удалось вернуть standard Game Mode")
                    if (dexed) {
                        runChecked("cmd package compile --reset $targetPkg", "сброс компиляции dexopt для $targetPkg", "не удалось сбросить dexopt")
                    }
                }

                val bgSet = prefs.getStringSet("bg", emptySet()) ?: emptySet()
                if (bgSet.isNotEmpty()) {
                    var unblocked = 0
                    bgSet.forEach { target ->
                        val r = sh("cmd appops set $target RUN_IN_BACKGROUND default; cmd appops set $target RUN_ANY_IN_BACKGROUND default")
                        if (!r.lowercase().contains("exception") && !r.lowercase().contains("error")) unblocked++
                    }
                    log("[OK] Фоновые права возвращены для $unblocked из ${bgSet.size} приложений")
                }

                prefs.edit().clear().apply()
                log("[OK] ОТКАТ ЗАВЕРШЁН (восстановлено ключей: $restoredKeys)")
            } catch (e: Exception) {
                log("[ОШИБКА] Ошибка отката: ${e.message}")
            }
            runOnUiThread { refresh() }
        }.start()
    }
}
