package com.nightlyfox.ps5

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class Update110Test {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("nightlyfox-110").toFile()
        L.lang = L.EN
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
        L.lang = L.EN
    }

    @Test
    fun pkgFilesAreListedAndMarkedAsPackages() {
        File(root, "Some Game.pkg").writeText("x")
        File(root, "readme.txt").writeText("x")
        val result = GameLibrary.scan(root) as ScanResult.Found
        assertEquals(1, result.games.size)
        assertEquals("Some Game", result.games.single().title)
        assertTrue(result.games.single().isPackage)
        assertEquals("PKG package", GameLibrary.imageLabel(File("a.PKG")))
    }

    @Test
    fun imagesAreNotPackages() {
        File(root, "dump.exfat").writeText("x")
        val result = GameLibrary.scan(root) as ScanResult.Found
        assertEquals(1, result.games.size)
        assertFalse(result.games.single().isPackage)
    }

    @Test
    fun lowAndHighResolutionsExist() {
        assertEquals(960, Resolution.LOW_540.width)
        assertEquals(540, Resolution.LOW_540.height)
        assertEquals(2560, Resolution.QHD_1440.width)
        assertEquals(1440, Resolution.QHD_1440.height)
        assertEquals(Resolution.QHD_1440, Resolution.fromStorage("1440"))
        assertEquals(Resolution.HD_720, Resolution.fromStorage("nonsense"))
    }

    @Test
    fun launchArgsCarryTheChosenResolution() {
        val args = LaunchArgs.forGame("/g", Resolution.LOW_540)
        assertEquals("960", args[args.indexOf("--screen-width") + 1])
        assertEquals("540", args[args.indexOf("--screen-height") + 1])
    }

    @Test
    fun languageHelperSwitchesAndFallsBack() {
        assertEquals("Games", L.tr("Games", "Игры"))
        L.lang = L.RU
        assertEquals("Игры", L.tr("Games", "Игры"))
        assertEquals(L.RU, L.sanitize("ru"))
        assertEquals(L.EN, L.sanitize("en"))
        assertEquals("720p", Resolution.HD_720.label)
        assertEquals("1440p (высокое)", Resolution.QHD_1440.label)
    }

    @Test
    fun dualSenseIsRecognisedByIdsAndByName() {
        assertEquals(GamepadInfo.Family.DUALSENSE, GamepadInfo.family(0x054C, 0x0CE6, "Wireless Controller"))
        assertEquals(GamepadInfo.Family.DUALSENSE, GamepadInfo.family(0x054C, 0x0DF2, "DualSense Edge"))
        assertEquals(GamepadInfo.Family.DUALSENSE, GamepadInfo.family(0, 0, "My DualSense pad"))
        assertEquals(GamepadInfo.Family.DUALSHOCK4, GamepadInfo.family(0x054C, 0x09CC, "Wireless Controller"))
        assertEquals(GamepadInfo.Family.XBOX, GamepadInfo.family(0x045E, 0x0B12, "Xbox Wireless Controller"))
        assertEquals(GamepadInfo.Family.OTHER, GamepadInfo.family(1, 2, "Generic pad"))
    }

    @Test
    fun themeStorageFallsBackToStandard() {
        assertEquals(ThemeId.NEON, ThemeId.fromStorage("neon"))
        assertEquals(ThemeId.WHITE, ThemeId.fromStorage("white"))
        assertEquals(ThemeId.STANDARD, ThemeId.fromStorage("???"))
        assertEquals(ThemeId.STANDARD, ThemeId.fromStorage(null))
    }
}
