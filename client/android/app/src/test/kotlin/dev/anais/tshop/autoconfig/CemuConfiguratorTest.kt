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

        val mirror = "/data/data/$pkg/no_backup/cemu-saf-mirror"
        val settings = root.contentOf("$mirror/settings.xml")!!
        val tree = wiiuFolder.safTreeUri
        assertTrue(settings.contains("<Entry>$tree/document/${tree.substringAfter("/tree/")}</Entry>"))
        assertNull(root.contentOf("${savesFolder.posixPath}/settings.xml"))
        assertNull(root.contentOf("${savesFolder.posixPath}/controllerProfiles/controller0.xml"))

        val controller = root.contentOf("$mirror/controllerProfiles/controller0.xml")!!
        assertTrue(controller.contains("<api>Android</api>"))
        assertTrue(controller.contains("<uuid>215005827afddf4e97a68b3679bcdfdf7635af91</uuid>"))
        assertTrue(controller.contains("<display_name>Odin Controller</display_name>"))
        assertTrue(controller.contains("<mapping>1</mapping>\n                <button>96</button>"))
        assertTrue(controller.contains("<mapping>2</mapping>\n                <button>97</button>"))
        assertTrue(controller.contains("<mapping>3</mapping>\n                <button>99</button>"))
        assertTrue(controller.contains("<mapping>4</mapping>\n                <button>100</button>"))
        assertTrue(controller.contains("<mapping>21</mapping>\n                <button>47</button>"))
        assertTrue(controller.contains("<mapping>22</mapping>\n                <button>41</button>"))
        assertTrue(root.installedFiles.isEmpty())
    }

    @Test
    fun configuresWatermelonUOnAynThorXboxStyleWithoutCemuPlusFields() {
        val configurator = CemuConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "info.cemu.cemu.watermelonu"
        val thor = aynThorXboxProfile()
        val device = thor.copy(activeGamepad = thor.activeGamepad!!.copy(hasHatAxes = true))
        val context = testPostConfigContext(pkg, device, roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val appSettings = root.contentOf("/data/data/$pkg/files/datastore/appSettings.json")!!
        assertTrue(appSettings.contains(""""isPadOnExternalDisplay": true"""))
        assertTrue(appSettings.contains(""""isPadVisible": true"""))
        assertFalse(appSettings.contains("isSecondScreenDefaultApplied"))
        assertFalse(appSettings.contains("isSetupWizardCompleted"))

        val controller = root.contentOf("/data/data/$pkg/no_backup/cemu-saf-mirror/controllerProfiles/controller0.xml")!!
        assertTrue(controller.contains("<mapping>7</mapping>\n                <button>42</button>"))
        assertTrue(controller.contains("<mapping>8</mapping>\n                <button>43</button>"))
        assertTrue(controller.contains("<mapping>11</mapping>\n                <button>34</button>"))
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

        val controller = root.contentOf("/data/data/$pkg/no_backup/cemu-saf-mirror/controllerProfiles/controller0.xml")!!
        assertTrue(controller.contains("<uuid></uuid>"))
        assertTrue(controller.contains("<display_name>Gamepad</display_name>"))
    }

    @Test
    fun installsWiiUKeysIntoActiveMirrorWhenPresent() {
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

        val installed = root.installedFiles.single()
        assertEquals(keysFile.absolutePath, installed.sourcePath)
        assertEquals("/data/data/$pkg/no_backup/cemu-saf-mirror/keys.txt", installed.destPath)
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
