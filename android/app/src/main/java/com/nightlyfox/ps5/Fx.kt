package com.nightlyfox.ps5

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator

/** Shared animation helpers and the four PlayStation symbols used across the launcher and the touch controller. */
object Fx {
    /** Fast start, long soft landing (Material "emphasised decelerate"). */
    val smooth = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    val soft = DecelerateInterpolator(1.6f)
    val pop = OvershootInterpolator(1.6f)

    /** Cross (blue), circle (red), square (pink), triangle (green): the colours of the PS face buttons. */
    val PS_COLORS = intArrayOf(
        Color.rgb(124, 178, 232),
        Color.rgb(255, 102, 102),
        Color.rgb(232, 149, 200),
        Color.rgb(64, 224, 176),
    )

    private fun density(view: View) = view.resources.displayMetrics.density

    /** Fades [view] in while it rises [riseDp] dp, after [delayMs]. */
    fun enter(view: View, delayMs: Long = 0L, riseDp: Float = 24f, durationMs: Long = 460L) {
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = riseDp * density(view)
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delayMs)
            .setDuration(durationMs)
            .setInterpolator(smooth)
            .start()
    }

    /** Pops [view] in from 60% size with a little overshoot. */
    fun popIn(view: View, delayMs: Long = 0L) {
        view.animate().cancel()
        view.alpha = 0f
        view.scaleX = 0.6f
        view.scaleY = 0.6f
        view.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(delayMs).setDuration(420).setInterpolator(pop).start()
    }

    fun stagger(views: List<View>, startMs: Long = 0L, stepMs: Long = 55L, riseDp: Float = 22f) {
        views.forEachIndexed { index, view -> enter(view, startMs + index * stepMs, riseDp) }
    }

    /** Shrinks [view] a little while a finger is down and springs back on release. Does not consume the touch. */
    @SuppressLint("ClickableViewAccessibility")
    fun pressable(view: View, pressedScale: Float = 0.96f) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    v.animate().scaleX(pressedScale).scaleY(pressedScale).setDuration(90).setInterpolator(soft).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(pop).start()
            }
            false
        }
    }

    /** Draws PS symbol [kind] (0 cross, 1 circle, 2 square, 3 triangle) centred at ([cx], [cy]) with radius [r]. */
    fun drawSymbol(canvas: Canvas, kind: Int, cx: Float, cy: Float, r: Float, rotation: Float, paint: Paint, path: Path) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(rotation)
        when (kind.mod(4)) {
            0 -> {
                canvas.drawLine(-r, -r, r, r, paint)
                canvas.drawLine(-r, r, r, -r, paint)
            }
            1 -> canvas.drawCircle(0f, 0f, r * 1.05f, paint)
            2 -> canvas.drawRoundRect(-r * 0.9f, -r * 0.9f, r * 0.9f, r * 0.9f, r * 0.2f, r * 0.2f, paint)
            else -> {
                path.reset()
                path.moveTo(0f, -r * 1.05f)
                path.lineTo(r * 1.02f, r * 0.8f)
                path.lineTo(-r * 1.02f, r * 0.8f)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
        canvas.restore()
    }

    fun clamp01(value: Float): Float = value.coerceIn(0f, 1f)

    fun easeOutCubic(t: Float): Float {
        val u = 1f - clamp01(t)
        return 1f - u * u * u
    }

    fun easeOutBack(t: Float): Float {
        val u = clamp01(t) - 1f
        return 1f + 2.2f * u * u * u + 1.2f * u * u
    }
}
