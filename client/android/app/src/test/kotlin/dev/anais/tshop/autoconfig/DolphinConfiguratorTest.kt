package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.DolphinConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DolphinConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun matchesDolphinOnlyAndRejectsWiiDs() {
        val configurator = DolphinConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()

        assertTrue(
            configurator.postConfigCanApply(
                testPostConfigContext("org.dolphinemu.dolphinemu", aynThorOdinProfile(), roms, cache, root, saf),
            ),
        )
        assertFalse(
            configurator.postConfigCanApply(
                testPostConfigContext("io.github.maddex712.wiids", aynThorOdinProfile(), roms, cache, root, saf),
            ),
        )
    }

    @Test
    fun configuresAynThorOdinStyleWithDynamicDeviceDualTriggersAndEmuDeckHotkeys() {
        val configurator = DolphinConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "org.dolphinemu.dolphinemu"
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertEquals(listOf(pkg), root.forceStoppedPackages)
        assertEquals(listOf(pkg to "MANAGE_EXTERNAL_STORAGE"), root.allowedAppOps)

        val resolver = context.storage.resolver
        val gcFolder = resolver.resolveSystem(roms.absolutePath, PRIMARY_VOLUME_ID, SystemId.GC)
        val wiiFolder = resolver.resolveSystem(roms.absolutePath, PRIMARY_VOLUME_ID, SystemId.WII)
        val gcSaves = resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "gc/saves")
        val wiiSaves = resolver.resolveSubfolder(roms.absolutePath, PRIMARY_VOLUME_ID, "wii/saves")
        assertEquals(listOf(gcFolder.safTreeUri, wiiFolder.safTreeUri), saf.urisFor(pkg))

        val dolphinIni = root.contentOf("/sdcard/Android/data/$pkg/files/Config/Dolphin.ini")
        assertNotNull(dolphinIni)
        assertTrue(dolphinIni!!.contains("Enabled = False"))
        assertTrue(dolphinIni.contains("PermissionAsked = True"))
        assertTrue(dolphinIni.contains("ISOPath0 = ${gcFolder.safTreeUri}"))
        assertTrue(dolphinIni.contains("ISOPath1 = ${wiiFolder.safTreeUri}"))
        assertTrue(dolphinIni.contains("ISOPaths = 2"))
        assertTrue(dolphinIni.contains("RecursiveISOPaths = True"))
        assertTrue(dolphinIni.contains("ShowInputOverlay = False"))
        assertTrue(dolphinIni.contains("SlotA = 8"))
        assertFalse(dolphinIni.contains("GCIFolderAPathOverride"))
        val core = dolphinIni.substringAfter("[Core]").substringBefore("\n[")
        val general = dolphinIni.substringAfter("[General]").substringBefore("\n[")
        assertTrue(core.contains("GCIFolderAPath = ${gcSaves.posixPath}"))
        assertTrue(general.contains("NANDRootPath = ${wiiSaves.posixPath}"))

        val gcPadIni = root.contentOf("/sdcard/Android/data/$pkg/files/Config/GCPadNew.ini")
        assertNotNull(gcPadIni)
        assertTrue(gcPadIni!!.contains("Device = Android/1/Odin Controller"))
        assertTrue(gcPadIni.contains("Buttons/A = `Button 97`"))
        assertTrue(gcPadIni.contains("Buttons/B = `Button 96`"))
        assertTrue(gcPadIni.contains("Buttons/X = `Button 100`"))
        assertTrue(gcPadIni.contains("Buttons/Y = `Button 99`"))
        assertTrue(gcPadIni.contains("Buttons/Z = `Button 103`"))
        assertTrue(gcPadIni.contains("Buttons/Start = `Button 108`"))
        assertTrue(gcPadIni.contains("Triggers/L = `Axis 17+`|`Axis 23+`"))
        assertTrue(gcPadIni.contains("Triggers/R = `Axis 18+`|`Axis 22+`"))
        assertTrue(gcPadIni.contains("D-Pad/Up = `Axis 16-`"))

        val hotkeysIni = root.contentOf("/sdcard/Android/data/$pkg/files/Config/Hotkeys.ini")
        assertNotNull(hotkeysIni)
        assertTrue(hotkeysIni!!.contains("Device = Android/1/Odin Controller"))
        assertTrue(hotkeysIni.contains("General/Toggle Pause = `Button 109` & `Button 97`"))
        assertTrue(hotkeysIni.contains("General/Exit = `Button 109` & `Button 108`"))
        assertTrue(hotkeysIni.contains("Save State/Save to Selected Slot = `Button 109` & `Button 103`"))
        assertTrue(hotkeysIni.contains("Load State/Load from Selected Slot = `Button 109` & `Button 102`"))
        assertTrue(hotkeysIni.contains("Other State Hotkeys/Increase Selected State Slot = `Button 108` & `Button 103`"))
        assertTrue(hotkeysIni.contains("Other State Hotkeys/Decrease Selected State Slot = `Button 108` & `Button 102`"))
        assertTrue(hotkeysIni.contains("Emulation Speed/Disable Emulation Speed Limit = `Button 108` & (`Axis 18+`|`Axis 22+`)"))
        assertTrue(hotkeysIni.contains("Emulation Speed/Increase Emulation Speed = `Button 109` & (`Axis 18+`|`Axis 22+`)"))
        assertTrue(hotkeysIni.contains("Emulation Speed/Decrease Emulation Speed = `Button 109` & (`Axis 17+`|`Axis 23+`)"))
        assertTrue(hotkeysIni.contains("Internal Resolution/Increase IR = `Button 108` & `Axis 16-`"))
        assertTrue(hotkeysIni.contains("Internal Resolution/Decrease IR = `Button 108` & `Axis 16+`"))
        assertTrue(hotkeysIni.contains("Graphics Toggles/Toggle Aspect Ratio = `Button 108` & `Axis 15+`"))
    }

    @Test
    fun configuresAynThorXboxStyleWithXboxDeviceNameAndFaceButtons() {
        val configurator = DolphinConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "org.dolphinemu.dolphinemu"
        val context = testPostConfigContext(pkg, aynThorXboxProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val gcPadIni = root.contentOf("/sdcard/Android/data/$pkg/files/Config/GCPadNew.ini")
        assertNotNull(gcPadIni)
        assertTrue(gcPadIni!!.contains("Device = Android/1/Xbox Wireless Controller"))
        assertTrue(gcPadIni.contains("Buttons/A = `Button 96`"))
        assertTrue(gcPadIni.contains("Buttons/B = `Button 97`"))
        assertTrue(gcPadIni.contains("Buttons/X = `Button 99`"))
        assertTrue(gcPadIni.contains("Buttons/Y = `Button 100`"))

        val hotkeysIni = root.contentOf("/sdcard/Android/data/$pkg/files/Config/Hotkeys.ini")
        assertNotNull(hotkeysIni)
        assertTrue(hotkeysIni!!.contains("Device = Android/1/Xbox Wireless Controller"))
        assertTrue(hotkeysIni.contains("General/Toggle Pause = `Button 109` & `Button 96`"))
    }

    @Test
    fun usesGenericGamepadFallbackOnSingleScreenHandheldWithoutActiveGamepad() {
        val configurator = DolphinConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val root = RecordingRootFs()
        val saf = RecordingSafGranter()
        val pkg = "org.dolphinemu.dolphinemu"
        val context = testPostConfigContext(pkg, genericSingleScreenProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val gcPadIni = root.contentOf("/sdcard/Android/data/$pkg/files/Config/GCPadNew.ini")
        assertNotNull(gcPadIni)
        assertTrue(gcPadIni!!.contains("Device = Android/0/Gamepad"))
    }

    @Test
    fun omitsSaveRedirectionWhenPreExistingSavesDetected() {
        val configurator = DolphinConfigurator()
        val roms = tempFolder.newFolder("ROMs")
        val cache = tempFolder.newFolder("cache")
        val pkg = "org.dolphinemu.dolphinemu"
        val root = RecordingRootFs(existingSavePaths = setOf("/storage/emulated/0/dolphin-emu/Wii/title"))
        val saf = RecordingSafGranter()
        val context = testPostConfigContext(pkg, aynThorOdinProfile(), roms, cache, root, saf)

        val result = configurator.applyConfig(context)
        assertTrue(result.applied)

        val dolphinIni = root.contentOf("/sdcard/Android/data/$pkg/files/Config/Dolphin.ini")
        assertNotNull(dolphinIni)
        assertFalse(dolphinIni!!.contains("[Core]"))
        assertFalse(dolphinIni.contains("GCIFolderAPathOverride"))
        assertFalse(dolphinIni.contains("GCIFolderAPath"))
        assertFalse(dolphinIni.contains("NANDRootPath"))
        assertTrue(dolphinIni.contains("ShowInputOverlay = False"))
    }
}
