package com.nightlyfox.ps5

import android.content.Context
import com.nightlyfox.ps5.library.GameSettings
import com.nightlyfox.ps5.hud.HudMode

/** Launcher preferences persisted in SharedPreferences. Reads fall back to defaults on any failure. */
class LauncherSettings(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The startup explanation is shown once, including when access is declined. */
    var storageAccessPromptShown: Boolean
        get() = prefs.getBoolean("storage_access_prompt_shown", false)
        set(value) { prefs.edit().putBoolean("storage_access_prompt_shown", value).apply() }

    var gamesRoot: String
        get() = prefs.getString(KEY_GAMES_ROOT, DEFAULT_GAMES_ROOT) ?: DEFAULT_GAMES_ROOT
        set(value) {
            prefs.edit().putString(KEY_GAMES_ROOT, value).apply()
        }

    var resolution: Resolution
        get() = Resolution.fromStorage(prefs.getString(KEY_RESOLUTION, null))
        set(value) {
            prefs.edit().putString(KEY_RESOLUTION, value.storageValue).apply()
        }

    /** Internal render scale unless a game overrides it (see [RenderScale]). */
    var renderScale: RenderScale
        get() = RenderScale.fromStorage(prefs.getString(KEY_RENDER_SCALE, null))
        set(value) {
            prefs.edit().putString(KEY_RENDER_SCALE, value.storageValue).apply()
        }

    /** Global GPU driver: an imported driver id from [GpuDriverStore], or "" for the system driver. */
    var gpuDriverId: String
        get() = prefs.getString(KEY_GPU_DRIVER, SYSTEM_DRIVER) ?: SYSTEM_DRIVER
        set(value) {
            prefs.edit().putString(KEY_GPU_DRIVER, value).apply()
        }

    /** Version of the bundled driver whose one-time default setup already ran (0 = never). */
    var bundledDriverVersion: Int
        get() = prefs.getInt(KEY_BUNDLED_DRIVER_VERSION, 0)
        set(value) {
            prefs.edit().putInt(KEY_BUNDLED_DRIVER_VERSION, value).apply()
        }

    /** Show the performance HUD in game unless a game overrides it. */
    var hudEnabled: Boolean
        get() = prefs.getBoolean(KEY_HUD, false)
        set(value) {
            prefs.edit().putBoolean(KEY_HUD, value).apply()
        }

    /** HUD presentation density; compact is the default when the HUD is enabled. */
    var hudMode: HudMode
        get() = HudMode.fromStorage(prefs.getString(KEY_HUD_MODE, null))
        set(value) {
            prefs.edit().putString(KEY_HUD_MODE, value.storageValue).apply()
        }

    /** Show the on-screen controller in game unless a game overrides it (hidden while a gamepad is attached). */
    var touchControlsEnabled: Boolean
        get() = prefs.getBoolean(KEY_TOUCH_CONTROLS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_TOUCH_CONTROLS, value).apply()
        }

    /** Max GPU clock (--gpu-turbo) unless a game overrides it: ~1.85x faster GPU work, runs hotter. */
    var gpuTurbo: Boolean
        get() = prefs.getBoolean(KEY_GPU_TURBO, DEFAULT_GPU_TURBO)
        set(value) {
            prefs.edit().putBoolean(KEY_GPU_TURBO, value).apply()
        }

    /** Interface language: "en" or "ru" (defaults to the device language on first run). */
    var language: String
        get() = L.sanitize(prefs.getString(KEY_LANGUAGE, null))
        set(value) { prefs.edit().putString(KEY_LANGUAGE, L.sanitize(value)).apply() }

    var theme: ThemeId
        get() = ThemeId.fromStorage(prefs.getString(KEY_THEME, null))
        set(value) { prefs.edit().putString(KEY_THEME, value.storageValue).apply() }

    /** One-tap performance mode (see [PerformanceProfile]); Balanced until the person picks another. */
    var profile: PerformanceProfile
        get() = PerformanceProfile.fromStorage(prefs.getString(KEY_PROFILE, null))
        set(value) { prefs.edit().putString(KEY_PROFILE, value.storageValue).apply() }

    /** Start games one performance tier lighter when the phone is already hot (see [ThermalGovernor]). */
    var autoThermal: Boolean
        get() = prefs.getBoolean(KEY_AUTO_THERMAL, true)
        set(value) { prefs.edit().putBoolean(KEY_AUTO_THERMAL, value).apply() }

    /** Ask Android for sustained performance mode while a game runs (steadier clocks, less boost-and-throttle). */
    var sustainedPerformance: Boolean
        get() = prefs.getBoolean(KEY_SUSTAINED, true)
        set(value) { prefs.edit().putBoolean(KEY_SUSTAINED, value).apply() }

    /** Path of the game started most recently (shown as "Continue playing"). */
    var lastPlayedPath: String?
        get() = prefs.getString(KEY_LAST_PLAYED, null)
        set(value) { prefs.edit().apply { if (value == null) remove(KEY_LAST_PLAYED) else putString(KEY_LAST_PLAYED, value) }.apply() }

    /** Cap games at 30 FPS (--vblank-frequency 30): about half the CPU/GPU work and much less heat. */
    var limit30Fps: Boolean
        get() = prefs.getBoolean(KEY_LIMIT_30, false)
        set(value) { prefs.edit().putBoolean(KEY_LIMIT_30, value).apply() }

    /** Re-launch the game once, automatically, when the very first launch after install ends in a crash. */
    var autoRetryFirstLaunch: Boolean
        get() = prefs.getBoolean(KEY_AUTO_RETRY, true)
        set(value) { prefs.edit().putBoolean(KEY_AUTO_RETRY, value).apply() }

    /** Number of launches in which the emulator rendered at least one frame (0 = nothing has ever worked yet). */
    var successfulLaunches: Int
        get() = prefs.getInt(KEY_SUCCESSFUL_LAUNCHES, 0)
        set(value) { prefs.edit().putInt(KEY_SUCCESSFUL_LAUNCHES, value).commit() }

    /** Game started but not yet exited cleanly. Still set at the next start of the launcher = the process died. */
    var pendingLaunchPath: String?
        get() = prefs.getString(KEY_PENDING_LAUNCH, null)
        set(value) { prefs.edit().apply { if (value == null) remove(KEY_PENDING_LAUNCH) else putString(KEY_PENDING_LAUNCH, value) }.commit() }

    /** Set after the automatic retry so a game that keeps crashing is not relaunched in a loop. */
    var retriedPath: String?
        get() = prefs.getString(KEY_RETRIED_PATH, null)
        set(value) { prefs.edit().apply { if (value == null) remove(KEY_RETRIED_PATH) else putString(KEY_RETRIED_PATH, value) }.commit() }

    /** Pass DualSense-friendly SDL HID settings to the emulator (native PS5 pad driver instead of the Android gamepad layer). */
    var dualSenseNative: Boolean
        get() = prefs.getBoolean(KEY_DUALSENSE, true)
        set(value) { prefs.edit().putBoolean(KEY_DUALSENSE, value).apply() }

    fun gameSettings(gamePath: String): GameSettings =
        GameSettings.fromJson(prefs.getString(KEY_GAME_SETTINGS_PREFIX + gamePath, null))

    fun setGameSettings(gamePath: String, settings: GameSettings) {
        val key = KEY_GAME_SETTINGS_PREFIX + gamePath
        prefs.edit().apply { if (settings == GameSettings.DEFAULT) remove(key) else putString(key, settings.toJson()) }.apply()
    }

    /** Per-game GPU driver override (keyed by game path): null follows [gpuDriverId]. */
    fun gameGpuDriverOverride(gamePath: String): String? =
        prefs.getString(KEY_GPU_DRIVER_GAME_PREFIX + gamePath, null)

    fun setGameGpuDriverOverride(gamePath: String, driverId: String?) {
        val key = KEY_GPU_DRIVER_GAME_PREFIX + gamePath
        prefs.edit().apply { if (driverId == null) remove(key) else putString(key, driverId) }.apply()
    }

    /** Ids of the shipped config presets (GamePresets) turned on for a title; none by default (opt-in). */
    fun enabledPresets(titleId: String): Set<String> =
        prefs.getStringSet(KEY_GAME_PRESETS_PREFIX + titleId, null)?.toSet().orEmpty()

    fun setEnabledPresets(titleId: String, presetIds: Set<String>) {
        val key = KEY_GAME_PRESETS_PREFIX + titleId
        prefs.edit().apply { if (presetIds.isEmpty()) remove(key) else putStringSet(key, presetIds.toSet()) }.apply()
    }

    companion object {
        /** Stored driver id meaning "the device's own Vulkan driver". */
        const val SYSTEM_DRIVER = ""
        const val DEFAULT_GAMES_ROOT = "/sdcard/NightlyFox/games"
        const val DEFAULT_GPU_TURBO = true
        private const val PREFS_NAME = "nightlyfox_launcher"
        private const val KEY_GAMES_ROOT = "games_root"
        private const val KEY_RESOLUTION = "resolution"
        private const val KEY_RENDER_SCALE = "render_scale"
        private const val KEY_GPU_DRIVER = "gpu_driver"
        private const val KEY_GPU_DRIVER_GAME_PREFIX = "gpu_driver_game:"
        private const val KEY_BUNDLED_DRIVER_VERSION = "bundled_driver_version"
        private const val KEY_HUD = "hud_enabled"
        private const val KEY_HUD_MODE = "hud_mode"
        private const val KEY_TOUCH_CONTROLS = "touch_controls_enabled"
        private const val KEY_GPU_TURBO = "gpu_turbo"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_THEME = "theme"
        private const val KEY_PROFILE = "performance_profile"
        private const val KEY_LIMIT_30 = "limit_30_fps"
        private const val KEY_LAST_PLAYED = "last_played_path"
        private const val KEY_AUTO_THERMAL = "auto_thermal"
        private const val KEY_SUSTAINED = "sustained_performance"
        private const val KEY_AUTO_RETRY = "auto_retry_first_launch"
        private const val KEY_SUCCESSFUL_LAUNCHES = "successful_launches"
        private const val KEY_PENDING_LAUNCH = "pending_launch"
        private const val KEY_RETRIED_PATH = "retried_path"
        private const val KEY_DUALSENSE = "dualsense_native"
        private const val KEY_GAME_SETTINGS_PREFIX = "game_settings:"
        private const val KEY_GAME_PRESETS_PREFIX = "game_presets:"
    }
}
