package com.nightlyfox.ps5.library

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.nightlyfox.ps5.GameEntry
import com.nightlyfox.ps5.Fx
import com.nightlyfox.ps5.GameLibrary
import com.nightlyfox.ps5.L
import com.nightlyfox.ps5.NightTheme

/** PS5-home style game tiles: square cover, title underneath, gear in the corner. Tap = play, long-press = settings. */
class GameGridAdapter(
    private val context: Context,
    private val covers: CoverLoader,
    private val coverPx: Int,
    private val onPlay: (GameEntry) -> Unit,
    private val onSettings: (GameEntry) -> Unit,
) : BaseAdapter() {

    /** Bumped whenever a new list arrives so the tiles play their entrance animation once per list. */
    private var generation = 0

    var games: List<GameEntry> = emptyList()
        set(value) { field = value; generation++; notifyDataSetChanged() }

    /** Plays the tile entrance animation again (after the start-up splash, for instance). */
    fun replay() {
        generation++
        notifyDataSetChanged()
    }

    private val density = context.resources.displayMetrics.density
    private val Int.dp: Int get() = (this * density).toInt()

    private class Holder(
        val cover: ImageView, val placeholder: TextView, val title: TextView,
        val subtitle: TextView, val gear: TextView, val badge: TextView,
        var shownGeneration: Int = -1,
    )

    override fun getCount() = games.size
    override fun getItem(position: Int) = games[position]
    override fun getItemId(position: Int) = games[position].path.hashCode().toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view = convertView ?: createTile()
        val h = view.tag as Holder
        val game = getItem(position)
        h.title.text = game.title
        h.subtitle.text = game.titleId
            ?: if (game.folder.isFile) GameLibrary.imageLabel(game.folder) else L.tr("PS5 game", "Игра PS5")
        h.badge.visibility = if (game.isPackage) View.VISIBLE else View.GONE
        h.placeholder.text = game.title.split(' ', '-', '_').filter { it.isNotEmpty() }
            .take(2).joinToString("") { it.take(1).uppercase() }
        h.placeholder.visibility = View.GONE
        covers.load(game.icon, h.cover) { h.placeholder.visibility = View.VISIBLE }
        if (h.shownGeneration != generation) {
            h.shownGeneration = generation
            Fx.enter(view, delayMs = minOf(position, 10) * 55L, riseDp = 28f, durationMs = 520L)
        }
        view.setOnClickListener { onPlay(game) }
        view.setOnLongClickListener { onSettings(game); true }
        h.gear.setOnClickListener { onSettings(game) }
        return view
    }

    private fun text(value: String, sp: Float, color: Int, bold: Boolean = false, lines: Int = 1) =
        TextView(context).apply {
            text = value
            textSize = sp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
        }

    private fun createTile(): View {
        val cover = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val placeholder = text("", 30f, NightTheme.ACCENT, bold = true).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(NightTheme.SURFACE_HI)
        }
        val gear = text("⋮", 20f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            background = NightTheme.rounded(18.dp.toFloat(), Color.argb(150, 0, 0, 0))
            contentDescription = L.tr("Game settings", "Настройки игры")
        }
        val badge = text("PKG", 10f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(8.dp, 2.dp, 8.dp, 2.dp)
            background = NightTheme.rounded(8.dp.toFloat(), NightTheme.ACCENT_DEEP)
            visibility = View.GONE
        }
        val coverFrame = FrameLayout(context).apply {
            background = NightTheme.rounded(12.dp.toFloat(), NightTheme.SURFACE_HI)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            addView(cover, FrameLayout.LayoutParams(-1, -1))
            addView(placeholder, FrameLayout.LayoutParams(-1, -1))
            addView(gear, FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.TOP or Gravity.END).apply {
                setMargins(0, 6.dp, 6.dp, 0)
            })
            addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
                setMargins(6.dp, 0, 0, 6.dp)
            })
        }
        val name = text("", 13f, NightTheme.TEXT, bold = true, lines = 2)
        val sub = text("", 10f, NightTheme.TEXT_DIM)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            setPadding(8.dp, 8.dp, 8.dp, 8.dp)
            background = NightTheme.focusRing(16.dp.toFloat(), NightTheme.SURFACE, 2.dp, 1.dp)
            layoutParams = AbsListView.LayoutParams(
                AbsListView.LayoutParams.MATCH_PARENT, AbsListView.LayoutParams.WRAP_CONTENT,
            )
            addView(coverFrame, LinearLayout.LayoutParams(-1, coverPx))
            addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp })
            addView(sub, LinearLayout.LayoutParams(-1, -2))
            Fx.pressable(this, 0.95f)
            setOnFocusChangeListener { v, focused ->
                v.animate().scaleX(if (focused) 1.05f else 1f).scaleY(if (focused) 1.05f else 1f).setDuration(160).start()
            }
            tag = Holder(cover, placeholder, name, sub, gear, badge)
        }
    }
}
