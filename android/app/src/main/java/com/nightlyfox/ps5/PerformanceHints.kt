package com.nightlyfox.ps5

import android.content.Context
import android.os.PerformanceHintManager
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Android Dynamic Performance Framework hints: tells the system which emulator threads are the busiest and
 * how long a frame should take, so the CPU governor raises clocks for them instead of guessing late.
 * The emulator's threads are native, so they are found from /proc (the busiest few over one second).
 * Every call is best-effort: devices without hint support simply ignore it.
 */
class PerformanceHints(context: Context, targetFps: Int) {
    private val manager: PerformanceHintManager? = try {
        context.getSystemService(PerformanceHintManager::class.java)
    } catch (e: Exception) {
        null
    }
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val targetNanos = 1_000_000_000L / targetFps.coerceIn(15, 120)

    @Volatile
    private var session: PerformanceHintManager.Session? = null
    private var started = false

    fun start() {
        if (manager == null || started) return
        started = true
        executor.scheduleWithFixedDelay({ refresh() }, 5, 15, TimeUnit.SECONDS)
    }

    /** Reports the measured frame time (from the FPS in the window title). */
    fun reportFrame(fps: Double) {
        if (fps <= 1.0) return
        try {
            session?.reportActualWorkDuration((1_000_000_000.0 / fps).toLong())
        } catch (e: Exception) {
            Log.w(TAG, "reportActualWorkDuration failed", e)
        }
    }

    fun stop() {
        executor.shutdownNow()
        try {
            session?.close()
        } catch (e: Exception) {
            Log.w(TAG, "close failed", e)
        }
        session = null
    }

    private fun refresh() {
        try {
            val threads = busiestThreads(TOP_THREADS)
            if (threads.isEmpty()) return
            val previous = session
            session = manager?.createHintSession(threads, targetNanos)
            previous?.close()
        } catch (e: Exception) {
            Log.w(TAG, "createHintSession failed", e)
        }
    }

    private fun busiestThreads(count: Int): IntArray {
        val before = cpuTicks()
        Thread.sleep(1000)
        val after = cpuTicks()
        return after.entries
            .map { it.key to it.value - (before[it.key] ?: it.value) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(count)
            .map { it.first }
            .toIntArray()
    }

    /** thread id -> utime + stime (clock ticks) from /proc/self/task/<tid>/stat. */
    private fun cpuTicks(): Map<Int, Long> {
        val result = mutableMapOf<Int, Long>()
        File("/proc/self/task").listFiles()?.forEach { dir ->
            val tid = dir.name.toIntOrNull() ?: return@forEach
            try {
                val stat = File(dir, "stat").readText()
                // Fields after "(name)": state is #3, so utime (#14) is index 11 and stime (#15) index 12.
                val fields = stat.substring(stat.lastIndexOf(')') + 2).split(' ')
                result[tid] = fields[11].toLong() + fields[12].toLong()
            } catch (e: Exception) {
                // The thread may have exited meanwhile.
            }
        }
        return result
    }

    companion object {
        const val EXTRA_TARGET_FPS = "com.nightlyfox.ps5.extra.TARGET_FPS"
        private const val TAG = "NightlyFoxHints"
        private const val TOP_THREADS = 5
    }
}

/** Extras the in-game "restart in a lighter mode" action sends back to the launcher. */
object RelaunchExtras {
    const val PATH = "com.nightlyfox.ps5.extra.RELAUNCH_PATH"
    const val PROFILE = "com.nightlyfox.ps5.extra.RELAUNCH_PROFILE"
    const val PROFILE_EXTRA = "com.nightlyfox.ps5.extra.GAME_PROFILE"
}
