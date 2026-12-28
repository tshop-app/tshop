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
import dev.anais.tshop.autoconfig.emulators.Armsx2Configurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private const val ARMSX2_PKG = "com.armsx2"
private const val ARMSX2_PREFS_PATH = "/data/data/$ARMSX2_PKG/shared_prefs/ARMSX2.xml"

class Armsx2ConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun matchesOnlyArmsx2Package() {
        val configurator = Armsx2Configurator()
        val romsRoot = tempFolder.newFolder("roms_match")
        val cacheDir = tempFolder.newFolder("cache_match")

        assertEquals("armsx2", configurator.id)
        assertTrue(configurator.postConfigCanApply(buildContext(ARMSX2_PKG, thorXboxProfile(), romsRoot, cacheDir)))
        assertFalse(configurator.postConfigCanApply(buildContext("org.ppsspp.ppsspp", thorXboxProfile(), romsRoot, cacheDir)))
    }

    @Test
    fun configuresThorOdinStyleWithPs2BiosPresentAndColocatedSaves() {
        val romsRoot = tempFolder.newFolder("roms_odin_bios")
        val biosDir = File(romsRoot, "bios").apply { mkdirs() }
        val biosFile = File(biosDir, "SCPH-39001.bin").apply { writeBytes(ByteArray(16)) }
        val cacheDir = tempFolder.newFolder("cache_odin_bios")
        val fakeRoot = Armsx2RecordingRootFs()
        val fakeSaf = Armsx2RecordingSafGranter()

        val result = Armsx2Configurator().applyConfig(
            buildContext(
                packageName = ARMSX2_PKG,
                device = thorOdinProfile(),
                romsRoot = romsRoot,
                cacheDir = cacheDir,
                root = fakeRoot,
                saf = fakeSaf,
            ),
        )

        assertTrue(result.applied)
        assertEquals("armsx2", result.configuratorId)
        assertTrue(result.warnings.isEmpty())
        assertEquals(listOf(ARMSX2_PKG), fakeRoot.forceStopped)
        assertEquals(listOf(ARMSX2_PKG to "MANAGE_EXTERNAL_STORAGE"), fakeRoot.allowedAppOps)
        // Granted both ps2 ROM dir and ps2/saves dir
        assertEquals(2, fakeSaf.grantedUris.size)

        val ps2SavesPath = File(romsRoot, "ps2/saves").absolutePath
        val prefsXml = fakeRoot.writtenFiles[ARMSX2_PREFS_PATH]
        assertNotNull(prefsXml)
        assertEquals("0660", fakeRoot.writtenModes[ARMSX2_PREFS_PATH])
        assertTrue(prefsXml!!.contains("<boolean name=\"setupComplete\" value=\"true\" />"))
        assertTrue(prefsXml.contains("<string name=\"romsDirs\">[\"${fakeSaf.grantedUris[0].second}\"]</string>"))
        assertTrue(prefsXml.contains("<string name=\"systemDir\">$ps2SavesPath</string>"))
        assertTrue(prefsXml.contains("<int name=\"touch.visibilityMode\" value=\"0\" />"))
        assertTrue(prefsXml.contains("<string name=\"biosDir\">${biosDir.absolutePath}</string>"))
        assertTrue(prefsXml.contains("<string name=\"bios\">${biosFile.absolutePath}</string>"))

        // Odin/Nintendo face buttons: South=97, East=96, West=100, North=99
        assertTrue(prefsXml.contains("<int name=\"pad.map.cross\" value=\"97\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.circle\" value=\"96\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.square\" value=\"100\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.triangle\" value=\"99\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.dpad_up\" value=\"19\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.dpad_down\" value=\"20\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.dpad_left\" value=\"21\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.dpad_right\" value=\"22\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.l1\" value=\"102\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.r1\" value=\"103\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.l2\" value=\"104\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.r2\" value=\"105\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.l3\" value=\"106\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.r3\" value=\"107\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.select\" value=\"109\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.start\" value=\"108\" />"))

        // 2-key chord hotkeys
        assertTrue(prefsXml.contains("<int name=\"pad.menu.keycode\" value=\"20\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.menu.keycode.mod\" value=\"109\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.savestate.keycode\" value=\"103\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.savestate.keycode.mod\" value=\"109\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.loadstate.keycode\" value=\"102\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.loadstate.keycode.mod\" value=\"109\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.cycleslot.keycode\" value=\"103\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.cycleslot.keycode.mod\" value=\"108\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.prevslot.keycode\" value=\"102\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.prevslot.keycode.mod\" value=\"108\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.fastforwardtoggle.keycode\" value=\"105\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.fastforwardtoggle.keycode.mod\" value=\"109\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.slowdown.keycode\" value=\"104\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.slowdown.keycode.mod\" value=\"109\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.screenshot.keycode\" value=\"96\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.screenshot.keycode.mod\" value=\"109\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.closegame.keycode\" value=\"108\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.closegame.keycode.mod\" value=\"109\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.resup.keycode\" value=\"19\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.resup.keycode.mod\" value=\"108\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.resdown.keycode\" value=\"20\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.resdown.keycode.mod\" value=\"108\" />"))

        val pcsx2Ini = fakeRoot.writtenFiles["$ps2SavesPath/PCSX2-Android.ini"]
        assertNotNull(pcsx2Ini)
        assertTrue(pcsx2Ini!!.contains("[Hotkeys]"))
        assertTrue(pcsx2Ini.contains("OpenPauseMenu = SDL-0/Back & SDL-0/DPadDown"))
        assertTrue(pcsx2Ini.contains("SaveStateToSlot = SDL-0/Back & SDL-0/RightShoulder"))
        assertTrue(pcsx2Ini.contains("LoadStateFromSlot = SDL-0/Back & SDL-0/LeftShoulder"))
        assertTrue(pcsx2Ini.contains("NextSaveStateSlot = SDL-0/Start & SDL-0/RightShoulder"))
        assertTrue(pcsx2Ini.contains("PreviousSaveStateSlot = SDL-0/Start & SDL-0/LeftShoulder"))
        assertTrue(pcsx2Ini.contains("ToggleTurbo = SDL-0/Back & SDL-0/+RightTrigger"))
        assertTrue(pcsx2Ini.contains("ToggleSlowMotion = SDL-0/Back & SDL-0/+LeftTrigger"))
        assertTrue(pcsx2Ini.contains("TogglePause = SDL-0/Back & SDL-0/B"))
        assertTrue(pcsx2Ini.contains("Screenshot = SDL-0/Back & SDL-0/A"))
        assertTrue(pcsx2Ini.contains("ShutdownVM = SDL-0/Back & SDL-0/Start"))
        assertTrue(pcsx2Ini.contains("IncreaseUpscaleMultiplier = SDL-0/Start & SDL-0/DPadUp"))
        assertTrue(pcsx2Ini.contains("DecreaseUpscaleMultiplier = SDL-0/Start & SDL-0/DPadDown"))
        assertTrue(pcsx2Ini.contains("ToggleSoftwareRendering = SDL-0/Start & SDL-0/DPadLeft"))
        assertTrue(pcsx2Ini.contains("CycleAspectRatio = SDL-0/Start & SDL-0/DPadRight"))
    }

    @Test
    fun configuresThorXboxStyleSilentlySkippingMissingBios() {
        val romsRoot = tempFolder.newFolder("roms_xbox_nobios")
        val cacheDir = tempFolder.newFolder("cache_xbox_nobios")
        val fakeRoot = Armsx2RecordingRootFs()

        val result = Armsx2Configurator().applyConfig(
            buildContext(
                packageName = ARMSX2_PKG,
                device = thorXboxProfile(),
                romsRoot = romsRoot,
                cacheDir = cacheDir,
                root = fakeRoot,
            ),
        )

        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())

        val prefsXml = fakeRoot.writtenFiles[ARMSX2_PREFS_PATH]!!
        assertFalse(prefsXml.contains("name=\"biosDir\""))
        assertFalse(prefsXml.contains("name=\"bios\""))
        // Xbox face buttons: South=96, East=97, West=99, North=100
        assertTrue(prefsXml.contains("<int name=\"pad.map.cross\" value=\"96\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.circle\" value=\"97\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.square\" value=\"99\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.map.triangle\" value=\"100\" />"))
        assertTrue(prefsXml.contains("<int name=\"pad.screenshot.keycode\" value=\"97\" />"))

        val ps2SavesPath = File(romsRoot, "ps2/saves").absolutePath
        val pcsx2Ini = fakeRoot.writtenFiles["$ps2SavesPath/PCSX2-Android.ini"]!!
        assertTrue(pcsx2Ini.contains("TogglePause = SDL-0/Back & SDL-0/A"))
        assertTrue(pcsx2Ini.contains("Screenshot = SDL-0/Back & SDL-0/B"))
    }

    @Test
    fun configuresGenericSingleScreenHandheldCleanly() {
        val romsRoot = tempFolder.newFolder("roms_generic")
        val cacheDir = tempFolder.newFolder("cache_generic")
        val fakeRoot = Armsx2RecordingRootFs()

        val result = Armsx2Configurator().applyConfig(
            buildContext(
                packageName = ARMSX2_PKG,
                device = genericHandheldProfile(),
                romsRoot = romsRoot,
                cacheDir = cacheDir,
                root = fakeRoot,
            ),
        )

        assertTrue(result.applied)
        val ps2SavesPath = File(romsRoot, "ps2/saves").absolutePath
        assertTrue(fakeRoot.writtenFiles[ARMSX2_PREFS_PATH]!!.contains("<string name=\"systemDir\">$ps2SavesPath</string>"))
        assertNotNull(fakeRoot.writtenFiles["$ps2SavesPath/PCSX2-Android.ini"])
    }

    @Test
    fun skipsSystemDirRedirectionWhenPreExistingSavesExist() {
        val romsRoot = tempFolder.newFolder("roms_existing_saves")
        val cacheDir = tempFolder.newFolder("cache_existing_saves")
        val fakeRoot = Armsx2RecordingRootFs(
            nonEmptyPaths = setOf("/sdcard/Android/data/$ARMSX2_PKG/files/memcards"),
        )
        val fakeSaf = Armsx2RecordingSafGranter()

        val result = Armsx2Configurator().applyConfig(
            buildContext(
                packageName = ARMSX2_PKG,
                device = thorXboxProfile(),
                romsRoot = romsRoot,
                cacheDir = cacheDir,
                root = fakeRoot,
                saf = fakeSaf,
            ),
        )

        assertTrue(result.applied)
        // Only the ROM dir SAF URI was granted; saves dir was not created or granted
        assertEquals(1, fakeSaf.grantedUris.size)
        val prefsXml = fakeRoot.writtenFiles[ARMSX2_PREFS_PATH]!!
        assertFalse(prefsXml.contains("name=\"systemDir\""))
        assertNotNull(fakeRoot.writtenFiles["/sdcard/Android/data/$ARMSX2_PKG/files/PCSX2-Android.ini"])
        assertFalse(File(romsRoot, "ps2/saves").exists())
    }
}

private class Armsx2RecordingRootFs(
    private val nonEmptyPaths: Set<String> = emptySet(),
) : RootFs {
    val forceStopped = mutableListOf<String>()
    val allowedAppOps = mutableListOf<Pair<String, String>>()
    val writtenFiles = LinkedHashMap<String, String>()
    val writtenModes = LinkedHashMap<String, String>()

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
    ): Boolean = true

    override fun grantPermission(packageName: String, permission: String): Boolean = true

    override fun allowAppOp(packageName: String, op: String): Boolean {
        allowedAppOps.add(packageName to op)
        return true
    }

    override fun anyPathHasFiles(paths: List<String>, ignoreNames: Set<String>): Boolean =
        paths.any { it in nonEmptyPaths }

    override fun readFileIfExists(path: String): String? = null
}

private class Armsx2RecordingSafGranter : SafGranter {
    val grantedUris = mutableListOf<Pair<String, String>>()

    override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean {
        grantedUris.add(targetPackage to treeUri)
        return true
    }
}

private object Armsx2NoOpHttp : AutoConfigHttpClient {
    override fun downloadToFile(url: String, destFile: File, timeoutMs: Int): Boolean = true
}

private fun buildContext(
    packageName: String,
    device: DeviceProfile,
    romsRoot: File,
    cacheDir: File,
    root: RootFs = Armsx2RecordingRootFs(),
    saf: SafGranter = Armsx2RecordingSafGranter(),
): PostConfigContext =
    PostConfigContext(
        packageName = packageName,
        versionCode = 304L,
        versionName = "3.0.4",
        targetUid = 10201,
        device = device,
        storage = RomStorageContext(
            romsRootPath = romsRoot.absolutePath,
            romsVolumeId = PRIMARY_VOLUME_ID,
        ),
        root = root,
        saf = saf,
        http = Armsx2NoOpHttp,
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
