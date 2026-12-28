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
import dev.anais.tshop.autoconfig.emulators.PpssppConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private const val PPSSPP_PKG = "org.ppsspp.ppsspp"
private const val PPSSPP_DUO_PKG = "org.ppsspp.ppssppduo"

class PpssppConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun matchesOnlyPpssppAndPpssppDuoPackages() {
        val configurator = PpssppConfigurator()
        val romsRoot = tempFolder.newFolder("roms_match")
        val cacheDir = tempFolder.newFolder("cache_match")

        assertEquals("ppsspp", configurator.id)
        assertTrue(configurator.postConfigCanApply(buildContext(PPSSPP_PKG, thorXboxProfile(), romsRoot, cacheDir)))
        assertTrue(configurator.postConfigCanApply(buildContext(PPSSPP_DUO_PKG, thorOdinProfile(), romsRoot, cacheDir)))
        assertFalse(configurator.postConfigCanApply(buildContext("com.armsx2", thorXboxProfile(), romsRoot, cacheDir)))
    }

    @Test
    fun configuresThorOdinStyleOnPpssppDuoWithDualScreenPrefsAndNintendoFaceButtons() {
        val romsRoot = tempFolder.newFolder("roms_odin")
        val cacheDir = tempFolder.newFolder("cache_odin")
        val fakeRoot = PpssppRecordingRootFs()
        val fakeSaf = PpssppRecordingSafGranter()
        val context = buildContext(
            packageName = PPSSPP_DUO_PKG,
            device = thorOdinProfile(),
            romsRoot = romsRoot,
            cacheDir = cacheDir,
            root = fakeRoot,
            saf = fakeSaf,
        )

        val result = PpssppConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("ppsspp", result.configuratorId)
        assertTrue(result.warnings.isEmpty())
        assertEquals(listOf(PPSSPP_DUO_PKG), fakeRoot.forceStopped)
        assertEquals(listOf(PPSSPP_DUO_PKG to "MANAGE_EXTERNAL_STORAGE"), fakeRoot.allowedAppOps)
        assertEquals(1, fakeSaf.grantedUris.size)
        assertEquals(PPSSPP_DUO_PKG, fakeSaf.grantedUris.single().first)

        val pspPath = File(romsRoot, "psp").absolutePath
        assertMemstickDocument(context, fakeRoot)

        val ppssppIni = fakeRoot.writtenFiles["$pspPath/PSP/SYSTEM/ppsspp.ini"]
        assertNotNull(ppssppIni)
        assertTrue(ppssppIni!!.contains("CurrentDirectory = $pspPath"))
        assertTrue(ppssppIni.contains("ShowTouchControls = False"))

        val controlsIni = fakeRoot.writtenFiles["$pspPath/PSP/SYSTEM/controls.ini"]
        assertNotNull(controlsIni)
        // Odin/Nintendo layout: South=97 (B), East=96 (A), West=100 (Y), North=99 (X)
        assertTrue(controlsIni!!.contains("Cross = 10-97"))
        assertTrue(controlsIni.contains("Circle = 10-96"))
        assertTrue(controlsIni.contains("Square = 10-100"))
        assertTrue(controlsIni.contains("Triangle = 10-99"))
        assertTrue(controlsIni.contains("L = 10-102"))
        assertTrue(controlsIni.contains("R = 10-103"))
        assertTrue(controlsIni.contains("Start = 10-108"))
        assertTrue(controlsIni.contains("Select = 10-109"))
        assertTrue(controlsIni.contains("Up = 10-19"))
        assertTrue(controlsIni.contains("Down = 10-20"))
        assertTrue(controlsIni.contains("Left = 10-21"))
        assertTrue(controlsIni.contains("Right = 10-22"))
        assertTrue(controlsIni.contains("An.Up = 10-4003"))
        assertTrue(controlsIni.contains("An.Down = 10-4002"))
        assertTrue(controlsIni.contains("An.Left = 10-4001"))
        assertTrue(controlsIni.contains("An.Right = 10-4000"))
        // EmuDeck chorded hotkeys
        assertTrue(controlsIni.contains("Pause = 10-109:10-20"))
        assertTrue(controlsIni.contains("Save State = 10-109:10-103"))
        assertTrue(controlsIni.contains("Load State = 10-109:10-102"))
        assertTrue(controlsIni.contains("Next Slot = 10-108:10-103"))
        assertTrue(controlsIni.contains("Previous Slot = 10-108:10-102"))
        assertTrue(controlsIni.contains("SpeedToggle = 10-109:10-105"))
        assertTrue(controlsIni.contains("Rewind = 10-109:10-104"))
        assertTrue(controlsIni.contains("Screenshot = 10-109:10-96"))
        assertTrue(controlsIni.contains("Exit App = 10-109:10-108"))

        val duoPrefsPath = "/data/data/$PPSSPP_DUO_PKG/shared_prefs/ppsspp_duo.xml"
        val duoPrefs = fakeRoot.writtenFiles[duoPrefsPath]
        assertNotNull(duoPrefs)
        assertEquals("0660", fakeRoot.writtenModes[duoPrefsPath])
        assertTrue(duoPrefs!!.contains("<boolean name=\"game_on_second_display\" value=\"false\" />"))
        assertTrue(duoPrefs.contains("<boolean name=\"gesture_hint_shown\" value=\"true\" />"))
        assertTrue(duoPrefs.contains("<boolean name=\"remember_per_game\" value=\"true\" />"))
    }

    @Test
    fun configuresThorXboxStyleOnStandardPpssppWithoutDuoPrefs() {
        val romsRoot = tempFolder.newFolder("roms_xbox")
        val cacheDir = tempFolder.newFolder("cache_xbox")
        val fakeRoot = PpssppRecordingRootFs()
        val context = buildContext(
            packageName = PPSSPP_PKG,
            device = thorXboxProfile(),
            romsRoot = romsRoot,
            cacheDir = cacheDir,
            root = fakeRoot,
        )

        val result = PpssppConfigurator().applyConfig(context)

        assertTrue(result.applied)
        val pspPath = File(romsRoot, "psp").absolutePath
        val controlsIni = fakeRoot.writtenFiles["$pspPath/PSP/SYSTEM/controls.ini"]
        assertNotNull(controlsIni)
        assertMemstickDocument(context, fakeRoot)
        // Xbox layout: South=96 (A), East=97 (B), West=99 (X), North=100 (Y)
        assertTrue(controlsIni!!.contains("Cross = 10-96"))
        assertTrue(controlsIni.contains("Circle = 10-97"))
        assertTrue(controlsIni.contains("Square = 10-99"))
        assertTrue(controlsIni.contains("Triangle = 10-100"))
        assertTrue(controlsIni.contains("Screenshot = 10-109:10-97"))
        // Standard PPSSPP never writes ppsspp_duo.xml even on dual-screen Thor
        assertNull(fakeRoot.writtenFiles["/data/data/$PPSSPP_DUO_PKG/shared_prefs/ppsspp_duo.xml"])
        assertNull(fakeRoot.writtenFiles["/data/data/$PPSSPP_PKG/shared_prefs/ppsspp_duo.xml"])
    }

    @Test
    fun configuresGenericSingleScreenHandheldWithoutDualScreenPrefs() {
        val romsRoot = tempFolder.newFolder("roms_generic")
        val cacheDir = tempFolder.newFolder("cache_generic")
        val fakeRoot = PpssppRecordingRootFs()
        val context = buildContext(
            packageName = PPSSPP_DUO_PKG,
            device = genericHandheldProfile(),
            romsRoot = romsRoot,
            cacheDir = cacheDir,
            root = fakeRoot,
        )

        val result = PpssppConfigurator().applyConfig(context)

        assertTrue(result.applied)
        val pspPath = File(romsRoot, "psp").absolutePath
        assertMemstickDocument(context, fakeRoot)
        assertNotNull(fakeRoot.writtenFiles["$pspPath/PSP/SYSTEM/ppsspp.ini"])
        assertNotNull(fakeRoot.writtenFiles["$pspPath/PSP/SYSTEM/controls.ini"])
        assertNull(fakeRoot.writtenFiles["/data/data/$PPSSPP_DUO_PKG/shared_prefs/ppsspp_duo.xml"])
    }

    @Test
    fun redirectsMemstickWhenOnlyMediaMarkersExistInSharedAndPrivateFolders() {
        val romsRoot = tempFolder.newFolder("roms_markers")
        val fakeRoot = PpssppRecordingRootFs(
            files = setOf(
                "/storage/emulated/0/PSP/SAVEDATA/.nomedia",
                "/sdcard/Android/data/$PPSSPP_DUO_PKG/files/PSP/PPSSPP_STATE/.nomedia",
            ),
        )
        val context = buildContext(
            packageName = PPSSPP_DUO_PKG,
            device = genericHandheldProfile(),
            romsRoot = romsRoot,
            cacheDir = tempFolder.newFolder("cache_markers"),
            root = fakeRoot,
        )

        assertTrue(PpssppConfigurator().applyConfig(context).applied)
        assertMemstickDocument(context, fakeRoot)
    }

    @Test
    fun skipsMemstickRedirectionWhenPreExistingSharedSavesExist() {
        val romsRoot = tempFolder.newFolder("roms_existing_shared")
        val cacheDir = tempFolder.newFolder("cache_existing_shared")
        val fakeRoot = PpssppRecordingRootFs(
            files = setOf("/storage/emulated/0/PSP/SAVEDATA/.nomedia", "/storage/emulated/0/PSP/SAVEDATA/GAME/DATA.BIN"),
        )
        val context = buildContext(
            packageName = PPSSPP_PKG,
            device = thorXboxProfile(),
            romsRoot = romsRoot,
            cacheDir = cacheDir,
            root = fakeRoot,
        )

        val result = PpssppConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertNull(fakeRoot.writtenFiles["/data/data/$PPSSPP_PKG/files/memstick_dir.txt"])
        assertNotNull(fakeRoot.writtenFiles["/storage/emulated/0/PSP/SYSTEM/ppsspp.ini"])
        assertNotNull(fakeRoot.writtenFiles["/storage/emulated/0/PSP/SYSTEM/controls.ini"])
    }

    @Test
    fun skipsMemstickRedirectionWhenPreExistingAppPrivateSavesExist() {
        val romsRoot = tempFolder.newFolder("roms_existing_app")
        val cacheDir = tempFolder.newFolder("cache_existing_app")
        val fakeRoot = PpssppRecordingRootFs(
            files = setOf("/sdcard/Android/data/$PPSSPP_PKG/files/PSP/PPSSPP_STATE/game.ppst"),
        )
        val context = buildContext(
            packageName = PPSSPP_PKG,
            device = genericHandheldProfile(),
            romsRoot = romsRoot,
            cacheDir = cacheDir,
            root = fakeRoot,
        )

        val result = PpssppConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertNull(fakeRoot.writtenFiles["/data/data/$PPSSPP_PKG/files/memstick_dir.txt"])
        assertNotNull(fakeRoot.writtenFiles["/sdcard/Android/data/$PPSSPP_PKG/files/PSP/SYSTEM/ppsspp.ini"])
        assertNotNull(fakeRoot.writtenFiles["/sdcard/Android/data/$PPSSPP_PKG/files/PSP/SYSTEM/controls.ini"])
    }
}

private class PpssppRecordingRootFs(
    private val files: Set<String> = emptySet(),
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
        files.any { file -> File(file).name !in ignoreNames && paths.any { file.startsWith("$it/") } }

    override fun readFileIfExists(path: String): String? = null
}

private class PpssppRecordingSafGranter : SafGranter {
    val grantedUris = mutableListOf<Pair<String, String>>()

    override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean {
        grantedUris.add(targetPackage to treeUri)
        return true
    }
}

private object PpssppNoOpHttp : AutoConfigHttpClient {
    override fun downloadToFile(url: String, destFile: File, timeoutMs: Int): Boolean = true
}

private fun assertMemstickDocument(context: PostConfigContext, root: PpssppRecordingRootFs) {
    val tree = context.storage.resolver.resolveSystem(
        context.storage.romsRootPath, context.storage.romsVolumeId, SystemId.PSP,
    ).safTreeUri
    val documentId = tree.substringAfter("/tree/")
    assertEquals(
        "$tree/document/$documentId",
        root.writtenFiles["/data/data/${context.packageName}/files/memstick_dir.txt"],
    )
}

private fun buildContext(
    packageName: String,
    device: DeviceProfile,
    romsRoot: File,
    cacheDir: File,
    root: RootFs = PpssppRecordingRootFs(),
    saf: SafGranter = PpssppRecordingSafGranter(),
): PostConfigContext =
    PostConfigContext(
        packageName = packageName,
        versionCode = 11900L,
        versionName = "1.19.0",
        targetUid = 10200,
        device = device,
        storage = RomStorageContext(
            romsRootPath = romsRoot.absolutePath,
            romsVolumeId = PRIMARY_VOLUME_ID,
        ),
        root = root,
        saf = saf,
        http = PpssppNoOpHttp,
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
