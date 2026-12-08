package com.zerogame

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import rikka.shizuku.Shizuku

object Shell {
    fun run(cmd: String): String {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val out = p.inputStream.bufferedReader().readText()
        val err = p.errorStream.bufferedReader().readText()
        p.waitFor()
        return (if (out.isNotEmpty()) out else err).trim()
    }
}

class FpsService : Service() {
    private var tv: TextView? = null
    private var wm: WindowManager? = null

    @Volatile
    private var running = false

    private var cachedLayer: String? = null
    private var cachedPkg: String? = null
    private var sum = 0L
    private var cnt = 0
    private var avgPkg: String? = null

    companion object {
        @Volatile
        var active = false
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()
        if (!running) {
            running = true
            active = true
            addOverlay()
            Thread { loop() }.start()
        }
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel("fps_gemini", "ZeroGame Gemini FPS", NotificationManager.IMPORTANCE_MIN)
        )
        val n = Notification.Builder(this, "fps_gemini")
            .setContentTitle("ZeroGame Gemini: счётчик FPS")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(11, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(11, n)
        }
    }

    private fun addOverlay() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        tv = TextView(this).apply {
            text = "FPS --"
            setTextColor(Color.GREEN)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setBackgroundColor(0xB3000000.toInt())
            setPadding(16, 8, 16, 8)
        }
        val lp = WindowManager.LayoutParams(
            -2,
            -2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 48
        }
        wm?.addView(tv, lp)
    }

    private fun loop() {
        val h = Handler(Looper.getMainLooper())
        while (running) {
            val text = try {
                measureActiveApp()
            } catch (_: Exception) {
                "FPS: нет Shizuku"
            }
            h.post { tv?.text = text }
            try {
                Thread.sleep(1000)
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    private fun measureActiveApp(): String {
        val top = Shell.run("dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity' | head -1")
        val pkg = Regex("u\\d+ ([\\w.]+)/").find(top)?.groupValues?.get(1) ?: return "FPS -- (нет окна)"
        if (pkg == packageName) return "FPS --"

        if (cachedPkg != pkg) {
            cachedPkg = pkg
            cachedLayer = null
        }
        if (avgPkg != pkg) {
            avgPkg = pkg
            sum = 0L
            cnt = 0
        }

        val sfResult = measureViaSurfaceFlinger(pkg)
        if (sfResult != null) {
            if (sfResult.fps > 0) {
                sum += sfResult.fps
                cnt++
            }
            val avgPart = if (cnt > 0) " · ср.${sum / cnt}" else ""
            val msPart = if (sfResult.frameMs > 0) " · ${sfResult.frameMs}мс" else ""
            return "FPS ${sfResult.fps}$avgPart$msPart"
        }

        val gfxResult = measureViaGfxInfo(pkg)
        if (gfxResult != null) {
            if (gfxResult.fps > 0) {
                sum += gfxResult.fps
                cnt++
            }
            val avgPart = if (cnt > 0) " · ср.${sum / cnt}" else ""
            val msPart = if (gfxResult.frameMs > 0) " · ${gfxResult.frameMs}мс" else ""
            return "FPS ${gfxResult.fps}$avgPart$msPart [gfx]"
        }

        return "FPS -- (нет данных)"
    }

    private data class FpsSample(val fps: Int, val frameMs: Long)

    private fun measureViaSurfaceFlinger(pkg: String): FpsSample? {
        val layers = mutableListOf<String>()
        cachedLayer?.let { layers += it }
        Shell.run("dumpsys SurfaceFlinger --list")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.contains(pkg) && !it.startsWith("Background") }
            .take(8)
            .forEach { if (it !in layers) layers += it }

        var best: FpsSample? = null
        for (layer in layers) {
            val sample = parseLatencyLayer(layer) ?: continue
            cachedLayer = layer
            if (best == null || sample.fps > best.fps) {
                best = sample
            }
        }
        return best
    }

    private fun parseLatencyLayer(layer: String): FpsSample? {
        val lines = Shell.run("dumpsys SurfaceFlinger --latency '$layer'").lines()
        if (lines.size < 3) return null
        val rows = lines.drop(1).map { it.trim().split(Regex("\\s+")) }
        val nowNs = System.nanoTime()

        for (col in intArrayOf(1, 2, 0)) {
            val ts = rows.mapNotNull { it.getOrNull(col)?.toLongOrNull() }
                .filter { it > 0 && it != Long.MAX_VALUE }
            if (ts.size < 2) continue
            val last = ts.max()
            if (nowNs - last > 2_000_000_000L) return FpsSample(0, 0L)

            val recent = ts.filter { it >= last - 1_000_000_000L }.sorted()
            val fps = recent.size
            val frameMs = if (recent.size >= 2) {
                val deltas = recent.zipWithNext { a, b -> b - a }.filter { it > 0 }
                if (deltas.isNotEmpty()) (deltas.average() / 1_000_000.0).toLong() else 0L
            } else {
                0L
            }
            return FpsSample(fps, frameMs)
        }
        return null
    }

    private fun measureViaGfxInfo(pkg: String): FpsSample? {
        val raw = Shell.run("dumpsys gfxinfo '$pkg' framestats")
        if (raw.isEmpty() || raw.contains("No frame data", ignoreCase = true)) return null
        val timestamps = mutableListOf<Long>()
        for (line in raw.lines()) {
            val parts = line.trim().split(",")
            if (parts.size < 13) continue
            val vsyncNs = parts[1].trim().toLongOrNull() ?: continue
            if (vsyncNs > 0L) timestamps += vsyncNs
        }
        if (timestamps.size < 2) return null
        val sorted = timestamps.sorted().takeLast(60)
        val deltas = sorted.zipWithNext { a, b -> b - a }.filter { it in 1_000_000L..500_000_000L }
        if (deltas.isEmpty()) return null
        val avgNs = deltas.average()
        val fps = (1_000_000_000.0 / avgNs).toInt().coerceIn(1, 240)
        val ms = (avgNs / 1_000_000.0).toLong()
        return FpsSample(fps, ms)
    }

    override fun onDestroy() {
        running = false
        active = false
        try {
            wm?.removeView(tv)
        } catch (_: Exception) {
        }
        tv = null
        wm = null
        super.onDestroy()
    }
}
