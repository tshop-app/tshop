package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.CemuConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CemuConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun configuresCemuPlusOnAynThorOdinStyleWithDualScreenCustomRootAndHotkeys() {
        val configurator = CemuConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "info.cemu.cemuplus"
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertEquals(listOf(pkg), root.forceStoppedPackages)

        val resolver = context.storage.resolver
        val wiiuFolder = resolver.resolveSystem(roms.absolutePath, PRIMARY_VOLUME_ID, SystemId.WIIU)
        val savesFolder = resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "wiiu/saves")
        assertEquals(listOf(wiiuFolder.safTreeUri, savesFolder.safTreeUri), saf.urisFor(pkg))

        val appSettings = root.contentOf("/data/data/$pkg/files/datastore/appSettings.json")
        assertNotNull(appSettings)
        assertTrue(appSettings!!.contains(""""customRootUri": "${savesFolder.safTreeUri}""""))
        assertTrue(appSettings.contains(""""isOverlayEnabled": false"""))
        assertTrue(appSettings.contains(""""isPadOnExternalDisplay": true"""))
        assertTrue(appSettings.contains(""""isPadVisible": true"""))
        assertTrue(appSettings.contains(""""isSecondScreenDefaultApplied": true"""))
        assertTrue(appSettings.contains(""""isSetupWizardCompleted": true"""))
        assertTrue(appSettings.contains(""""TOGGLE_MENU": {""" + "\n      \"keys\": [109, 20]"))
        assertTrue(appSettings.contains(""""QUIT": {""" + "\n      \"keys\": [109, 108]"))

        val extSettings = root.contentOf("/sdcard/Android/data/$pkg/files/settings.xml")
        val safSettings = root.contentOf("${savesFolder.posixPath}/settings.xml")
        assertNotNull(extSettings)
        assertEquals(extSettings, safSettings)
        assertTrue(extSettings!!.contains("<Entry>${wiiuFolder.posixPath}</Entry>"))

        val extController = root.contentOf("/sdcard/Android/data/$pkg/files/controllerProfiles/controller0.xml")
        val safController = root.contentOf("${savesFolder.posixPath}/controllerProfiles/controller0.xml")
        assertNotNull(extController)
        assertEquals(extController, safController)
        assertTrue(extController!!.contains("<api>Android</api>"))
        assertTrue(extController.contains("<uuid>215005827afddf4e97a68b3679bcdfdf7635af91</uuid>"))
        assertTrue(extController.contains("<display_name>Odin Controller</display_name>"))
        assertTrue(extController.contains("<mapping>1</mapping>\n                <button>96</button>"))
        assertTrue(extController.contains("<mapping>2</mapping>\n                <button>97</button>"))
        assertTrue(extController.contains("<mapping>3</mapping>\n                <button>99</button>"))
        assertTrue(extController.contains("<mapping>4</mapping>\n                <button>100</button>"))
        assertTrue(extController.contains("<mapping>24</mapping>"))
        assertTrue(root.installedFiles.isEmpty())
    }

    @Test
    fun configuresStandardCemuOnAynThorXboxStyleWithoutCemuPlusFields() {
        val configurator = CemuConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "info.cemu.cemu"
        val context = testPostConfigContext(pkg, aynThorXboxProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val appSettings = root.contentOf("/data/data/$pkg/files/datastore/appSettings.json")!!
        assertTrue(appSettings.contains(""""isPadOnExternalDisplay": true"""))
        assertTrue(appSettings.contains(""""isPadVisible": true"""))
        assertFalse(appSettings.contains("isSecondScreenDefaultApplied"))
        assertFalse(appSettings.contains("isSetupWizardCompleted"))

        val controller = root.contentOf("/sdcard/Android/data/$pkg/files/controllerProfiles/controller0.xml")!!
        assertTrue(controller.contains("<display_name>Xbox Wireless Controller</display_name>"))
        assertTrue(controller.contains("<mapping>1</mapping>\n                <button>97</button>"))
        assertTrue(controller.contains("<mapping>2</mapping>\n                <button>96</button>"))
        assertTrue(controller.contains("<mapping>3</mapping>\n                <button>100</button>"))
        assertTrue(controller.contains("<mapping>4</mapping>\n                <button>99</button>"))
    }

    @Test
    fun configuresGenericSingleScreenHandheldWithExternalPadDisabled() {
        val configurator = CemuConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "info.cemu.cemu"
        val context = testPostConfigContext(pkg, genericSingleScreenProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val appSettings = root.contentOf("/data/data/$pkg/files/datastore/appSettings.json")!!
        assertTrue(appSettings.contains(""""isPadOnExternalDisplay": false"""))
        assertTrue(appSettings.contains(""""isPadVisible": false"""))

        val controller = root.contentOf("/sdcard/Android/data/$pkg/files/controllerProfiles/controller0.xml")!!
        assertTrue(controller.contains("<uuid></uuid>"))
        assertTrue(controller.contains("<display_name>Gamepad</display_name>"))
    }

    @Test
    fun installsWiiUKeysIntoBothExternalAndCustomRootWhenPresent() {
        val configurator = CemuConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val biosDir = File(roms, "bios").apply { mkdirs() }
        val keysFile = File(biosDir, "keys.txt").apply { writeText("# Wii U common key") }
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "info.cemu.cemu"
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val savesFolder = context.storage.resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "wiiu/saves")
        assertEquals(2, root.installedFiles.size)
        assertEquals(keysFile.absolutePath, root.installedFiles[0].sourcePath)
        assertEquals("/sdcard/Android/data/$pkg/files/keys.txt", root.installedFiles[0].destPath)
        assertEquals(keysFile.absolutePath, root.installedFiles[1].sourcePath)
        assertEquals("${savesFolder.posixPath}/keys.txt", root.installedFiles[1].destPath)
    }

    @Test
    fun leavesCustomRootNullWhenPreExistingSavesDetected() {
        val configurator = CemuConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val pkg = "info.cemu.cemu"
        val root = RecordingRootFs(
            existingSavePaths = setOf("/data/data/$pkg/no_backup/cemu-saf-mirror/mlc01/usr/save"),
        )
        val saf = RecordingSafGranter()
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val wiiuFolder = context.storage.resolver.resolveSystem(roms.absolutePath, PRIMARY_VOLUME_ID, SystemId.WIIU)
        val savesFolder = context.storage.resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "wiiu/saves")
        assertEquals(listOf(wiiuFolder.safTreeUri), saf.urisFor(pkg))

        val appSettings = root.contentOf("/data/data/$pkg/files/datastore/appSettings.json")!!
        assertTrue(appSettings.contains(""""customRootUri": null"""))
        assertNull(root.contentOf("${savesFolder.posixPath}/settings.xml"))
        assertNotNull(root.contentOf("/sdcard/Android/data/$pkg/files/settings.xml"))
    }
}
