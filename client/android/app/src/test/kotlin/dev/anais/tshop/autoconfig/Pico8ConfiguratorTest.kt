package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.Pico8Configurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Pico8ConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writesStorageSentinelAndSettingsCfgWithCustomRootPath() {
        val romsRoot = tempFolder.newFolder("roms_pico8")
        val cacheDir = tempFolder.newFolder("cache_pico8")
        val root = Wave2RecordingRootFs()
        val context = wave2Context("io.wip.pico8", romsRoot, cacheDir, thorOdinDevice(), root = root)

        val result = Pico8Configurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("pico8", result.configuratorId)
        assertEquals(listOf("io.wip.pico8"), root.forceStoppedPackages)
        assertEquals(listOf("io.wip.pico8" to "MANAGE_EXTERNAL_STORAGE"), root.allowedAppOps)

        val sentinel = root.fileText("/data/data/io.wip.pico8/files/dont-ask-for-storage")
        assertNotNull(sentinel)
        assertEquals("", sentinel)

        val pico8Path = File(romsRoot, "pico8").absolutePath
        assertTrue(File(pico8Path).isDirectory)

        val settings = root.fileText("/data/data/io.wip.pico8/files/settings.cfg")!!
        assertTrue(settings.contains("[settings]"))
        assertTrue(settings.contains("custom_root_path=\"$pico8Path\""))
        assertTrue(settings.contains("controls_mode=0"))
    }

    @Test
    fun omitsCustomRootPathWhenPreExistingCdataFound() {
        val romsRoot = tempFolder.newFolder("roms_pico8_existing")
        val cacheDir = tempFolder.newFolder("cache_pico8_existing")
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf("/sdcard/Documents/pico8/cdata"),
        )
        val context = wave2Context(
            "io.wip.pico8",
            romsRoot,
            cacheDir,
            genericSingleScreenDevice(),
            root = root,
        )

        val result = Pico8Configurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("", root.fileText("/data/data/io.wip.pico8/files/dont-ask-for-storage"))
        val settings = root.fileText("/data/data/io.wip.pico8/files/settings.cfg")!!
        assertTrue(settings.contains("[settings]"))
        assertFalse(settings.contains("custom_root_path="))
        assertTrue(settings.contains("controls_mode=0"))
    }
}
