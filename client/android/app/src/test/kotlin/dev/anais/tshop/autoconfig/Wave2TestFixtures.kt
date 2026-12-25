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
import org.w3c.dom.Document
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

internal data class Wave2CommittedFileRecord(
    val packageName: String,
    val targetUid: Int,
    val destPath: String,
    val fileMode: String,
    val dirMode: String?,
    val bytes: ByteArray,
) {
    val text: String
        get() = bytes.toString(Charsets.UTF_8)
}

internal data class Wave2InstalledFileRecord(
    val packageName: String,
    val targetUid: Int,
    val sourcePath: String,
    val destPath: String,
    val fileMode: String,
    val dirMode: String?,
)

internal class Wave2RecordingRootFs(
    private val existingSavePaths: Set<String> = emptySet(),
) : RootFs {
    val forceStoppedPackages = mutableListOf<String>()
    val grantedPermissions = mutableListOf<Pair<String, String>>()
    val allowedAppOps = mutableListOf<Pair<String, String>>()
    val committedFiles = mutableListOf<Wave2CommittedFileRecord>()
    val installedFiles = mutableListOf<Wave2InstalledFileRecord>()
    val probedSavePathBatches = mutableListOf<List<String>>()

    fun fileText(destPath: String): String? =
        committedFiles.lastOrNull { it.destPath == destPath }?.text

    fun fileBytes(destPath: String): ByteArray? =
        committedFiles.lastOrNull { it.destPath == destPath }?.bytes

    fun fileRecord(destPath: String): Wave2CommittedFileRecord? =
        committedFiles.lastOrNull { it.destPath == destPath }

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
            committedFiles.add(
                Wave2CommittedFileRecord(
                    packageName = packageName,
                    targetUid = targetUid,
                    destPath = staged.destPath,
                    fileMode = staged.fileMode,
                    dirMode = staged.dirMode,
                    bytes = staged.localFile.readBytes(),
                ),
            )
            staged.localFile.delete()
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
            Wave2InstalledFileRecord(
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

    override fun anyPathHasFiles(paths: List<String>, ignoreNames: Set<String>): Boolean {
        probedSavePathBatches.add(paths)
        return paths.any { it in existingSavePaths }
    }

    override fun readFileIfExists(path: String): String? = null
}

internal class Wave2RecordingSafGranter : SafGranter {
    val grants = mutableListOf<Pair<String, String>>()

    override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean {
        grants.add(targetPackage to treeUri)
        return true
    }
}

internal object Wave2NoOpHttpClient : AutoConfigHttpClient {
    override fun downloadToFile(url: String, destFile: File, timeoutMs: Int): Boolean = true
}

internal fun thorOdinDevice(): DeviceProfile =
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

internal fun thorXboxDevice(): DeviceProfile =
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

internal fun genericSingleScreenDevice(): DeviceProfile =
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
        displays = listOf(DisplayProfile(0, 1920, 1080, 420, true)),
        socModel = null,
        gpuVendor = null,
        gpuRenderer = null,
        manufacturer = "Generic",
        model = "Handheld",
        board = "generic",
    )

internal fun wave2Context(
    packageName: String,
    romsRoot: File,
    cacheDir: File,
    device: DeviceProfile,
    root: Wave2RecordingRootFs = Wave2RecordingRootFs(),
    saf: Wave2RecordingSafGranter = Wave2RecordingSafGranter(),
    volumeId: String = PRIMARY_VOLUME_ID,
): PostConfigContext =
    PostConfigContext(
        packageName = packageName,
        versionCode = 100L,
        versionName = "1.0.0",
        targetUid = 10234,
        device = device,
        storage = RomStorageContext(
            romsRootPath = romsRoot.absolutePath,
            romsVolumeId = volumeId,
        ),
        root = root,
        saf = saf,
        http = Wave2NoOpHttpClient,
        cacheDir = cacheDir,
    )

internal fun parseXml(xml: String): Document {
    val factory = DocumentBuilderFactory.newInstance()
    return factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
}
