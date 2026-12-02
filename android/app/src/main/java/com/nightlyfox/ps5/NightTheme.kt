package com.nightlyfox.ps5

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable

/** One complete set of launcher colours. Values live in the generated [Palettes]. */
data class Palette(
    val bg: Int,
    val topBar: Int,
    val surface: Int,
    val surfaceHi: Int,
    val stroke: Int,
    val text: Int,
    val textDim: Int,
    val accent: Int,
    val accentDeep: Int,
    val light: Boolean,
)

/** Selectable themes. [styleRes] is the matching Android theme (dialogs, buttons) from themes.xml. */
enum class ThemeId(val storageValue: String, val styleRes: Int, private val en: String, private val ru: String) {
    STANDARD("standard", R.style.Theme_NightlyFox, "Standard", "Стандартная"),
    DARK("dark", R.style.Theme_NightlyFox_Dark, "Dark", "Тёмная"),
    WHITE("white", R.style.Theme_NightlyFox_White, "White", "Белая"),
    NEON("neon", R.style.Theme_NightlyFox_Neon, "Neon", "Неоновая");

    val label: String get() = L.tr(en, ru)

    val palette: Palette
        get() = when (this) {
            STANDARD -> Palettes.STANDARD
            DARK -> Palettes.DARK
            WHITE -> Palettes.WHITE
            NEON -> Palettes.NEON
        }

    companion object {
        fun fromStorage(value: String?): ThemeId = entries.firstOrNull { it.storageValue == value } ?: STANDARD
    }
}

/** NightlyFox colours and drawable helpers for the active theme (switch with [apply] before building views). */
object NightTheme {
    @Volatile
    var theme: ThemeId = ThemeId.STANDARD
        private set

    private val p: Palette get() = theme.palette

    fun apply(id: ThemeId) {
        theme = id
    }

    val BG: Int get() = p.bg
    val TOP_BAR: Int get() = p.topBar
    val SURFACE: Int get() = p.surface
    val SURFACE_HI: Int get() = p.surfaceHi
    val STROKE: Int get() = p.stroke
    val TEXT: Int get() = p.text
    val TEXT_DIM: Int get() = p.textDim
    val ACCENT: Int get() = p.accent
    val ACCENT_DEEP: Int get() = p.accentDeep
    val IS_LIGHT: Boolean get() = p.light

    /** Text/icons drawn on top of [ACCENT_DEEP] fills. */
    val ON_ACCENT: Int get() = Color.WHITE

    fun rounded(radiusPx: Float, fill: Int, strokePx: Int = 0, stroke: Int = STROKE): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, stroke)
        }

    /** A Liquid Glass surface (see [GlassDrawable]); [tint] adds a coloured glow from the top-left. */
    fun glass(radiusPx: Float, tint: Int? = null): Drawable = GlassDrawable(radiusPx, tint)

    /**
     * Interactive glass background: brightens while pressed and shows an accent ring while focused. A [fill] equal to
     * [ACCENT_DEEP] (primary buttons) tints the glass with the accent colour.
     */
    fun focusRing(radiusPx: Float, fill: Int, ringPx: Int, idlePx: Int): StateListDrawable =
        Glass.interactive(radiusPx, if (fill == ACCENT_DEEP) ACCENT_DEEP else null, maxOf(ringPx, 2).toFloat())
}
