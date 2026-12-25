package dev.anais.tshop.autoconfig

import dev.anais.tshop.CAPABILITY_AYN_THOR
import dev.anais.tshop.CAPABILITY_DUAL_SCREEN
import dev.anais.tshop.CAPABILITY_HIGH_RAM
import dev.anais.tshop.ControllerLayoutSnapshot
import dev.anais.tshop.GLYPH_MODE_DIRECT
import dev.anais.tshop.GLYPH_MODE_SWAPPED
import dev.anais.tshop.MOORECHIP_ODIN_PRODUCT_ID
import dev.anais.tshop.MOORECHIP_VENDOR_ID
import dev.anais.tshop.MOORECHIP_XBOX_PRODUCT_ID
import dev.anais.tshop.SOURCE_DEFAULT
import dev.anais.tshop.SOURCE_MOORECHIP_NINTENDO
import dev.anais.tshop.SOURCE_MOORECHIP_XBOX
import java.io.File

internal data class CommittedFileRecord(
    val destPath: String,
    val content: String,
    val fileMode: String,
    val dirMode: String?,
)

internal data class InstalledFileRecord(
    val packageName: String,
    val targetUid: Int,
    val sourcePath: String,
    val destPath: String,
    val fileMode: String,
    val dirMode: String?,
)

internal class RecordingRootFs(
    private val existingSavePaths: Set<String> = emptySet(),
) : RootFs {
    val forceStoppedPackages = mutableListOf<String>()
    val allowedAppOps = mutableListOf<Pair<String, String>>()
    val grantedPermissions = mutableListOf<Pair<String, String>>()
    val saveProbeCalls = mutableListOf<List<String>>()
    val committedFiles = LinkedHashMap<String, CommittedFileRecord>()
    val installedFiles = mutableListOf<InstalledFileRecord>()

    override fun forceStop(packageName: String): Boolean {
        forceStoppedPackages.add(packageName)
        return true
    }

    override fun commitFiles(
        packageName: String,
        targetUid: Int,
        stagedFiles: List<StagedFile>,
    ): Boolean {
        for (staged in stagedFiles) {
            val content = staged.localFile.readText(Charsets.UTF_8)
            committedFiles[staged.destPath] = CommittedFileRecord(
                destPath = staged.destPath,
                content = content,
                fileMode = staged.fileMode,
                dirMode = staged.dirMode,
            )
            runCatching { staged.localFile.delete() }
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
        installedFiles.add(
            InstalledFileRecord(
                packageName = packageName,
                targetUid = targetUid,
                sourcePath = sourcePath,
                destPath = destPath,
                fileMode = fileMode,
                dirMode = dirMode,
            ),
        )
        return true
    }

    override fun grantPermission(packageName: String, permission: String): Boolean {
        grantedPermissions.add(packageName to permission)
        return true
    }

    override fun allowAppOp(packageName: String, op: String): Boolean {
        allowedAppOps.add(packageName to op)
        return true
    }

    override fun anyPathHasFiles(
        paths: List<String>,
        ignoreNames: Set<String>,
    ): Boolean {
        saveProbeCalls.add(paths)
        return paths.any { it in existingSavePaths }
    }

    override fun readFileIfExists(path: String): String? = null

    fun contentOf(destPath: String): String? = committedFiles[destPath]?.content
}

internal class RecordingSafGranter : SafGranter {
    val granted = mutableListOf<Pair<String, String>>()

    override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean {
        granted.add(targetPackage to treeUri)
        return true
    }

    fun urisFor(packageName: String): List<String> =
        granted.filter { it.first == packageName }.map { it.second }
}

internal object TestNoOpHttpClient : AutoConfigHttpClient {
    override fun downloadToFile(url: String, destFile: File, timeoutMs: Int): Boolean = true
}

internal fun aynThorOdinProfile(): DeviceProfile =
    DeviceProfile(
        capabilities = setOf(CAPABILITY_AYN_THOR, CAPABILITY_DUAL_SCREEN, CAPABILITY_HIGH_RAM),
        controllerLayout = ControllerLayoutSnapshot(
            glyphMode = GLYPH_MODE_DIRECT,
            source = SOURCE_MOORECHIP_NINTENDO,
            builtInDisconnected = false,
            hasAttachedController = true,
            requiresController = false,
        ),
        activeGamepad = GamepadDeviceInfo(
            name = "Odin Controller",
            descriptor = "215005827afddf4e97a68b3679bcdfdf7635af91",
            vendorId = MOORECHIP_VENDOR_ID,
            productId = MOORECHIP_ODIN_PRODUCT_ID,
            controllerNumber = 1,
            hasLTriggerAxis = false,
            hasRTriggerAxis = false,
            hasBrakeAxis = true,
            hasGasAxis = true,
        ),
        displays = listOf(
            DisplayProfile(displayId = 0, widthPx = 1920, heightPx = 1080, densityDpi = 420, isPrimary = true),
            DisplayProfile(displayId = 2, widthPx = 1280, heightPx = 720, densityDpi = 320, isPrimary = false),
        ),
        socModel = "SM8550",
        gpuVendor = "Qualcomm",
        gpuRenderer = "Adreno 740",
        manufacturer = "AYN",
        model = "AYN Thor",
        board = "kalama",
    )

internal fun aynThorXboxProfile(): DeviceProfile =
    DeviceProfile(
        capabilities = setOf(CAPABILITY_AYN_THOR, CAPABILITY_DUAL_SCREEN, CAPABILITY_HIGH_RAM),
        controllerLayout = ControllerLayoutSnapshot(
            glyphMode = GLYPH_MODE_SWAPPED,
            source = SOURCE_MOORECHIP_XBOX,
            builtInDisconnected = false,
            hasAttachedController = true,
            requiresController = false,
        ),
        activeGamepad = GamepadDeviceInfo(
            name = "Xbox Wireless Controller",
            descriptor = "6dc63f813a1022bc62973a1a4c664c4c53b1c2c3",
            vendorId = MOORECHIP_VENDOR_ID,
            productId = MOORECHIP_XBOX_PRODUCT_ID,
            controllerNumber = 1,
            hasLTriggerAxis = true,
            hasRTriggerAxis = true,
            hasBrakeAxis = true,
            hasGasAxis = true,
        ),
        displays = listOf(
            DisplayProfile(displayId = 0, widthPx = 1920, heightPx = 1080, densityDpi = 420, isPrimary = true),
            DisplayProfile(displayId = 2, widthPx = 1280, heightPx = 720, densityDpi = 320, isPrimary = false),
        ),
        socModel = "SM8550",
        gpuVendor = "Qualcomm",
        gpuRenderer = "Adreno 740",
        manufacturer = "AYN",
        model = "AYN Thor",
        board = "kalama",
    )

internal fun genericSingleScreenProfile(activeGamepad: GamepadDeviceInfo? = null): DeviceProfile =
    DeviceProfile(
        capabilities = emptySet(),
        controllerLayout = ControllerLayoutSnapshot(
            glyphMode = GLYPH_MODE_DIRECT,
            source = SOURCE_DEFAULT,
            builtInDisconnected = false,
            hasAttachedController = true,
            requiresController = false,
        ),
        activeGamepad = activeGamepad,
        displays = listOf(
            DisplayProfile(displayId = 0, widthPx = 1920, heightPx = 1080, densityDpi = 400, isPrimary = true),
        ),
        socModel = null,
        gpuVendor = null,
        gpuRenderer = null,
        manufacturer = "Generic",
        model = "Rooted Handheld",
        board = "generic",
    )

internal fun testPostConfigContext(
    packageName: String,
    device: DeviceProfile,
    romsRoot: File,
    cacheDir: File,
    root: RecordingRootFs,
    saf: RecordingSafGranter,
    volumeId: String = PRIMARY_VOLUME_ID,
    versionCode: Long = 100L,
    versionName: String = "1.0.0",
    targetUid: Int = 10150,
): PostConfigContext =
    PostConfigContext(
        packageName = packageName,
        versionCode = versionCode,
        versionName = versionName,
        targetUid = targetUid,
        device = device,
        storage = RomStorageContext(
            romsRootPath = romsRoot.absolutePath,
            romsVolumeId = volumeId,
        ),
        root = root,
        saf = saf,
        http = TestNoOpHttpClient,
        cacheDir = cacheDir,
    )
