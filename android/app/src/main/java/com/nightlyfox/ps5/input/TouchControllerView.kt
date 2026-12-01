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
 * PS5 DualSense-style on-screen controller. In play mode every touch is consumed (so SDL's tap-to-Cross fallback
 * never fires) and the combined [PadState] goes to [onPadState]; PS and Settings are actions, not pad buttons, and go
 * to [onAction]. Buttons animate: they shrink and glow while pressed. In edit mode controls are dragged (with a magnet
 * to the screen centre lines) and the selection is reported to the editor.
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
    private val gearIcon = IconDrawable(IconDrawable.Kind.SETTINGS, Color.WHITE)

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
        val alpha = (layout.opacity * 255).toInt().coerceIn(30, 255)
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
            stroke.pathEffect = if (visible) null else dashed
            val scale = 1f - 0.08f * glow
            canvas.save()
            canvas.scale(scale, scale, box.centerX, box.centerY)
            when (control.kind) {
                ControlKind.BUTTON -> if (control == OverlayControl.L3 || control == OverlayControl.R3) {
                    drawStickClick(canvas, control, box, glow, a)
                } else {
                    drawFaceButton(canvas, control, box, glow, a)
                }
                ControlKind.SHOULDER, ControlKind.TRIGGER -> drawShoulder(canvas, control, box, glow, a)
                ControlKind.PILL -> drawPill(canvas, control, box, glow, a)
                ControlKind.DPAD -> drawDpad(canvas, box, a)
                ControlKind.STICK -> drawStick(canvas, control, box, glow, a)
                ControlKind.ACTION -> drawAction(canvas, control, box, glow, a)
            }
            canvas.restore()
            stroke.pathEffect = null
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

    /** Glass body: dark translucent fill, ring in the button's own colour, soft halo and tinted fill while pressed. */
    private fun base(canvas: Canvas, box: ControlBox, glow: Float, alpha: Int, round: Boolean, accent: Int = Color.WHITE) {
        val radius = box.height / 2f
        if (glow > 0f) {
            fill.shader = RadialGradient(
                box.centerX, box.centerY, box.width * 0.95f,
                Color.argb((150 * glow * alpha / 255f).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.TRANSPARENT, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(box.centerX, box.centerY, box.width * 0.95f, fill)
            fill.shader = null
        }
        fill.color = if (glow > 0.5f) accent else GLASS_FILL
        fill.alpha = (alpha * (0.62f - 0.28f * glow)).toInt()
        stroke.color = accent
        stroke.alpha = alpha
        stroke.strokeWidth = box.height * 0.05f
        rect.set(box.left, box.top, box.right, box.bottom)
        if (round) {
            canvas.drawOval(rect, fill)
            canvas.drawOval(rect, stroke)
            // Fine inner ring for a more detailed, machined look.
            stroke.alpha = alpha / 3
            stroke.strokeWidth = box.height * 0.018f
            canvas.drawCircle(box.centerX, box.centerY, radius * 0.84f, stroke)
        } else {
            canvas.drawRoundRect(rect, radius, radius, fill)
            canvas.drawRoundRect(rect, radius, radius, stroke)
        }
    }

    private fun drawFaceButton(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        val accent = when (control) {
            OverlayControl.CROSS -> Fx_CROSS
            OverlayControl.CIRCLE -> Fx_CIRCLE
            OverlayControl.SQUARE -> Fx_SQUARE
            OverlayControl.TRIANGLE -> Fx_TRIANGLE
            else -> Color.WHITE
        }
        base(canvas, box, glow, alpha, round = true, accent = accent)
        val r = box.width * 0.24f
        val cx = box.centerX
        val cy = box.centerY
        stroke.strokeWidth = box.width * 0.09f
        stroke.color = if (glow > 0.5f) Color.WHITE else accent
        stroke.alpha = alpha
        when (control) {
            OverlayControl.CROSS -> {
                canvas.drawLine(cx - r, cy - r, cx + r, cy + r, stroke)
                canvas.drawLine(cx - r, cy + r, cx + r, cy - r, stroke)
            }
            OverlayControl.CIRCLE -> canvas.drawCircle(cx, cy, r * 1.05f, stroke)
            OverlayControl.SQUARE -> {
                rect.set(cx - r * 0.9f, cy - r * 0.9f, cx + r * 0.9f, cy + r * 0.9f)
                canvas.drawRoundRect(rect, r * 0.18f, r * 0.18f, stroke)
            }
            OverlayControl.TRIANGLE -> {
                path.reset()
                path.moveTo(cx, cy - r * 1.05f)
                path.lineTo(cx + r * 1.02f, cy + r * 0.72f)
                path.lineTo(cx - r * 1.02f, cy + r * 0.72f)
                path.close()
                canvas.drawPath(path, stroke)
            }
            else -> label(canvas, control.label, box, alpha)
        }
    }

    /** L3 / R3: a stick-click button with a small stick glyph and its label. */
    private fun drawStickClick(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        base(canvas, box, glow, alpha, round = true, accent = PILL_ACCENT)
        val cx = box.centerX
        val cy = box.centerY - box.height * 0.12f
        stroke.color = Color.WHITE
        stroke.alpha = alpha
        stroke.strokeWidth = box.height * 0.045f
        canvas.drawCircle(cx, cy, box.height * 0.2f, stroke)
        fill.color = Color.WHITE
        fill.alpha = alpha
        canvas.drawCircle(cx, cy, box.height * 0.08f, fill)
        text.color = Color.WHITE
        text.alpha = alpha
        text.textSize = box.height * 0.24f
        canvas.drawText(control.label, cx, box.centerY + box.height * 0.33f, text)
    }

    private fun drawShoulder(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        base(canvas, box, glow, alpha, round = false, accent = PILL_ACCENT)
        label(canvas, control.label, box, alpha)
        if (control.kind == ControlKind.TRIGGER) {
            // Trigger travel hint: a short bar along the top edge.
            fill.color = Color.WHITE
            fill.alpha = alpha / 2
            val barWidth = box.width * 0.4f
            rect.set(box.centerX - barWidth / 2f, box.top + box.height * 0.12f, box.centerX + barWidth / 2f, box.top + box.height * 0.2f)
            canvas.drawRoundRect(rect, 6f, 6f, fill)
        }
    }

    private fun drawPill(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        base(canvas, box, glow, alpha, round = false, accent = PILL_ACCENT)
        if (control == OverlayControl.OPTIONS) {
            // Three short lines, as on the DualSense Options button.
            stroke.color = Color.WHITE
            stroke.alpha = alpha
            stroke.strokeWidth = box.height * 0.08f
            val half = box.height * 0.28f
            for (i in -1..1) {
                val y = box.centerY + i * box.height * 0.22f
                canvas.drawLine(box.centerX - half, y, box.centerX + half, y, stroke)
            }
        } else {
            label(canvas, control.label, box, alpha)
        }
    }

    private fun drawAction(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        val accent = if (control == OverlayControl.PS) PS_ACCENT else PILL_ACCENT
        base(canvas, box, glow, alpha, round = true, accent = accent)
        if (control == OverlayControl.GEAR) {
            val inset = box.width * 0.24f
            gearIcon.color = Color.WHITE
            gearIcon.alpha = alpha
            gearIcon.setBounds((box.left + inset).toInt(), (box.top + inset).toInt(), (box.right - inset).toInt(), (box.bottom - inset).toInt())
            gearIcon.draw(canvas)
        } else {
            text.color = Color.WHITE
            text.alpha = alpha
            text.textSize = box.height * 0.40f
            text.textSkewX = -0.18f
            canvas.drawText("PS", box.centerX, box.centerY - (text.ascent() + text.descent()) / 2f, text)
            text.textSkewX = 0f
        }
    }

    private fun label(canvas: Canvas, value: String, box: ControlBox, alpha: Int) {
        text.color = Color.WHITE
        text.alpha = alpha
        text.textSize = minOf(box.height * 0.42f, box.width * 0.9f / value.length.coerceAtLeast(2) * 1.7f)
        canvas.drawText(value, box.centerX, box.centerY - (text.ascent() + text.descent()) / 2f, text)
    }

    private fun drawDpad(canvas: Canvas, box: ControlBox, alpha: Int) {
        val third = box.width / 3f
        val arms = listOf(
            PadButton.UP to RectF(box.left + third, box.top, box.right - third, box.top + third * 1.1f),
            PadButton.DOWN to RectF(box.left + third, box.bottom - third * 1.1f, box.right - third, box.bottom),
            PadButton.LEFT to RectF(box.left, box.top + third, box.left + third * 1.1f, box.bottom - third),
            PadButton.RIGHT to RectF(box.right - third * 1.1f, box.top + third, box.right, box.bottom - third),
        )
        stroke.color = Color.WHITE
        stroke.alpha = alpha
        stroke.strokeWidth = box.height * 0.02f
        val a = third * 0.2f
        arms.forEach { (direction, arm) ->
            val pressed = direction in state.buttons
            fill.color = if (pressed) Color.WHITE else GLASS_FILL
            fill.alpha = alpha * (if (pressed) 2 else 3) / 5
            canvas.drawRoundRect(arm, third * 0.22f, third * 0.22f, fill)
            canvas.drawRoundRect(arm, third * 0.22f, third * 0.22f, stroke)
            // Arrow head pointing outwards, so the pad reads as a D-pad even at low opacity.
            val cx = arm.centerX()
            val cy = arm.centerY()
            path.reset()
            when (direction) {
                PadButton.UP -> { path.moveTo(cx, cy - a); path.lineTo(cx - a, cy + a * 0.8f); path.lineTo(cx + a, cy + a * 0.8f) }
                PadButton.DOWN -> { path.moveTo(cx, cy + a); path.lineTo(cx - a, cy - a * 0.8f); path.lineTo(cx + a, cy - a * 0.8f) }
                PadButton.LEFT -> { path.moveTo(cx - a, cy); path.lineTo(cx + a * 0.8f, cy - a); path.lineTo(cx + a * 0.8f, cy + a) }
                else -> { path.moveTo(cx + a, cy); path.lineTo(cx - a * 0.8f, cy - a); path.lineTo(cx - a * 0.8f, cy + a) }
            }
            path.close()
            fill.color = if (pressed) GLASS_FILL else Color.WHITE
            fill.alpha = alpha * 4 / 5
            canvas.drawPath(path, fill)
        }
        // Centre hub.
        fill.color = GLASS_FILL
        fill.alpha = alpha * 3 / 5
        canvas.drawCircle(box.centerX, box.centerY, third * 0.42f, fill)
        stroke.alpha = alpha / 2
        canvas.drawCircle(box.centerX, box.centerY, third * 0.42f, stroke)
    }

    private fun drawStick(canvas: Canvas, control: OverlayControl, box: ControlBox, glow: Float, alpha: Int) {
        val radius = box.width / 2f
        fill.color = IDLE_FILL
        fill.alpha = alpha / 2
        stroke.color = Color.WHITE
        stroke.alpha = alpha
        stroke.strokeWidth = box.width * 0.02f
        canvas.drawCircle(box.centerX, box.centerY, radius, fill)
        canvas.drawCircle(box.centerX, box.centerY, radius, stroke)
        // Direction chevrons around the rim.
        stroke.alpha = alpha * 2 / 3
        stroke.strokeWidth = box.width * 0.016f
        val chevron = radius * 0.07f
        val rim = radius * 0.86f
        for (k in 0 until 4) {
            canvas.save()
            canvas.rotate(k * 90f, box.centerX, box.centerY)
            path.reset()
            path.moveTo(box.centerX - chevron, box.centerY - rim + chevron)
            path.lineTo(box.centerX, box.centerY - rim)
            path.lineTo(box.centerX + chevron, box.centerY - rim + chevron)
            canvas.drawPath(path, stroke)
            canvas.restore()
        }
        stroke.alpha = alpha / 4
        canvas.drawCircle(box.centerX, box.centerY, radius * 0.7f, stroke)
        val touch = touches.values.lastOrNull { it.control == control }
        val (kx, ky) = touch?.let { PadGeometry.knobOffset(it.x - box.centerX, it.y - box.centerY, radius * 0.6f) } ?: (0f to 0f)
        if (touch != null) {
            fill.color = PS_ACCENT
            fill.alpha = alpha / 3
            canvas.drawCircle(box.centerX + kx, box.centerY + ky, radius * 0.62f, fill)
        }
        fill.color = if (touch != null) Color.rgb(205, 212, 228) else KNOB_FILL
        fill.alpha = alpha
        stroke.color = Color.WHITE
        stroke.alpha = alpha
        stroke.strokeWidth = box.width * 0.02f
        canvas.drawCircle(box.centerX + kx, box.centerY + ky, radius * 0.4f, fill)
        canvas.drawCircle(box.centerX + kx, box.centerY + ky, radius * 0.4f, stroke)
        stroke.alpha = alpha / 3
        canvas.drawCircle(box.centerX + kx, box.centerY + ky, radius * 0.22f, stroke)
    }

    private companion object {
        const val MAGNET = 0.012f
        val GLASS_FILL = Color.rgb(12, 14, 20)
        val PILL_ACCENT = Color.rgb(205, 212, 228)
        val PS_ACCENT = Color.rgb(77, 163, 255)
        val IDLE_FILL = Color.rgb(20, 20, 24)
        val KNOB_FILL = Color.rgb(60, 60, 68)
        val SELECTION = Color.rgb(255, 196, 0)
        val Fx_CROSS = Color.rgb(124, 178, 232)
        val Fx_CIRCLE = Color.rgb(255, 102, 102)
        val Fx_SQUARE = Color.rgb(232, 149, 200)
        val Fx_TRIANGLE = Color.rgb(64, 224, 176)
    }
}
