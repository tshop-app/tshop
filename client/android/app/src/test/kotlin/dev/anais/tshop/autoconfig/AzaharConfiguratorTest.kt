package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.AzaharConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AzaharConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun matchesBothAzaharPackagesOnly() {
        val configurator = AzaharConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()

        assertTrue(
            configurator.postConfigCanApply(
                testPostConfigContext("org.azahar_emu.azahar", aynThorOdinProfile(), roms, cache, root, saf),
            ),
        )
        assertTrue(
            configurator.postConfigCanApply(
                testPostConfigContext("io.github.rfandango.azahar", aynThorOdinProfile(), roms, cache, root, saf),
            ),
        )
        assertFalse(
            configurator.postConfigCanApply(
                testPostConfigContext("org.citra.emu", aynThorOdinProfile(), roms, cache, root, saf),
            ),
        )
    }

    @Test
    fun configuresAynThorOdinStyleWithDualScreenCoLocatedSavesAndEmuDeckHotkeys() {
        val configurator = AzaharConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "org.azahar_emu.azahar"
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)

        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertEquals(listOf(pkg), root.forceStoppedPackages)
        assertEquals(listOf(pkg to "MANAGE_EXTERNAL_STORAGE"), root.allowedAppOps)

        val resolver = context.storage.resolver
        val expectedN3ds = resolver.resolveSystem(roms.absolutePath, PRIMARY_VOLUME_ID, SystemId.N3DS)
        val expectedSaves = resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "n3ds/saves")
        assertTrue(File(expectedN3ds.posixPath).isDirectory)
        assertTrue(File(expectedSaves.posixPath).isDirectory)
        assertEquals(listOf(expectedN3ds.safTreeUri, expectedSaves.safTreeUri), saf.urisFor(pkg))

        val prefs = root.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")
        assertNotNull(prefs)
        assertTrue(prefs!!.contains("""<boolean name="FirstApplicationLaunch" value="false" />"""))
        assertTrue(prefs.contains("""<boolean name="InputMapping_Migrated" value="true" />"""))
        assertTrue(prefs.contains("""<string name="CITRA_DIRECTORY">${expectedSaves.safTreeUri}</string>"""))
        assertTrue(prefs.contains("""<string name="game_path">${expectedN3ds.safTreeUri}</string>"""))
        assertTrue(prefs.contains("""<boolean name="EmulationMenuSettings_ShowOverlay" value="false" />"""))

        val configIni = root.contentOf("${expectedSaves.posixPath}/config/config.ini")
        assertNotNull(configIni)
        assertTrue(configIni!!.contains("[Layout]"))
        assertTrue(configIni.contains("layout_option = 1"))
        assertTrue(configIni.contains("secondary_display_layout = 2"))
        assertTrue(configIni.contains("enable_secondary_display = true"))
        assertTrue(configIni.contains("button_a = engine:gamepad,code:96"))
        assertTrue(configIni.contains("button_b = engine:gamepad,code:97"))
        assertTrue(configIni.contains("button_x = engine:gamepad,code:99"))
        assertTrue(configIni.contains("button_y = engine:gamepad,code:100"))
        assertTrue(configIni.contains("circlepad_left = engine:gamepad,axis:0,threshold:0.5,direction:-1"))
        assertTrue(configIni.contains("cstick_right = engine:gamepad,axis:11,threshold:0.5,direction:1"))
        assertTrue(configIni.contains("hotkey_enable = engine:gamepad,code:109"))
        assertTrue(configIni.contains("hotkey_quicksave = engine:gamepad,code:103"))
        assertTrue(configIni.contains("hotkey_quickload = engine:gamepad,code:102"))
        assertTrue(configIni.contains("hotkey_turbo_toggle = engine:gamepad,code:105"))
        assertTrue(configIni.contains("hotkey_pause_resume = engine:gamepad,code:97"))
        assertTrue(configIni.contains("hotkey_close = engine:gamepad,code:108"))
        assertTrue(configIni.contains("hotkey_swap = engine:gamepad,code:100"))
        assertTrue(configIni.contains("hotkey_cycle_layout = engine:gamepad,code:99"))
    }

    @Test
    fun configuresAynThorXboxStyleWithSwappedFaceButtonsAndPhysicalHotkeys() {
        val configurator = AzaharConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "io.github.rfandango.azahar"
        val context = testPostConfigContext(pkg, aynThorXboxProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val expectedSaves = context.storage.resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "n3ds/saves")
        val configIni = root.contentOf("${expectedSaves.posixPath}/config/config.ini")
        assertNotNull(configIni)
        assertTrue(configIni!!.contains("layout_option = 1"))
        assertTrue(configIni.contains("secondary_display_layout = 2"))
        assertTrue(configIni.contains("enable_secondary_display = true"))
        assertTrue(configIni.contains("button_a = engine:gamepad,code:97"))
        assertTrue(configIni.contains("button_b = engine:gamepad,code:96"))
        assertTrue(configIni.contains("button_x = engine:gamepad,code:100"))
        assertTrue(configIni.contains("button_y = engine:gamepad,code:99"))
        assertTrue(configIni.contains("hotkey_pause_resume = engine:gamepad,code:96"))
        assertTrue(configIni.contains("hotkey_swap = engine:gamepad,code:99"))
        assertTrue(configIni.contains("hotkey_cycle_layout = engine:gamepad,code:100"))
    }

    @Test
    fun omitsDualScreenLayoutOnGenericSingleScreenHandheld() {
        val configurator = AzaharConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "org.azahar_emu.azahar"
        val context = testPostConfigContext(pkg, genericSingleScreenProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val expectedSaves = context.storage.resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "n3ds/saves")
        val configIni = root.contentOf("${expectedSaves.posixPath}/config/config.ini")
        assertNotNull(configIni)
        assertFalse(configIni!!.contains("[Layout]"))
        assertFalse(configIni.contains("enable_secondary_display"))
        assertTrue(configIni.contains("[Controls]"))
    }

    @Test
    fun configuresAzaharRfUserDirectoryDespiteCitraAndOtherAzaharSaves() {
        val pkg = "io.github.rfandango.azahar"
        val roms = tempFolder.newFolder("ROMs")
        val root = RecordingRootFs(
            existingSavePaths = setOf(
                "/storage/emulated/0/citra-emu/sdmc",
                "/sdcard/Android/data/org.azahar_emu.azahar/files/sdmc",
            ),
        )
        val saf = RecordingSafGranter()
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, tempFolder.newFolder("cache"), root, saf)

        assertTrue(AzaharConfigurator().applyConfig(context).applied)

        val saves = context.storage.resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "n3ds/saves")
        assertTrue(saves.safTreeUri in saf.urisFor(pkg))
        val prefs = root.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")!!
        assertTrue(prefs.contains("""<string name="CITRA_DIRECTORY">${saves.safTreeUri}</string>"""))
        assertNotNull(root.contentOf("${saves.posixPath}/config/config.ini"))
    }

    @Test
    fun skipsCitraDirectoryRedirectionWhenPreExistingSavesDetected() {
        val configurator = AzaharConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val pkg = "org.azahar_emu.azahar"
        val root = RecordingRootFs(existingSavePaths = setOf("/sdcard/Android/data/$pkg/files/sdmc"))
        val saf = RecordingSafGranter()
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val expectedN3ds = context.storage.resolver.resolveSystem(roms.absolutePath, PRIMARY_VOLUME_ID, SystemId.N3DS)
        assertEquals(listOf(expectedN3ds.safTreeUri), saf.urisFor(pkg))

        val prefs = root.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")
        assertNotNull(prefs)
        assertFalse(prefs!!.contains("CITRA_DIRECTORY"))
        assertTrue(prefs.contains("""<string name="game_path">${expectedN3ds.safTreeUri}</string>"""))

        val fallbackConfigIni = root.contentOf("/sdcard/Android/data/$pkg/files/config/config.ini")
        assertNotNull(fallbackConfigIni)
        assertTrue(fallbackConfigIni!!.contains("hotkey_enable = engine:gamepad,code:109"))
    }
}
