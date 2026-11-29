package com.nightlyfox.ps5

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import com.nightlyfox.ps5.hud.HudMode
import com.nightlyfox.ps5.input.OverlayProfileStore
import com.nightlyfox.ps5.library.CoverLoader
import com.nightlyfox.ps5.library.GameFilter
import com.nightlyfox.ps5.library.GameGridAdapter
import com.nightlyfox.ps5.library.GameSearch
import com.nightlyfox.ps5.library.GameSettingsDialog
import com.nightlyfox.ps5.presets.GamePresets
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * NightlyFox home screen (portrait, Eden-style bottom navigation): Games (library tiles), Search
 * (title search with filters) and Settings (list of sections, each opening its own screen).
 * Checks all-files access, picks and scans the games folder and launches [GameActivity].
 */
class MainActivity : Activity() {

    private lateinit var settings: LauncherSettings
    private lateinit var drivers: GpuDriverPanel
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scanRequest = 0
    private var storageDialog: AlertDialog? = null

    private lateinit var nativeStatus: TextView
    private lateinit var storageStatus: TextView
    private lateinit var grantButton: Button
    private lateinit var storageBanner: LinearLayout
    private lateinit var folderPath: TextView
    private lateinit var message: TextView
    private lateinit var scanStatus: TextView
    private lateinit var covers: CoverLoader
    private lateinit var grid: GameGridAdapter
    private lateinit var gameSettings: GameSettingsDialog
    private lateinit var searchGrid: GameGridAdapter
    private lateinit var searchInput: EditText
    private lateinit var searchEmpty: TextView
    private val filterChips = mutableListOf<TextView>()
    private var searchFilter = GameFilter.ALL
    private var allGames: List<GameEntry> = emptyList()
    private lateinit var gamesPage: View
    private lateinit var searchPage: View
    private lateinit var settingsPage: View
    private lateinit var pages: List<View>
    private lateinit var navItems: List<LinearLayout>
    private var currentTab = TAB_GAMES
    private lateinit var settingsMenu: View
    private lateinit var settingsDetail: View
    private lateinit var settingsDetailTitle: TextView
    private lateinit var settingsDetailBody: FrameLayout
    private var activeGpuLabel: TextView? = null

    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = LauncherSettings(this)
        drivers = GpuDriverPanel(
            activity = this,
            settings = settings,
            worker = worker,
            post = { mainHandler.post(it) },
            showMessage = ::showMessage,
            label = { label(it) },
        )
        covers = CoverLoader(targetPx = COVER_DP.dp)
        grid = GameGridAdapter(this, covers, COVER_DP.dp, onPlay = ::launch, onSettings = { gameSettings.show(it) })
        searchGrid = GameGridAdapter(this, covers, COVER_DP.dp, onPlay = ::launch, onSettings = { gameSettings.show(it) })
        gameSettings = GameSettingsDialog(
            activity = this,
            settings = settings,
            layouts = OverlayProfileStore(File(filesDir, OverlayProfileStore.DIRECTORY_NAME)),
            presets = GamePresets(this, settings),
            driverLabel = { drivers.gameButtonText(it.path) },
            chooseDriver = { game, done -> drivers.chooseForGame(game, done) },
        )
        setContentView(buildUi())
        applyDefaultGpuDriver()
        window.decorView.post { requestInitialStorageAccess() }
    }

    private fun requestInitialStorageAccess() {
        if (isFinishing || isDestroyed || settings.storageAccessPromptShown) return
        // Record the first opening even if access was already granted externally.
        settings.storageAccessPromptShown = true
        if (Environment.isExternalStorageManager()) return
        storageDialog = AlertDialog.Builder(this)
            .setTitle("File access")
            .setMessage("Allow access to all files so NightlyFox can find and open your games. " +
                "On the next screen, enable the permission for NightlyFox.")
            .setPositiveButton("Allow") { _, _ -> openAllFilesAccessSettings() }
            .setNegativeButton("Not now", null)
            .create().also { it.show() }
    }

    /** Installs the bundled Turnip on Adreno 8xx on first run (off the main thread: EGL probe + unzip). */
    private fun applyDefaultGpuDriver() {
        val setup = DefaultGpuDriverSetup(this, settings, drivers.store)
        worker.execute {
            val changed = setup.apply()
            mainHandler.post {
                drivers.refresh()
                activeGpuLabel?.text = selectedDriverLabel()
                if (changed != null) showMessage(changed)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStorageState()
        if (Environment.isExternalStorageManager()) {
            ensureDefaultGamesFolder()
            scanGames(settings.gamesRoot)
        } else {
            showMessage("Grant all-files access to scan for games.")
        }
    }

    override fun onDestroy() {
        storageDialog?.dismiss()
        storageDialog = null
        worker.shutdownNow()
        covers.shutdown()
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------------
    // UI
    // ---------------------------------------------------------------------------------------------

    private fun buildUi(): View {
        window.statusBarColor = NightTheme.BG
        window.navigationBarColor = NightTheme.TOP_BAR

        nativeStatus = label(
            if (NativeLibrary.isInstalled(this)) "● Core ready" else "Core missing: " + NativeLibrary.FILE_NAME,
            sizeSp = 11f, secondary = true,
        )
        storageStatus = label("", sizeSp = 11f, secondary = true)
        grantButton = actionButton("Allow file access", primary = true) { openAllFilesAccessSettings() }
        folderPath = label(settings.gamesRoot, sizeSp = 12f, secondary = true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        message = label("", sizeSp = 11f, secondary = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(16.dp, 3.dp, 16.dp, 3.dp)
            setBackgroundColor(NightTheme.TOP_BAR)
        }
        scanStatus = label("Looking for games…", sizeSp = 11f, secondary = true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }

        gamesPage = buildGamesPage()
        searchPage = buildSearchPage().apply { visibility = View.GONE }
        settingsPage = buildSettingsPage().apply { visibility = View.GONE }
        pages = listOf(gamesPage, searchPage, settingsPage)

        val pageHost = FrameLayout(this).apply {
            pages.forEach { addView(it, FrameLayout.LayoutParams(-1, -1)) }
        }

        navItems = listOf(
            navItem(android.R.drawable.ic_menu_gallery, "Games", TAB_GAMES),
            navItem(android.R.drawable.ic_menu_search, "Search", TAB_SEARCH),
            navItem(android.R.drawable.ic_menu_preferences, "Settings", TAB_SETTINGS),
        )
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(NightTheme.TOP_BAR)
            setPadding(8.dp, 8.dp, 8.dp, 8.dp)
            navItems.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }
        selectTab(TAB_GAMES)

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(NightTheme.BG)
            // Android 15 enforces edge-to-edge; reserve system bars/cutouts explicitly.
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            addView(pageHost, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(message, LinearLayout.LayoutParams(-1, -2))
            addView(bottomBar, LinearLayout.LayoutParams(-1, -2))
        }
    }

    // ----- Bottom navigation (Games / Search / Settings) ------------------------------------------

    private class NavParts(val icon: ImageView, val pill: View, val caption: TextView)

    private fun navItem(iconRes: Int, title: String, tab: Int): LinearLayout {
        val icon = ImageView(this).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = title
        }
        val pill = FrameLayout(this).apply {
            addView(icon, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
        }
        val caption = TextView(this).apply {
            text = title
            textSize = 12f
            gravity = Gravity.CENTER
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true
            tag = NavParts(icon, pill, caption)
            addView(pill, LinearLayout.LayoutParams(64.dp, 32.dp))
            addView(caption, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 2.dp })
            setOnClickListener { selectTab(tab) }
        }
    }

    private fun styleNavItem(item: LinearLayout, selected: Boolean) {
        val parts = item.tag as NavParts
        val color = if (selected) NightTheme.TEXT else NightTheme.TEXT_DIM
        parts.icon.setColorFilter(color)
        parts.caption.setTextColor(color)
        parts.caption.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        parts.pill.background = if (selected) {
            NightTheme.rounded(16.dp.toFloat(), NightTheme.SURFACE_HI, 1.dp, NightTheme.ACCENT)
        } else {
            ColorDrawable(Color.TRANSPARENT)
        }
        val scale = if (selected) 1.06f else 1f
        parts.pill.animate().scaleX(scale).scaleY(scale).setDuration(160).start()
    }

    private fun selectTab(tab: Int) {
        currentTab = tab
        pages.forEachIndexed { index, page ->
            if (index == tab) {
                if (page.visibility != View.VISIBLE) {
                    page.alpha = 0f
                    page.visibility = View.VISIBLE
                    page.animate().alpha(1f).setDuration(160).start()
                }
            } else {
                page.animate().cancel()
                page.visibility = View.GONE
                page.alpha = 1f
            }
        }
        navItems.forEachIndexed { index, item -> styleNavItem(item, index == tab) }
        if (tab == TAB_SEARCH) refreshSearch()
    }

    // ----- Games tab -----------------------------------------------------------------------------

    private fun buildGamesPage(): View {
        val gameGrid = GridView(this).apply {
            adapter = grid
            numColumns = GridView.AUTO_FIT
            columnWidth = (COVER_DP + 16).dp
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = 12.dp
            horizontalSpacing = 12.dp
            clipToPadding = false
            setPadding(0, 4.dp, 0, 12.dp)
            selector = ColorDrawable(Color.TRANSPARENT)
        }
        val emptyState = label(
            "No games found.\nTap “Choose folder” and select the folder that contains your PS5 games.",
            secondary = true,
        ).apply { gravity = Gravity.CENTER }

        storageBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12.dp, 4.dp, 8.dp, 4.dp)
            background = NightTheme.rounded(12.dp.toFloat(), NightTheme.SURFACE, 1.dp, NightTheme.STROKE)
            addView(storageStatus, LinearLayout.LayoutParams(0, -2, 1f))
            addView(grantButton)
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(
                actionButton("Choose folder", primary = true) { openFolderPicker() },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = 8.dp },
            )
            addView(actionButton("↻  Refresh") { onScanRequested() })
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("Games", sizeSp = 28f, bold = true))
            addView(nativeStatus)
            addView(scanStatus)
            addView(actions, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 6.dp })
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 14.dp, 16.dp, 6.dp)
            addView(header, LinearLayout.LayoutParams(-1, -2))
            addView(storageBanner, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp })
            addView(FrameLayout(context).apply {
                addView(gameGrid, FrameLayout.LayoutParams(-1, -1))
                addView(emptyState, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
                gameGrid.emptyView = emptyState
            }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 8.dp })
        }
    }

    // ----- Search tab ----------------------------------------------------------------------------

    private fun buildSearchPage(): View {
        searchInput = EditText(this).apply {
            hint = "Search Games"
            setHintTextColor(NightTheme.TEXT_DIM)
            setTextColor(NightTheme.TEXT)
            textSize = 16f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(22.dp, 0, 22.dp, 0)
            background = NightTheme.rounded(28.dp.toFloat(), NightTheme.SURFACE, 1.dp, NightTheme.STROKE)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    refreshSearch()
                }
            })
        }

        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        GameFilter.entries.forEach { filter ->
            val chip = TextView(this).apply {
                text = filter.label
                textSize = 14f
                gravity = Gravity.CENTER
                isFocusable = true
                tag = filter
                setPadding(18.dp, 10.dp, 18.dp, 10.dp)
                setOnClickListener {
                    searchFilter = filter
                    styleChips()
                    refreshSearch()
                }
            }
            filterChips += chip
            chips.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = 8.dp })
        }
        styleChips()

        val resultGrid = GridView(this).apply {
            adapter = searchGrid
            numColumns = GridView.AUTO_FIT
            columnWidth = (COVER_DP + 16).dp
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = 12.dp
            horizontalSpacing = 12.dp
            clipToPadding = false
            setPadding(0, 4.dp, 0, 12.dp)
            selector = ColorDrawable(Color.TRANSPARENT)
        }
        searchEmpty = label("Search and filter games", sizeSp = 18f, secondary = true).apply {
            gravity = Gravity.CENTER
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 14.dp, 16.dp, 6.dp)
            addView(searchInput, LinearLayout.LayoutParams(-1, 56.dp))
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp })
            addView(FrameLayout(context).apply {
                addView(resultGrid, FrameLayout.LayoutParams(-1, -1))
                addView(searchEmpty, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 10.dp })
        }
    }

    private fun styleChips() {
        filterChips.forEach { chip ->
            val selected = chip.tag == searchFilter
            chip.setTextColor(if (selected) NightTheme.TEXT else NightTheme.TEXT_DIM)
            chip.background = NightTheme.rounded(
                20.dp.toFloat(),
                if (selected) NightTheme.SURFACE_HI else NightTheme.SURFACE,
                1.dp,
                if (selected) NightTheme.ACCENT else NightTheme.STROKE,
            )
        }
    }

    /** Shows results only once there is a query or a filter, like Eden; the Games tab lists everything. */
    private fun refreshSearch() {
        if (!::searchEmpty.isInitialized || !::searchInput.isInitialized) return
        val query = searchInput.text?.toString().orEmpty()
        val idle = query.isBlank() && searchFilter == GameFilter.ALL
        val results = if (idle) {
            emptyList()
        } else {
            GameSearch.filter(
                games = allGames,
                query = query,
                filter = searchFilter,
                lastPlayed = { settings.lastPlayed(it.path) },
                added = { it.folder.lastModified() },
            )
        }
        searchGrid.games = results
        searchEmpty.text = if (idle) "Search and filter games" else "No games match"
        searchEmpty.visibility = if (results.isEmpty()) View.VISIBLE else View.GONE
    }

    // ----- Settings tab (list of sections; each opens its own screen) ----------------------------

    private fun buildSettingsPage(): View {
        activeGpuLabel = label(selectedDriverLabel(), sizeSp = 12f, bold = true)

        val generalPage = sectionColumn(
            panel("LIBRARY & STORAGE", "Where NightlyFox looks for your games.",
                label("Games folder", bold = true),
                folderPath,
                actionButton("Choose folder") { openFolderPicker() },
                actionButton("Export diagnostics (ZIP)") { openLogExport() },
            ),
            panel("PERFORMANCE", "Quick system-wide tweaks.",
                toggle(GameSettingsDialog.GPU_TURBO_LABEL, settings.gpuTurbo) { settings.gpuTurbo = it },
            ),
            panel("ABOUT", "NightlyFox · PS5 emulator for Android (ARM64).",
                label("Use only game dumps that you own.", sizeSp = 12f, secondary = true),
            ),
        )

        val videoPage = sectionColumn(
            panel("VIDEO", "Output resolution and internal render scale.",
                choiceRow("Output resolution", Resolution.entries.map { it.label },
                    { Resolution.entries.indexOf(settings.resolution) }) { settings.resolution = Resolution.entries[it] },
                choiceRow("Resolution scale", RenderScale.entries.map { it.label },
                    { RenderScale.entries.indexOf(settings.renderScale) }) { settings.renderScale = RenderScale.entries[it] },
                label("The scale resizes the game's internal render targets. 2X is very demanding and the " +
                    "emulator core does not go above it.", sizeSp = 12f, secondary = true),
            ),
        )

        val gpuPanel = drivers.build(onChanged = { activeGpuLabel?.text = selectedDriverLabel() })
        val gpuPage = sectionColumn(
            panel("VULKAN DRIVER", "Choose the global driver or import a Turnip ZIP.",
                label("Mainline Turnip V32 is the default driver for Adreno 8xx.", sizeSp = 12f, secondary = true),
                label("Selected:", sizeSp = 12f, secondary = true),
                activeGpuLabel!!,
                gpuPanel,
            ),
            panel("PER GAME", "Tap the gear on a game tile to pick a driver for that title only."),
        )

        val modeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            HudMode.entries.forEach { hudMode ->
                addView(RadioButton(context).apply {
                    id = View.generateViewId()
                    text = when (hudMode) {
                        HudMode.FULL -> "Full  ·  FPS, frame time, GPU, CPU, RAM, swap, battery"
                        HudMode.COMPACT -> "Compact  ·  FPS, GPU, CPU, RAM"
                        HudMode.MINIMAL -> "Minimal  ·  FPS only"
                    }
                    tag = hudMode
                    textSize = 12f
                    setTextColor(NightTheme.TEXT)
                    isChecked = hudMode == settings.hudMode
                })
            }
            setOnCheckedChangeListener { _, id ->
                (findViewById<View>(id)?.tag as? HudMode)?.let { settings.hudMode = it }
            }
        }
        val controlsPage = sectionColumn(
            panel("PERFORMANCE HUD", "Translucent overlay with three levels of detail.",
                toggle("Show HUD in game", settings.hudEnabled) { settings.hudEnabled = it },
                modeGroup,
            ),
            panel("CONTROLS", "On-screen controls and in-game menu.",
                toggle("On-screen controls", settings.touchControlsEnabled) { settings.touchControlsEnabled = it },
                label("The in-game menu lets you change the HUD and exit safely. Swipe left from the right edge to open it.",
                    sizeSp = 12f, secondary = true),
            ),
        )

        val sections = listOf(
            Triple("General", "Games folder, performance and diagnostics", generalPage),
            Triple("Video", "Output resolution and render scale", videoPage),
            Triple("GPU driver", "Choose or import a Vulkan (Turnip) driver", gpuPage),
            Triple("Controls & HUD", "On-screen controls and the performance overlay", controlsPage),
        )

        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 12.dp, 16.dp, 12.dp)
            addView(ImageView(context).apply {
                setImageResource(R.drawable.fox_logo)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "NightlyFox"
            }, LinearLayout.LayoutParams(-1, 120.dp))
            addView(label("Settings", sizeSp = 28f, bold = true))
            sections.forEach { (title, subtitle, page) ->
                addView(
                    settingsRow(title, subtitle) { openSettingsSection(title, page) },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp },
                )
            }
        }
        settingsMenu = ScrollView(this).apply { addView(menu) }

        settingsDetailTitle = label("", sizeSp = 22f, bold = true)
        settingsDetailBody = FrameLayout(this)
        val back = TextView(this).apply {
            text = "←"
            textSize = 26f
            gravity = Gravity.CENTER
            isFocusable = true
            setTextColor(NightTheme.TEXT)
            contentDescription = "Back"
            setOnClickListener { closeSettingsDetail() }
        }
        settingsDetail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(16.dp, 8.dp, 16.dp, 6.dp)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(back, LinearLayout.LayoutParams(48.dp, 48.dp))
                addView(settingsDetailTitle)
            })
            addView(ScrollView(context).apply {
                addView(settingsDetailBody, FrameLayout.LayoutParams(-1, -2))
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        }

        return FrameLayout(this).apply {
            addView(settingsMenu, FrameLayout.LayoutParams(-1, -1))
            addView(settingsDetail, FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun openSettingsSection(title: String, page: View) {
        settingsDetailTitle.text = title
        settingsDetailBody.removeAllViews()
        (page.parent as? ViewGroup)?.removeView(page)
        settingsDetailBody.addView(page, FrameLayout.LayoutParams(-1, -2))
        settingsMenu.visibility = View.GONE
        settingsDetail.alpha = 0f
        settingsDetail.visibility = View.VISIBLE
        settingsDetail.animate().alpha(1f).setDuration(160).start()
    }

    /** Returns true when a section screen was open and is now closed. */
    private fun closeSettingsDetail(): Boolean {
        if (!::settingsDetail.isInitialized || settingsDetail.visibility != View.VISIBLE) return false
        settingsDetail.visibility = View.GONE
        settingsMenu.visibility = View.VISIBLE
        return true
    }

    @Deprecated("Platform Activity back handling; this launcher has no AndroidX dependency.")
    override fun onBackPressed() {
        when {
            closeSettingsDetail() -> Unit
            currentTab != TAB_GAMES -> selectTab(TAB_GAMES)
            else -> super.onBackPressed()
        }
    }

    private fun settingsRow(title: String, subtitle: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(18.dp, 14.dp, 18.dp, 14.dp)
            background = NightTheme.focusRing(16.dp.toFloat(), NightTheme.SURFACE, 2.dp, 1.dp)
            addView(label(title, sizeSp = 17f, bold = true))
            addView(label(subtitle, sizeSp = 12f, secondary = true))
            setOnClickListener { onClick() }
        }

    /** Eden-style option row: title with the current value underneath; tapping opens a single-choice dialog. */
    private fun choiceRow(
        title: String,
        entries: List<String>,
        selected: () -> Int,
        onChosen: (Int) -> Unit,
    ): LinearLayout {
        val value = label(entries.getOrElse(selected()) { "" }, sizeSp = 12f, secondary = true)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(4.dp, 8.dp, 4.dp, 8.dp)
            addView(label(title, sizeSp = 16f))
            addView(value)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(title)
                    .setSingleChoiceItems(entries.toTypedArray(), selected()) { dialog, which ->
                        onChosen(which)
                        value.text = entries[which]
                        dialog.dismiss()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
    }

    private fun sectionColumn(vararg panels: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        panels.forEach { addView(it) }
    }

    private fun selectedDriverLabel(): String =
        drivers.store.find(settings.gpuDriverId)?.label ?: "System Vulkan"

    private fun panel(title: String, subtitle: String, vararg items: View): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp, 10.dp, 14.dp, 12.dp)
            background = NightTheme.rounded(16.dp.toFloat(), NightTheme.SURFACE, 1.dp, NightTheme.STROKE)
            addView(label(title, 13f, bold = true).apply { setTextColor(NightTheme.ACCENT) })
            addView(label(subtitle, 11f, secondary = true))
            items.forEach { addView(it) }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10.dp }
        }

    private fun actionButton(title: String, primary: Boolean = false, action: () -> Unit): Button =
        Button(this).apply {
            text = title
            textSize = 12f
            isAllCaps = false
            minHeight = 42.dp
            minimumHeight = 42.dp
            setPadding(14.dp, 0, 14.dp, 0)
            setTextColor(Color.WHITE)
            background = NightTheme.focusRing(
                12.dp.toFloat(), if (primary) NightTheme.ACCENT_DEEP else NightTheme.SURFACE_HI, 2.dp, 1.dp,
            )
            setOnClickListener { action() }
        }

    private fun toggle(text: String, checked: Boolean, onChange: (Boolean) -> Unit) = CheckBox(this).apply {
        this.text = text
        isChecked = checked
        setTextColor(NightTheme.TEXT)
        setPadding(0, 0, 12.dp, 0)
        setOnCheckedChangeListener { _, value -> onChange(value) }
    }

    private fun label(
        text: String,
        sizeSp: Float = 14f,
        bold: Boolean = false,
        secondary: Boolean = false,
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = sizeSp
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (secondary) NightTheme.TEXT_DIM else NightTheme.TEXT)
        setPadding(0, 4.dp, 0, 4.dp)
    }

    // ---------------------------------------------------------------------------------------------
    // Storage, scanning and launching
    // ---------------------------------------------------------------------------------------------

    private fun onScanRequested() {
        if (!Environment.isExternalStorageManager()) {
            showMessage("Grant all-files access before scanning.")
            return
        }
        scanGames(settings.gamesRoot)
    }

    /** First run: create the default games folder so the picker and the scan start somewhere useful. */
    private fun ensureDefaultGamesFolder() {
        if (settings.gamesRoot != LauncherSettings.DEFAULT_GAMES_ROOT) return
        val folder = File(LauncherSettings.DEFAULT_GAMES_ROOT)
        if (!folder.isDirectory && !folder.mkdirs()) {
            showMessage("Could not create ${folder.path}; choose a games folder instead.")
        }
    }

    /** System folder picker, opened at the current games folder (or its closest existing parent). */
    private fun openFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        StoragePaths.nearestExistingFolder(settings.gamesRoot)
            ?.let(StoragePaths::initialUriFor)
            ?.let { intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, it) }
        try {
            startActivityForResult(intent, REQUEST_PICK_GAMES_FOLDER)
        } catch (e: ActivityNotFoundException) {
            showMessage("No folder picker is available on this device.")
        }
    }

    /** User chooses a destination (including Download); the app never needs root access. */
    private fun openLogExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, Diagnostics.suggestedFileName())
        }
        try {
            startActivityForResult(intent, REQUEST_EXPORT_LOGS)
        } catch (e: ActivityNotFoundException) {
            showMessage("No document picker is available for exporting logs.")
        }
    }

    @Deprecated("Platform Activity result API; this launcher has no AndroidX dependency.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT_LOGS) {
            if (resultCode == RESULT_OK) {
                data?.data?.let { destination ->
                    showMessage("Exporting logs…")
                    worker.execute {
                        val outcome = try {
                            Diagnostics.export(this, destination)
                        } catch (e: Exception) {
                            Log.e("NightlyFoxDiagnostics", "Log export failed", e)
                            "Log export failed: ${e.message ?: e.javaClass.simpleName}"
                        }
                        mainHandler.post { if (!isFinishing) showMessage(outcome) }
                    }
                }
            }
            return
        }
        if (requestCode == GpuDriverPanel.REQUEST_PICK_DRIVER && resultCode == RESULT_OK) {
            data?.data?.let(drivers::onPicked)
            return
        }
        if (requestCode != REQUEST_PICK_GAMES_FOLDER || resultCode != RESULT_OK) return
        val path = data?.data?.let(StoragePaths::treeUriToPath)
        if (path == null) {
            showMessage("Pick a folder on device storage or an SD card (cloud folders can't be used).")
            return
        }
        settings.gamesRoot = path
        folderPath.text = path
        onScanRequested()
    }

    /** Scans off the main thread. Only the most recent request may update the list. */
    private fun scanGames(root: String) {
        val request = ++scanRequest
        scanStatus.text = "Scanning games in $root …"
        worker.execute {
            val result = try {
                GameLibrary.scan(File(root))
            } catch (e: Exception) {
                Log.e("NightlyFoxGameScan", "Scan failed for $root", e)
                ScanResult.Failure("Scan error in $root: ${e.message ?: e.javaClass.simpleName}")
            }
            mainHandler.post {
                if (request == scanRequest && !isFinishing) renderScan(result)
            }
        }
    }

    private fun renderScan(result: ScanResult) {
        val found = (result as? ScanResult.Found)?.games.orEmpty()
        grid.games = found
        allGames = found
        refreshSearch()
        when (result) {
            is ScanResult.Failure -> scanStatus.text = "Scan failed: ${result.message}"
            is ScanResult.Found -> {
                val diagnostics = result.diagnostics
                val summary = "${diagnostics.visitedDirectories} folders checked"
                val warnings = mutableListOf<String>()
                if (diagnostics.unreadableDirectories.isNotEmpty()) {
                    warnings += "${diagnostics.unreadableDirectories.size} folders could not be read " +
                        "(first: ${diagnostics.unreadableDirectories.first()})"
                }
                if (diagnostics.depthLimitedDirectories > 0) {
                    warnings += "scan depth limit reached"
                }
                if (diagnostics.hitDirectoryLimit) {
                    warnings += "scan stopped at folder limit"
                }
                val detail = (listOf(summary) + warnings).joinToString("; ")
                if (result.games.isEmpty()) {
                    scanStatus.text = "0 games detected in ${settings.gamesRoot}. $detail."
                } else {
                    scanStatus.text = "${result.games.size} game(s) detected ($detail). " +
                        "Tap to play, long-press or use the gear for game settings."
                }
            }
        }
    }

    private fun launch(game: GameEntry) {
        settings.markPlayed(game.path)
        val options = LaunchOptions.resolve(
            globalResolution = settings.resolution,
            globalHud = settings.hudEnabled,
            globalTouch = settings.touchControlsEnabled,
            game = settings.gameSettings(game.path),
            globalRenderScale = settings.renderScale,
            globalGpuTurbo = settings.gpuTurbo,
            globalHudMode = settings.hudMode,
        )
        val args = LaunchArgs.forGame(
            game.path, options.resolution, drivers.driverDirFor(game.path), options.renderScale, options.gpuTurbo,
        )
        startActivity(
            Intent(this, GameActivity::class.java)
                .putExtra(LaunchArgs.EXTRA_GAME_ARGS, args)
                .putExtra(LaunchArgs.EXTRA_GAME_PATH, game.path)
                .putExtra(LaunchArgs.EXTRA_ENV, options.env.map { it.toString() }.toTypedArray())
                .putExtra(LaunchArgs.EXTRA_HUD, options.hud)
                .putExtra(LaunchArgs.EXTRA_HUD_MODE, options.hudMode.storageValue)
                .putExtra(LaunchArgs.EXTRA_TOUCH_CONTROLS, options.touchControls),
        )
    }

    private fun refreshStorageState() {
        val granted = Environment.isExternalStorageManager()
        storageStatus.text = if (granted) {
            "All-files access: granted"
        } else {
            "All-files access: not granted. Games live on shared storage, so NightlyFox needs it."
        }
        storageBanner.visibility = if (granted) View.GONE else View.VISIBLE
    }

    private fun openAllFilesAccessSettings() {
        val appScoped = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.fromParts("package", packageName, null),
        )
        try {
            startActivity(appScoped)
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (missing: ActivityNotFoundException) {
                showMessage("Enable all-files access for NightlyFox in the Android settings.")
            }
        }
    }

    private fun showMessage(text: String) {
        message.text = text
    }

    private companion object {
        const val REQUEST_PICK_GAMES_FOLDER = 1
        const val REQUEST_EXPORT_LOGS = 4
        const val TAB_GAMES = 0
        const val TAB_SEARCH = 1
        const val TAB_SETTINGS = 2
        const val COVER_DP = 150
    }
}
