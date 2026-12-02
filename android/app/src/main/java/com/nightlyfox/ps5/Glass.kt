package com.nightlyfox.ps5

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable

/**
 * "Liquid Glass" surface: a frosted translucent body with a soft light gradient, an optional colour tint glowing from
 * the top-left, a specular sheen along the top edge and a refractive rim that is bright where the light hits and fades
 * on the far side. It lets the animated backdrop show through, so it reads as glass lying over the scene.
 * [boost] brightens it (pressed), [ring] adds a focus ring.
 */
class GlassDrawable(
    private val radius: Float,
    private val tint: Int? = null,
    private val boost: Float = 0f,
    private val ring: Int? = null,
    private val ringWidth: Float = 0f,
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()
    private var glassAlpha = 255

    private fun white(alpha: Int) = Color.argb(alpha.coerceIn(0, 255), 255, 255, 255)

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) return
        val light = NightTheme.IS_LIGHT
        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val right = bounds.right.toFloat()
        val bottom = bounds.bottom.toFloat()
        val w = right - left
        val h = bottom - top
        val lift = (boost * 55f).toInt()
        fill.shader = LinearGradient(
            0f, top, 0f, bottom,
            white((if (light) 205 else 62) + lift), white((if (light) 135 else 20) + lift / 2),
            Shader.TileMode.CLAMP,
        )
        tint?.let { color ->
            tintPaint.shader = RadialGradient(
                left + w * 0.18f, top, maxOf(w, h) * 0.95f,
                Color.argb(if (light) 70 else 100, Color.red(color), Color.green(color), Color.blue(color)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP,
            )
        }
        sheen.shader = LinearGradient(0f, top, 0f, top + h * 0.55f, white(if (light) 170 else 80), white(0), Shader.TileMode.CLAMP)
        rim.strokeWidth = maxOf(1.1f, minOf(w, h) * 0.012f)
        rim.shader = LinearGradient(
            left, top, right, bottom,
            intArrayOf(white(if (light) 255 else 215), white(if (light) 120 else 24), white(if (light) 200 else 120)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        ringPaint.strokeWidth = ringWidth
        ringPaint.color = ring ?: Color.TRANSPARENT
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return
        val r = minOf(radius, minOf(bounds.width(), bounds.height()) / 2f)
        canvas.saveLayerAlpha(null, glassAlpha)
        box.set(bounds)
        canvas.drawRoundRect(box, r, r, fill)
        if (tint != null) canvas.drawRoundRect(box, r, r, tintPaint)
        canvas.drawRoundRect(box, r, r, sheen)
        val inset = rim.strokeWidth / 2f
        box.set(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset)
        canvas.drawRoundRect(box, r - inset, r - inset, rim)
        if (ring != null && ringWidth > 0f) {
            val ringInset = ringWidth / 2f
            box.set(bounds.left + ringInset, bounds.top + ringInset, bounds.right - ringInset, bounds.bottom - ringInset)
            canvas.drawRoundRect(box, r - ringInset, r - ringInset, ringPaint)
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        glassAlpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

object Glass {
    /** A glass surface that brightens when pressed and shows an accent ring when focused (gamepad / keyboard navigation). */
    fun interactive(radius: Float, tint: Int? = null, ringPx: Float = 2f): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GlassDrawable(radius, tint, 0f, NightTheme.ACCENT, ringPx))
        addState(intArrayOf(android.R.attr.state_pressed), GlassDrawable(radius, tint, 1f))
        addState(intArrayOf(), GlassDrawable(radius, tint))
    }
}
