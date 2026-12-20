package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.StagedFile
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val CONFIGURATOR_ID = "armsx3"
private const val PACKAGE_ARMSX3 = "com.armsx3"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
// Verified literal SharedPreferences filename used by ARMSX3 upstream.
private const val PREFS_PATH = "/data/data/$PACKAGE_ARMSX3/shared_prefs/ARMSX2.xml"
private const val SHARED_PREFS_FILE_MODE = "0660"

private val EXISTING_SAVE_PATHS: List<String> = listOf(
    "/sdcard/Android/data/$PACKAGE_ARMSX3/files/config/dev_hdd0/home/00000001/savedata",
    "/storage/emulated/0/ARMSX3/config/dev_hdd0/home/00000001/savedata",
)

/**
 * Auto-configurator for ARMSX3 (`com.armsx3`).
 *
 * Grants `MANAGE_EXTERNAL_STORAGE` and persisted SAF tree URIs for `<ROMs>/ps3`
 * and `<ROMs>/ps3/saves`, marks onboarding complete, hides touch controls,
 * routes all controllers to Player 1, and redirects `systemDir` unless
 * pre-existing savedata is found.
 */
class Armsx3Configurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_ARMSX3

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)
        if (!context.root.allowAppOp(pkg, APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to allow $APPOP_MANAGE_EXTERNAL_STORAGE")
        }

        val ps3 = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.PS3,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, ps3.safTreeUri)) {
            warnings.add("Failed to grant SAF URI for ${ps3.posixPath}")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(EXISTING_SAVE_PATHS)
        val systemDir = if (hasExistingSaves) {
            null
        } else {
            val systemFolderName = File(ps3.posixPath).name
            val ps3Saves = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$systemFolderName/saves",
                createIfMissing = true,
            )
            if (!context.saf.grantPersistableTreeUri(pkg, ps3Saves.safTreeUri)) {
                warnings.add("Failed to grant SAF URI for ${ps3Saves.posixPath}")
            }
            ps3Saves.posixPath
        }

        val prefsXml = buildArmsx3PrefsXml(
            romsPath = ps3.posixPath,
            systemDir = systemDir,
        )
        val committed = context.root.commitFiles(
            packageName = pkg,
            targetUid = context.targetUid,
            stagedFiles = listOf(
                StagedFile(
                    localFile = stageTextFile(context.cacheDir, "armsx3_prefs_", prefsXml),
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
                "Configured ARMSX3 for ${ps3.posixPath}"
            } else {
                "Failed to write ARMSX3 configuration"
            },
            warnings = warnings,
        )
    }
}

internal fun buildArmsx3PrefsXml(
    romsPath: String,
    systemDir: String?,
): String {
    val romsDirsJson = "[\"${jsonEscape(romsPath)}\"]"
    return buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <boolean name=\"setupComplete\" value=\"true\" />")
        appendLine("    <string name=\"romsDirs\">${xmlTextEscape(romsDirsJson)}</string>")
        if (systemDir != null) {
            appendLine("    <string name=\"systemDir\">${xmlTextEscape(systemDir)}</string>")
        }
        appendLine("    <float name=\"touch.opacity\" value=\"0.0\" />")
        appendLine("    <boolean name=\"pad_router_all_p1\" value=\"true\" />")
        appendLine("</map>")
    }
}

private fun jsonEscape(value: String): String =
    buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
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
