package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.CitraMmjConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CitraMmjConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun matchesOnlyCitraMmjPackage() {
        val configurator = CitraMmjConfigurator()
        val romsRoot = tempFolder.newFolder("roms")
        val cacheDir = tempFolder.newFolder("cache")

        assertTrue(configurator.postConfigCanApply(wave2Context("org.citra.emu", romsRoot, cacheDir, thorOdinDevice())))
        assertFalse(configurator.postConfigCanApply(wave2Context("org.azahar_emu.azahar", romsRoot, cacheDir, thorOdinDevice())))
    }

    @Test
    fun configuresThorOdinDualScreenAndInstallsAesKeysWhenPresent() {
        val romsRoot = tempFolder.newFolder("roms_odin")
        val cacheDir = tempFolder.newFolder("cache_odin")
        val biosDir = File(romsRoot, "bios").apply { mkdirs() }
        val aesKeys = File(biosDir, "aes_keys.txt").apply { writeText("slot0x25KeyX=deadbeef") }
        val root = Wave2RecordingRootFs()
        val context = wave2Context("org.citra.emu", romsRoot, cacheDir, thorOdinDevice(), root = root)

        val result = CitraMmjConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("citra-mmj", result.configuratorId)
        assertEquals(listOf("org.citra.emu"), root.forceStoppedPackages)
        assertTrue(root.grantedPermissions.contains("org.citra.emu" to "android.permission.READ_EXTERNAL_STORAGE"))
        assertTrue(root.grantedPermissions.contains("org.citra.emu" to "android.permission.WRITE_EXTERNAL_STORAGE"))

        val n3dsPath = File(romsRoot, "n3ds").absolutePath
        assertTrue(File(n3dsPath).isDirectory)

        val ini = root.fileText("/sdcard/Android/data/org.citra.emu/files/citra-emu/config/config-mmj.ini")
        assertNotNull(ini)
        val text = ini!!
        assertTrue(text.contains("game_storage_path = $n3dsPath"))
        assertTrue(text.contains("input_overlay_hide = true"))
        // Thor Odin Nintendo layout: East=96 (A), South=97 (B), North=99 (X), West=100 (Y)
        assertTrue(text.contains("button_a = code:96,dir:+"))
        assertTrue(text.contains("button_b = code:97,dir:+"))
        assertTrue(text.contains("button_x = code:99,dir:+"))
        assertTrue(text.contains("button_y = code:100,dir:+"))
        assertTrue(text.contains("button_l = code:102,dir:+"))
        assertTrue(text.contains("button_r = code:103,dir:+"))
        assertTrue(text.contains("button_zl = code:104,dir:+"))
        assertTrue(text.contains("button_zr = code:105,dir:+"))
        assertTrue(text.contains("button_start = code:108,dir:+"))
        assertTrue(text.contains("button_select = code:109,dir:+"))
        assertTrue(text.contains("circle_pad_left = code:0,dir:-"))
        assertTrue(text.contains("c_stick_right = code:11,dir:+"))
        // Dual screen renderer keys
        assertTrue(text.contains("[Renderer]"))
        assertTrue(text.contains("layout_option = 2"))
        assertTrue(text.contains("screen_presentation_mode = 1"))

        assertEquals(1, root.installedFiles.size)
        assertEquals(aesKeys.absolutePath, root.installedFiles.single().sourcePath)
        assertEquals(
            "/sdcard/Android/data/org.citra.emu/files/citra-emu/sysdata/aes_keys.txt",
            root.installedFiles.single().destPath,
        )
    }

    @Test
    fun configuresThorXboxSwappedFaceButtonsAndSilentlySkipsMissingAesKeys() {
        val romsRoot = tempFolder.newFolder("roms_xbox")
        val cacheDir = tempFolder.newFolder("cache_xbox")
        val root = Wave2RecordingRootFs()
        val context = wave2Context("org.citra.emu", romsRoot, cacheDir, thorXboxDevice(), root = root)

        val result = CitraMmjConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertTrue(root.installedFiles.isEmpty())

        val ini = root.fileText("/sdcard/Android/data/org.citra.emu/files/citra-emu/config/config-mmj.ini")!!
        // Thor Xbox layout: East=97 (B), South=96 (A), North=100 (Y), West=99 (X)
        assertTrue(ini.contains("button_a = code:97,dir:+"))
        assertTrue(ini.contains("button_b = code:96,dir:+"))
        assertTrue(ini.contains("button_x = code:100,dir:+"))
        assertTrue(ini.contains("button_y = code:99,dir:+"))
        assertTrue(ini.contains("layout_option = 2"))
        assertTrue(ini.contains("screen_presentation_mode = 1"))
    }

    @Test
    fun omitsDualScreenRendererSettingsOnSingleScreenHandheld() {
        val romsRoot = tempFolder.newFolder("roms_single")
        val cacheDir = tempFolder.newFolder("cache_single")
        val root = Wave2RecordingRootFs()
        val context = wave2Context("org.citra.emu", romsRoot, cacheDir, genericSingleScreenDevice(), root = root)

        val result = CitraMmjConfigurator().applyConfig(context)

        assertTrue(result.applied)
        val ini = root.fileText("/sdcard/Android/data/org.citra.emu/files/citra-emu/config/config-mmj.ini")!!
        assertFalse(ini.contains("[Renderer]"))
        assertFalse(ini.contains("layout_option"))
        assertFalse(ini.contains("screen_presentation_mode"))
    }
}
