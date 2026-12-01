package com.nightlyfox.ps5

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.sin

/**
 * Living background behind the launcher pages: a vertical gradient, two slowly drifting glows and faint PlayStation
 * symbols floating upwards, like the PS5 home screen. Costs a handful of draw calls per frame and stops when paused.
 */
class PsBackdrop(context: Context) : View(context) {
    private class Glyph(val kind: Int, val baseX: Float, val baseY: Float, val size: Float, val speed: Float, val spin: Float, val phase: Float)

    private val density = resources.displayMetrics.density
    private val background = Paint()
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private var glyphs: List<Glyph> = emptyList()
    private var glowRadius = 0f
    private val startTime = SystemClock.uptimeMillis()
    private var running = true

    fun setRunning(value: Boolean) {
        running = value
        if (value) postInvalidateOnAnimation()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        background.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), NightTheme.BG, mix(NightTheme.BG, NightTheme.SURFACE, 0.55f), Shader.TileMode.CLAMP)
        glowRadius = maxOf(w, h) * 0.55f
        val glow = withAlpha(NightTheme.ACCENT, if (NightTheme.IS_LIGHT) 40 else 56)
        glowPaint.shader = RadialGradient(0f, 0f, glowRadius, glow, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        val random = java.util.Random(7)
        glyphs = List(16) { index ->
            Glyph(
                kind = index,
                baseX = random.nextFloat() * w,
                baseY = random.nextFloat() * (h + 120f * density),
                size = (10f + random.nextFloat() * 16f) * density,
                speed = (6f + random.nextFloat() * 12f) * density,
                spin = (random.nextFloat() - 0.5f) * 24f,
                phase = random.nextFloat() * (2f * PI.toFloat()),
            )
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (SystemClock.uptimeMillis() - startTime) / 1000f
        canvas.drawRect(0f, 0f, w, h, background)
        canvas.save()
        canvas.translate(w * (0.25f + 0.1f * sin(t * 0.21f)), h * (0.18f + 0.05f * sin(t * 0.17f)))
        canvas.drawCircle(0f, 0f, glowRadius, glowPaint)
        canvas.restore()
        canvas.save()
        canvas.translate(w * (0.85f + 0.08f * sin(t * 0.13f + 1f)), h * (0.8f + 0.06f * sin(t * 0.19f + 2f)))
        canvas.drawCircle(0f, 0f, glowRadius * 0.8f, glowPaint)
        canvas.restore()
        val travel = h + 120f * density
        glyphs.forEach { glyph ->
            val y = h + 60f * density - ((glyph.baseY + t * glyph.speed) % travel)
            val x = glyph.baseX + sin(t * 0.4f + glyph.phase) * 14f * density
            val edgeFade = (minOf(y, h - y) / (h * 0.15f)).coerceIn(0f, 1f)
            glyphPaint.color = Fx.PS_COLORS[glyph.kind.mod(4)]
            glyphPaint.alpha = ((if (NightTheme.IS_LIGHT) 46 else 34) * edgeFade).toInt()
            glyphPaint.strokeWidth = glyph.size * 0.14f
            Fx.drawSymbol(canvas, glyph.kind, x, y, glyph.size, t * glyph.spin, glyphPaint, path)
        }
        if (running && isShown) postInvalidateOnAnimation()
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private fun mix(a: Int, b: Int, amount: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * amount).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * amount).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * amount).toInt(),
    )
}
