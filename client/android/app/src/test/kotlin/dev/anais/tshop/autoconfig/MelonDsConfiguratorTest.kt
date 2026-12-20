package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.MelonDsConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MelonDsConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun configuresStockMelonDsOnAynThorOdinStyleWithoutChordsOrBios() {
        val configurator = MelonDsConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "me.magnum.melonds"
        val context = testPostConfigContext(
            packageName = pkg,
            device = aynThorOdinProfile(),
            romsRoot = roms,
            cacheDir = cache,
            root = root,
            saf = saf,
            versionCode = 40L,
        )

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertEquals(listOf(pkg), root.forceStoppedPackages)

        val ndsFolder = context.storage.resolver.resolveSystem(roms.absolutePath, PRIMARY_VOLUME_ID, SystemId.NDS)
        assertEquals(listOf(ndsFolder.safTreeUri), saf.urisFor(pkg))

        val prefs = root.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")
        assertNotNull(prefs)
        assertTrue(prefs!!.contains("""<long name="last_version" value="40" />"""))
        assertTrue(prefs.contains("""<set name="rom_search_dirs">"""))
        assertTrue(prefs.contains("""<string>${ndsFolder.safTreeUri}</string>"""))
        assertTrue(prefs.contains("""<string name="soft_input_behaviour">hide_system_buttons_when_controller_connected</string>"""))
        assertTrue(prefs.contains("""<boolean name="use_rom_dir" value="true" />"""))
        assertTrue(prefs.contains("""<string name="save_state_location">save_dir</string>"""))
        assertTrue(prefs.contains("""<boolean name="use_custom_bios" value="false" />"""))
        assertFalse(prefs.contains("bios_dir"))
        assertFalse(prefs.contains("external_display_mode"))

        val controllerJson = root.contentOf("/data/data/$pkg/files/controller_config.json")
        assertNotNull(controllerJson)
        assertTrue(controllerJson!!.contains(""""altAssignment": {"type": "None"}"""))
        assertFalse(controllerJson.contains("slot2AnalogMapping"))
        assertFalse(controllerJson.contains("QUICK_SAVE"))
        assertFalse(controllerJson.contains("EXIT_GAME"))
        assertTrue(controllerJson.contains(""""input": "A""""))
        assertTrue(controllerJson.contains(""""keyCode": 96"""))
        assertTrue(controllerJson.contains(""""input": "B""""))
        assertTrue(controllerJson.contains(""""keyCode": 97"""))
        assertTrue(controllerJson.contains(""""type": "axis", "deviceId": null, "axisCode": 1, "direction": "NEGATIVE""""))
    }

    @Test
    fun configuresWatermelonDsOnAynThorXboxStyleWithDualScreenAndNativeChords() {
        val configurator = MelonDsConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "me.magnum.melondualds"
        val context = testPostConfigContext(
            packageName = pkg,
            device = aynThorXboxProfile(),
            romsRoot = roms,
            cacheDir = cache,
            root = root,
            saf = saf,
            versionCode = 52L,
        )

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val prefs = root.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")
        assertNotNull(prefs)
        assertTrue(prefs!!.contains("""<long name="last_version" value="52" />"""))
        assertTrue(prefs.contains("""<string name="external_display_mode">melon_dual_ds</string>"""))

        val controllerJson = root.contentOf("/data/data/$pkg/files/controller_config.json")
        assertNotNull(controllerJson)
        assertTrue(controllerJson!!.contains(""""altAssignment": {"type": "none"}"""))
        assertFalse(controllerJson.contains(""""type": "None""""))
        assertTrue(controllerJson.contains(""""slot2AnalogMapping": null"""))
        assertTrue(controllerJson.contains(""""input": "A",""" + "\n      \"assignment\": {\"type\": \"key\", \"deviceId\": null, \"keyCode\": 97}"))
        assertTrue(controllerJson.contains(""""input": "B",""" + "\n      \"assignment\": {\"type\": \"key\", \"deviceId\": null, \"keyCode\": 96}"))
        assertTrue(controllerJson.contains(""""input": "QUICK_SAVE",""" + "\n      \"assignment\": {\"type\": \"chord\", \"deviceId\": null, \"keyCode\": 103, \"modifierKeyCode\": 109}"))
        assertTrue(controllerJson.contains(""""input": "QUICK_LOAD",""" + "\n      \"assignment\": {\"type\": \"chord\", \"deviceId\": null, \"keyCode\": 102, \"modifierKeyCode\": 109}"))
        assertTrue(controllerJson.contains(""""input": "FAST_FORWARD",""" + "\n      \"assignment\": {\"type\": \"chord\", \"deviceId\": null, \"keyCode\": 105, \"modifierKeyCode\": 109}"))
        assertTrue(controllerJson.contains(""""input": "PAUSE",""" + "\n      \"assignment\": {\"type\": \"chord\", \"deviceId\": null, \"keyCode\": 96, \"modifierKeyCode\": 109}"))
        assertTrue(controllerJson.contains(""""input": "EXIT_GAME",""" + "\n      \"assignment\": {\"type\": \"chord\", \"deviceId\": null, \"keyCode\": 108, \"modifierKeyCode\": 109}"))
        assertTrue(controllerJson.contains(""""input": "SCREENSHOT",""" + "\n      \"assignment\": {\"type\": \"chord\", \"deviceId\": null, \"keyCode\": 97, \"modifierKeyCode\": 109}"))
        assertTrue(controllerJson.contains(""""input": "SWAP_SCREENS",""" + "\n      \"assignment\": {\"type\": \"chord\", \"deviceId\": null, \"keyCode\": 100, \"modifierKeyCode\": 109}"))
        assertTrue(controllerJson.contains(""""input": "CYCLE_LAYOUT",""" + "\n      \"assignment\": {\"type\": \"chord\", \"deviceId\": null, \"keyCode\": 99, \"modifierKeyCode\": 109}"))
        assertTrue(controllerJson.contains(""""input": "HINGE",""" + "\n      \"assignment\": {\"type\": \"chord\", \"deviceId\": null, \"keyCode\": 19, \"modifierKeyCode\": 108}"))
    }

    @Test
    fun omitsExternalDisplayModeOnGenericSingleScreenHandheld() {
        val configurator = MelonDsConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "me.magnum.melondualds"
        val context = testPostConfigContext(pkg, genericSingleScreenProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val prefs = root.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")
        assertNotNull(prefs)
        assertFalse(prefs!!.contains("external_display_mode"))
    }

    @Test
    fun wiresCustomBiosAndGrantsSafUriOnlyWhenCompleteNdsBiosSetPresent() {
        val configurator = MelonDsConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val biosDir = File(roms, "bios").apply { mkdirs() }
        File(biosDir, "bios7.bin").writeBytes(byteArrayOf(1))
        File(biosDir, "bios9.bin").writeBytes(byteArrayOf(2))
        val cache = tempFolder.newFolder("cache")
        val pkg = "me.magnum.melonds"

        // Incomplete set (missing firmware.bin) -> FreeBIOS.
        val rootPartial = RecordingRootFs()
        val safPartial = RecordingSafGranter()
        val partialCtx = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, rootPartial, safPartial)
        configurator.applyConfig(partialCtx)
        val partialPrefs = rootPartial.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")!!
        assertTrue(partialPrefs.contains("""<boolean name="use_custom_bios" value="false" />"""))
        assertFalse(partialPrefs.contains("bios_dir"))
        assertEquals(1, safPartial.urisFor(pkg).size)

        // Complete set -> custom BIOS enabled + BIOS SAF tree URI granted.
        File(biosDir, "firmware.bin").writeBytes(byteArrayOf(3))
        val rootFull = RecordingRootFs()
        val safFull = RecordingSafGranter()
        val fullCtx = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, rootFull, safFull)
        configurator.applyConfig(fullCtx)

        val expectedBiosRel = fullCtx.storage.resolver.relativePathFromRomsRoot(biosDir.absolutePath, PRIMARY_VOLUME_ID)
        val expectedBiosUri = fullCtx.storage.resolver.buildSafTreeUri(PRIMARY_VOLUME_ID, expectedBiosRel)
        val fullPrefs = rootFull.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")!!
        assertTrue(fullPrefs.contains("""<boolean name="use_custom_bios" value="true" />"""))
        assertTrue(fullPrefs.contains("""<set name="bios_dir">"""))
        assertTrue(fullPrefs.contains("""<string>$expectedBiosUri</string>"""))
        assertTrue(expectedBiosUri in safFull.urisFor(pkg))
    }

    @Test
    fun skipsSaveLocationKeysWhenPreExistingSavesDetected() {
        val configurator = MelonDsConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val pkg = "me.magnum.melonds"
        val root = RecordingRootFs(existingSavePaths = setOf("/sdcard/Android/data/$pkg/files/saves"))
        val saf = RecordingSafGranter()
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val prefs = root.contentOf("/data/data/$pkg/shared_prefs/${pkg}_preferences.xml")
        assertNotNull(prefs)
        assertFalse(prefs!!.contains("use_rom_dir"))
        assertFalse(prefs.contains("save_state_location"))
        assertTrue(prefs.contains("""<long name="last_version" value="100" />"""))
    }
}
