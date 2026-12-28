package dev.anais.tshop.autoconfig

import dev.anais.tshop.CAPABILITY_AYN_THOR
import dev.anais.tshop.CAPABILITY_DUAL_SCREEN
import dev.anais.tshop.ControllerLayoutSnapshot
import dev.anais.tshop.GLYPH_MODE_DIRECT
import dev.anais.tshop.GLYPH_MODE_SWAPPED
import dev.anais.tshop.MOORECHIP_ODIN_PRODUCT_ID
import dev.anais.tshop.MOORECHIP_VENDOR_ID
import dev.anais.tshop.MOORECHIP_XBOX_PRODUCT_ID
import dev.anais.tshop.SOURCE_DEFAULT
import dev.anais.tshop.SOURCE_MOORECHIP_NINTENDO
import dev.anais.tshop.SOURCE_MOORECHIP_XBOX
import dev.anais.tshop.autoconfig.emulators.FlycastConfigurator
import dev.anais.tshop.autoconfig.emulators.sanitizeDeviceName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private const val FLYCAST_PKG = "com.flycast.emulator.dualscreen"
private const val FLYCAST_PREFS_PATH =
    "/data/data/$FLYCAST_PKG/shared_prefs/${FLYCAST_PKG}_preferences.xml"

class FlycastConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun matchesOnlyFlycastDualScreenPackage() {
        val configurator = FlycastConfigurator()
        val romsRoot = tempFolder.newFolder("roms_match")
        val cacheDir = tempFolder.newFolder("cache_match")

        assertEquals("flycast", configurator.id)
        assertTrue(configurator.postConfigCanApply(buildContext(FLYCAST_PKG, thorXboxProfile(), romsRoot, cacheDir)))
        assertFalse(configurator.postConfigCanApply(buildContext("com.armsx2", thorXboxProfile(), romsRoot, cacheDir)))
    }

    @Test
    fun configuresThorOdinStyleWithDualScreenVmuAndBiosFilesInstalled() {
        val romsRoot = tempFolder.newFolder("roms_odin_bios")
        val biosDir = File(romsRoot, "bios").apply { mkdirs() }
        val bootBios = File(biosDir, "dc_boot.bin").apply { writeBytes(ByteArray(16)) }
        val flashBios = File(biosDir, "dc_flash.bin").apply { writeBytes(ByteArray(16)) }
        val cacheDir = tempFolder.newFolder("cache_odin_bios")
        val fakeRoot = FlycastRecordingRootFs()
        val fakeSaf = FlycastRecordingSafGranter()

        val result = FlycastConfigurator().applyConfig(
            buildContext(
                packageName = FLYCAST_PKG,
                device = thorOdinProfile(),
                romsRoot = romsRoot,
                cacheDir = cacheDir,
                root = fakeRoot,
                saf = fakeSaf,
            ),
        )

        assertTrue(result.applied)
        assertEquals("flycast", result.configuratorId)
        assertTrue(result.warnings.isEmpty())
        assertEquals(listOf(FLYCAST_PKG), fakeRoot.forceStopped)
        assertEquals(listOf(FLYCAST_PKG to "MANAGE_EXTERNAL_STORAGE"), fakeRoot.allowedAppOps)
        assertEquals(2, fakeSaf.grantedUris.size)

        val dcPath = File(romsRoot, "dreamcast").absolutePath
        val dcSavesPath = File(romsRoot, "dreamcast/saves").absolutePath

        val prefsXml = fakeRoot.writtenFiles[FLYCAST_PREFS_PATH]
        assertNotNull(prefsXml)
        assertEquals("0660", fakeRoot.writtenModes[FLYCAST_PREFS_PATH])
        assertTrue(prefsXml!!.contains("<string name=\"home_directory\">$dcSavesPath</string>"))

        val emuCfg = fakeRoot.writtenFiles["$dcSavesPath/emu.cfg"]
        assertNotNull(emuCfg)
        assertTrue(emuCfg!!.contains("Dreamcast.ContentPath = $dcPath"))
        assertTrue(emuCfg.contains("[input]\nVirtualGamepadTransparency = 100"))
        assertEquals("USB-Pad-1", sanitizeDeviceName("USB/Pad:1"))
        assertTrue(emuCfg.contains("rend.VmuSecondaryScreen = yes"))

        val mappingCfg = fakeRoot.writtenFiles["$dcSavesPath/mappings/Android_Odin Controller.cfg"]
        assertNotNull(mappingCfg)
        // Odin/Nintendo layout face buttons: South=97, East=96, West=100, North=99
        assertTrue(mappingCfg!!.contains("97:btn_a"))
        assertTrue(mappingCfg.contains("96:btn_b"))
        assertTrue(mappingCfg.contains("100:btn_x"))
        assertTrue(mappingCfg.contains("99:btn_y"))
        assertTrue(mappingCfg.contains("108:btn_start"))
        assertTrue(mappingCfg.contains("109:btn_menu"))
        assertFalse(mappingCfg.contains("109:btn_escape"))
        // Odin triggers report BRAKE (23) and GAS (22)
        assertTrue(mappingCfg.contains("23+:btn_trigger_left"))
        assertTrue(mappingCfg.contains("22+:btn_trigger_right"))

        // BIOS installed into homeDir/data/
        assertEquals(
            listOf(
                bootBios.absolutePath to "$dcSavesPath/data/dc_boot.bin",
                flashBios.absolutePath to "$dcSavesPath/data/dc_flash.bin",
            ),
            fakeRoot.installedFiles,
        )
    }

    @Test
    fun configuresThorXboxStyleSilentlySkippingMissingBios() {
        val romsRoot = tempFolder.newFolder("roms_xbox_nobios")
        val cacheDir = tempFolder.newFolder("cache_xbox_nobios")
        val fakeRoot = FlycastRecordingRootFs()

        val result = FlycastConfigurator().applyConfig(
            buildContext(
                packageName = FLYCAST_PKG,
                device = thorXboxProfile(),
                romsRoot = romsRoot,
                cacheDir = cacheDir,
                root = fakeRoot,
            ),
        )

        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertTrue(fakeRoot.installedFiles.isEmpty())

        val dcSavesPath = File(romsRoot, "dreamcast/saves").absolutePath
        val emuCfg = fakeRoot.writtenFiles["$dcSavesPath/emu.cfg"]!!
        assertTrue(emuCfg.contains("rend.VmuSecondaryScreen = yes"))

        val mappingCfg = fakeRoot.writtenFiles["$dcSavesPath/mappings/Android_Xbox Wireless Controller.cfg"]
        assertNotNull(mappingCfg)
        // Xbox face buttons: South=96, East=97, West=99, North=100
        assertTrue(mappingCfg!!.contains("96:btn_a"))
        assertTrue(mappingCfg.contains("97:btn_b"))
        assertTrue(mappingCfg.contains("99:btn_x"))
        assertTrue(mappingCfg.contains("100:btn_y"))
        // Xbox triggers report LTRIGGER (17) and RTRIGGER (18)
        assertTrue(mappingCfg.contains("17+:btn_trigger_left"))
        assertTrue(mappingCfg.contains("18+:btn_trigger_right"))
    }

    @Test
    fun configuresGenericSingleScreenHandheldWithoutSecondaryVmuScreen() {
        val romsRoot = tempFolder.newFolder("roms_generic")
        val biosDir = File(romsRoot, "bios").apply { mkdirs() }
        val bootBios = File(biosDir, "dc_boot.bin").apply { writeBytes(ByteArray(16)) }
        val cacheDir = tempFolder.newFolder("cache_generic")
        val fakeRoot = FlycastRecordingRootFs()

        val result = FlycastConfigurator().applyConfig(
            buildContext(
                packageName = FLYCAST_PKG,
                device = genericHandheldProfile(),
                romsRoot = romsRoot,
                cacheDir = cacheDir,
                root = fakeRoot,
            ),
        )

        assertTrue(result.applied)
        val dcSavesPath = File(romsRoot, "dreamcast/saves").absolutePath
        val emuCfg = fakeRoot.writtenFiles["$dcSavesPath/emu.cfg"]!!
        assertFalse(emuCfg.contains("rend.VmuSecondaryScreen"))
        assertFalse(emuCfg.contains("VirtualGamepadTransparency"))
        assertNotNull(fakeRoot.writtenFiles["$dcSavesPath/mappings/Android_Gamepad.cfg"])
        // Boot-only BIOS without dc_flash.bin installs only dc_boot.bin
        assertEquals(
            listOf(bootBios.absolutePath to "$dcSavesPath/data/dc_boot.bin"),
            fakeRoot.installedFiles,
        )
    }

    @Test
    fun skipsHomeDirectoryOverrideWhenPreExistingSavesExist() {
        val romsRoot = tempFolder.newFolder("roms_existing_saves")
        val cacheDir = tempFolder.newFolder("cache_existing_saves")
        val fakeRoot = FlycastRecordingRootFs(
            nonEmptyPaths = setOf("/sdcard/Android/data/$FLYCAST_PKG/files/data"),
        )
        val fakeSaf = FlycastRecordingSafGranter()

        val result = FlycastConfigurator().applyConfig(
            buildContext(
                packageName = FLYCAST_PKG,
                device = thorXboxProfile(),
                romsRoot = romsRoot,
                cacheDir = cacheDir,
                root = fakeRoot,
                saf = fakeSaf,
            ),
        )

        assertTrue(result.applied)
        assertEquals(1, fakeSaf.grantedUris.size)
        assertNull(fakeRoot.writtenFiles[FLYCAST_PREFS_PATH])
        assertNotNull(fakeRoot.writtenFiles["/sdcard/Android/data/$FLYCAST_PKG/files/emu.cfg"])
        assertNotNull(
            fakeRoot.writtenFiles["/sdcard/Android/data/$FLYCAST_PKG/files/mappings/Android_Xbox Wireless Controller.cfg"],
        )
        assertFalse(File(romsRoot, "dreamcast/saves").exists())
    }
}

private class FlycastRecordingRootFs(
    private val nonEmptyPaths: Set<String> = emptySet(),
) : RootFs {
    val forceStopped = mutableListOf<String>()
    val allowedAppOps = mutableListOf<Pair<String, String>>()
    val writtenFiles = LinkedHashMap<String, String>()
    val writtenModes = LinkedHashMap<String, String>()
    val installedFiles = mutableListOf<Pair<String, String>>()

    override fun forceStop(packageName: String): Boolean {
        forceStopped.add(packageName)
        return true
    }

    override fun commitFiles(
        packageName: String,
        targetUid: Int,
        stagedFiles: List<StagedFile>,
    ): Boolean {
        for (staged in stagedFiles) {
            writtenFiles[staged.destPath] = staged.localFile.readText(Charsets.UTF_8)
            writtenModes[staged.destPath] = staged.fileMode
        }
        return true
    }

    override fun installFileIntoPackage(
        packageName: String,
        targetUid: Int,
        sourcePath: String,
        destPath: String,
        fileMode: String,
        dirMode: String?,
    ): Boolean {
        installedFiles.add(sourcePath to destPath)
        return true
    }

    override fun grantPermission(packageName: String, permission: String): Boolean = true

    override fun allowAppOp(packageName: String, op: String): Boolean {
        allowedAppOps.add(packageName to op)
        return true
    }

    override fun anyPathHasFiles(paths: List<String>, ignoreNames: Set<String>): Boolean =
        paths.any { it in nonEmptyPaths }

    override fun readFileIfExists(path: String): String? = null
}

private class FlycastRecordingSafGranter : SafGranter {
    val grantedUris = mutableListOf<Pair<String, String>>()

    override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean {
        grantedUris.add(targetPackage to treeUri)
        return true
    }
}

private object FlycastNoOpHttp : AutoConfigHttpClient {
    override fun downloadToFile(url: String, destFile: File, timeoutMs: Int): Boolean = true
}

private fun buildContext(
    packageName: String,
    device: DeviceProfile,
    romsRoot: File,
    cacheDir: File,
    root: RootFs = FlycastRecordingRootFs(),
    saf: SafGranter = FlycastRecordingSafGranter(),
): PostConfigContext =
    PostConfigContext(
        packageName = packageName,
        versionCode = 250L,
        versionName = "2.5.0",
        targetUid = 10202,
        device = device,
        storage = RomStorageContext(
            romsRootPath = romsRoot.absolutePath,
            romsVolumeId = PRIMARY_VOLUME_ID,
        ),
        root = root,
        saf = saf,
        http = FlycastNoOpHttp,
        cacheDir = cacheDir,
    )

private fun thorOdinProfile(): DeviceProfile =
    DeviceProfile(
        capabilities = setOf(CAPABILITY_AYN_THOR, CAPABILITY_DUAL_SCREEN),
        controllerLayout = ControllerLayoutSnapshot(
            glyphMode = GLYPH_MODE_DIRECT,
            source = SOURCE_MOORECHIP_NINTENDO,
            builtInDisconnected = false,
            hasAttachedController = true,
            requiresController = false,
        ),
        activeGamepad = GamepadDeviceInfo(
            name = "Odin Controller",
            descriptor = "moorechip-odin",
            vendorId = MOORECHIP_VENDOR_ID,
            productId = MOORECHIP_ODIN_PRODUCT_ID,
            controllerNumber = 1,
            hasLTriggerAxis = false,
            hasRTriggerAxis = false,
            hasBrakeAxis = true,
            hasGasAxis = true,
        ),
        displays = listOf(
            DisplayProfile(0, 1920, 1080, 420, true),
            DisplayProfile(2, 1280, 720, 320, false),
        ),
        socModel = "SM8550",
        gpuVendor = "Qualcomm",
        gpuRenderer = "Adreno 740",
        manufacturer = "AYN",
        model = "AYN Thor",
        board = "kalama",
    )

private fun thorXboxProfile(): DeviceProfile =
    DeviceProfile(
        capabilities = setOf(CAPABILITY_AYN_THOR, CAPABILITY_DUAL_SCREEN),
        controllerLayout = ControllerLayoutSnapshot(
            glyphMode = GLYPH_MODE_SWAPPED,
            source = SOURCE_MOORECHIP_XBOX,
            builtInDisconnected = false,
            hasAttachedController = true,
            requiresController = false,
        ),
        activeGamepad = GamepadDeviceInfo(
            name = "Xbox Wireless Controller",
            descriptor = "moorechip-xbox",
            vendorId = MOORECHIP_VENDOR_ID,
            productId = MOORECHIP_XBOX_PRODUCT_ID,
            controllerNumber = 1,
            hasLTriggerAxis = true,
            hasRTriggerAxis = true,
            hasBrakeAxis = true,
            hasGasAxis = true,
        ),
        displays = listOf(
            DisplayProfile(0, 1920, 1080, 420, true),
            DisplayProfile(2, 1280, 720, 320, false),
        ),
        socModel = "SM8550",
        gpuVendor = "Qualcomm",
        gpuRenderer = "Adreno 740",
        manufacturer = "AYN",
        model = "AYN Thor",
        board = "kalama",
    )

private fun genericHandheldProfile(): DeviceProfile =
    DeviceProfile(
        capabilities = emptySet(),
        controllerLayout = ControllerLayoutSnapshot(
            glyphMode = GLYPH_MODE_DIRECT,
            source = SOURCE_DEFAULT,
            builtInDisconnected = false,
            hasAttachedController = true,
            requiresController = false,
        ),
        activeGamepad = null,
        displays = listOf(DisplayProfile(0, 1920, 1080, 400, true)),
        socModel = null,
        gpuVendor = null,
        gpuRenderer = null,
        manufacturer = "Generic",
        model = "Handheld",
        board = "generic",
    )
