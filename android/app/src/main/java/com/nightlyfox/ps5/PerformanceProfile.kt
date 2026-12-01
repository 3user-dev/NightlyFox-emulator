package com.nightlyfox.ps5

import com.nightlyfox.ps5.library.EnvVar

/**
 * One-tap performance modes. Each profile bundles the resolution, render scale and GPU clock together with
 * the emulator's load knobs: number of shader worker threads (CPU), GPU memory budget and upload buffer size
 * (RAM), idle-yield sleep (CPU) and an optional 30 FPS cap (CPU + GPU + heat).
 * [CUSTOM] leaves everything to the manual settings of the Graphics page.
 */
enum class PerformanceProfile(
    val storageValue: String,
    private val en: String,
    private val ru: String,
    private val descriptionEn: String,
    private val descriptionRu: String,
    val resolution: Resolution?,
    val renderScale: RenderScale?,
    val gpuTurbo: Boolean?,
    /** --shader-threads; 0 = let the emulator choose. */
    val shaderThreads: Int,
    /** --gpu-memory-budget in MiB; 0 = automatic. */
    val gpuMemoryBudgetMiB: Int,
    /** KYTY_STAGING_MIB (upload ring, RAM); 0 = emulator default. */
    val stagingMiB: Int,
    /** KYTY_YIELD_US (sleep of spinning guest threads, CPU); 0 = emulator default. */
    val yieldUs: Int,
    val limit30Fps: Boolean,
    /** TU_DEBUG=sysmem for Turnip drivers: fewer GMEM glitches, slower. */
    val turnipSysmem: Boolean,
    /** Where the shader worker threads may run: "" = anywhere, "little" = slowest cores, "nonprime" = all but the fastest core. */
    val shaderCores: String = "",
) {
    STABILITY(
        "stability", "Stability", "Стабильность",
        "Coolest and lightest: 720p at 50% scale, 30 FPS cap, 1 shader thread, small memory budget. Use it for crashes, heat and artifacts.",
        "Самый холодный и лёгкий: 720p, масштаб 50%, лимит 30 FPS, 1 поток шейдеров, малый бюджет памяти. Для вылетов, перегрева и артефактов.",
        Resolution.HD_720, RenderScale.HALF, false,
        shaderThreads = 1, gpuMemoryBudgetMiB = 1536, stagingMiB = 64, yieldUs = 200, limit30Fps = true, turnipSysmem = true,
        shaderCores = "little",
    ),
    BALANCED(
        "balanced", "Balanced", "Баланс",
        "Good picture with moderate load: 720p at 75% scale, no max GPU clock, 2 shader threads.",
        "Хорошая картинка и умеренная нагрузка: 720p, масштаб 75%, без макс. частоты GPU, 2 потока шейдеров.",
        Resolution.HD_720, RenderScale.THREE_QUARTER, false,
        shaderThreads = 2, gpuMemoryBudgetMiB = 2048, stagingMiB = 96, yieldUs = 100, limit30Fps = false, turnipSysmem = false,
        shaderCores = "nonprime",
    ),
    PERFORMANCE(
        "performance", "Performance", "Производительность",
        "Most FPS: 720p at 75% scale, max GPU clock, 3 shader threads. Runs hotter.",
        "Максимум FPS: 720p, масштаб 75%, макс. частота GPU, 3 потока шейдеров. Сильнее греется.",
        Resolution.HD_720, RenderScale.THREE_QUARTER, true,
        shaderThreads = 3, gpuMemoryBudgetMiB = 3072, stagingMiB = 128, yieldUs = 50, limit30Fps = false, turnipSysmem = false,
    ),
    MAXIMUM(
        "maximum", "Maximum", "Максимальный",
        "Best quality: 1080p at native scale, max GPU clock, automatic threads and memory. Needs a strong GPU and cooling.",
        "Лучшее качество: 1080p, родной масштаб, макс. частота GPU, потоки и память автоматически. Нужен мощный GPU и охлаждение.",
        Resolution.FULL_HD_1080, RenderScale.NATIVE, true,
        shaderThreads = 0, gpuMemoryBudgetMiB = 0, stagingMiB = 128, yieldUs = 50, limit30Fps = false, turnipSysmem = false,
    ),
    PS5_SLIM(
        "ps5_slim", "PS5 Slim", "PS5 Slim",
        "Same GPU as the PS5, so the same picture: 1080p at 75% scale. Tuned to run cooler: no max GPU clock, shader work kept off the fastest CPU core.",
        "Тот же GPU, что у PS5, поэтому та же картинка: 1080p, масштаб 75%. Настроена на меньший нагрев: без макс. частоты GPU, шейдеры не занимают самое быстрое ядро.",
        Resolution.FULL_HD_1080, RenderScale.THREE_QUARTER, false,
        shaderThreads = 2, gpuMemoryBudgetMiB = 3072, stagingMiB = 128, yieldUs = 100, limit30Fps = false, turnipSysmem = false,
        shaderCores = "nonprime",
    ),
    PS5(
        "ps5", "PS5", "PS5",
        "Console-like picture: 1080p at 75% scale with max GPU clock and 3 shader threads. Needs a strong GPU.",
        "Картинка как на консоли: 1080p, масштаб 75%, макс. частота GPU, 3 потока шейдеров. Нужен мощный GPU.",
        Resolution.FULL_HD_1080, RenderScale.THREE_QUARTER, true,
        shaderThreads = 3, gpuMemoryBudgetMiB = 3072, stagingMiB = 128, yieldUs = 50, limit30Fps = false, turnipSysmem = false,
    ),
    PS5_PRO(
        "ps5_pro", "PS5 Pro", "PS5 Pro",
        "Highest quality: 1440p at native scale and max GPU clock. Only for very strong GPUs. The emulator cannot switch on PS5 Pro-only game features; this raises the rendering resolution only.",
        "Максимальное качество: 1440p, родной масштаб, макс. частота GPU. Только для очень мощных GPU. Эмулятор не включает функции игр, доступные только на PS5 Pro, это лишь повышает разрешение рендера.",
        Resolution.QHD_1440, RenderScale.NATIVE, true,
        shaderThreads = 0, gpuMemoryBudgetMiB = 0, stagingMiB = 128, yieldUs = 50, limit30Fps = false, turnipSysmem = false,
    ),
    CUSTOM(
        "custom", "Custom", "Свой",
        "Uses the manual resolution, render scale and GPU clock from Settings → Graphics.",
        "Использует ручные разрешение, масштаб рендера и частоту GPU из Настроек → Графика.",
        null, null, null,
        shaderThreads = 0, gpuMemoryBudgetMiB = 0, stagingMiB = 0, yieldUs = 0, limit30Fps = false, turnipSysmem = false,
    );

    val label: String get() = L.tr(en, ru)
    val description: String get() = L.tr(descriptionEn, descriptionRu)

    /** Extra emulator flags; [forceLimit30] is the separate "limit to 30 FPS" switch. */
    fun extraArgs(forceLimit30: Boolean): Array<String> {
        val args = mutableListOf<String>()
        if (shaderThreads > 0) args += listOf("--shader-threads", shaderThreads.toString())
        if (gpuMemoryBudgetMiB > 0) args += listOf("--gpu-memory-budget", gpuMemoryBudgetMiB.toString())
        if (limit30Fps || forceLimit30) args += listOf("--vblank-frequency", "30")
        return args.toTypedArray()
    }

    /** Environment variables this profile adds (a game's own variables always win, see [mergeEnv]). */
    fun env(): List<EnvVar> {
        val vars = mutableListOf<EnvVar>()
        if (stagingMiB > 0) vars += EnvVar("KYTY_STAGING_MIB", stagingMiB.toString())
        if (yieldUs > 0) vars += EnvVar("KYTY_YIELD_US", yieldUs.toString())
        if (turnipSysmem) vars += EnvVar("TU_DEBUG", "sysmem")
        if (shaderCores.isNotEmpty()) vars += EnvVar("KYTY_SHADER_CORES", shaderCores)
        return vars
    }

    fun mergeEnv(gameEnv: List<EnvVar>): List<EnvVar> =
        gameEnv + env().filter { added -> gameEnv.none { it.key == added.key } }

    /** The profile [steps] tiers lighter (by estimated load); [CUSTOM] is never changed. */
    fun lowered(steps: Int): PerformanceProfile {
        val index = LADDER.indexOf(this)
        if (index < 0 || steps <= 0) return this
        return LADDER[(index - steps).coerceAtLeast(0)]
    }

    companion object {
        val DEFAULT = BALANCED

        /** Lightest to heaviest: internal pixels, GPU clock and CPU threads grow along the list. */
        private val LADDER = listOf(STABILITY, BALANCED, PERFORMANCE, PS5_SLIM, PS5, MAXIMUM, PS5_PRO)

        fun fromStorage(value: String?): PerformanceProfile =
            entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}
