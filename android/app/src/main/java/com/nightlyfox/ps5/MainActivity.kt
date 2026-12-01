package com.nightlyfox.ps5

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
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
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.hardware.input.InputManager
import android.text.format.Formatter
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.nightlyfox.ps5.hud.HudMode
import com.nightlyfox.ps5.input.OverlayProfileStore
import com.nightlyfox.ps5.library.CoverLoader
import com.nightlyfox.ps5.library.GameGridAdapter
import com.nightlyfox.ps5.library.GameSettingsDialog
import com.nightlyfox.ps5.presets.GamePresets
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * NightlyFox home screen, portrait like Yuzu/Eden: a top bar, a bottom bar with Games / Search / Settings and a
 * "+" button to pick the games folder. Settings is a list of categories that open their own page.
 * Also checks all-files access, scans the games folder and launches [GameActivity].
 */
class MainActivity : Activity() {

    private class NavItem(val root: LinearLayout, val icon: IconDrawable, val label: TextView, val pill: View, val iconView: ImageView)

    private lateinit var settings: LauncherSettings
    private lateinit var drivers: GpuDriverPanel
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scanRequest = 0
    private var storageDialog: AlertDialog? = null

    private lateinit var covers: CoverLoader
    private lateinit var grid: GameGridAdapter
    private lateinit var searchGrid: GameGridAdapter
    private lateinit var gameSettings: GameSettingsDialog

    private lateinit var topBack: ImageView
    private lateinit var topLogo: ImageView
    private lateinit var topTitle: TextView
    private lateinit var message: TextView
    private lateinit var scanStatus: TextView
    private lateinit var storageStatus: TextView
    private lateinit var storageBanner: LinearLayout
    private lateinit var folderPath: TextView
    private lateinit var gpuInfo: TextView
    private lateinit var padsInfo: TextView
    private lateinit var settingsList: View

    private val tabPages = mutableListOf<View>()
    private val navItems = mutableListOf<NavItem>()
    private val settingsSubpages = linkedMapOf<String, Pair<String, View>>()
    private var currentTab = TAB_GAMES
    private var openSettingsKey: String? = null
    private var messageAction: (() -> Unit)? = null

    private lateinit var backdrop: PsBackdrop
    private lateinit var pull: PullRefreshLayout
    private lateinit var topBar: View
    private lateinit var bottomBar: View
    private lateinit var chipRow: View
    private lateinit var chipMode: TextView
    private lateinit var chipDriver: TextView
    private lateinit var chipPad: TextView
    private lateinit var heroCard: View
    private lateinit var heroCover: ImageView
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var libraryHeader: View
    private lateinit var libraryCount: TextView
    private lateinit var fab: ImageView
    private lateinit var cacheInfo: TextView
    private val settingsRows = mutableListOf<View>()
    private var heroGame: GameEntry? = null
    private var forcedProfile: PerformanceProfile? = null
    private var splash: SplashView? = null
    private val profileDb by lazy { GameProfileDb(this) }
    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = onPadsChanged()
        override fun onInputDeviceRemoved(deviceId: Int) = onPadsChanged()
        override fun onInputDeviceChanged(deviceId: Int) = onPadsChanged()
    }

    private var allGames: List<GameEntry> = emptyList()
    private var searchQuery = ""

    /** The bundled-driver setup of the first run must finish before a game starts (a half-installed driver crashes it). */
    @Volatile
    private var driverReady = false
    private var gameWaitingForDriver: GameEntry? = null

    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        settings = LauncherSettings(this)
        L.lang = settings.language
        NightTheme.apply(settings.theme)
        setTheme(settings.theme.styleRes)
        super.onCreate(savedInstanceState)
        drivers = GpuDriverPanel(
            activity = this,
            settings = settings,
            worker = worker,
            post = { mainHandler.post(it) },
            showMessage = ::showMessage,
            label = { label(it) },
        )
        val coverPx = coverSizePx()
        covers = CoverLoader(targetPx = coverPx)
        grid = GameGridAdapter(this, covers, coverPx, onPlay = ::launch, onSettings = { gameSettings.show(it) })
        searchGrid = GameGridAdapter(this, covers, coverPx, onPlay = ::launch, onSettings = { gameSettings.show(it) })
        gameSettings = GameSettingsDialog(
            activity = this,
            settings = settings,
            layouts = OverlayProfileStore(File(filesDir, OverlayProfileStore.DIRECTORY_NAME)),
            presets = GamePresets(this, settings),
            driverLabel = { drivers.gameButtonText(it.path) },
            chooseDriver = { game, done -> drivers.chooseForGame(game, done) },
            recommended = { profileDb.recommended(it.titleId) },
        )
        val frame = FrameLayout(this).apply { addView(buildUi(), FrameLayout.LayoutParams(-1, -1)) }
        setContentView(frame)
        val showSplash = savedInstanceState == null && !splashShown && intent?.hasExtra(RelaunchExtras.PATH) != true
        if (showSplash) {
            splashShown = true
            val view = SplashView(this) {
                splash?.let { frame.removeView(it) }
                splash = null
                playEntrance()
            }
            splash = view
            frame.addView(view, FrameLayout.LayoutParams(-1, -1))
            view.start()
        } else {
            playEntrance()
        }
        applyDefaultGpuDriver()
        window.decorView.post {
            requestInitialStorageAccess()
            checkPreviousCrash()
            handleRelaunch(intent)
        }
    }

    /** Staggered entrance of the bars, the header chips, the hero card and the game tiles. */
    private fun playEntrance() {
        Fx.enter(topBar, 0L, -18f, 520L)
        Fx.enter(bottomBar, 120L, 28f, 520L)
        val header = mutableListOf(chipRow)
        if (heroCard.visibility == View.VISIBLE) header += heroCard
        header += libraryHeader
        Fx.stagger(header, 180L, 70L, 20f)
        Fx.popIn(fab, 520L)
        grid.replay()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRelaunch(intent)
    }

    /** The in-game "restart in another mode" action comes back here: start the same game again after a short pause. */
    private fun handleRelaunch(intent: Intent?) {
        val path = intent?.getStringExtra(RelaunchExtras.PATH) ?: return
        intent.removeExtra(RelaunchExtras.PATH)
        val file = File(path)
        if (!file.exists()) return
        val profile = PerformanceProfile.fromStorage(intent.getStringExtra(RelaunchExtras.PROFILE))
        val game = if (file.isFile) GameEntry(file, file.nameWithoutExtension) else GameLibrary.readEntry(file)
        forcedProfile = profile
        showMessage(
            L.tr("Restarting ${game.title} in ${profile.label} mode…", "Перезапускаю ${game.title} в режиме «${profile.label}»…"),
        )
        mainHandler.postDelayed({ if (!isFinishing) launch(game) }, 1500L)
    }

    private fun onPadsChanged() {
        mainHandler.post {
            if (isFinishing) return@post
            updateChips()
            if (currentTab == TAB_SETTINGS && openSettingsKey == "controllers") refreshControllers()
        }
    }

    private fun updateChips() {
        chipMode.text = "⚡  " + settings.profile.label
        val driver = drivers.store.find(settings.gpuDriverId)?.label ?: L.tr("System driver", "Системный драйвер")
        chipDriver.text = "GPU  ·  " + if (driver.length > 22) driver.take(21) + "…" else driver
        val pads = GamepadInfo.connected()
        chipPad.text = when {
            pads.any { it.family == GamepadInfo.Family.DUALSENSE } -> "DualSense  ✓"
            pads.isNotEmpty() -> L.tr("Gamepad connected", "Геймпад подключён")
            else -> L.tr("Touch controls", "Сенсорное управление")
        }
    }

    /** Two tiles per row with 16dp screen margins, 12dp gap and 8dp tile padding. */
    private fun coverSizePx(): Int {
        val width = resources.displayMetrics.widthPixels
        return (width - 16.dp * 2 - 12.dp) / 2 - 16.dp
    }

    private fun requestInitialStorageAccess() {
        if (isFinishing || isDestroyed || settings.storageAccessPromptShown) return
        // Record the first opening even if access was already granted externally.
        settings.storageAccessPromptShown = true
        if (Environment.isExternalStorageManager()) return
        storageDialog = AlertDialog.Builder(this)
            .setTitle(L.tr("File access", "Доступ к файлам"))
            .setMessage(
                L.tr(
                    "Allow access to all files so NightlyFox can find and open your games. " +
                        "On the next screen, enable the permission for NightlyFox.",
                    "Разрешите доступ ко всем файлам, чтобы NightlyFox мог находить и открывать ваши игры. " +
                        "На следующем экране включите разрешение для NightlyFox.",
                ),
            )
            .setPositiveButton(L.tr("Allow", "Разрешить")) { _, _ -> openAllFilesAccessSettings() }
            .setNegativeButton(L.tr("Not now", "Не сейчас"), null)
            .create().also { it.show() }
    }

    /** Installs the bundled Turnip on Adreno 8xx on first run (off the main thread: EGL probe + unzip). */
    private fun applyDefaultGpuDriver() {
        val setup = DefaultGpuDriverSetup(this, settings, drivers.store)
        worker.execute {
            val changed = try {
                setup.apply()
            } catch (e: Exception) {
                Log.e("NightlyFoxDriver", "Default driver setup failed", e)
                null
            }
            mainHandler.post {
                driverReady = true
                drivers.refresh()
                if (changed != null) showMessage(changed)
                gameWaitingForDriver?.let { waiting ->
                    gameWaitingForDriver = null
                    if (!isFinishing) launch(waiting)
                }
            }
        }
        maybeHintTurnip()
    }

    /** Adreno 7xx on the stock driver: point at Turnip once, because that is the usual cure for crashes and artifacts. */
    private fun maybeHintTurnip() {
        worker.execute {
            val model = try { drivers.detectedAdreno() } catch (e: Exception) { null }
            mainHandler.post {
                if (isFinishing || model == null || model !in 700..799) return@post
                if (settings.gpuDriverId != LauncherSettings.SYSTEM_DRIVER || drivers.store.list().isNotEmpty()) return@post
                showHint(
                    L.tr(
                        "Your GPU (Adreno $model) uses the stock system driver, which often crashes emulators. Tap to install a Turnip driver.",
                        "Ваш GPU (Adreno $model) работает на системном драйвере, из-за которого эмуляторы часто вылетают. Нажмите, чтобы установить Turnip.",
                    ),
                ) {
                    showTab(TAB_SETTINGS)
                    openSettings("driver")
                }
            }
        }
    }

    private fun lastLogMentions(needle: String): Boolean = try {
        val log = File(filesDir, "logs/session.log")
        if (!log.isFile) {
            false
        } else {
            val bytes = log.inputStream().use { input ->
                input.skip((log.length() - 16384).coerceAtLeast(0))
                input.readBytes()
            }
            String(bytes, Charsets.UTF_8).contains(needle)
        }
    } catch (e: Exception) {
        false
    }

    /**
     * If the last game never exited cleanly the process died. On the very first launch after install that is
     * usually a one-off (first-run caches), so the game is started once more automatically; otherwise the
     * person gets a dialog with Retry / Export diagnostics.
     */
    private fun checkPreviousCrash() {
        val path = settings.pendingLaunchPath ?: return
        settings.pendingLaunchPath = null
        val file = File(path)
        if (!file.exists()) return
        val game = if (file.isFile) GameEntry(file, file.nameWithoutExtension) else GameLibrary.readEntry(file)
        val shaderFailure = lastLogMentions("vkCreateGraphicsPipelines failed")
        if (shaderFailure) {
            AlertDialog.Builder(this)
                .setTitle(L.tr("The GPU driver rejected a shader", "GPU-драйвер отклонил шейдер"))
                .setMessage(
                    L.tr(
                        "${game.title} stopped because the graphics driver could not build a pipeline. This is typical for the stock Qualcomm driver. " +
                            "Install a Turnip driver (Settings → GPU driver → Download), then try the Stability performance mode.",
                        "${game.title} остановилась: графический драйвер не смог собрать пайплайн. Для штатного драйвера Qualcomm это типичная проблема. " +
                            "Установите драйвер Turnip (Настройки → Драйвер GPU → Скачать), затем попробуйте режим производительности «Стабильность».",
                    ),
                )
                .setPositiveButton(L.tr("GPU driver", "Драйвер GPU")) { _, _ ->
                    showTab(TAB_SETTINGS)
                    openSettings("driver")
                }
                .setNeutralButton(L.tr("Retry", "Повторить")) { _, _ -> launch(game) }
                .setNegativeButton(L.tr("Close", "Закрыть"), null)
                .show()
            return
        }
        if (settings.successfulLaunches == 0 && settings.autoRetryFirstLaunch && settings.retriedPath != path) {
            settings.retriedPath = path
            showMessage(
                L.tr(
                    "The first launch ended unexpectedly. Starting the game again automatically…",
                    "Первый запуск завершился сбоем. Запускаю игру ещё раз автоматически…",
                ),
            )
            mainHandler.postDelayed({ if (!isFinishing) launch(game) }, 1200)
            return
        }
        AlertDialog.Builder(this)
            .setTitle(L.tr("The game closed unexpectedly", "Игра неожиданно закрылась"))
            .setMessage(
                L.tr(
                    "${game.title} stopped without exiting normally. You can try again, or choose the Stability performance mode " +
                        "(Settings → Performance mode) and export diagnostics so the cause can be found.",
                    "${game.title} завершилась аварийно. Попробуйте ещё раз или включите режим стабильности " +
                        "(Настройки → Режим производительности) и экспортируйте диагностику, чтобы найти причину.",
                ),
            )
            .setPositiveButton(L.tr("Retry", "Повторить")) { _, _ -> launch(game) }
            .setNeutralButton(L.tr("Export diagnostics", "Экспорт диагностики")) { _, _ -> openLogExport() }
            .setNegativeButton(L.tr("Close", "Закрыть"), null)
            .show()
    }

    override fun onPause() {
        backdrop.setRunning(false)
        try {
            getSystemService(InputManager::class.java)?.unregisterInputDeviceListener(inputListener)
        } catch (e: Exception) {
            Log.w("NightlyFox", "unregister input listener failed", e)
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        backdrop.setRunning(true)
        getSystemService(InputManager::class.java)?.registerInputDeviceListener(inputListener, mainHandler)
        updateChips()
        refreshStorageState()
        if (Environment.isExternalStorageManager()) {
            ensureDefaultGamesFolder()
            scanGames(settings.gamesRoot)
        } else {
            showMessage(L.tr("Grant all-files access to scan for games.", "Выдайте доступ ко всем файлам, чтобы искать игры."))
        }
        if (currentTab == TAB_SETTINGS && openSettingsKey == "controllers") refreshControllers()
    }

    override fun onDestroy() {
        storageDialog?.dismiss()
        storageDialog = null
        worker.shutdownNow()
        covers.shutdown()
        super.onDestroy()
    }

    @Deprecated("Platform back handling; this launcher has no AndroidX dependency.")
    override fun onBackPressed() {
        when {
            currentTab == TAB_SETTINGS && openSettingsKey != null -> openSettings(null)
            currentTab != TAB_GAMES -> showTab(TAB_GAMES)
            else -> super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Frame: top bar, pages, bottom bar
    // ---------------------------------------------------------------------------------------------

    private fun buildUi(): View {
        window.statusBarColor = NightTheme.TOP_BAR
        window.navigationBarColor = NightTheme.TOP_BAR

        folderPath = label(settings.gamesRoot, sizeSp = 12f, secondary = true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        gpuInfo = label(L.tr("Detecting GPU…", "Определяю GPU…"), sizeSp = 12f, secondary = true)
        padsInfo = label("", sizeSp = 12f, secondary = true)
        message = label("", sizeSp = 11f, secondary = true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(16.dp, 4.dp, 16.dp, 4.dp)
            setBackgroundColor(NightTheme.SURFACE)
            visibility = View.GONE
            setOnClickListener { messageAction?.invoke() }
        }

        cacheInfo = label("", sizeSp = 12f, secondary = true)
        backdrop = PsBackdrop(this)
        tabPages += buildGamesPage()
        tabPages += buildSearchPage()
        tabPages += buildSettingsHost()
        topBar = buildTopBar()
        bottomBar = buildBottomBar()
        val pages = FrameLayout(this).apply {
            addView(backdrop, FrameLayout.LayoutParams(-1, -1))
            tabPages.forEach { addView(it, FrameLayout.LayoutParams(-1, -1)) }
        }
        val root = LinearLayout(this).apply {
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
            addView(bottomBar, LinearLayout.LayoutParams(-1, -2))
        }
        showTab(TAB_GAMES)
        return root
    }

    private fun iconButton(kind: IconDrawable.Kind, description: String, onClick: () -> Unit) = ImageView(this).apply {
        setImageDrawable(IconDrawable(kind, NightTheme.TEXT))
        setPadding(11.dp, 11.dp, 11.dp, 11.dp)
        contentDescription = description
        isFocusable = true
        background = NightTheme.focusRing(20.dp.toFloat(), Color.TRANSPARENT, 2.dp, 0)
        setOnClickListener { onClick() }
    }

    private fun buildTopBar(): View {
        topBack = iconButton(IconDrawable.Kind.BACK, L.tr("Back", "Назад")) { onBackPressed() }.apply { visibility = View.GONE }
        topLogo = ImageView(this).apply {
            setImageResource(R.drawable.fox_logo)
            setColorFilter(NightTheme.ACCENT, PorterDuff.Mode.SRC_IN)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "NightlyFox"
        }
        topTitle = label("", sizeSp = 20f, bold = true).apply { setPadding(10.dp, 0, 0, 0) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8.dp, 6.dp, 8.dp, 6.dp)
            setBackgroundColor(NightTheme.TOP_BAR)
            addView(topBack, LinearLayout.LayoutParams(44.dp, 44.dp))
            addView(topLogo, LinearLayout.LayoutParams(34.dp, 34.dp).apply { marginStart = 6.dp })
            addView(topTitle, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun buildBottomBar(): View {
        val items = listOf(
            Triple(IconDrawable.Kind.GAMES, L.tr("Games", "Игры"), TAB_GAMES),
            Triple(IconDrawable.Kind.SEARCH, L.tr("Search", "Поиск"), TAB_SEARCH),
            Triple(IconDrawable.Kind.SETTINGS, L.tr("Settings", "Настройки"), TAB_SETTINGS),
        )
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(NightTheme.TOP_BAR)
            items.forEach { (kind, title, index) ->
                val icon = IconDrawable(kind, NightTheme.TEXT_DIM)
                val text = label(title, sizeSp = 11f, secondary = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, 2.dp, 0, 0)
                }
                val pill = View(context).apply {
                    background = NightTheme.rounded(
                        16.dp.toFloat(),
                        Color.argb(52, Color.red(NightTheme.ACCENT), Color.green(NightTheme.ACCENT), Color.blue(NightTheme.ACCENT)),
                    )
                    alpha = 0f
                    scaleX = 0.5f
                }
                val iconView = ImageView(context).apply { setImageDrawable(icon) }
                val iconHolder = FrameLayout(context).apply {
                    addView(pill, FrameLayout.LayoutParams(60.dp, 32.dp, Gravity.CENTER))
                    addView(iconView, FrameLayout.LayoutParams(26.dp, 26.dp, Gravity.CENTER))
                }
                val item = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    isFocusable = true
                    setPadding(0, 8.dp, 0, 8.dp)
                    addView(iconHolder, LinearLayout.LayoutParams(60.dp, 32.dp))
                    addView(text, LinearLayout.LayoutParams(-2, -2))
                    setOnClickListener { showTab(index) }
                }
                navItems += NavItem(item, icon, text, pill, iconView)
                addView(item, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
    }

    private fun showTab(index: Int) {
        val previous = currentTab
        currentTab = index
        val incoming = tabPages[index]
        val outgoing = tabPages[previous]
        if (previous != index && outgoing.visibility == View.VISIBLE) {
            val shift = 36.dp.toFloat() * (if (index > previous) 1 else -1)
            outgoing.animate().cancel()
            outgoing.animate().alpha(0f).translationX(-shift).setDuration(150).setInterpolator(Fx.soft).withEndAction {
                if (tabPages.indexOf(outgoing) != currentTab) outgoing.visibility = View.GONE
                outgoing.alpha = 1f
                outgoing.translationX = 0f
            }.start()
            incoming.animate().cancel()
            incoming.visibility = View.VISIBLE
            incoming.alpha = 0f
            incoming.translationX = shift
            incoming.animate().alpha(1f).translationX(0f).setStartDelay(70).setDuration(320).setInterpolator(Fx.smooth).start()
        } else {
            tabPages.forEachIndexed { position, page -> page.visibility = if (position == index) View.VISIBLE else View.GONE }
        }
        navItems.forEachIndexed { position, item ->
            val selected = position == index
            item.icon.color = if (selected) NightTheme.ACCENT else NightTheme.TEXT_DIM
            item.icon.invalidateSelf()
            item.label.setTextColor(if (selected) NightTheme.ACCENT else NightTheme.TEXT_DIM)
            item.label.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            item.pill.animate().alpha(if (selected) 1f else 0f).scaleX(if (selected) 1f else 0.5f).setDuration(260).setInterpolator(Fx.pop).start()
            if (selected) {
                item.iconView.animate().cancel()
                item.iconView.scaleX = 0.8f
                item.iconView.scaleY = 0.8f
                item.iconView.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(Fx.pop).start()
            }
        }
        updateChrome()
        if (index == TAB_GAMES) updateChips()
        if (index == TAB_SETTINGS && openSettingsKey == null) Fx.stagger(settingsRows, 90L, 45L, 18f)
    }

    private fun updateChrome() {
        val inSubpage = currentTab == TAB_SETTINGS && openSettingsKey != null
        topBack.visibility = if (inSubpage) View.VISIBLE else View.GONE
        topLogo.visibility = if (inSubpage) View.GONE else View.VISIBLE
        val title = when {
            inSubpage -> settingsSubpages[openSettingsKey]?.first.orEmpty()
            currentTab == TAB_GAMES -> L.tr("Games", "Игры")
            currentTab == TAB_SEARCH -> L.tr("Search", "Поиск")
            else -> L.tr("Settings", "Настройки")
        }
        if (topTitle.text.toString() != title) {
            topTitle.animate().cancel()
            topTitle.animate().alpha(0f).translationY(-6.dp.toFloat()).setDuration(90).withEndAction {
                topTitle.text = title
                topTitle.translationY = 6.dp.toFloat()
                topTitle.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(Fx.smooth).start()
            }.start()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Games and Search tabs
    // ---------------------------------------------------------------------------------------------

    private fun gameGrid(adapter: GameGridAdapter): GridView = GridView(this).apply {
        this.adapter = adapter
        numColumns = 2
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        verticalSpacing = 12.dp
        horizontalSpacing = 12.dp
        clipToPadding = false
        setPadding(0, 4.dp, 0, 96.dp)
        selector = ColorDrawable(Color.TRANSPARENT)
    }

    private fun chip(color: Int, onClick: () -> Unit): TextView = TextView(this).apply {
        textSize = 11f
        setTextColor(NightTheme.TEXT)
        setPadding(12.dp, 7.dp, 12.dp, 7.dp)
        background = NightTheme.rounded(
            18.dp.toFloat(),
            Color.argb(34, Color.red(color), Color.green(color), Color.blue(color)),
            1.dp,
            Color.argb(170, Color.red(color), Color.green(color), Color.blue(color)),
        )
        isFocusable = true
        Fx.pressable(this)
        setOnClickListener { onClick() }
    }

    private fun buildHero(): View {
        heroCover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = NightTheme.rounded(14.dp.toFloat(), NightTheme.SURFACE_HI)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        heroTitle = label("", sizeSp = 17f, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        heroSub = label("", sizeSp = 11f, secondary = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val caption = label(L.tr("CONTINUE PLAYING", "ПРОДОЛЖИТЬ ИГРУ"), sizeSp = 10f, bold = true).apply {
            setTextColor(NightTheme.ACCENT)
            letterSpacing = 0.12f
        }
        val play = actionButton("▶  " + L.tr("Play", "Играть"), primary = true) { heroGame?.let { launch(it) } }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            isFocusable = true
            setPadding(12.dp, 12.dp, 12.dp, 12.dp)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.argb(130, Color.red(NightTheme.ACCENT_DEEP), Color.green(NightTheme.ACCENT_DEEP), Color.blue(NightTheme.ACCENT_DEEP)),
                    NightTheme.SURFACE,
                ),
            ).apply {
                cornerRadius = 20.dp.toFloat()
                setStroke(1.dp, NightTheme.STROKE)
            }
            addView(heroCover, LinearLayout.LayoutParams(76.dp, 76.dp))
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(caption)
                    addView(heroTitle)
                    addView(heroSub)
                },
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginStart = 14.dp
                    marginEnd = 8.dp
                },
            )
            addView(play)
            Fx.pressable(this, 0.98f)
            setOnClickListener { heroGame?.let { launch(it) } }
        }
    }

    private fun updateHero() {
        val last = settings.lastPlayedPath
        val game = allGames.firstOrNull { it.path == last && !it.isPackage }
        heroGame = game
        if (game == null) {
            heroCard.visibility = View.GONE
            return
        }
        heroTitle.text = game.title
        heroSub.text = game.titleId ?: ""
        covers.load(game.icon, heroCover) { }
        if (heroCard.visibility != View.VISIBLE) {
            heroCard.visibility = View.VISIBLE
            if (splash == null) Fx.enter(heroCard, 0L, 18f, 420L)
        }
    }

    private fun buildGamesPage(): View {
        scanStatus = label(L.tr("Looking for games…", "Ищу игры…"), sizeSp = 11f, secondary = true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        storageStatus = label("", sizeSp = 12f, secondary = true)
        storageBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12.dp, 4.dp, 8.dp, 4.dp)
            background = NightTheme.rounded(12.dp.toFloat(), NightTheme.SURFACE, 1.dp, NightTheme.STROKE)
            addView(storageStatus, LinearLayout.LayoutParams(0, -2, 1f))
            addView(actionButton(L.tr("Allow", "Разрешить"), primary = true) { openAllFilesAccessSettings() })
        }
        val empty = label(
            L.tr(
                "No games found.\nTap + and choose the folder that contains your PS5 games.",
                "Игры не найдены.\nНажмите + и выберите папку с вашими играми PS5.",
            ),
            secondary = true,
        ).apply { gravity = Gravity.CENTER }
        val list = gameGrid(grid)
        val listFrame = FrameLayout(this).apply {
            addView(list, FrameLayout.LayoutParams(-1, -1))
            addView(empty, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            list.emptyView = empty
        }
        // Swipe down at the top, or up past the end, refreshes the library.
        pull = PullRefreshLayout(this, listFrame, list) { onScanRequested() }

        chipMode = chip(Fx.PS_COLORS[0]) { showTab(TAB_SETTINGS); openSettings("profile") }
        chipDriver = chip(Fx.PS_COLORS[3]) { showTab(TAB_SETTINGS); openSettings("driver") }
        chipPad = chip(Fx.PS_COLORS[2]) { showTab(TAB_SETTINGS); openSettings("controllers") }
        chipRow = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(chipMode)
                addView(chipDriver, LinearLayout.LayoutParams(-2, -2).apply { marginStart = 8.dp })
                addView(chipPad, LinearLayout.LayoutParams(-2, -2).apply { marginStart = 8.dp })
            })
        }
        heroCard = buildHero()
        libraryCount = label("0", sizeSp = 11f, bold = true).apply {
            setTextColor(NightTheme.ON_ACCENT)
            gravity = Gravity.CENTER
            setPadding(10.dp, 2.dp, 10.dp, 2.dp)
            background = NightTheme.rounded(11.dp.toFloat(), NightTheme.ACCENT_DEEP)
        }
        libraryHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label(L.tr("Library", "Библиотека"), sizeSp = 18f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(libraryCount)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 8.dp, 16.dp, 0)
            addView(scanStatus, LinearLayout.LayoutParams(-1, -2))
            addView(storageBanner, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 6.dp })
            addView(chipRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp })
            addView(heroCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12.dp })
            addView(libraryHeader, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 14.dp })
            addView(pull, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 6.dp })
        }
        fab = ImageView(this).apply {
            setImageDrawable(IconDrawable(IconDrawable.Kind.ADD, NightTheme.ON_ACCENT))
            setPadding(16.dp, 16.dp, 16.dp, 16.dp)
            contentDescription = L.tr("Choose games folder", "Выбрать папку с играми")
            isFocusable = true
            elevation = 8.dp.toFloat()
            background = NightTheme.focusRing(28.dp.toFloat(), NightTheme.ACCENT_DEEP, 2.dp, 0)
            Fx.pressable(this, 0.9f)
            setOnClickListener { openFolderPicker() }
        }
        return FrameLayout(this).apply {
            addView(column, FrameLayout.LayoutParams(-1, -1))
            addView(fab, FrameLayout.LayoutParams(56.dp, 56.dp, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, 20.dp, 20.dp)
            })
        }
    }

    private fun buildSearchPage(): View {
        val field = EditText(this).apply {
            hint = L.tr("Search games by title or ID", "Поиск игр по названию или ID")
            setHintTextColor(NightTheme.TEXT_DIM)
            setTextColor(NightTheme.TEXT)
            textSize = 15f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(16.dp, 12.dp, 16.dp, 12.dp)
            background = NightTheme.rounded(14.dp.toFloat(), NightTheme.SURFACE, 1.dp, NightTheme.STROKE)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    searchQuery = s?.toString().orEmpty()
                    applySearch()
                }
            })
        }
        val empty = label(L.tr("No matching games.", "Подходящих игр нет."), secondary = true).apply { gravity = Gravity.CENTER }
        val list = gameGrid(searchGrid)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 8.dp, 16.dp, 0)
            addView(field, LinearLayout.LayoutParams(-1, -2))
            addView(FrameLayout(context).apply {
                addView(list, FrameLayout.LayoutParams(-1, -1))
                addView(empty, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
                list.emptyView = empty
            }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 10.dp })
        }
    }

    private fun applySearch() {
        val query = searchQuery.trim().lowercase()
        searchGrid.games = if (query.isEmpty()) allGames else allGames.filter {
            it.title.lowercase().contains(query) || (it.titleId ?: "").lowercase().contains(query)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Settings tab: a list of categories, each opening its own page
    // ---------------------------------------------------------------------------------------------

    private fun buildSettingsHost(): View {
        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 12.dp, 16.dp, 16.dp)
        }
        fun category(key: String, kind: IconDrawable.Kind, title: String, subtitle: String, page: View, tint: Int) {
            settingsSubpages[key] = title to page
            val row = categoryRow(kind, title, subtitle, tint) { openSettings(key) }
            settingsRows += row
            rows.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = 8.dp
            })
        }
        category("general", IconDrawable.Kind.SETTINGS, L.tr("General", "Общие"),
            L.tr("Language, theme, games folder", "Язык, тема, папка с играми"), buildGeneralPage(), Fx.PS_COLORS[0])
        category("profile", IconDrawable.Kind.BOLT, L.tr("Performance mode", "Режим производительности"),
            L.tr("Stability, balance, performance, maximum", "Стабильность, баланс, производительность, максимум"), buildProfilePage(), Fx.PS_COLORS[1])
        category("graphics", IconDrawable.Kind.DISPLAY, L.tr("Graphics", "Графика"),
            L.tr("Resolution, render scale, GPU clock", "Разрешение, масштаб рендера, частота GPU"), buildGraphicsPage(), Fx.PS_COLORS[2])
        category("driver", IconDrawable.Kind.CHIP, L.tr("GPU driver", "Драйвер GPU"),
            L.tr("Turnip drivers for your Adreno GPU", "Драйверы Turnip для вашего Adreno"), buildGpuPage(), Fx.PS_COLORS[3])
        category("controllers", IconDrawable.Kind.GAMES, L.tr("Controllers", "Контроллеры"),
            L.tr("DualSense, gamepads, on-screen controls", "DualSense, геймпады, экранное управление"), buildControllersPage(), Fx.PS_COLORS[0])
        category("hud", IconDrawable.Kind.HUD, L.tr("Performance HUD", "HUD производительности"),
            L.tr("FPS, load, temperature overlay", "FPS, нагрузка, температура"), buildHudPage(), Fx.PS_COLORS[1])
        category("stability", IconDrawable.Kind.SHIELD, L.tr("Stability", "Стабильность"),
            L.tr("Fixes for crashes and graphics glitches", "Против вылетов и графических багов"), buildStabilityPage(), Fx.PS_COLORS[3])
        category("about", IconDrawable.Kind.INFO, L.tr("About", "О программе"),
            "NightlyFox ${versionName()}", buildAboutPage(), Fx.PS_COLORS[2])

        settingsList = ScrollView(this).apply { addView(rows) }
        return FrameLayout(this).apply {
            addView(settingsList, FrameLayout.LayoutParams(-1, -1))
            settingsSubpages.values.forEach { (_, page) ->
                page.visibility = View.GONE
                addView(page, FrameLayout.LayoutParams(-1, -1))
            }
        }
    }

    private fun openSettings(key: String?) {
        openSettingsKey = key
        val target: View = key?.let { settingsSubpages[it]?.second } ?: settingsList
        val everyPage = listOf(settingsList) + settingsSubpages.values.map { it.second }
        val shift = 40.dp.toFloat() * (if (key == null) -1 else 1)
        everyPage.forEach { it.animate().cancel() }
        everyPage.filter { it !== target && it.visibility == View.VISIBLE }.forEach { old ->
            old.animate().alpha(0f).translationX(-shift).setDuration(150).setInterpolator(Fx.soft).withEndAction {
                old.visibility = View.GONE
                old.alpha = 1f
                old.translationX = 0f
            }.start()
        }
        everyPage.filter { it !== target && it.visibility != View.VISIBLE }.forEach { it.visibility = View.GONE }
        if (target.visibility != View.VISIBLE) {
            target.visibility = View.VISIBLE
            target.alpha = 0f
            target.translationX = shift
            target.animate().alpha(1f).translationX(0f).setStartDelay(80).setDuration(300).setInterpolator(Fx.smooth).start()
        } else {
            target.alpha = 1f
            target.translationX = 0f
        }
        if (key == null) Fx.stagger(settingsRows, 100L, 40L, 14f)
        if (key == "controllers") refreshControllers()
        if (key == "stability") refreshCacheInfo()
        updateChrome()
    }

    private fun refreshCacheInfo() {
        worker.execute {
            val bytes = ShaderCache.sizeBytes(this)
            mainHandler.post {
                if (isFinishing) return@post
                val size = Formatter.formatShortFileSize(this, bytes)
                cacheInfo.text = if (bytes <= 0L) {
                    L.tr("No saved shaders found yet.", "Сохранённых шейдеров пока нет.")
                } else {
                    L.tr("Saved shader cache: $size", "Кеш шейдеров: $size")
                }
            }
        }
    }

    private fun categoryRow(kind: IconDrawable.Kind, title: String, subtitle: String, tint: Int, onClick: () -> Unit): View {
        val badge = ImageView(this).apply {
            setImageDrawable(IconDrawable(kind, tint))
            setPadding(9.dp, 9.dp, 9.dp, 9.dp)
            background = NightTheme.rounded(14.dp.toFloat(), Color.argb(40, Color.red(tint), Color.green(tint), Color.blue(tint)), 1.dp, Color.argb(120, Color.red(tint), Color.green(tint), Color.blue(tint)))
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, sizeSp = 16f, bold = true).apply { setPadding(0, 0, 0, 0) })
            addView(label(subtitle, sizeSp = 12f, secondary = true).apply { setPadding(0, 2.dp, 0, 0) })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            setPadding(12.dp, 12.dp, 12.dp, 12.dp)
            background = NightTheme.focusRing(16.dp.toFloat(), NightTheme.SURFACE, 2.dp, 1.dp)
            addView(badge, LinearLayout.LayoutParams(44.dp, 44.dp))
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = 14.dp })
            addView(ImageView(context).apply { setImageDrawable(IconDrawable(IconDrawable.Kind.CHEVRON, NightTheme.TEXT_DIM)) },
                LinearLayout.LayoutParams(22.dp, 22.dp))
            Fx.pressable(this)
            setOnClickListener { onClick() }
        }
    }

    private fun scrollPage(vararg panels: View): View = ScrollView(this).apply {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 12.dp, 16.dp, 24.dp)
            panels.forEach { addView(it) }
        })
    }

    private fun buildGeneralPage(): View {
        val language = radioGroup(
            listOf(L.EN to "English", L.RU to "Русский"), settings.language,
        ) { value ->
            if (value != settings.language) {
                settings.language = value
                L.lang = value
                recreate()
            }
        }
        val themes = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            ThemeId.entries.forEach { addView(themeRow(it), LinearLayout.LayoutParams(-1, -2).apply { topMargin = 6.dp }) }
        }
        return scrollPage(
            panel(L.tr("LANGUAGE", "ЯЗЫК"), L.tr("Language of the launcher and in-game menu.", "Язык лаунчера и внутриигрового меню."), language),
            panel(L.tr("THEME", "ТЕМА"), L.tr("Standard, dark (AMOLED), white or neon.", "Стандартная, тёмная (AMOLED), белая или неоновая."), themes),
            panel(L.tr("GAMES FOLDER", "ПАПКА С ИГРАМИ"), L.tr("Where NightlyFox looks for your games.", "Где NightlyFox ищет ваши игры."),
                folderPath,
                actionButton(L.tr("Choose folder", "Выбрать папку")) { openFolderPicker() },
            ),
            panel(L.tr("DIAGNOSTICS", "ДИАГНОСТИКА"), L.tr("A ZIP with logs of the last launches, useful for bug reports.", "ZIP с логами последних запусков для отчёта об ошибке."),
                actionButton(L.tr("Export diagnostics (ZIP)", "Экспорт диагностики (ZIP)")) { openLogExport() },
            ),
        )
    }

    private fun themeRow(id: ThemeId): View {
        val p = id.palette
        val selected = id == settings.theme
        val swatch = FrameLayout(this).apply {
            background = NightTheme.rounded(10.dp.toFloat(), p.bg, 2.dp, p.stroke)
            addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.accent) }
            }, FrameLayout.LayoutParams(16.dp, 16.dp, Gravity.CENTER))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            setPadding(10.dp, 8.dp, 12.dp, 8.dp)
            background = if (selected) {
                NightTheme.rounded(12.dp.toFloat(), NightTheme.SURFACE_HI, 2.dp, NightTheme.ACCENT)
            } else {
                NightTheme.focusRing(12.dp.toFloat(), NightTheme.SURFACE_HI, 2.dp, 1.dp)
            }
            addView(swatch, LinearLayout.LayoutParams(40.dp, 40.dp))
            addView(label(id.label, bold = selected).apply { setPadding(12.dp, 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            if (selected) addView(label("✓", sizeSp = 18f, bold = true).apply { setTextColor(NightTheme.ACCENT) })
            setOnClickListener {
                if (id != settings.theme) {
                    settings.theme = id
                    recreate()
                }
            }
        }
    }

    private fun buildGraphicsPage(): View {
        val resolution = radioGroup(
            Resolution.entries.map { it.storageValue to it.label }, settings.resolution.storageValue,
        ) { settings.resolution = Resolution.fromStorage(it) }
        val scale = radioGroup(
            RenderScale.entries.map { it.storageValue to it.label }, settings.renderScale.storageValue,
        ) { settings.renderScale = RenderScale.fromStorage(it) }
        return scrollPage(
            panel(L.tr("OUTPUT RESOLUTION", "РАЗРЕШЕНИЕ ВЫВОДА"),
                L.tr("Low gives more FPS and a cooler phone. High is sharper but needs a strong GPU.",
                    "Низкое — больше FPS и меньше нагрев. Высокое — чётче, но нужен мощный GPU."),
                label(L.tr("Applies when Performance mode is set to Custom.", "Действует, когда режим производительности — «Свой»."), sizeSp = 12f, secondary = true),
                resolution),
            panel(L.tr("RENDER SCALE", "МАСШТАБ РЕНДЕРА"),
                L.tr("Internal resolution of the game's frame buffers. Lower values are faster.",
                    "Внутреннее разрешение кадра игры. Меньше — быстрее."),
                scale),
            panel(L.tr("PERFORMANCE", "ПРОИЗВОДИТЕЛЬНОСТЬ"), L.tr("System-wide GPU tweak.", "Настройка частоты GPU."),
                toggle(GameSettingsDialog.GPU_TURBO_LABEL, settings.gpuTurbo) { settings.gpuTurbo = it }),
        )
    }

    private fun buildProfilePage(): View {
        val info = label(settings.profile.description, sizeSp = 12f, secondary = true)
        val profiles = radioGroup(
            PerformanceProfile.entries.map { it.storageValue to it.label }, settings.profile.storageValue,
        ) { value ->
            val chosen = PerformanceProfile.fromStorage(value)
            settings.profile = chosen
            info.text = chosen.description
        }
        return scrollPage(
            panel(L.tr("PERFORMANCE MODE", "РЕЖИМ ПРОИЗВОДИТЕЛЬНОСТИ"),
                L.tr("One tap sets resolution, render scale, GPU clock, shader threads, memory budget and CPU idle behaviour.",
                    "Одним нажатием задаёт разрешение, масштаб рендера, частоту GPU, потоки шейдеров, бюджет памяти и поведение CPU в простое."),
                profiles, info),
            panel(L.tr("AUTOMATIC PROTECTION", "АВТОЗАЩИТА"),
                L.tr("If the phone is already hot at launch, the game starts one tier lighter. While playing, Android is asked for sustained performance and told which emulator threads are the busiest.",
                    "Если телефон уже горячий при запуске, игра стартует на ступень легче. Во время игры Android просят держать стабильную производительность и сообщают, какие потоки эмулятора самые загруженные."),
                toggle(L.tr("Lower the mode when the device is hot", "Снижать режим, если устройство горячее"), settings.autoThermal) { settings.autoThermal = it },
                toggle(L.tr("Sustained performance mode", "Режим стабильной производительности"), settings.sustainedPerformance) { settings.sustainedPerformance = it }),
            panel(L.tr("FPS LIMIT", "ЛИМИТ FPS"),
                L.tr("Halves the work for the CPU and GPU and cuts heat. Some games run slower in logic at 30 FPS. The Stability mode turns it on by itself.",
                    "Вдвое снижает работу CPU и GPU и нагрев. В некоторых играх логика замедляется при 30 FPS. Режим «Стабильность» включает его сам."),
                toggle(L.tr("Limit games to 30 FPS", "Ограничить игры до 30 FPS"), settings.limit30Fps) { settings.limit30Fps = it }),
            panel(L.tr("PS5, PS5 SLIM AND PS5 PRO", "PS5, PS5 SLIM И PS5 PRO"),
                L.tr("PS5 and PS5 Slim have the same GPU, so they give the same picture; Slim is tuned to run cooler. PS5 Pro only raises the rendering resolution: the emulator cannot switch on features that games offer only on the real PS5 Pro.",
                    "У PS5 и PS5 Slim одинаковый GPU, поэтому картинка та же; Slim настроен на меньший нагрев. PS5 Pro лишь повышает разрешение рендера: эмулятор не включает функции, которые игры предлагают только на настоящей PS5 Pro.")),
            panel(L.tr("LOWER RAM, CPU AND GPU LOAD", "МЕНЬШЕ НАГРУЗКИ НА RAM, CPU И GPU"),
                L.tr("• RAM: smaller GPU memory budget and upload buffer in Stability and Balanced.\n• CPU: fewer shader threads and longer sleeps for idle game threads.\n• GPU: lower render scale, no max clock, optional 30 FPS cap.\nAlso close other apps before playing: the system keeps most of the RAM busy.",
                    "• RAM: меньший бюджет памяти GPU и буфер загрузки в режимах «Стабильность» и «Баланс».\n• CPU: меньше потоков шейдеров и длиннее сон простаивающих игровых потоков.\n• GPU: ниже масштаб рендера, без макс. частоты, по желанию лимит 30 FPS.\nТакже закройте другие приложения перед игрой: система держит большую часть RAM занятой."),
                ),
        )
    }

    private fun buildGpuPage(): View {
        val driverPanel = drivers.build(onChanged = { })
        worker.execute {
            val model = try { drivers.detectedAdreno() } catch (e: Exception) { null }
            mainHandler.post { gpuInfo.text = gpuAdvice(model) }
        }
        return scrollPage(
            panel(L.tr("YOUR GPU", "ВАШ GPU"), L.tr("Driver choice has a big effect on artifacts and stability.", "Выбор драйвера сильно влияет на артефакты и стабильность."),
                gpuInfo),
            panel(L.tr("VULKAN DRIVER", "VULKAN-ДРАЙВЕР"), L.tr("Choose the global driver, download or import a Turnip ZIP.", "Выберите основной драйвер, скачайте или импортируйте Turnip ZIP."),
                driverPanel),
            panel(L.tr("PER GAME", "ДЛЯ ОТДЕЛЬНОЙ ИГРЫ"), L.tr("Tap ⋮ on a game tile to pick a driver for that title only.", "Нажмите ⋮ на плитке игры, чтобы выбрать драйвер только для неё.")),
        )
    }

    private fun gpuAdvice(model: Int?): String = when (model) {
        null -> L.tr("GPU not detected.", "GPU не определён.")
        in 700..799 -> L.tr(
            "Detected: Adreno $model. The bundled Turnip V32 is built for Adreno 8xx and is not suited to this GPU. " +
                "Tap Download and install a build marked ★ Recommended for Adreno $model (Turnip v25+ / A7xx), then make it the global driver. " +
                "Using the stock system driver often causes artifacts in emulators.",
            "Определён: Adreno $model. Встроенный Turnip V32 сделан для Adreno 8xx и не подходит этому GPU. " +
                "Нажмите «Скачать» и установите сборку с пометкой ★ Recommended для Adreno $model (Turnip v25+ / A7xx), " +
                "затем сделайте её основным драйвером. Системный драйвер часто даёт артефакты в эмуляторах.",
        )
        in 800..899 -> L.tr(
            "Detected: Adreno $model. The bundled Mainline Turnip V32 is the recommended default for this GPU.",
            "Определён: Adreno $model. Встроенный Mainline Turnip V32 — рекомендуемый драйвер для этого GPU.",
        )
        else -> L.tr("Detected: Adreno $model. No driver recommendation is available.", "Определён: Adreno $model. Рекомендаций по драйверу нет.")
    }

    private fun buildControllersPage(): View = scrollPage(
        panel(L.tr("CONNECTED CONTROLLERS", "ПОДКЛЮЧЁННЫЕ КОНТРОЛЛЕРЫ"),
            L.tr("Connect a DualSense by USB-C or Bluetooth (hold PS + Create until the light bar flashes).",
                "Подключите DualSense по USB-C или Bluetooth (удерживайте PS + Create, пока не замигает световая панель)."),
            padsInfo,
            actionButton(L.tr("Rescan", "Обновить список")) { refreshControllers() }),
        panel(L.tr("DUALSENSE", "DUALSENSE"),
            L.tr("Native mode talks to the controller directly: correct buttons, rumble and player LED. Turn it off if buttons are mapped wrongly.",
                "Нативный режим работает с геймпадом напрямую: правильные кнопки, вибрация и индикатор игрока. Выключите, если кнопки определяются неверно."),
            toggle(L.tr("DualSense native mode", "Нативный режим DualSense"), settings.dualSenseNative) { settings.dualSenseNative = it }),
        panel(L.tr("ON-SCREEN CONTROLS", "ЭКРАННОЕ УПРАВЛЕНИЕ"),
            L.tr("Touch buttons hide automatically while a physical gamepad is connected.",
                "Сенсорные кнопки скрываются автоматически, когда подключён физический геймпад."),
            toggle(L.tr("Show on-screen controls", "Показывать экранное управление"), settings.touchControlsEnabled) { settings.touchControlsEnabled = it }),
    )

    private fun refreshControllers() {
        val pads = GamepadInfo.connected()
        padsInfo.text = if (pads.isEmpty()) {
            L.tr("No controller connected.", "Контроллер не подключён.")
        } else {
            pads.joinToString("\n") { pad ->
                val family = when (pad.family) {
                    GamepadInfo.Family.DUALSENSE -> "DualSense ✓"
                    GamepadInfo.Family.DUALSHOCK4 -> "DualShock 4"
                    GamepadInfo.Family.XBOX -> "Xbox"
                    GamepadInfo.Family.OTHER -> L.tr("Gamepad", "Геймпад")
                }
                "• ${pad.name}  —  $family"
            }
        }
    }

    private fun buildHudPage(): View {
        val modes = radioGroup(
            HudMode.entries.map { it.storageValue to hudModeText(it) }, settings.hudMode.storageValue,
        ) { settings.hudMode = HudMode.fromStorage(it) }
        return scrollPage(
            panel(L.tr("OVERLAY", "ОВЕРЛЕЙ"), L.tr("A small draggable panel with FPS and system load while you play.", "Небольшая перетаскиваемая панель с FPS и нагрузкой во время игры."),
                toggle(L.tr("Show HUD in game", "Показывать HUD в игре"), settings.hudEnabled) { settings.hudEnabled = it }),
            panel(L.tr("STYLE", "СТИЛЬ"), L.tr("How much information the HUD shows.", "Сколько информации показывает HUD."), modes),
        )
    }

    private fun hudModeText(mode: HudMode): String = when (mode) {
        HudMode.FULL -> L.tr("Full · FPS, frame time, GPU, CPU, RAM, swap, battery", "Полный · FPS, кадр, GPU, CPU, RAM, swap, батарея")
        HudMode.COMPACT -> L.tr("Compact · FPS, GPU, CPU, RAM", "Компактный · FPS, GPU, CPU, RAM")
        HudMode.MINIMAL -> L.tr("Minimal · FPS only", "Минимальный · только FPS")
    }

    private fun buildStabilityPage(): View = scrollPage(
        panel(L.tr("CRASH ON FIRST LAUNCH", "ВЫЛЕТ ПРИ ПЕРВОМ ЗАПУСКЕ"),
            L.tr("If the very first launch after installing ends in a crash, the game is started again automatically once. Later crashes show a dialog with Retry and diagnostics.",
                "Если самый первый запуск после установки завершается вылетом, игра один раз автоматически запускается снова. Позже при вылете появится окно с повтором и диагностикой."),
            toggle(L.tr("Retry the first launch automatically", "Автоповтор первого запуска"), settings.autoRetryFirstLaunch) { settings.autoRetryFirstLaunch = it }),
        panel(L.tr("SHADER CACHE", "КЕШ ШЕЙДЕРОВ"),
            L.tr("Compiled shaders are saved so the second launch of a game is smoother. Clear them if graphics break after a driver change.",
                "Скомпилированные шейдеры сохраняются, поэтому второй запуск игры плавнее. Очистите их, если графика сломалась после смены драйвера."),
            cacheInfo,
            actionButton(L.tr("Clear shader cache", "Очистить кеш шейдеров")) {
                worker.execute {
                    val removed = ShaderCache.clear(this)
                    mainHandler.post {
                        showMessage(L.tr("Removed $removed cache files.", "Удалено файлов кеша: $removed."))
                        refreshCacheInfo()
                    }
                }
            }),
        panel(L.tr("TIPS", "СОВЕТЫ"),
            L.tr("1) Install a Turnip build recommended for your GPU (Settings → GPU driver).\n2) Choose the Stability performance mode.\n3) Lower the resolution or render scale.\n4) After a crash, export diagnostics and send them with the game name.",
                "1) Установите сборку Turnip, рекомендованную для вашего GPU (Настройки → Драйвер GPU).\n2) Выберите режим производительности «Стабильность».\n3) Снизьте разрешение или масштаб рендера.\n4) После вылета экспортируйте диагностику и отправьте её вместе с названием игры."),
            actionButton(L.tr("Export diagnostics (ZIP)", "Экспорт диагностики (ZIP)")) { openLogExport() }),
    )

    private fun buildAboutPage(): View = scrollPage(
        panel("NightlyFox", L.tr("PS5 emulator for Android (ARM64).", "Эмулятор PS5 для Android (ARM64)."),
            label(L.tr("Version", "Версия") + " " + versionName(), secondary = true),
            label(L.tr("Open source, GPL-2.0. Based on the KytyPS5 project.", "Открытый код, GPL-2.0. Основан на проекте KytyPS5."), sizeSp = 12f, secondary = true),
            label(L.tr("Use only game dumps that you own.", "Используйте только дампы игр, которыми вы владеете."), sizeSp = 12f, secondary = true)),
    )

    private fun versionName(): String = try {
        "v" + (packageManager.getPackageInfo(packageName, 0).versionName ?: "?")
    } catch (e: Exception) {
        "v?"
    }

    // ---------------------------------------------------------------------------------------------
    // View helpers
    // ---------------------------------------------------------------------------------------------

    private fun panel(title: String, subtitle: String, vararg items: View): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp, 10.dp, 14.dp, 12.dp)
            background = NightTheme.rounded(16.dp.toFloat(), NightTheme.SURFACE, 1.dp, NightTheme.STROKE)
            addView(label(title, 12f, bold = true).apply { setTextColor(NightTheme.ACCENT) })
            addView(label(subtitle, 12f, secondary = true))
            items.forEach { addView(it) }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 12.dp }
        }

    private fun actionButton(title: String, primary: Boolean = false, action: () -> Unit): Button =
        Button(this).apply {
            text = title
            textSize = 13f
            isAllCaps = false
            minHeight = 44.dp
            minimumHeight = 44.dp
            setPadding(16.dp, 0, 16.dp, 0)
            setTextColor(if (primary) NightTheme.ON_ACCENT else NightTheme.TEXT)
            background = NightTheme.focusRing(
                12.dp.toFloat(), if (primary) NightTheme.ACCENT_DEEP else NightTheme.SURFACE_HI, 2.dp, 1.dp,
            )
            Fx.pressable(this)
            setOnClickListener { action() }
        }

    private fun radioGroup(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit): RadioGroup {
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        options.forEach { (value, text) ->
            group.addView(
                RadioButton(this).apply {
                    id = View.generateViewId()
                    this.text = text
                    tag = value
                    textSize = 14f
                    setTextColor(NightTheme.TEXT)
                    setPadding(8.dp, 10.dp, 8.dp, 10.dp)
                    isChecked = value == selected
                },
            )
        }
        group.setOnCheckedChangeListener { g, checkedId ->
            (g.findViewById<View>(checkedId)?.tag as? String)?.let(onSelect)
        }
        return group
    }

    private fun toggle(text: String, checked: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        this.text = text
        isChecked = checked
        textSize = 14f
        setTextColor(NightTheme.TEXT)
        setPadding(0, 10.dp, 0, 10.dp)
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
            showMessage(L.tr("Grant all-files access before scanning.", "Выдайте доступ ко всем файлам перед поиском."))
            pull.finishRefresh()
            return
        }
        scanGames(settings.gamesRoot)
    }

    /** First run: create the default games folder so the picker and the scan start somewhere useful. */
    private fun ensureDefaultGamesFolder() {
        if (settings.gamesRoot != LauncherSettings.DEFAULT_GAMES_ROOT) return
        val folder = File(LauncherSettings.DEFAULT_GAMES_ROOT)
        if (!folder.isDirectory && !folder.mkdirs()) {
            showMessage(L.tr("Could not create ${folder.path}; choose a games folder instead.", "Не удалось создать ${folder.path}; выберите папку с играми."))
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
            showMessage(L.tr("No folder picker is available on this device.", "На устройстве нет выбора папок."))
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
            showMessage(L.tr("No document picker is available for exporting logs.", "Нет приложения для сохранения логов."))
        }
    }

    @Deprecated("Platform Activity result API; this launcher has no AndroidX dependency.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT_LOGS) {
            if (resultCode == RESULT_OK) {
                data?.data?.let { destination ->
                    showMessage(L.tr("Exporting logs…", "Экспорт логов…"))
                    worker.execute {
                        val outcome = try {
                            Diagnostics.export(this, destination)
                        } catch (e: Exception) {
                            Log.e("NightlyFoxDiagnostics", "Log export failed", e)
                            L.tr("Log export failed: ", "Не удалось экспортировать логи: ") + (e.message ?: e.javaClass.simpleName)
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
            showMessage(
                L.tr(
                    "Pick a folder on device storage or an SD card (cloud folders can't be used).",
                    "Выберите папку во внутренней памяти или на SD-карте (облачные папки не подходят).",
                ),
            )
            return
        }
        settings.gamesRoot = path
        folderPath.text = path
        onScanRequested()
    }

    /** Scans off the main thread. Only the most recent request may update the list. */
    private fun scanGames(root: String) {
        val request = ++scanRequest
        scanStatus.text = L.tr("Scanning games in $root …", "Поиск игр в $root …")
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
        allGames = (result as? ScanResult.Found)?.games.orEmpty()
        grid.games = allGames
        applySearch()
        libraryCount.text = allGames.size.toString()
        updateHero()
        pull.finishRefresh()
        when (result) {
            is ScanResult.Failure -> scanStatus.text = L.tr("Scan failed: ", "Ошибка поиска: ") + result.message
            is ScanResult.Found -> {
                val diagnostics = result.diagnostics
                val warnings = mutableListOf<String>()
                if (diagnostics.unreadableDirectories.isNotEmpty()) {
                    warnings += L.tr(
                        "${diagnostics.unreadableDirectories.size} folders could not be read",
                        "не удалось прочитать папок: ${diagnostics.unreadableDirectories.size}",
                    )
                }
                if (diagnostics.depthLimitedDirectories > 0) warnings += L.tr("scan depth limit reached", "достигнут предел глубины поиска")
                if (diagnostics.hitDirectoryLimit) warnings += L.tr("scan stopped at folder limit", "поиск остановлен по лимиту папок")
                val detail = (listOf(L.tr("${diagnostics.visitedDirectories} folders checked", "проверено папок: ${diagnostics.visitedDirectories}")) + warnings)
                    .joinToString("; ")
                scanStatus.text = if (result.games.isEmpty()) {
                    L.tr("0 games found in ${settings.gamesRoot} ($detail).", "Игр не найдено в ${settings.gamesRoot} ($detail).")
                } else {
                    L.tr("${result.games.size} game(s) found ($detail). Tap to play, ⋮ for settings.",
                        "Найдено игр: ${result.games.size} ($detail). Нажмите, чтобы играть, ⋮ — настройки.")
                }
            }
        }
    }

    private fun showPackageNotice(game: GameEntry) {
        AlertDialog.Builder(this)
            .setTitle(L.tr("PKG package", "PKG-пакет"))
            .setMessage(
                L.tr(
                    "${game.title} is a .pkg installer. NightlyFox lists it, but cannot run a .pkg directly. " +
                        "Unpack the package into a game folder (the one that contains eboot.bin and sce_sys) with a PKG extraction tool on your PC, " +
                        "then copy that folder into your games folder.",
                    "${game.title} — это установочный .pkg. NightlyFox показывает его в списке, но не может запускать .pkg напрямую. " +
                        "Распакуйте пакет в папку игры (где лежат eboot.bin и sce_sys) утилитой для распаковки PKG на компьютере, " +
                        "затем скопируйте эту папку в папку с играми.",
                ),
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun launch(game: GameEntry) {
        if (game.isPackage) {
            showPackageNotice(game)
            return
        }
        if (!driverReady) {
            // The first-run driver install is still unpacking; starting now would load a half-written driver.
            gameWaitingForDriver = game
            showMessage(L.tr("Preparing the graphics driver… the game will start in a moment.", "Подготавливаю графический драйвер… игра запустится через мгновение."))
            return
        }
        val forced = forcedProfile
        forcedProfile = null
        val requested = forced ?: settings.gameSettings(game.path).profile ?: profileDb.recommended(game.titleId) ?: settings.profile
        val profile = if (settings.autoThermal && forced == null) {
            ThermalGovernor.adjust(requested, ThermalGovernor.read(this))
        } else {
            requested
        }
        if (profile != requested) {
            showMessage(
                L.tr(
                    "The device is hot: starting in ${profile.label} mode instead of ${requested.label}.",
                    "Устройство горячее: запускаю в режиме «${profile.label}» вместо «${requested.label}».",
                ),
            )
        }
        settings.lastPlayedPath = game.path
        val options = LaunchOptions.resolve(
            globalResolution = profile.resolution ?: settings.resolution,
            globalHud = settings.hudEnabled,
            globalTouch = settings.touchControlsEnabled,
            game = settings.gameSettings(game.path),
            globalRenderScale = profile.renderScale ?: settings.renderScale,
            globalGpuTurbo = profile.gpuTurbo ?: settings.gpuTurbo,
            globalHudMode = settings.hudMode,
        )
        val args = LaunchArgs.forGame(
            game.path, options.resolution, drivers.driverDirFor(game.path), options.renderScale, options.gpuTurbo,
        ) + profile.extraArgs(settings.limit30Fps)
        val env = profile.mergeEnv(options.env)
        startActivity(
            Intent(this, GameActivity::class.java)
                .putExtra(LaunchArgs.EXTRA_GAME_ARGS, args)
                .putExtra(LaunchArgs.EXTRA_GAME_PATH, game.path)
                .putExtra(LaunchArgs.EXTRA_ENV, env.map { it.toString() }.toTypedArray())
                .putExtra(PerformanceHints.EXTRA_TARGET_FPS, if (profile.limit30Fps || settings.limit30Fps) 30 else 60)
                .putExtra(RelaunchExtras.PROFILE_EXTRA, profile.storageValue)
                .putExtra(LaunchArgs.EXTRA_HUD, options.hud)
                .putExtra(LaunchArgs.EXTRA_HUD_MODE, options.hudMode.storageValue)
                .putExtra(LaunchArgs.EXTRA_TOUCH_CONTROLS, options.touchControls),
        )
    }

    private fun refreshStorageState() {
        val granted = Environment.isExternalStorageManager()
        storageStatus.text = L.tr(
            "All-files access is off. NightlyFox needs it to read games on shared storage.",
            "Доступ ко всем файлам выключен. Он нужен NightlyFox, чтобы читать игры из общей памяти.",
        )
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
                showMessage(L.tr("Enable all-files access for NightlyFox in the Android settings.", "Включите доступ ко всем файлам для NightlyFox в настройках Android."))
            }
        }
    }

    private fun showMessage(text: String) {
        messageAction = null
        message.text = text
        message.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    /** A tappable hint in the message strip. */
    private fun showHint(text: String, action: () -> Unit) {
        message.text = text
        message.visibility = View.VISIBLE
        messageAction = action
    }

    private companion object {
        const val REQUEST_PICK_GAMES_FOLDER = 1
        const val REQUEST_EXPORT_LOGS = 4
        const val TAB_GAMES = 0
        const val TAB_SEARCH = 1
        const val TAB_SETTINGS = 2
        var splashShown = false
    }
}
