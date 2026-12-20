package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.EdenConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EdenConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun configuresEdenDuoOnAynThorOdinStyleWithDualScreenPrefsAndCoLocatedSaves() {
        val configurator = EdenConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "dev.igawa6.edenduo"
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertEquals(listOf(pkg), root.forceStoppedPackages)
        assertEquals(listOf(pkg to "MANAGE_EXTERNAL_STORAGE"), root.allowedAppOps)

        val resolver = context.storage.resolver
        val switchFolder = resolver.resolveSystem(roms.absolutePath, PRIMARY_VOLUME_ID, SystemId.SWITCH)
        val nandFolder = resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "switch/saves/nand")
        val sdmcFolder = resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "switch/saves/sdmc")
        assertEquals(listOf(switchFolder.safTreeUri), saf.urisFor(pkg))

        val prefs = root.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")
        assertNotNull(prefs)
        assertTrue(prefs!!.contains("""<boolean name="FirstApplicationLaunch" value="false" />"""))
        assertTrue(prefs.contains("""<string name="game_path">${switchFolder.safTreeUri}</string>"""))

        val dualScreenPrefs = root.contentOf("/data/data/$pkg/shared_prefs/eden_duo_dual_screen.xml")
        assertNotNull(dualScreenPrefs)
        assertTrue(dualScreenPrefs!!.contains("""<int name="dual_screen_mode" value="0" />"""))
        assertTrue(dualScreenPrefs.contains("""<boolean name="swap_screens" value="false" />"""))

        val configIni = root.contentOf("/sdcard/Android/data/$pkg/files/config/config.ini")
        assertNotNull(configIni)
        assertTrue(configIni!!.contains("show_input_overlay = false"))
        assertTrue(configIni.contains("show_input_overlay\\default = false"))
        assertTrue(configIni.contains("nand_directory = ${nandFolder.posixPath}"))
        assertTrue(configIni.contains("sdmc_directory = ${sdmcFolder.posixPath}"))
        assertTrue(configIni.contains("""player_0_button_a = "engine:android,code:96""""))
        assertTrue(configIni.contains("""player_0_button_b = "engine:android,code:97""""))
        assertTrue(configIni.contains("""player_0_button_x = "engine:android,code:99""""))
        assertTrue(configIni.contains("""player_0_button_y = "engine:android,code:100""""))
        assertTrue(root.installedFiles.isEmpty())
    }

    @Test
    fun configuresEdenDualScreenDebugOnAynThorXboxStyleWithoutEdenDuoPrefs() {
        val configurator = EdenConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "dev.eden.eden_emulator.dualscreen.debug"
        val context = testPostConfigContext(pkg, aynThorXboxProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        assertNull(root.contentOf("/data/data/$pkg/shared_prefs/eden_duo_dual_screen.xml"))
        val configIni = root.contentOf("/sdcard/Android/data/$pkg/files/config/config.ini")
        assertNotNull(configIni)
        assertTrue(configIni!!.contains("""player_0_button_a = "engine:android,code:97""""))
        assertTrue(configIni.contains("""player_0_button_b = "engine:android,code:96""""))
        assertTrue(configIni.contains("""player_0_button_x = "engine:android,code:100""""))
        assertTrue(configIni.contains("""player_0_button_y = "engine:android,code:99""""))
    }

    @Test
    fun omitsEdenDuoDualScreenPrefsOnGenericSingleScreenHandheld() {
        val configurator = EdenConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "dev.igawa6.edenduo"
        val context = testPostConfigContext(pkg, genericSingleScreenProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)
        assertNull(root.contentOf("/data/data/$pkg/shared_prefs/eden_duo_dual_screen.xml"))
    }

    @Test
    fun installsSwitchProdAndTitleKeysWhenPresentAndSilentlySkipsWhenAbsent() {
        val configurator = EdenConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val biosDir = File(roms, "bios").apply { mkdirs() }
        val prodKeys = File(biosDir, "prod.keys").apply { writeText("prod_key=deadbeef") }
        val titleKeys = File(biosDir, "title.keys").apply { writeText("title_key=cafebabe") }
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "dev.eden.eden_emulator"
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertEquals(2, root.installedFiles.size)
        assertEquals(prodKeys.absolutePath, root.installedFiles[0].sourcePath)
        assertEquals("/sdcard/Android/data/$pkg/files/keys/prod.keys", root.installedFiles[0].destPath)
        assertEquals(titleKeys.absolutePath, root.installedFiles[1].sourcePath)
        assertEquals("/sdcard/Android/data/$pkg/files/keys/title.keys", root.installedFiles[1].destPath)
    }

    @Test
    fun omitsDataStorageRedirectionWhenPreExistingSavesDetected() {
        val configurator = EdenConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val pkg = "dev.eden.eden_emulator"
        val root = RecordingRootFs(existingSavePaths = setOf("/sdcard/Android/data/$pkg/files/nand/user/save"))
        val saf = RecordingSafGranter()
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val configIni = root.contentOf("/sdcard/Android/data/$pkg/files/config/config.ini")
        assertNotNull(configIni)
        assertFalse(configIni!!.contains("[Data Storage]"))
        assertFalse(configIni.contains("nand_directory"))
        assertFalse(configIni.contains("sdmc_directory"))
        assertTrue(configIni.contains("show_input_overlay = false"))
    }
}
