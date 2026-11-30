package com.nightlyfox.ps5

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** Simple line icons drawn with Canvas (no vector files to parse), tinted with [color]. */
class IconDrawable(private val kind: Kind, var color: Int) : Drawable() {

    enum class Kind { GAMES, SEARCH, SETTINGS, ADD, REFRESH, BACK, FOLDER, CHEVRON, CLOSE, DISPLAY, CHIP, HUD, SHIELD, INFO, GLOBE, BOLT }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val box = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()).toFloat()
        if (s <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = s / 24f // everything is drawn on a 24-unit grid centred in the bounds
        paint.color = color
        paint.alpha = iconAlpha
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * u
        canvas.save()
        canvas.translate(cx - 12f * u, cy - 12f * u)
        canvas.scale(u, u)
        paint.strokeWidth = 2f
        when (kind) {
            Kind.GAMES -> {
                box.set(2.5f, 6.5f, 21.5f, 17.5f)
                canvas.drawRoundRect(box, 5f, 5f, paint)
                canvas.drawLine(7f, 10f, 7f, 14f, paint)
                canvas.drawLine(5f, 12f, 9f, 12f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(15.5f, 13.2f, 1.2f, paint)
                canvas.drawCircle(18f, 10.8f, 1.2f, paint)
            }
            Kind.SEARCH -> {
                canvas.drawCircle(10.5f, 10.5f, 6f, paint)
                canvas.drawLine(15f, 15f, 21f, 21f, paint)
            }
            Kind.SETTINGS -> {
                canvas.drawCircle(12f, 12f, 3.2f, paint)
                for (i in 0 until 8) {
                    canvas.save()
                    canvas.rotate(i * 45f, 12f, 12f)
                    canvas.drawLine(12f, 2.8f, 12f, 5.4f, paint)
                    canvas.restore()
                }
                canvas.drawCircle(12f, 12f, 6.6f, paint)
            }
            Kind.ADD -> {
                canvas.drawLine(12f, 5f, 12f, 19f, paint)
                canvas.drawLine(5f, 12f, 19f, 12f, paint)
            }
            Kind.REFRESH -> {
                box.set(4.5f, 4.5f, 19.5f, 19.5f)
                canvas.drawArc(box, 40f, 270f, false, paint)
                path.reset()
                path.moveTo(19.5f, 4.5f)
                path.lineTo(19.5f, 10f)
                path.lineTo(14f, 10f)
                canvas.drawPath(path, paint)
            }
            Kind.BACK -> {
                path.reset()
                path.moveTo(15f, 5f)
                path.lineTo(8f, 12f)
                path.lineTo(15f, 19f)
                canvas.drawPath(path, paint)
            }
            Kind.CHEVRON -> {
                path.reset()
                path.moveTo(9f, 5f)
                path.lineTo(16f, 12f)
                path.lineTo(9f, 19f)
                canvas.drawPath(path, paint)
            }
            Kind.CLOSE -> {
                canvas.drawLine(6f, 6f, 18f, 18f, paint)
                canvas.drawLine(18f, 6f, 6f, 18f, paint)
            }
            Kind.DISPLAY -> {
                box.set(3f, 4.5f, 21f, 16.5f)
                canvas.drawRoundRect(box, 2.5f, 2.5f, paint)
                canvas.drawLine(8f, 20f, 16f, 20f, paint)
                canvas.drawLine(12f, 16.5f, 12f, 20f, paint)
            }
            Kind.CHIP -> {
                box.set(6.5f, 6.5f, 17.5f, 17.5f)
                canvas.drawRoundRect(box, 2f, 2f, paint)
                for (v in floatArrayOf(9.5f, 14.5f)) {
                    canvas.drawLine(v, 3f, v, 6.5f, paint)
                    canvas.drawLine(v, 17.5f, v, 21f, paint)
                    canvas.drawLine(3f, v, 6.5f, v, paint)
                    canvas.drawLine(17.5f, v, 21f, v, paint)
                }
            }
            Kind.HUD -> {
                canvas.drawLine(6f, 19f, 6f, 13f, paint)
                canvas.drawLine(12f, 19f, 12f, 6f, paint)
                canvas.drawLine(18f, 19f, 18f, 10f, paint)
            }
            Kind.SHIELD -> {
                path.reset()
                path.moveTo(12f, 3f)
                path.lineTo(20f, 6f)
                path.lineTo(20f, 12f)
                path.quadTo(20f, 18f, 12f, 21f)
                path.quadTo(4f, 18f, 4f, 12f)
                path.lineTo(4f, 6f)
                path.close()
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(8.5f, 12f)
                path.lineTo(11f, 14.5f)
                path.lineTo(15.5f, 9.5f)
                canvas.drawPath(path, paint)
            }
            Kind.INFO -> {
                canvas.drawCircle(12f, 12f, 9f, paint)
                canvas.drawLine(12f, 11f, 12f, 16.5f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(12f, 7.8f, 1.2f, paint)
            }
            Kind.BOLT -> {
                path.reset()
                path.moveTo(13.5f, 2.5f)
                path.lineTo(5.5f, 13.5f)
                path.lineTo(11.5f, 13.5f)
                path.lineTo(10.5f, 21.5f)
                path.lineTo(18.5f, 10.5f)
                path.lineTo(12.5f, 10.5f)
                path.close()
                canvas.drawPath(path, paint)
            }
            Kind.GLOBE -> {
                canvas.drawCircle(12f, 12f, 9f, paint)
                canvas.drawLine(3f, 12f, 21f, 12f, paint)
                box.set(8f, 3f, 16f, 21f)
                canvas.drawOval(box, paint)
            }
            Kind.FOLDER -> {
                path.reset()
                path.moveTo(3f, 7f)
                path.lineTo(9f, 7f)
                path.lineTo(11f, 9f)
                path.lineTo(21f, 9f)
                path.lineTo(21f, 19f)
                path.lineTo(3f, 19f)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
        canvas.restore()
    }

    private var iconAlpha = 255
    override fun setAlpha(value: Int) { iconAlpha = value }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
