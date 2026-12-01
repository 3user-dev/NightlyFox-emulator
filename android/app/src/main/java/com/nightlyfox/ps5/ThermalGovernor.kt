package com.nightlyfox.ps5

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager

/**
 * Chooses how many performance tiers to drop when the phone is already hot at launch. Android reports a
 * thermal status (0 none ... 3 severe, 4 critical ...) and the battery temperature; either one can trigger it.
 */
object ThermalGovernor {
    data class Reading(val thermalStatus: Int, val batteryTempC: Float)

    fun steps(thermalStatus: Int, batteryTempC: Float): Int = when {
        thermalStatus >= 4 || batteryTempC >= 46f -> 3
        thermalStatus >= 3 || batteryTempC >= 43f -> 2
        thermalStatus >= 2 || batteryTempC >= 40f -> 1
        else -> 0
    }

    fun adjust(profile: PerformanceProfile, reading: Reading): PerformanceProfile =
        profile.lowered(steps(reading.thermalStatus, reading.batteryTempC))

    fun read(context: Context): Reading {
        val status = try {
            context.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0
        } catch (e: Exception) {
            0
        }
        val tenths = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra("temperature", 0) ?: 0
        } catch (e: Exception) {
            0
        }
        return Reading(status, tenths / 10f)
    }
}
