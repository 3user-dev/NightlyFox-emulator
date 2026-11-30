package com.nightlyfox.ps5

import android.system.ErrnoException
import android.system.Os
import android.util.Log
import com.nightlyfox.ps5.library.EnvVars

/**
 * Applies a game's environment variables to this process before SDL loads the emulator, so Mesa
 * Turnip and the emulator read them at startup (e.g. TU_DEBUG when the Vulkan driver loads).
 * SDLActivity normally restarts the process between games; if the process is reused anyway,
 * variables set for a previous game are unset first.
 */
object GameEnvironment {
    private const val TAG = "NightlyFoxEnv"
    private var appliedKeys: Set<String> = emptySet()

    /**
     * SDL reads its joystick hints from the environment of the same name. Native HID mode lets SDL talk to a
     * DualSense directly (rumble, player LED, correct buttons over USB or Bluetooth); off falls back to
     * Android's generic gamepad layer, which some firmware versions map incorrectly.
     */
    fun applyInputHints(dualSenseNative: Boolean) {
        val value = if (dualSenseNative) "1" else "0"
        listOf(
            "SDL_JOYSTICK_HIDAPI_PS5" to value,
            "SDL_JOYSTICK_HIDAPI_PS5_RUMBLE" to value,
            "SDL_JOYSTICK_HIDAPI_PS5_PLAYER_LED" to value,
        ).forEach { (key, v) ->
            try {
                Os.setenv(key, v, true)
            } catch (e: ErrnoException) {
                Log.w(TAG, "setenv $key failed", e)
            }
        }
    }

    fun apply(lines: Array<String>?) {
        val vars = EnvVars.parse(lines?.joinToString("\n").orEmpty()).vars
        val (unset, set) = EnvVars.plan(appliedKeys, vars)
        unset.forEach { key ->
            try {
                Os.unsetenv(key)
            } catch (e: ErrnoException) {
                Log.w(TAG, "unsetenv $key failed", e)
            }
        }
        set.forEach { v ->
            try {
                Os.setenv(v.key, v.value, true)
                Log.i(TAG, "env ${v.key}=${v.value}")
            } catch (e: ErrnoException) {
                Log.w(TAG, "setenv ${v.key} failed", e)
            }
        }
        appliedKeys = set.map { it.key }.toSet()
    }
}
