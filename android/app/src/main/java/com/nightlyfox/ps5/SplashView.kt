package com.nightlyfox.ps5

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin

/**
 * Start-up animation in the spirit of the PS5 boot: a glow blooms, the fox appears with a shock ring, the wordmark
 * types in letter by letter, a light bar sweeps under it and symbols drift past. Tap to skip.
 */
@SuppressLint("ViewConstructor")
class SplashView(context: Context, private val onFinished: () -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val logo = context.getDrawable(R.drawable.fox_logo)?.mutate()
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val symbolPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val wordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
    }
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private var progress = 0f
    private var animator: ValueAnimator? = null
    private var finishing = false

    init {
        isClickable = true
    }

    fun start() {
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DURATION_MS
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = finish()
            })
            start()
        }
    }

    private fun finish() {
        if (finishing) return
        finishing = true
        animator?.cancel()
        animate().alpha(0f).setDuration(450).setInterpolator(Fx.soft).withEndAction { onFinished() }.start()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) finish()
        return true
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun part(start: Float, length: Float): Float = Fx.clamp01((progress - start) / length)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawColor(NightTheme.BG)
        val cx = w / 2f
        val cy = h * 0.42f
        val unit = minOf(w, h)

        // 1. glow bloom
        val bloom = Fx.easeOutCubic(part(0f, 0.45f))
        val glowRadius = unit * (0.25f + 0.65f * bloom)
        glowPaint.shader = RadialGradient(
            cx, cy, glowRadius,
            Color.argb((120 * bloom).toInt(), Color.red(NightTheme.ACCENT), Color.green(NightTheme.ACCENT), Color.blue(NightTheme.ACCENT)),
            Color.TRANSPARENT, Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, glowRadius, glowPaint)

        // 2. drifting PS symbols
        val drift = part(0.05f, 0.9f)
        for (i in 0 until 12) {
            val seed = (i * 0.618f) % 1f
            val x = w * (0.08f + 0.84f * ((i * 0.37f) % 1f))
            val y = h * (1.05f - ((seed + drift * 0.55f) % 1f) * 1.1f)
            symbolPaint.color = Fx.PS_COLORS[i % 4]
            symbolPaint.alpha = (70 * Fx.clamp01(sin(((seed + drift * 0.55f) % 1f) * Math.PI.toFloat()))).toInt()
            symbolPaint.strokeWidth = 2.2f * density
            Fx.drawSymbol(canvas, i, x, y, (9f + (i % 4) * 4f) * density, progress * 90f * (if (i % 2 == 0) 1 else -1), symbolPaint, path)
        }

        // 3. fox + shock ring
        val logoSize = unit * 0.30f
        val appear = part(0.06f, 0.34f)
        val scale = 0.55f + 0.45f * Fx.easeOutBack(appear)
        val ring = part(0.14f, 0.5f)
        if (ring > 0f && ring < 1f) {
            ringPaint.color = NightTheme.ACCENT
            ringPaint.alpha = (150 * (1f - ring)).toInt()
            ringPaint.strokeWidth = (3f + 5f * (1f - ring)) * density
            canvas.drawCircle(cx, cy, logoSize * (0.6f + 1.6f * Fx.easeOutCubic(ring)), ringPaint)
        }
        logo?.let { drawable ->
            val half = logoSize / 2f * scale
            drawable.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
            drawable.setColorFilter(NightTheme.TEXT, PorterDuff.Mode.SRC_IN)
            drawable.alpha = (255 * Fx.clamp01(appear * 1.6f)).toInt()
            drawable.draw(canvas)
        }

        // 4. wordmark, letter by letter
        val word = "NIGHTLYFOX"
        wordPaint.textSize = unit * 0.085f
        val spacing = wordPaint.textSize * 0.28f
        val widths = FloatArray(word.length) { wordPaint.measureText(word[it].toString()) }
        val total = widths.sum() + spacing * (word.length - 1)
        var x = cx - total / 2f
        val baseline = cy + logoSize * 0.78f
        for (i in word.indices) {
            val letter = part(0.34f + i * 0.028f, 0.16f)
            if (letter > 0f) {
                wordPaint.color = NightTheme.TEXT
                wordPaint.alpha = (255 * letter).toInt()
                canvas.drawText(word[i].toString(), x, baseline + (1f - Fx.easeOutCubic(letter)) * 22f * density, wordPaint)
            }
            x += widths[i] + spacing
        }

        // 5. light sweep + tagline
        val sweep = part(0.55f, 0.3f)
        if (sweep > 0f) {
            val half = total / 2f * Fx.easeOutCubic(sweep)
            barPaint.strokeWidth = 3f * density
            barPaint.color = NightTheme.ACCENT
            barPaint.alpha = (255 * (1f - part(0.86f, 0.14f))).toInt()
            canvas.drawLine(cx - half, baseline + 18f * density, cx + half, baseline + 18f * density, barPaint)
        }
        val tag = part(0.66f, 0.2f)
        if (tag > 0f) {
            tagPaint.textSize = unit * 0.032f
            tagPaint.letterSpacing = 0.22f
            tagPaint.color = NightTheme.TEXT_DIM
            tagPaint.alpha = (255 * tag).toInt()
            canvas.drawText(L.tr("PS5 EMULATOR FOR ANDROID", "ЭМУЛЯТОР PS5 ДЛЯ ANDROID"), cx, baseline + 52f * density, tagPaint)
        }
    }

    private companion object {
        const val DURATION_MS = 2800L
    }
}
