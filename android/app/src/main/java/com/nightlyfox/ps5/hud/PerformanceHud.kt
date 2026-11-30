package com.nightlyfox.ps5.hud

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.TextView
import android.widget.LinearLayout
import android.view.Gravity
import java.io.File

/**
 * Toggleable performance overlay. FPS/frame time come from the emulator's window title (pushed by
 * [onTitle]); temperatures, GPU load, RAM and battery are sampled once a second on a background
 * thread and shown only when the device exposes them.
 */
class PerformanceHud(context: Context) {
    private val appContext = context.applicationContext
    private val sensors = SysfsSensors()
    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var background: Handler? = null

    @Volatile
    private var mode: HudMode = HudMode.COMPACT
    private var previousCpu: Pair<Long, Long>? = null

    @Volatile
    private var frames: FrameStats? = null

    @Volatile
    private var framesAtMs = 0L

    private val d = context.resources.displayMetrics.density

    /** Big coloured FPS number: green from 50, amber from 30, red below, grey when unknown. */
    private val fpsValue = TextView(context).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = 24f
        includeFontPadding = false
        gravity = Gravity.CENTER
        setTextColor(FPS_UNKNOWN)
        text = "--"
    }
    private val fpsCaption = TextView(context).apply {
        text = "FPS"
        textSize = 9f
        letterSpacing = 0.18f
        gravity = Gravity.CENTER
        setTextColor(Color.argb(190, 255, 255, 255))
        setTypeface(typeface, Typeface.BOLD)
        includeFontPadding = false
    }
    private val detail = TextView(context).apply {
        typeface = Typeface.MONOSPACE
        textSize = 10.5f
        setTextColor(Color.WHITE)
        includeFontPadding = false
        setLineSpacing(2f * d, 1f)
    }
    private val divider = android.view.View(context).apply {
        setBackgroundColor(Color.argb(70, 255, 255, 255))
    }
    private val fpsBlock = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(fpsValue)
        addView(fpsCaption)
    }

    /** Translucent pill with the FPS number on the left and the system lines on the right. Drag it anywhere. */
    val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val horizontal = (10 * d).toInt()
        val vertical = (7 * d).toInt()
        setPadding(horizontal, vertical, horizontal, vertical)
        background = GradientDrawable().apply {
            setColor(Color.argb(205, 8, 10, 16))
            cornerRadius = 16f * d
            setStroke((1 * d).toInt().coerceAtLeast(1), Color.argb(110, 255, 255, 255))
        }
        addView(fpsBlock, LinearLayout.LayoutParams((46 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(divider, LinearLayout.LayoutParams((1 * d).toInt().coerceAtLeast(1), (34 * d).toInt()).apply {
            setMargins((8 * d).toInt(), 0, (8 * d).toInt(), 0)
        })
        addView(detail)
        var downX = 0f
        var downY = 0f
        var startTx = 0f
        var startTy = 0f
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startTx = v.translationX; startTy = v.translationY
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    v.translationX = startTx + (event.rawX - downX)
                    v.translationY = startTy + (event.rawY - downY)
                    true
                }
                else -> true
            }
        }
    }

    /** Changes the visual density without restarting the GPU or the emulator. */
    fun setMode(next: HudMode) {
        mode = next
        main.post {
            val minimal = next == HudMode.MINIMAL
            detail.visibility = if (minimal) android.view.View.GONE else android.view.View.VISIBLE
            divider.visibility = if (minimal) android.view.View.GONE else android.view.View.VISIBLE
            fpsValue.textSize = if (minimal) 28f else 24f
        }
    }

    private fun render(sample: HudSample, activeMode: HudMode) {
        val fps = sample.frames?.fps
        fpsValue.text = fps?.let { String.format(java.util.Locale.US, "%.0f", it) } ?: "--"
        fpsValue.setTextColor(
            when {
                fps == null -> FPS_UNKNOWN
                fps >= 50.0 -> FPS_GOOD
                fps >= 30.0 -> FPS_OK
                else -> FPS_BAD
            },
        )
        detail.text = HudFormatter.lines(sample, activeMode).drop(1).joinToString("\n")
    }

    val isRunning: Boolean get() = thread != null

    fun onTitle(title: CharSequence?) {
        FrameStats.fromTitle(title)?.let {
            frames = it
            framesAtMs = SystemClock.elapsedRealtime()
        }
    }

    fun start() {
        if (thread != null) return
        val t = HandlerThread("NightlyFoxHud").apply { start() }
        thread = t
        background = Handler(t.looper).also { handler ->
            handler.post { Log.i(TAG, "HUD sensors: ${sensors.describe()}") }
            handler.post(object : Runnable {
                override fun run() {
                    val activeMode = mode
                    val current = sample(activeMode)
                    main.post { if (mode == activeMode) render(current, activeMode) }
                    handler.postDelayed(this, INTERVAL_MS)
                }
            })
        }
    }

    fun stop() {
        thread?.quitSafely()
        thread = null
        background = null
    }

    private fun sample(activeMode: HudMode): HudSample {
        val frame = frames.takeIf { SystemClock.elapsedRealtime() - framesAtMs < STALE_FPS_MS }
        if (activeMode == HudMode.MINIMAL) return HudSample(frames = frame)
        val battery = if (activeMode == HudMode.FULL)
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) else null
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return HudSample(
            // The title stops updating while the emulator is paused or stalled: show "FPS --" then.
            frames = frame,
            cpuTempC = sensors.cpuTempC(),
            gpuTempC = sensors.gpuTempC(),
            gpuLoadPercent = sensors.gpuLoadPercent(),
            cpuLoadPercent = cpuLoadPercent(),
            memory = RealSensorFiles.read(PROC_MEMINFO)?.let(MemInfo::parse),
            appRssMiB = RealSensorFiles.read(PROC_STATUS)?.let(SysfsSensors::parseVmRssMiB),
            batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else null,
            batteryTempC = if (temp != Int.MIN_VALUE) temp / 10f else null,
            batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
        )
    }

    /** Percentage of non-idle CPU time across all cores since the previous refresh. */
    private fun cpuLoadPercent(): Int? {
        val line = RealSensorFiles.read("/proc/stat")?.lineSequence()?.firstOrNull() ?: return null
        val values = line.split(Regex("\\s+")).drop(1).mapNotNull(String::toLongOrNull)
        if (values.size < 4) return null
        val total = values.sum()
        val idle = values[3] + (values.getOrNull(4) ?: 0L)
        val previous = previousCpu
        previousCpu = total to idle
        if (previous == null) return null
        val delta = total - previous.first
        return if (delta > 0L) (((delta - (idle - previous.second)) * 100) / delta).toInt().coerceIn(0, 100)
            else null
    }

    private companion object {
        const val TAG = "NightlyFoxHud"
        const val INTERVAL_MS = 1000L
        const val STALE_FPS_MS = 3000L
        val FPS_GOOD = Color.rgb(110, 231, 140)
        val FPS_OK = Color.rgb(255, 196, 80)
        val FPS_BAD = Color.rgb(255, 99, 99)
        val FPS_UNKNOWN = Color.rgb(170, 175, 190)
        val PROC_STATUS = File("/proc/self/status").path
        val PROC_MEMINFO = File("/proc/meminfo").path
    }
}
