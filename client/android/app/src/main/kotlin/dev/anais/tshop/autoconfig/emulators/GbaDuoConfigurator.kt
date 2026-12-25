package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.DeviceProfile
import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_L1
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_L2
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_R1
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_R2
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_SELECT
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_START
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.StagedFile
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val CONFIGURATOR_ID = "gba-duo"
private const val PACKAGE_GBA_DUO = "com.khumam.gbaduo"
private const val SHARED_PREFS_DIR = "/data/data/$PACKAGE_GBA_DUO/shared_prefs"
private const val LIBRARY_PREFS_PATH = "$SHARED_PREFS_DIR/library.xml"
private const val SAVE_FOLDER_PREFS_PATH = "$SHARED_PREFS_DIR/save_folder.xml"
private const val CONTROLS_PREFS_PATH = "$SHARED_PREFS_DIR/controls.xml"
private const val COMPANION_PREFS_PATH = "$SHARED_PREFS_DIR/companion.xml"
private const val SHARED_PREFS_FILE_MODE = "0660"
private const val KEYCODE_DPAD_UP = 19
private const val KEYCODE_DPAD_DOWN = 20
private const val KEYCODE_DPAD_LEFT = 21
private const val KEYCODE_DPAD_RIGHT = 22

private val EXISTING_SAVE_PATHS: List<String> = listOf(
    "/data/data/$PACKAGE_GBA_DUO/files/saves",
    "/sdcard/Android/data/$PACKAGE_GBA_DUO/files/saves",
)

/**
 * Auto-configurator for GBADuo (`com.khumam.gbaduo`).
 *
 * SAF-only (no legacy storage permissions declared): grants persisted SAF tree
 * URIs for `<ROMs>/gba` and `<ROMs>/gba/saves` (unless pre-existing saves are
 * found), hides the touch overlay, writes built-in gamepad & EmuDeck hotkey
 * mappings, and enables companion dual-screen mode on dual-screen handhelds.
 */
class GbaDuoConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_GBA_DUO

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)

        val gba = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.GBA,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, gba.safTreeUri)) {
            warnings.add("Failed to grant SAF URI for ${gba.posixPath}")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(EXISTING_SAVE_PATHS)
        val gbaSavesTreeUri = if (hasExistingSaves) {
            null
        } else {
            val systemFolderName = File(gba.posixPath).name
            val gbaSaves = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$systemFolderName/saves",
                createIfMissing = true,
            )
            if (!context.saf.grantPersistableTreeUri(pkg, gbaSaves.safTreeUri)) {
                warnings.add("Failed to grant SAF URI for ${gbaSaves.posixPath}")
            }
            gbaSaves.safTreeUri
        }

        val stagedFiles = mutableListOf<StagedFile>()
        stagedFiles.add(
            StagedFile(
                localFile = stageTextFile(
                    context.cacheDir,
                    "gbaduo_library_",
                    buildGbaDuoLibraryXml(gba.safTreeUri),
                ),
                destPath = LIBRARY_PREFS_PATH,
                fileMode = SHARED_PREFS_FILE_MODE,
            ),
        )

        if (gbaSavesTreeUri != null) {
            stagedFiles.add(
                StagedFile(
                    localFile = stageTextFile(
                        context.cacheDir,
                        "gbaduo_save_folder_",
                        buildGbaDuoSaveFolderXml(gbaSavesTreeUri),
                    ),
                    destPath = SAVE_FOLDER_PREFS_PATH,
                    fileMode = SHARED_PREFS_FILE_MODE,
                ),
            )
        }

        stagedFiles.add(
            StagedFile(
                localFile = stageTextFile(
                    context.cacheDir,
                    "gbaduo_controls_",
                    buildGbaDuoControlsXml(context.device),
                ),
                destPath = CONTROLS_PREFS_PATH,
                fileMode = SHARED_PREFS_FILE_MODE,
            ),
        )

        if (context.device.isDualScreen) {
            stagedFiles.add(
                StagedFile(
                    localFile = stageTextFile(
                        context.cacheDir,
                        "gbaduo_companion_",
                        buildGbaDuoCompanionXml(),
                    ),
                    destPath = COMPANION_PREFS_PATH,
                    fileMode = SHARED_PREFS_FILE_MODE,
                ),
            )
        }

        val committed = context.root.commitFiles(
            packageName = pkg,
            targetUid = context.targetUid,
            stagedFiles = stagedFiles,
        )
        if (!committed) {
            warnings.add("Failed to commit GBADuo SharedPreferences")
        }

        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = if (committed) {
                "Configured GBADuo for ${gba.posixPath}"
            } else {
                "Failed to write GBADuo configuration"
            },
            warnings = warnings,
        )
    }
}

internal fun buildGbaDuoLibraryXml(gbaTreeUri: String): String {
    val uriJsonArray = "[\"${jsonEscape(gbaTreeUri)}\"]"
    return buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <string name=\"folder_uris\">${xmlTextEscape(uriJsonArray)}</string>")
        appendLine("    <string name=\"folder_uri\">${xmlTextEscape(gbaTreeUri)}</string>")
        appendLine("</map>")
    }
}

internal fun buildGbaDuoSaveFolderXml(savesTreeUri: String): String =
    buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <string name=\"tree_uri\">${xmlTextEscape(savesTreeUri)}</string>")
        appendLine("</map>")
    }

internal fun buildGbaDuoControlsSchemeJson(device: DeviceProfile): String {
    val face = device.faceButtons
    return buildString {
        append("{")
        append("\"version\":1,")
        append("\"profiles\":{")
        append("\"builtin\":{")
        append("\"hotkey\":$KEYCODE_BUTTON_SELECT,")
        append("\"buttons\":{")
        append("\"A\":${face.east},")
        append("\"B\":${face.south},")
        append("\"L\":$KEYCODE_BUTTON_L1,")
        append("\"R\":$KEYCODE_BUTTON_R1,")
        append("\"START\":$KEYCODE_BUTTON_START,")
        append("\"SELECT\":$KEYCODE_BUTTON_SELECT,")
        append("\"UP\":$KEYCODE_DPAD_UP,")
        append("\"DOWN\":$KEYCODE_DPAD_DOWN,")
        append("\"LEFT\":$KEYCODE_DPAD_LEFT,")
        append("\"RIGHT\":$KEYCODE_DPAD_RIGHT")
        append("},")
        append("\"actions\":{")
        append("\"QUICK_SAVE\":{\"key\":$KEYCODE_BUTTON_R1,\"hotkey\":true},")
        append("\"QUICK_LOAD\":{\"key\":$KEYCODE_BUTTON_L1,\"hotkey\":true},")
        append("\"FAST_FORWARD\":{\"key\":$KEYCODE_BUTTON_R2,\"hotkey\":true},")
        append("\"REWIND\":{\"key\":$KEYCODE_BUTTON_L2,\"hotkey\":true}")
        append("}")
        append("}")
        append("}")
        append("}")
    }
}

internal fun buildGbaDuoControlsXml(device: DeviceProfile): String {
    val schemeJson = buildGbaDuoControlsSchemeJson(device)
    return buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <boolean name=\"touch_overlay\" value=\"false\" />")
        appendLine("    <string name=\"scheme\">${xmlTextEscape(schemeJson)}</string>")
        appendLine("</map>")
    }
}

internal fun buildGbaDuoCompanionXml(): String =
    buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <string name=\"mode\">active</string>")
        appendLine("</map>")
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
