package com.kytyps5.android

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable

/** NightlyFox colours and drawable helpers: near-black surfaces, white text, PlayStation-blue accent. */
object NightTheme {
    val BG: Int = Color.rgb(7, 9, 14)
    val TOP_BAR: Int = Color.rgb(11, 14, 21)
    val SURFACE: Int = Color.rgb(18, 22, 31)
    val SURFACE_HI: Int = Color.rgb(26, 31, 43)
    val STROKE: Int = Color.rgb(44, 51, 68)
    val TEXT: Int = Color.rgb(243, 245, 249)
    val TEXT_DIM: Int = Color.rgb(152, 161, 179)
    val ACCENT: Int = Color.rgb(77, 163, 255)
    val ACCENT_DEEP: Int = Color.rgb(0, 112, 209)

    fun rounded(radiusPx: Float, fill: Int, strokePx: Int = 0, stroke: Int = STROKE): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, stroke)
        }

    /**
     * Card background: a white ring while focused (gamepad, D-pad or keyboard navigation), an accent ring
     * while pressed, and a thin outline otherwise.
     */
    fun focusRing(radiusPx: Float, fill: Int, ringPx: Int, idlePx: Int): StateListDrawable =
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(radiusPx, fill, ringPx, Color.WHITE))
            addState(intArrayOf(android.R.attr.state_pressed), rounded(radiusPx, SURFACE_HI, ringPx, ACCENT))
            addState(intArrayOf(), rounded(radiusPx, fill, idlePx, STROKE))
        }
}
