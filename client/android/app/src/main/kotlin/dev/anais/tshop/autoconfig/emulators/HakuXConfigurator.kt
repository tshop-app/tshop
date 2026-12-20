package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.ResolvedFolder
import dev.anais.tshop.autoconfig.RomStorageContext
import dev.anais.tshop.autoconfig.StagedFile
import java.io.File

private const val CONFIGURATOR_ID = "haku-x"
private const val PACKAGE_HAKU_X = "com.rfandango.haku_x"
private const val XBOX_SUBFOLDER = "xbox"
private const val PREFS_PATH = "/data/data/$PACKAGE_HAKU_X/shared_prefs/x1box_prefs.xml"
private const val FILES_DIR = "/data/data/$PACKAGE_HAKU_X/files"
private const val MCPX_DEST_PATH = "$FILES_DIR/mcpx_1.0.bin"
private const val FLASH_DEST_PATH = "$FILES_DIR/flash.bin"
private const val HDD_DEST_PATH = "$FILES_DIR/hdd.img"
private const val SHARED_PREFS_FILE_MODE = "0660"

private val MCPX_CANDIDATES: Array<String> = arrayOf("mcpx.bin", "mcpx_1.0.bin")
private val FLASH_CANDIDATES: Array<String> = arrayOf(
    "flash.bin",
    "Complex_4627v1.03.bin",
    "4627_debug.bin",
)
private val HDD_CANDIDATES: Array<String> = arrayOf("hdd.img", "xbox_hdd.qcow2")
private val EXISTING_HDD_PATHS: List<String> = listOf(
    HDD_DEST_PATH,
    "/sdcard/Android/data/$PACKAGE_HAKU_X/files/hdd.img",
)

/**
 * Auto-configurator for hakuX (`com.rfandango.haku_x`).
 *
 * SAF-only (no legacy storage permissions declared): grants a persisted SAF
 * tree URI for `<ROMs>/xbox`, writes `x1box_prefs.xml`, and installs optional
 * user-supplied MCPX ROM, flash BIOS, and HDD image files when present in the
 * BIOS folder without overwriting any existing HDD image.
 */
class HakuXConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_HAKU_X

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)

        val xbox = resolveCaseInsensitiveSubfolder(context.storage, XBOX_SUBFOLDER)
        if (!context.saf.grantPersistableTreeUri(pkg, xbox.safTreeUri)) {
            warnings.add("Failed to grant SAF URI for ${xbox.posixPath}")
        }

        val mcpxPath = installOptionalBiosFile(
            context = context,
            candidates = MCPX_CANDIDATES,
            destPath = MCPX_DEST_PATH,
            warnings = warnings,
        )
        val flashPath = installOptionalBiosFile(
            context = context,
            candidates = FLASH_CANDIDATES,
            destPath = FLASH_DEST_PATH,
            warnings = warnings,
        )
        val hasExistingHdd = context.root.anyPathHasFiles(EXISTING_HDD_PATHS)
        val hddPath = if (hasExistingHdd) {
            null
        } else {
            installOptionalBiosFile(
                context = context,
                candidates = HDD_CANDIDATES,
                destPath = HDD_DEST_PATH,
                warnings = warnings,
            )
        }

        val prefsXml = buildHakuXPrefsXml(
            xboxTreeUri = xbox.safTreeUri,
            mcpxPath = mcpxPath,
            flashPath = flashPath,
            hddPath = hddPath,
        )

        val committed = context.root.commitFiles(
            packageName = pkg,
            targetUid = context.targetUid,
            stagedFiles = listOf(
                StagedFile(
                    localFile = stageTextFile(context.cacheDir, "hakux_prefs_", prefsXml),
                    destPath = PREFS_PATH,
                    fileMode = SHARED_PREFS_FILE_MODE,
                ),
            ),
        )
        if (!committed) {
            warnings.add("Failed to commit $PREFS_PATH")
        }

        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = if (committed) {
                "Configured hakuX for ${xbox.posixPath}"
            } else {
                "Failed to write hakuX configuration"
            },
            warnings = warnings,
        )
    }
}

internal fun buildHakuXPrefsXml(
    xboxTreeUri: String,
    mcpxPath: String?,
    flashPath: String?,
    hddPath: String?,
): String =
    buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <boolean name=\"setup_complete\" value=\"true\" />")
        appendLine("    <boolean name=\"previous_version_migrated\" value=\"true\" />")
        appendLine("    <string name=\"gamesFolders\">${xmlTextEscape(xboxTreeUri)}</string>")
        appendLine("    <string name=\"gamesFolderUri\">${xmlTextEscape(xboxTreeUri)}</string>")
        if (mcpxPath != null) {
            appendLine("    <string name=\"mcpxPath\">${xmlTextEscape(mcpxPath)}</string>")
        }
        if (flashPath != null) {
            appendLine("    <string name=\"flashPath\">${xmlTextEscape(flashPath)}</string>")
        }
        if (hddPath != null) {
            appendLine("    <string name=\"hddPath\">${xmlTextEscape(hddPath)}</string>")
        }
        appendLine("</map>")
    }

private fun installOptionalBiosFile(
    context: PostConfigContext,
    candidates: Array<String>,
    destPath: String,
    warnings: MutableList<String>,
): String? {
    val found = context.storage.bios.findFile(*candidates) ?: return null
    val installed = context.root.installFileIntoPackage(
        packageName = context.packageName,
        targetUid = context.targetUid,
        sourcePath = found.absolutePath,
        destPath = destPath,
    )
    if (!installed) {
        warnings.add("Failed to install ${found.name}")
        return null
    }
    return destPath
}

private fun resolveCaseInsensitiveSubfolder(
    storage: RomStorageContext,
    canonicalName: String,
): ResolvedFolder {
    val rootDir = File(storage.romsRootPath)
    val existingDirs = rootDir.listFiles()
        .orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
    val matchedName = existingDirs.firstOrNull { it.name == canonicalName }?.name
        ?: existingDirs
            .filter { it.name.equals(canonicalName, ignoreCase = true) }
            .sortedBy { it.name }
            .firstOrNull()
            ?.name
        ?: canonicalName
    return storage.resolver.resolveSubfolder(
        romsRootPath = storage.romsRootPath,
        volumeId = storage.romsVolumeId,
        relativeSubpath = matchedName,
        createIfMissing = true,
    )
}

private fun xmlTextEscape(value: String): String =
    value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

private fun stageTextFile(cacheDir: File, prefix: String, content: String): File {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val tempFile = File.createTempFile(prefix, ".tmp", cacheDir)
    tempFile.writeText(content, Charsets.UTF_8)
    return tempFile
}
