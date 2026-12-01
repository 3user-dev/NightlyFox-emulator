package com.nightlyfox.ps5.input

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.nightlyfox.ps5.Fx
import com.nightlyfox.ps5.L
import com.nightlyfox.ps5.NightTheme

/**
 * In-game layout editor: a card in the free middle of the screen. Drag a control on the overlay (it snaps to the centre
 * lines), then resize it and change the overlay opacity with sliders, hide it, reset, and save for this game or as the
 * default for all games.
 */
class ControllerEditor(
    private val activity: Activity,
    private val overlay: TouchControllerView,
    private val store: OverlayProfileStore,
    private val gamePath: String?,
    private val onClosed: () -> Unit,
) {
    private val density = activity.resources.displayMetrics.density
    private val Int.dp: Int get() = (this * density).toInt()
    private var original: OverlayLayout = overlay.layout
    private var syncing = false

    private val title = TextView(activity).apply {
        setTextColor(NightTheme.TEXT)
        textSize = 15f
        setTypeface(typeface, Typeface.BOLD)
    }
    private val sizeValue = valueLabel()
    private val opacityValue = valueLabel()
    private val sizeBar = SeekBar(activity).apply { max = SIZE_STEPS }
    private val opacityBar = SeekBar(activity).apply { max = OPACITY_STEPS }

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(18.dp, 14.dp, 18.dp, 12.dp)
        background = NightTheme.rounded(18.dp.toFloat(), Color.argb(240, Color.red(NightTheme.SURFACE), Color.green(NightTheme.SURFACE), Color.blue(NightTheme.SURFACE)), 1.dp, NightTheme.ACCENT)
        elevation = 12f * density
        addView(title)
        addView(caption(L.tr("Drag a control on the screen. It snaps to the centre lines.", "Перетащите кнопку на экране. Она прилипает к линиям центра.")))
        addView(row(label(L.tr("Size", "Размер")), sizeValue))
        addView(sizeBar)
        addView(row(label(L.tr("Opacity", "Прозрачность")), opacityValue))
        addView(opacityBar)
        addView(buttons(
            button(L.tr("Hide/Show", "Скрыть/Показать")) { toggleVisible() },
            button(L.tr("Reset", "Сброс")) { reset() },
        ))
        addView(buttons(
            *listOfNotNull(
                gamePath?.let { path -> button(L.tr("Save for game", "Для игры"), primary = true) { save(path) } },
                button(L.tr("Save default", "По умолчанию"), primary = gamePath == null) { save(null) },
                button(L.tr("Cancel", "Отмена")) { cancel() },
            ).toTypedArray(),
        ))
    }

    init {
        overlay.onSelectionChanged = { updateStatus() }
        overlay.onLayoutEdited = { updateStatus() }
        sizeBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || syncing) return
                val scale = ControlPlacement.MIN_SCALE + (ControlPlacement.MAX_SCALE - ControlPlacement.MIN_SCALE) * progress / SIZE_STEPS
                editSelected(announce = false) { it.copy(scale = scale) }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        opacityBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || syncing) return
                overlay.layout = overlay.layout.withOpacity(OverlayLayout.MIN_OPACITY + (1f - OverlayLayout.MIN_OPACITY) * progress / OPACITY_STEPS)
                updateStatus()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }

    fun open() {
        original = overlay.layout
        overlay.visibility = View.VISIBLE
        overlay.editMode = true
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.scaleX = 0.92f
        view.scaleY = 0.92f
        view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(Fx.smooth).start()
        updateStatus()
    }

    val isOpen: Boolean get() = view.visibility == View.VISIBLE

    private fun toggleVisible() = editSelected { it.copy(visible = !it.visible) }

    private fun editSelected(announce: Boolean = true, change: (ControlPlacement) -> ControlPlacement) {
        val control = overlay.selected
        if (control == null) {
            if (announce) updateStatus(L.tr("Tap a control first.", "Сначала коснитесь кнопки."))
            return
        }
        overlay.layout = overlay.layout.with(control, change(overlay.layout.placement(control)))
        updateStatus()
    }

    private fun reset() {
        overlay.layout = OverlayLayout.DEFAULT.withOpacity(overlay.layout.opacity)
        updateStatus(L.tr("Reset to the default layout (not saved yet).", "Сброшено к стандартной раскладке (ещё не сохранено)."))
    }

    private fun save(forGame: String?) {
        val ok = store.save(overlay.layout, forGame)
        close()
        if (!ok) android.widget.Toast.makeText(activity, L.tr("Could not save the controller layout.", "Не удалось сохранить раскладку."), android.widget.Toast.LENGTH_LONG).show()
    }

    private fun cancel() {
        overlay.layout = original
        close()
    }

    private fun close() {
        overlay.editMode = false
        view.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(180).withEndAction { view.visibility = View.GONE }.start()
        onClosed()
    }

    private fun updateStatus(message: String? = null) {
        val control = overlay.selected
        val placement = control?.let { overlay.layout.placement(it) }
        title.text = message ?: control?.let { "${it.label}${if (placement?.visible == false) " (" + L.tr("hidden", "скрыта") + ")" else ""}" }
            ?: L.tr("Controller layout", "Раскладка управления")
        syncing = true
        val scale = placement?.scale ?: 1f
        sizeBar.progress = (((scale - ControlPlacement.MIN_SCALE) / (ControlPlacement.MAX_SCALE - ControlPlacement.MIN_SCALE)) * SIZE_STEPS).toInt().coerceIn(0, SIZE_STEPS)
        sizeBar.isEnabled = control != null
        sizeValue.text = if (control != null) "${(scale * 100).toInt()}%" else "—"
        val opacity = overlay.layout.opacity
        opacityBar.progress = (((opacity - OverlayLayout.MIN_OPACITY) / (1f - OverlayLayout.MIN_OPACITY)) * OPACITY_STEPS).toInt().coerceIn(0, OPACITY_STEPS)
        opacityValue.text = "${(opacity * 100).toInt()}%"
        syncing = false
    }

    private fun label(value: String) = TextView(activity).apply {
        text = value
        setTextColor(NightTheme.TEXT)
        textSize = 13f
    }

    private fun valueLabel() = TextView(activity).apply {
        setTextColor(NightTheme.ACCENT)
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.END
    }

    private fun caption(value: String) = TextView(activity).apply {
        text = value
        setTextColor(NightTheme.TEXT_DIM)
        textSize = 11f
        setPadding(0, 2.dp, 0, 8.dp)
    }

    private fun row(left: View, right: View) = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        addView(right)
    }

    private fun buttons(vararg items: View) = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(0, 6.dp, 0, 0)
        items.forEach { addView(it, LinearLayout.LayoutParams(0, 42.dp, 1f).apply { setMargins(3.dp, 0, 3.dp, 0) }) }
    }

    private fun button(label: String, primary: Boolean = false, onClick: () -> Unit) = Button(activity).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        minWidth = 0
        minimumWidth = 0
        setPadding(6.dp, 0, 6.dp, 0)
        setTextColor(if (primary) NightTheme.ON_ACCENT else NightTheme.TEXT)
        background = NightTheme.focusRing(12.dp.toFloat(), if (primary) NightTheme.ACCENT_DEEP else NightTheme.SURFACE_HI, 2.dp, 1.dp)
        Fx.pressable(this)
        setOnClickListener { onClick() }
    }

    private companion object {
        const val SIZE_STEPS = 200
        const val OPACITY_STEPS = 90
    }
}
