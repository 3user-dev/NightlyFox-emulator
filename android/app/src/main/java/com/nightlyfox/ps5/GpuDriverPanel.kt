package com.nightlyfox.ps5

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.nightlyfox.ps5.drivers.DriverBrowserDialog
import java.io.IOException
import java.util.concurrent.ExecutorService

/**
 * Launcher UI for custom Vulkan drivers: shows the global choice, imports driver packages through
 * the system file picker, and offers per-game overrides. The chosen driver's directory reaches the
 * emulator as --gpu-driver (see [LaunchArgs.forGame]).
 */
class GpuDriverPanel(
    private val activity: Activity,
    private val settings: LauncherSettings,
    private val worker: ExecutorService,
    private val post: (Runnable) -> Unit,
    private val showMessage: (String) -> Unit,
    private val label: (String) -> TextView,
) {
    private val systemLabel: String get() = L.tr("System driver", "Системный драйвер")
    val store = GpuDriverStore(activity.filesDir)
    private val current: TextView = label("")
    private var onDriversChanged: () -> Unit = {}

    fun build(onChanged: () -> Unit): View {
        onDriversChanged = onChanged
        refresh()
        // Two rows of actions instead of one over-wide horizontal row on phones.
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(current)
            addView(
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(button(L.tr("Change", "Изменить")) { chooseGlobal() },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(button(L.tr("Download", "Скачать")) { openBrowser() },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                },
            )
            addView(
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(button(L.tr("Import Turnip ZIP", "Импорт Turnip ZIP")) { openPicker() },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(button(L.tr("Remove", "Удалить")) { chooseToRemove() },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                },
            )
        }
    }

    /** Driver directory for [gamePath] (per-game override, else global), or null for the system driver. */
    fun driverDirFor(gamePath: String): String? =
        GpuDriverChoice.resolve(settings.gpuDriverId, settings.gameGpuDriverOverride(gamePath)) {
            store.find(it) != null
        }?.let { store.find(it)?.directory?.absolutePath }

    /** Short label for a game row's driver button. */
    fun gameButtonText(gamePath: String): String {
        val override = settings.gameGpuDriverOverride(gamePath) ?: return L.tr("Driver: global", "Драйвер: общий")
        return L.tr("Driver: ", "Драйвер: ") + nameOf(override)
    }

    /** Per-game override dialog: follow global, system driver, or one imported driver. */
    fun chooseForGame(game: GameEntry, onChosen: () -> Unit) {
        val drivers = store.list()
        val labels = listOf(L.tr("Use global (${nameOf(settings.gpuDriverId)})", "Как в общих (${nameOf(settings.gpuDriverId)})"), systemLabel) + drivers.map { it.label }
        val values = listOf<String?>(null, LauncherSettings.SYSTEM_DRIVER) + drivers.map { it.id }
        val checked = values.indexOf(settings.gameGpuDriverOverride(game.path)).coerceAtLeast(0)
        AlertDialog.Builder(activity)
            .setTitle(L.tr("GPU driver for ${game.title}", "Драйвер GPU для ${game.title}"))
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                settings.setGameGpuDriverOverride(game.path, values[which])
                dialog.dismiss()
                onChosen()
            }
            .setNegativeButton(L.tr("Cancel", "Отмена"), null)
            .show()
    }

    /** Import a package picked with ACTION_OPEN_DOCUMENT; called from onActivityResult. */
    fun onPicked(uri: Uri) {
        showMessage(L.tr("Importing driver…", "Импорт драйвера…"))
        worker.execute {
            val result = try {
                activity.contentResolver.openInputStream(uri)?.use(store::import)
                    ?: DriverImportResult.Failure(L.tr("Could not open the picked file.", "Не удалось открыть выбранный файл."))
            } catch (e: IOException) {
                DriverImportResult.Failure(L.tr("Could not open the picked file: ${e.message}", "Не удалось открыть выбранный файл: ${e.message}"))
            } catch (e: SecurityException) {
                DriverImportResult.Failure(L.tr("No permission to read the picked file.", "Нет доступа к выбранному файлу."))
            }
            post(Runnable {
                when (result) {
                    is DriverImportResult.Imported -> {
                        settings.gpuDriverId = result.driver.id
                        showMessage(L.tr("Imported ${result.driver.label}; it is now the global GPU driver.", "Импортирован ${result.driver.label}; теперь это основной драйвер GPU."))
                    }
                    is DriverImportResult.Failure -> showMessage(result.message)
                }
                refresh()
                onDriversChanged()
            })
        }
    }

    /** GPU model for driver recommendations, detected once via EGL (call off the main thread). */
    @Volatile
    private var adrenoModel: Int? = null
    @Volatile
    private var adrenoProbed = false

    /** Detected Adreno model (e.g. 735); probes EGL once, so call off the main thread. */
    fun detectedAdreno(): Int? = detectAdreno()

    private fun detectAdreno(): Int? {
        if (!adrenoProbed) {
            adrenoModel = AdrenoGpu.detectModel()
            adrenoProbed = true
        }
        return adrenoModel
    }

    private fun openBrowser() {
        DriverBrowserDialog(activity, store, ::detectAdreno) { driver, useNow ->
            if (useNow) settings.gpuDriverId = driver.id
            showMessage(if (useNow) L.tr("Installed ${driver.label}; it is now the global GPU driver.", "Установлен ${driver.label}; теперь это основной драйвер GPU.") else L.tr("Installed ${driver.label}.", "Установлен ${driver.label}."))
            refresh()
            onDriversChanged()
        }.show()
    }

    private fun chooseGlobal() {
        val drivers = store.list()
        val labels = listOf(systemLabel) + drivers.map { it.label }
        val values = listOf(LauncherSettings.SYSTEM_DRIVER) + drivers.map { it.id }
        val checked = values.indexOf(settings.gpuDriverId).coerceAtLeast(0)
        AlertDialog.Builder(activity)
            .setTitle(L.tr("GPU driver", "Драйвер GPU"))
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                settings.gpuDriverId = values[which]
                dialog.dismiss()
                refresh()
                onDriversChanged()
            }
            .setNegativeButton(L.tr("Cancel", "Отмена"), null)
            .show()
    }

    private fun chooseToRemove() {
        val drivers = store.list()
        if (drivers.isEmpty()) {
            showMessage(L.tr("No imported GPU drivers.", "Импортированных драйверов нет."))
            return
        }
        AlertDialog.Builder(activity)
            .setTitle(L.tr("Remove GPU driver", "Удалить драйвер GPU"))
            .setItems(drivers.map { it.label }.toTypedArray()) { _, which ->
                val driver = drivers[which]
                if (store.delete(driver.id)) {
                    if (settings.gpuDriverId == driver.id) settings.gpuDriverId = LauncherSettings.SYSTEM_DRIVER
                    showMessage(L.tr("Removed ${driver.label}.", "Удалён ${driver.label}."))
                } else {
                    showMessage(L.tr("Could not remove ${driver.label}.", "Не удалось удалить ${driver.label}."))
                }
                refresh()
                onDriversChanged()
            }
            .setNegativeButton(L.tr("Cancel", "Отмена"), null)
            .show()
    }

    private fun openPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        }
        try {
            activity.startActivityForResult(intent, REQUEST_PICK_DRIVER)
        } catch (e: ActivityNotFoundException) {
            showMessage(L.tr("No file picker is available on this device.", "На устройстве нет выбора файлов."))
        }
    }

    /** Re-reads the global choice, e.g. after the first-run default driver setup changed it. */
    fun refresh() {
        current.text = L.tr("GPU driver: ", "Драйвер GPU: ") + nameOf(settings.gpuDriverId)
    }

    private fun nameOf(id: String): String =
        if (id == LauncherSettings.SYSTEM_DRIVER) systemLabel else store.find(id)?.label ?: "$systemLabel (missing: $id)"

    private fun button(text: String, onClick: () -> Unit) = Button(activity).apply {
        this.text = text
        isAllCaps = false
        textSize = 12f
        setTextColor(NightTheme.ON_ACCENT)
        background = NightTheme.rounded(
            activity.resources.displayMetrics.density * 11f, NightTheme.ACCENT_DEEP, 1, NightTheme.ACCENT,
        )
        setOnClickListener { onClick() }
    }

    companion object {
        const val REQUEST_PICK_DRIVER = 2
    }
}
