package com.kytyps5.android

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
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import com.kytyps5.android.hud.HudMode
import com.kytyps5.android.input.OverlayProfileStore
import com.kytyps5.android.library.CoverLoader
import com.kytyps5.android.library.GameGridAdapter
import com.kytyps5.android.library.GameSettingsDialog
import com.kytyps5.android.presets.GamePresets
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * NightlyFox home screen with two tabs: Games (library tiles) and Settings.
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
    private lateinit var resolutionGroup: RadioGroup
    private lateinit var renderScaleGroup: RadioGroup
    private lateinit var message: TextView
    private lateinit var scanStatus: TextView
    private lateinit var covers: CoverLoader
    private lateinit var grid: GameGridAdapter
    private lateinit var gameSettings: GameSettingsDialog
    private lateinit var gamesPage: View
    private lateinit var settingsPage: View
    private lateinit var tabGames: TextView
    private lateinit var tabSettings: TextView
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
        window.statusBarColor = NightTheme.TOP_BAR
        window.navigationBarColor = NightTheme.BG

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
        resolutionGroup = buildResolutionGroup()
        renderScaleGroup = buildRenderScaleGroup()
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
        settingsPage = buildSettingsPage().apply { visibility = View.GONE }

        tabGames = tabButton("Games") { selectTab(games = true) }
        tabSettings = tabButton("Settings") { selectTab(games = false) }
        selectTab(games = true)

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16.dp, 6.dp, 16.dp, 6.dp)
            setBackgroundColor(NightTheme.TOP_BAR)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.fox_logo)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = "NightlyFox"
                }, LinearLayout.LayoutParams(34.dp, 34.dp))
                addView(label("NightlyFox", sizeSp = 18f, bold = true).apply {
                    setPadding(10.dp, 0, 0, 0)
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(tabGames, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = 8.dp })
            addView(tabSettings)
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                addView(nativeStatus)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }

        val pages = FrameLayout(this).apply {
            addView(gamesPage, FrameLayout.LayoutParams(-1, -1))
            addView(settingsPage, FrameLayout.LayoutParams(-1, -1))
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(NightTheme.BG)
            // Android 15 enforces edge-to-edge; reserve system bars/cutouts explicitly.
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            addView(topBar, LinearLayout.LayoutParams(-1, -2))
            addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(message, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun selectTab(games: Boolean) {
        gamesPage.visibility = if (games) View.VISIBLE else View.GONE
        settingsPage.visibility = if (games) View.GONE else View.VISIBLE
        styleTab(tabGames, games)
        styleTab(tabSettings, !games)
    }

    private fun tabButton(title: String, action: () -> Unit): TextView = TextView(this).apply {
        text = title
        textSize = 15f
        isFocusable = true
        gravity = Gravity.CENTER
        minWidth = 96.dp
        setPadding(18.dp, 9.dp, 18.dp, 9.dp)
        setOnClickListener { action() }
    }

    private fun styleTab(tab: TextView, selected: Boolean) {
        tab.setTextColor(if (selected) NightTheme.TEXT else NightTheme.TEXT_DIM)
        tab.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        tab.background = if (selected) {
            NightTheme.rounded(20.dp.toFloat(), NightTheme.SURFACE_HI, 1.dp, NightTheme.ACCENT)
        } else {
            ColorDrawable(Color.TRANSPARENT)
        }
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

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label("Games", sizeSp = 24f, bold = true))
                addView(scanStatus)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(actionButton("Choose folder", primary = true) { openFolderPicker() })
            addView(actionButton("↻  Refresh") { onScanRequested() })
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 10.dp, 16.dp, 6.dp)
            addView(header, LinearLayout.LayoutParams(-1, -2))
            addView(storageBanner, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 6.dp })
            addView(FrameLayout(context).apply {
                addView(gameGrid, FrameLayout.LayoutParams(-1, -1))
                addView(emptyState, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
                gameGrid.emptyView = emptyState
            }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 8.dp })
        }
    }

    // ----- Settings tab --------------------------------------------------------------------------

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
                label("Output resolution", bold = true), resolutionGroup,
                label("Render scale", bold = true), renderScaleGroup,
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
            "General" to generalPage,
            "Video" to videoPage,
            "GPU Driver" to gpuPage,
            "Controls & HUD" to controlsPage,
        )
        val nav = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val content = FrameLayout(this)
        sections.forEach { (_, page) -> content.addView(page, FrameLayout.LayoutParams(-1, -2)) }
        val navButtons = sections.map { (name, _) -> navButton(name) }
        fun selectSection(index: Int) {
            sections.forEachIndexed { position, (_, page) ->
                page.visibility = if (position == index) View.VISIBLE else View.GONE
            }
            navButtons.forEachIndexed { position, button -> styleNav(button, position == index) }
        }
        navButtons.forEachIndexed { index, button ->
            nav.addView(button, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 6.dp })
            button.setOnClickListener { selectSection(index) }
        }
        nav.addView(Space(this), LinearLayout.LayoutParams(1.dp, 0, 1f))
        selectSection(0)

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16.dp, 10.dp, 16.dp, 6.dp)
            addView(ScrollView(context).apply {
                isFillViewport = true
                addView(nav)
            }, LinearLayout.LayoutParams(200.dp, -1).apply { marginEnd = 14.dp })
            addView(ScrollView(context).apply { addView(content) }, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun sectionColumn(vararg panels: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        panels.forEach { addView(it) }
    }

    private fun navButton(title: String): Button = Button(this).apply {
        text = title
        textSize = 14f
        isAllCaps = false
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        minHeight = 46.dp
        minimumHeight = 46.dp
        setPadding(16.dp, 0, 12.dp, 0)
        styleNav(this, false)
    }

    private fun styleNav(button: Button, selected: Boolean) {
        button.setTextColor(if (selected) NightTheme.TEXT else NightTheme.TEXT_DIM)
        button.background = if (selected) {
            NightTheme.rounded(12.dp.toFloat(), NightTheme.SURFACE_HI, 1.dp, NightTheme.ACCENT)
        } else {
            NightTheme.rounded(12.dp.toFloat(), NightTheme.SURFACE, 1.dp, NightTheme.STROKE)
        }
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

    private fun buildResolutionGroup(): RadioGroup {
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        Resolution.entries.forEach { resolution ->
            group.addView(
                RadioButton(this).apply {
                    id = View.generateViewId()
                    text = resolution.label
                    tag = resolution
                    isChecked = resolution == settings.resolution
                },
            )
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            (group.findViewById<View>(checkedId)?.tag as? Resolution)?.let { settings.resolution = it }
        }
        return group
    }

    private fun buildRenderScaleGroup(): RadioGroup {
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        RenderScale.entries.forEach { scale ->
            group.addView(
                RadioButton(this).apply {
                    id = View.generateViewId()
                    text = scale.label
                    tag = scale
                    isChecked = scale == settings.renderScale
                },
            )
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            (group.findViewById<View>(checkedId)?.tag as? RenderScale)?.let { settings.renderScale = it }
        }
        return group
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
        grid.games = (result as? ScanResult.Found)?.games.orEmpty()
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
        const val COVER_DP = 150
    }
}
