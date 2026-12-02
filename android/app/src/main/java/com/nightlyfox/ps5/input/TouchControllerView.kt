/*
 * Multi-touch handling (one owner control per pointer, sticks/D-pad tracking their finger until it
 * lifts) follows the Dolphin/Vita3K InputOverlay and RPCSX PadOverlay designs (GPL-2.0-or-later /
 * GPL-2.0); controls are drawn as vectors instead of bitmaps.
 */
package com.nightlyfox.ps5.input

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.nightlyfox.ps5.IconDrawable
import kotlin.math.abs
import kotlin.math.sin

/**
 * Liquid-Glass DualSense controller in the style of PS Remote Play: glossy glass diamonds for L1/L2/R1/R2, a petal
 * D-pad, glass face buttons with white symbols, glass sticks with a floating sphere, a dotted touch pad, tall Options,
 * a PS button and small Settings / Hide icons. In play mode every touch is consumed (so SDL's tap-to-Cross fallback
 * never fires) and the combined [PadState] goes to [onPadState]; PS, Settings and Hide are actions that go to
 * [onAction]. Buttons shrink and light up while pressed. In edit mode controls are dragged (with a magnet to the centre
 * lines) and the selection is reported to the editor.
 */
@SuppressLint("ViewConstructor")
class TouchControllerView(
    context: Context,
    private val onAction: (OverlayControl) -> Unit = {},
    private val onPadState: (PadState) -> Unit,
) : View(context) {

    var layout: OverlayLayout = OverlayLayout.DEFAULT
        set(value) {
            field = value
            boxes = emptyMap()
            invalidate()
        }

    var editMode: Boolean = false
        set(value) {
            field = value
            boxes = emptyMap()
            releaseAll()
            selected = null
            dragging = false
            invalidate()
        }

    var selected: OverlayControl? = null
        private set(value) {
            field = value
            onSelectionChanged(value)
        }

    var onSelectionChanged: (OverlayControl?) -> Unit = {}
    var onLayoutEdited: (OverlayLayout) -> Unit = {}

    private var boxes: Map<OverlayControl, ControlBox> = emptyMap()
    private val touches = LinkedHashMap<Int, Touch>()
    private var state = PadState.NEUTRAL
    private var dragDx = 0f
    private var dragDy = 0f
    private var dragging = false
    private val press = FloatArray(OverlayControl.entries.size)

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val dashed = DashPathEffect(floatArrayOf(12f, 10f), 0f)
    private val rect = RectF()
    private val path = Path()
    private val icon = IconDrawable(IconDrawable.Kind.SETTINGS, Color.WHITE)

    private fun currentBoxes(): Map<OverlayControl, ControlBox> {
        if (boxes.isEmpty() && width > 0 && height > 0) {
            boxes = OverlayGeometry.boxes(layout, width.toFloat(), height.toFloat(), includeHidden = editMode)
        }
        return boxes
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        boxes = emptyMap()
    }

    /** Lifts every finger, e.g. when the overlay is hidden or the activity pauses. */
    fun releaseAll() {
        touches.clear()
        publish()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (editMode) {
            onEditTouch(event)
        } else {
            onPlayTouch(event)
        }
        return true
    }

    private fun onPlayTouch(event: MotionEvent) {
        val all = currentBoxes()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // A fresh gesture: drop fingers whose UP was never delivered.
                if (event.actionMasked == MotionEvent.ACTION_DOWN) touches.clear()
                val i = event.actionIndex
                val control = OverlayGeometry.hit(all, event.getX(i), event.getY(i))
                if (control != null) {
                    touches[event.getPointerId(i)] = Touch(control, event.getX(i), event.getY(i))
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    if (control.kind == ControlKind.ACTION) onAction(control)
                }
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                val id = event.getPointerId(i)
                touches[id]?.let { touches[id] = it.copy(x = event.getX(i), y = event.getY(i)) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> touches.remove(event.getPointerId(event.actionIndex))
            MotionEvent.ACTION_CANCEL -> touches.clear()
        }
        publish()
    }

    private fun publish() {
        val next = OverlayGeometry.padState(currentBoxes(), touches.values)
        if (next != state) {
            state = next
            onPadState(next)
        }
        invalidate()
    }

    private fun onEditTouch(event: MotionEvent) {
        val all = currentBoxes()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val control = OverlayGeometry.hit(all, event.x, event.y)
                selected = control
                dragging = control != null
                control?.let { all[it] }?.let { box ->
                    dragDx = event.x - box.centerX
                    dragDy = event.y - box.centerY
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val control = selected ?: return
                val p = layout.placement(control)
                var nx = ((event.x - dragDx) / width).coerceIn(0.02f, 0.98f)
                var ny = ((event.y - dragDy) / height).coerceIn(0.02f, 0.98f)
                // Magnet: snap to the screen centre lines so symmetric layouts are easy.
                if (abs(nx - 0.5f) < MAGNET) nx = 0.5f
                if (abs(ny - 0.5f) < MAGNET) ny = 0.5f
                layout = layout.with(control, p.copy(x = nx, y = ny))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                if (selected != null) onLayoutEdited(layout)
                invalidate()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val alpha = (layout.opacity * 255).toInt().coerceIn(40, 255)
        var animating = false
        currentBoxes().forEach { (control, box) ->
            val visible = layout.placement(control).visible
            val index = control.ordinal
            val target = if (isPressed(control)) 1f else 0f
            var glow = press[index]
            if (glow != target) {
                glow += (target - glow) * 0.4f
                if (abs(target - glow) < 0.03f) glow = target else animating = true
                press[index] = glow
            }
            val a = if (visible) alpha else alpha / 2
            rim.pathEffect = if (visible) null else dashed
            val scale = 1f - 0.07f * glow
            canvas.save()
            canvas.scale(scale, scale, box.centerX, box.centerY)
            when (control.kind) {
                ControlKind.BUTTON -> if (control == OverlayControl.L3 || control == OverlayControl.R3) {
                    drawSmallButton(canvas, control, box, glow, a)
                } else {
                    drawFaceButton(canvas, control, box, glow, a)
                }
                ControlKind.SHOULDER, ControlKind.TRIGGER -> drawDiamond(canvas, control, box, glow, a)
                ControlKind.PILL -> if (control == OverlayControl.TOUCHPAD) drawTouchPad(canvas, box, glow, a) else drawOptions(canvas, control, box, glow, a)
                ControlKind.DPAD -> drawDpad(canvas, box, a)
                ControlKind.STICK -> drawStick(canvas, control, box, glow, a)
                ControlKind.ACTION -> drawAction(canvas, control, box, glow, a)
            }
            canvas.restore()
            rim.pathEffect = null
            if (editMode && control == selected) drawSelection(canvas, box)
        }
        if (editMode && dragging) drawGuides(canvas)
        if (animating || (editMode && selected != null)) postInvalidateOnAnimation()
    }

    private fun drawSelection(canvas: Canvas, box: ControlBox) {
        val pulse = 0.5f + 0.5f * sin(System.currentTimeMillis() / 180.0).toFloat()
        stroke.color = SELECTION
        stroke.alpha = (140 + 115 * pulse).toInt()
        stroke.strokeWidth = 3f * density
        val pad = (6f + 3f * pulse) * density
        rect.set(box.left - pad, box.top - pad, box.right + pad, box.bottom + pad)
        canvas.drawRoundRect(rect, 14f * density, 14f * density, stroke)
    }

    private fun drawGuides(canvas: Canvas) {
        stroke.color = SELECTION
        stroke.alpha = 70
        stroke.strokeWidth = 1.5f * density
        stroke.pathEffect = dashed
        canvas.drawLine(width / 2f, 0f, width / 2f, height.toFloat(), stroke)
        canvas.drawLine(0f, height / 2f, width.toFloat(), height / 2f, stroke)
        stroke.pathEffect = null
    }

    private fun isPressed(control: OverlayControl): Boolean = touches.values.any { it.control == control }

    private fun white(alpha: Float): Int = Color.argb(alpha.toInt().coerceIn(0, 255), 255, 255, 255)

    /**
     * Liquid-glass body: a milky translucent fill that brightens with [glow], a specular sheen across the upper half
     * and a rim that is bright at the top-left and fades towards the bottom-right.
     */
    private fun glassBody(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float, alpha: Int, glow: Float) {
        val a = alpha / 255f
        rect.set(l, t, r, b)
        fill.shader = LinearGradient(0f, t, 0f, b, white((78f + 110f * glow) * a), white((26f + 70f * glow) * a), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius, radius, fill)
        sheen.shader = LinearGradient(0f, t, 0f, t + (b - t) * 0.55f, white(95f * a), white(0f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius, radius, sheen)
        val width = maxOf(1.4f * density, (b - t) * 0.022f)
        rim.strokeWidth = width
        rim.shader = LinearGradient(
            l, t, r, b,
            intArrayOf(white(235f * a), white(30f * a), white(150f * a)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        rect.set(l + width / 2f, t + width / 2f, r - width / 2f, b - width / 2f)
        canvas.drawRoundRect(rect, maxOf(0f, radius - width / 2f), maxOf(0f, radius - width / 2f), rim)
    }

    private fun glassCircle(canvas: Canvas, cx: Float, cy: Float, radius: Float, alpha: Int, glow: Float) =
        glassBody(canvas, cx - radius, cy - radius, cx + radius, cy + radius, radius, alpha, glow)

    private fun label(canvas: Canvas, value: String, cx: Float, cy: Float, size: Float, alpha: Int) {
        text.color = Color.WHITE
        text.alpha = alpha
        text.textSize = size
        canvas.drawText(value, cx, cy - (text.ascent() + text.descent()) / 2f, text)
    }

    /** L1 / L2 / R1 / R2: a rounded glass diamond with an upright label. */
    private fun drawDiamond(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        val side = box.width / 1.4142f * 0.97f
        canvas.save()
        canvas.rotate(45f, box.centerX, box.centerY)
        glassBody(canvas, box.centerX - side / 2f, box.centerY - side / 2f, box.centerX + side / 2f, box.centerY + side / 2f, side * 0.32f, alpha, glow)
        canvas.restore()
        label(canvas, control.label, box.centerX, box.centerY, box.width * 0.30f, alpha)
    }

    private fun drawFaceButton(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        val radius = box.width / 2f
        glassCircle(canvas, box.centerX, box.centerY, radius, alpha, glow)
        val r = box.width * 0.2f
        val cx = box.centerX
        val cy = box.centerY
        stroke.color = Color.WHITE
        stroke.alpha = alpha
        stroke.strokeWidth = box.width * 0.065f
        when (control) {
            OverlayControl.CROSS -> {
                canvas.drawLine(cx - r, cy - r, cx + r, cy + r, stroke)
                canvas.drawLine(cx - r, cy + r, cx + r, cy - r, stroke)
            }
            OverlayControl.CIRCLE -> canvas.drawCircle(cx, cy, r * 1.08f, stroke)
            OverlayControl.SQUARE -> {
                rect.set(cx - r * 0.92f, cy - r * 0.92f, cx + r * 0.92f, cy + r * 0.92f)
                canvas.drawRoundRect(rect, r * 0.14f, r * 0.14f, stroke)
            }
            OverlayControl.TRIANGLE -> {
                path.reset()
                path.moveTo(cx, cy - r * 1.05f)
                path.lineTo(cx + r * 1.02f, cy + r * 0.72f)
                path.lineTo(cx - r * 1.02f, cy + r * 0.72f)
                path.close()
                canvas.drawPath(path, stroke)
            }
            else -> label(canvas, control.label, cx, cy, box.width * 0.34f, alpha)
        }
    }

    /** L3 / R3: a small glass button with the stick label. */
    private fun drawSmallButton(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        glassCircle(canvas, box.centerX, box.centerY, box.width / 2f, alpha, glow)
        label(canvas, control.label, box.centerX, box.centerY, box.width * 0.36f, alpha)
    }

    private fun drawTouchPad(canvas: Canvas, box: ControlBox, glow: Float, alpha: Int) {
        glassBody(canvas, box.left, box.top, box.right, box.bottom, box.height * 0.2f, alpha, glow)
        // Fine dot grid like the DualSense touch surface.
        fill.shader = null
        fill.color = Color.WHITE
        fill.alpha = (alpha * 0.4f).toInt()
        val step = box.height * 0.16f
        val dot = step * 0.1f
        var y = box.top + step * 1.2f
        while (y < box.bottom - step) {
            var x = box.left + step * 1.2f
            while (x < box.right - step) {
                canvas.drawCircle(x, y, dot, fill)
                x += step
            }
            y += step
        }
    }

    /** Options: a tall glass capsule with its name above, as on the DualSense. */
    private fun drawOptions(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        glassBody(canvas, box.left, box.top, box.right, box.bottom, box.width / 2f, alpha, glow)
        label(canvas, control.label, box.centerX, box.top - box.width * 0.5f, box.width * 0.42f, (alpha * 0.8f).toInt())
    }

    private fun drawAction(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        when (control) {
            OverlayControl.PS -> {
                glassCircle(canvas, box.centerX, box.centerY, box.width / 2f, alpha, glow)
                text.textSkewX = -0.18f
                label(canvas, "PS", box.centerX, box.centerY, box.height * 0.40f, alpha)
                text.textSkewX = 0f
            }
            else -> {
                // Settings and Hide are bare icons, like the corner controls of PS Remote Play.
                if (glow > 0f) glassCircle(canvas, box.centerX, box.centerY, box.width * 0.5f, alpha, glow)
                val inset = box.width * 0.22f
                icon.color = Color.WHITE
                icon.alpha = (alpha * 0.9f).toInt()
                icon.setBounds((box.left + inset).toInt(), (box.top + inset).toInt(), (box.right - inset).toInt(), (box.bottom - inset).toInt())
                icon.draw(canvas)
            }
        }
    }

    /** Four separate glass petals instead of a cross. */
    private fun drawDpad(canvas: Canvas, box: ControlBox, alpha: Int) {
        val third = box.width / 3f
        val gap = third * 0.07f
        val arms = listOf(
            PadButton.UP to RectF(box.left + third + gap, box.top, box.right - third - gap, box.top + third * 1.1f - gap),
            PadButton.DOWN to RectF(box.left + third + gap, box.bottom - third * 1.1f + gap, box.right - third - gap, box.bottom),
            PadButton.LEFT to RectF(box.left, box.top + third + gap, box.left + third * 1.1f - gap, box.bottom - third - gap),
            PadButton.RIGHT to RectF(box.right - third * 1.1f + gap, box.top + third + gap, box.right, box.bottom - third - gap),
        )
        arms.forEach { (direction, arm) ->
            val pressed = direction in state.buttons
            glassBody(canvas, arm.left, arm.top, arm.right, arm.bottom, third * 0.42f, alpha, if (pressed) 1f else 0f)
        }
    }

    private fun drawStick(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        val radius = box.width / 2f
        glassCircle(canvas, box.centerX, box.centerY, radius, (alpha * 0.8f).toInt(), glow * 0.5f)
        val touch = touches.values.lastOrNull { it.control == control }
        val (kx, ky) = touch?.let { PadGeometry.knobOffset(it.x - box.centerX, it.y - box.centerY, radius * 0.6f) } ?: (0f to 0f)
        val sx = box.centerX + kx
        val sy = box.centerY + ky
        val sphere = radius * 0.42f
        // A floating glass sphere: radial light from the top-left, soft rim.
        fill.shader = RadialGradient(
            sx - sphere * 0.35f, sy - sphere * 0.4f, sphere * 1.5f,
            white((if (touch != null) 235f else 175f) * alpha / 255f), white(40f * alpha / 255f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(sx, sy, sphere, fill)
        fill.shader = null
        rim.strokeWidth = maxOf(1.4f * density, sphere * 0.06f)
        rim.shader = LinearGradient(
            sx - sphere, sy - sphere, sx + sphere, sy + sphere,
            intArrayOf(white(240f * alpha / 255f), white(40f * alpha / 255f), white(160f * alpha / 255f)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(sx, sy, sphere - rim.strokeWidth / 2f, rim)
    }

    private companion object {
        const val MAGNET = 0.012f
        val SELECTION = Color.rgb(255, 196, 0)
    }
}
