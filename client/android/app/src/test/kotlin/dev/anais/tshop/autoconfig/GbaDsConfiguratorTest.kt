package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.GbaDsConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GbaDsConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun configuresThorOdinDualScreenWithBiosAndColocatedSaves() {
        val romsRoot = tempFolder.newFolder("roms_gbads_odin")
        val cacheDir = tempFolder.newFolder("cache_gbads_odin")
        val biosDir = File(romsRoot, "bios").apply { mkdirs() }
        val gbaBios = File(biosDir, "gba_bios.bin").apply { writeBytes(ByteArray(16) { 0x42 }) }
        val root = Wave2RecordingRootFs()
        val context = wave2Context("io.github.kyannon.gbads", romsRoot, cacheDir, thorOdinDevice(), root = root)

        val result = GbaDsConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("gba-ds", result.configuratorId)
        assertEquals(listOf("io.github.kyannon.gbads"), root.forceStoppedPackages)
        assertEquals(listOf("io.github.kyannon.gbads" to "MANAGE_EXTERNAL_STORAGE"), root.allowedAppOps)

        val gbaPath = File(romsRoot, "gba").absolutePath
        val savesPath = File(romsRoot, "gba/saves").absolutePath

        val dataFolderCfg = root.fileText("/data/data/io.github.kyannon.gbads/files/data-folder.cfg")
        assertEquals("data_dir = $savesPath\ndata_dir_now = $savesPath\n", dataFolderCfg)

        val mainCfg = root.fileText("$savesPath/gba-ds.cfg")
        assertNotNull(mainCfg)
        assertTrue(mainCfg!!.contains("rom_dir = $gbaPath"))
        assertTrue(mainCfg.contains("save_dir = $gbaPath"))
        assertTrue(mainCfg.contains("state_dir = $savesPath/states"))
        assertTrue(mainCfg.contains("ab_swap = 0"))
        assertTrue(mainCfg.contains("layout = dual"))
        assertTrue(mainCfg.contains("gba_bios = 1"))

        val hotkeysCfg = root.fileText("$savesPath/states/hotkeys.cfg")!!
        assertTrue(hotkeysCfg.contains("hotkey = select"))
        assertTrue(hotkeysCfg.contains("menu_combo = none"))
        assertTrue(hotkeysCfg.contains("hotkey_shader = x"))
        assertTrue(hotkeysCfg.contains("hotkey_quick_menu = down"))
        assertTrue("hotkey_save_state = r" in hotkeysCfg.lines())
        assertTrue("hotkey_load_state = l" in hotkeysCfg.lines())
        assertTrue(hotkeysCfg.contains("hotkey_fast_forward_toggle = r2"))
        assertTrue(hotkeysCfg.contains("hotkey_rewind_toggle = l2"))
        assertTrue(hotkeysCfg.contains("hotkey_quit = start"))
        assertTrue(hotkeysCfg.contains("hotkey_swap_screens = y"))

        assertEquals(1, root.installedFiles.size)
        assertEquals(gbaBios.absolutePath, root.installedFiles.single().sourcePath)
        assertEquals("$savesPath/bios/gba_bios.bin", root.installedFiles.single().destPath)
    }

    @Test
    fun configuresThorXboxAndSingleScreenWithoutBios() {
        val romsRoot = tempFolder.newFolder("roms_gbads_xbox")
        val cacheDir = tempFolder.newFolder("cache_gbads_xbox")
        val rootXbox = Wave2RecordingRootFs()
        GbaDsConfigurator().applyConfig(
            wave2Context("io.github.kyannon.gbads", romsRoot, cacheDir, thorXboxDevice(), root = rootXbox),
        )
        val savesPath = File(romsRoot, "gba/saves").absolutePath
        val xboxCfg = rootXbox.fileText("$savesPath/gba-ds.cfg")!!
        assertTrue(xboxCfg.contains("ab_swap = 1"))
        assertTrue(xboxCfg.contains("layout = dual"))
        assertNull(rootXbox.fileText("$savesPath/states/gammaos-dualstack-noted"))
        assertFalse(xboxCfg.contains("gba_bios"))
        assertTrue(rootXbox.installedFiles.isEmpty())

        val rootSingle = Wave2RecordingRootFs()
        GbaDsConfigurator().applyConfig(
            wave2Context("io.github.kyannon.gbads", romsRoot, cacheDir, genericSingleScreenDevice(), root = rootSingle),
        )
        val singleCfg = rootSingle.fileText("$savesPath/gba-ds.cfg")!!
        assertTrue(singleCfg.contains("ab_swap = 1"))
        assertTrue(singleCfg.contains("layout = single"))
    }

    @Test
    fun singlePanelGammaOsSkipsDualStackNoticeAndKeepsExistingHotkeys() {
        val romsRoot = tempFolder.newFolder("roms_gbads_gamma")
        val cacheDir = tempFolder.newFolder("cache_gbads_gamma")
        val states = File(romsRoot, "gba/saves/states").absolutePath
        val root = Wave2RecordingRootFs(existingSavePaths = setOf("$states/hotkeys.cfg"))
        val device = genericSingleScreenDevice().copy(model = "GammaOS Next Full")

        GbaDsConfigurator().applyConfig(wave2Context("io.github.kyannon.gbads", romsRoot, cacheDir, device, root = root))

        assertNull(root.fileText("$states/hotkeys.cfg"))
        assertEquals("", root.fileText("$states/gammaos-dualstack-noted"))
    }

    @Test
    fun keepsDefaultDataDirWhenPreExistingSavesExist() {
        val romsRoot = tempFolder.newFolder("roms_gbads_existing")
        val cacheDir = tempFolder.newFolder("cache_gbads_existing")
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf("/storage/emulated/0/GBA DS/saves"),
        )
        val context = wave2Context("io.github.kyannon.gbads", romsRoot, cacheDir, thorOdinDevice(), root = root)

        val result = GbaDsConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertNull(root.fileText("/data/data/io.github.kyannon.gbads/files/data-folder.cfg"))
        val mainCfg = root.fileText("/storage/emulated/0/GBA DS/gba-ds.cfg")
        assertNotNull(mainCfg)
        assertTrue(mainCfg!!.contains("rom_dir = ${File(romsRoot, "gba").absolutePath}"))
        assertFalse(mainCfg.contains("save_dir ="))
        assertFalse(mainCfg.contains("state_dir ="))
        assertNotNull(root.fileText("/storage/emulated/0/GBA DS/states/hotkeys.cfg"))
    }
}
