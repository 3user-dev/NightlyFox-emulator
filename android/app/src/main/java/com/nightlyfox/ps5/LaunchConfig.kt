package com.nightlyfox.ps5

import com.nightlyfox.ps5.library.EnvVar
import com.nightlyfox.ps5.library.GameSettings
import com.nightlyfox.ps5.hud.HudMode

/** Output resolution the emulator renders at. Values are passed as --screen-width / --screen-height. */
enum class Resolution(
    private val en: String,
    private val ru: String,
    val width: Int,
    val height: Int,
    val storageValue: String,
) {
    LOW_540(en = "540p (low)", ru = "540p (низкое)", width = 960, height = 540, storageValue = "540"),
    HD_720(en = "720p", ru = "720p", width = 1280, height = 720, storageValue = "720"),
    FULL_HD_1080(en = "1080p", ru = "1080p", width = 1920, height = 1080, storageValue = "1080"),
    QHD_1440(en = "1440p (high)", ru = "1440p (высокое)", width = 2560, height = 1440, storageValue = "1440");

    val label: String get() = L.tr(en, ru)

    companion object {
        fun fromStorage(value: String?): Resolution =
            entries.firstOrNull { it.storageValue == value } ?: HD_720
    }
}

/**
 * Internal render scale: frame-sized render targets are allocated at this fraction of their guest
 * size (the output resolution stays as chosen). Passed as --render-scale; omitted at native.
 */
enum class RenderScale(
    private val en: String,
    private val ru: String,
    val factor: String,
    val storageValue: String,
) {
    NATIVE(en = "Native", ru = "Родное", factor = "1.0", storageValue = "1.0"),
    THREE_QUARTER(en = "75%", ru = "75%", factor = "0.75", storageValue = "0.75"),
    HALF(en = "50%", ru = "50%", factor = "0.5", storageValue = "0.5");

    val label: String get() = L.tr(en, ru)

    companion object {
        fun fromStorage(value: String?): RenderScale =
            entries.firstOrNull { it.storageValue == value } ?: NATIVE
    }
}

/**
 * Builds the emulator command line for one game. The emulator (src/main.cpp) reads
 * these flags starting at argv[1]; SDL prepends argv[0] itself.
 */
object LaunchArgs {
    /** Intent extra carrying the Array<String> handed to the emulator by GameActivity.getArguments(). */
    const val EXTRA_GAME_ARGS = "com.nightlyfox.ps5.extra.GAME_ARGS"

    /** Emulator working directory for logs, shader dumps and caches; GameActivity supplies it. */
    const val FLAG_DATA_DIR = "--data-dir"

    private const val FLAG_GAME = "--game"
    private const val FLAG_SCREEN_WIDTH = "--screen-width"
    private const val FLAG_SCREEN_HEIGHT = "--screen-height"
    private const val FLAG_RENDER_SCALE = "--render-scale"

    /** Max Adreno GPU clock (device-global; the emulator resets it on exit and in the background). */
    const val FLAG_GPU_TURBO = "--gpu-turbo"

    /** Launcher-only extras read by GameActivity (not emulator flags). */
    const val EXTRA_GAME_PATH = "com.nightlyfox.ps5.extra.GAME_PATH"
    const val EXTRA_ENV = "com.nightlyfox.ps5.extra.ENV"
    const val EXTRA_HUD = "com.nightlyfox.ps5.extra.HUD"
    const val EXTRA_HUD_MODE = "com.nightlyfox.ps5.extra.HUD_MODE"
    const val EXTRA_TOUCH_CONTROLS = "com.nightlyfox.ps5.extra.TOUCH_CONTROLS"

    /** Directory of an imported Vulkan driver package; omitted for the system driver. */
    const val FLAG_GPU_DRIVER = "--gpu-driver"

    /** The game path in an emulator command line (the value after --game), or null. */
    fun gamePath(args: Array<String>): String? =
        args.indexOf(FLAG_GAME).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }?.takeIf { it.isNotEmpty() }

    fun forGame(
        gamePath: String,
        resolution: Resolution,
        gpuDriverDir: String? = null,
        renderScale: RenderScale = RenderScale.NATIVE,
        gpuTurbo: Boolean = false,
    ): Array<String> =
        arrayOf(
            FLAG_GAME, gamePath,
            FLAG_SCREEN_WIDTH, resolution.width.toString(),
            FLAG_SCREEN_HEIGHT, resolution.height.toString(),
        ) + (gpuDriverDir?.let { arrayOf(FLAG_GPU_DRIVER, it) } ?: emptyArray()) +
            (if (renderScale == RenderScale.NATIVE) emptyArray() else arrayOf(FLAG_RENDER_SCALE, renderScale.factor)) +
            (if (gpuTurbo) arrayOf(FLAG_GPU_TURBO) else emptyArray())
}

/** Which GPU driver a launch uses: a per-game override wins over the global choice. */
object GpuDriverChoice {
    /**
     * Effective driver id: [gameOverride] when set, else [globalId]. "" (or an id that is no longer
     * imported, per [isImported]) means the system driver and resolves to null.
     */
    fun resolve(globalId: String, gameOverride: String?, isImported: (String) -> Boolean): String? {
        val id = gameOverride ?: globalId
        return id.takeIf { it != LauncherSettings.SYSTEM_DRIVER && isImported(it) }
    }
}

/** Settings a launch actually uses after per-game overrides are applied to the global ones. */
data class LaunchOptions(
    val resolution: Resolution,
    val hud: Boolean,
    val touchControls: Boolean,
    val hudMode: HudMode = HudMode.COMPACT,
    val env: List<EnvVar>,
    val renderScale: RenderScale = RenderScale.NATIVE,
    val gpuTurbo: Boolean = LauncherSettings.DEFAULT_GPU_TURBO,
) {
    companion object {
        fun resolve(
            globalResolution: Resolution,
            globalHud: Boolean,
            globalTouch: Boolean,
            game: GameSettings,
            globalRenderScale: RenderScale = RenderScale.NATIVE,
            globalGpuTurbo: Boolean = LauncherSettings.DEFAULT_GPU_TURBO,
            globalHudMode: HudMode = HudMode.COMPACT,
        ) =
            LaunchOptions(
                resolution = game.resolution ?: globalResolution,
                hud = game.hud ?: globalHud,
                hudMode = game.hudMode ?: globalHudMode,
                touchControls = game.touchControls ?: globalTouch,
                env = game.envVars,
                renderScale = game.renderScale ?: globalRenderScale,
                gpuTurbo = game.gpuTurbo ?: globalGpuTurbo,
            )
    }
}
