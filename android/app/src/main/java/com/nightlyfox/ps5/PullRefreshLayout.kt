package com.nightlyfox.ps5

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.exp

/**
 * Swipe-to-refresh in both directions: pull down at the top of the list, or swipe up past its end. The content
 * follows the finger with rubber-band resistance, a ring fills while pulling and spins while refreshing.
 * [scrollTarget] is the scrolling child that decides whether the list is at an edge.
 */
@SuppressLint("ViewConstructor")
class PullRefreshLayout(
    context: Context,
    private val content: View,
    private val scrollTarget: View,
    private val onRefresh: () -> Unit,
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val threshold = 76f * density
    private val maxPull = 150f * density
    private val holdOffset = 58f * density
    private val topIndicator = RefreshRing(context)
    private val bottomIndicator = RefreshRing(context)

    private var downX = 0f
    private var downY = 0f
    private var direction = 0 // +1: pulling down at the top, -1: pulling up at the bottom
    private var pull = 0f
    private var refreshing = false
    private var refreshStartedAt = 0L

    init {
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val size = (40 * density).toInt()
        addView(topIndicator, LayoutParams(size, size, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        addView(bottomIndicator, LayoutParams(size, size, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        topIndicator.alpha = 0f
        bottomIndicator.alpha = 0f
    }

    private fun resist(distance: Float): Float = maxPull * (1f - exp(-distance / (maxPull * 0.9f)))

    /** Called by the owner when the refresh work has finished. */
    fun finishRefresh() {
        if (!refreshing) return
        val wait = (MIN_SPIN_MS - (SystemClock.uptimeMillis() - refreshStartedAt)).coerceAtLeast(0L)
        postDelayed({ settle() }, wait)
    }

    private fun settle() {
        refreshing = false
        topIndicator.stopSpin()
        bottomIndicator.stopSpin()
        content.animate().translationY(0f).setDuration(360).setInterpolator(Fx.smooth).start()
        topIndicator.animate().alpha(0f).translationY(-40f * density).setDuration(280).start()
        bottomIndicator.animate().alpha(0f).translationY(40f * density).setDuration(280).start()
        pull = 0f
        direction = 0
    }

    private fun detect(event: MotionEvent): Boolean {
        val dy = event.y - downY
        val dx = event.x - downX
        if (abs(dy) <= slop || abs(dy) <= abs(dx) * 1.5f) return false
        direction = when {
            dy > 0 && !scrollTarget.canScrollVertically(-1) -> 1
            dy < 0 && !scrollTarget.canScrollVertically(1) -> -1
            else -> 0
        }
        if (direction != 0) downY = event.y
        return direction != 0
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (refreshing) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                direction = 0
            }
            MotionEvent.ACTION_MOVE -> return direction != 0 || detect(event)
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (refreshing) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                direction = 0
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (direction == 0 && !detect(event)) return true
                val raw = (event.y - downY) * direction
                pull = resist(raw.coerceAtLeast(0f))
                content.translationY = pull * direction
                val progress = Fx.clamp01(pull / threshold)
                val indicator = if (direction > 0) topIndicator else bottomIndicator
                indicator.alpha = progress
                indicator.translationY = direction * (pull * 0.7f - 40f * density)
                indicator.setProgress(progress)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (direction != 0 && pull >= threshold && event.actionMasked == MotionEvent.ACTION_UP) {
                    start()
                } else {
                    settle()
                }
                return true
            }
        }
        return true
    }

    private fun start() {
        refreshing = true
        refreshStartedAt = SystemClock.uptimeMillis()
        val indicator = if (direction > 0) topIndicator else bottomIndicator
        content.animate().translationY(direction * holdOffset).setDuration(240).setInterpolator(Fx.smooth).start()
        indicator.animate().alpha(1f).translationY(direction * (holdOffset * 0.7f - 40f * density)).setDuration(240).start()
        indicator.startSpin()
        onRefresh()
    }

    /** Circular indicator: the arc grows with the pull and rotates while refreshing. */
    private class RefreshRing(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val rect = RectF()
        private var sweep = 0f
        private var rotation = 0f
        private var spinner: ValueAnimator? = null

        fun setProgress(progress: Float) {
            sweep = 300f * progress
            rotation = progress * 180f
            invalidate()
        }

        fun startSpin() {
            sweep = 270f
            spinner?.cancel()
            spinner = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 900
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    rotation = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stopSpin() {
            spinner?.cancel()
            spinner = null
        }

        override fun onDetachedFromWindow() {
            stopSpin()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val r = minOf(width, height) / 2f
            track.color = NightTheme.SURFACE_HI
            canvas.drawCircle(width / 2f, height / 2f, r, track)
            arc.color = NightTheme.ACCENT
            arc.strokeWidth = 3f * density
            val inset = r * 0.38f
            rect.set(width / 2f - r + inset, height / 2f - r + inset, width / 2f + r - inset, height / 2f + r - inset)
            canvas.drawArc(rect, -90f + rotation, sweep, false, arc)
        }
    }

    private companion object {
        const val MIN_SPIN_MS = 750L
    }
}
