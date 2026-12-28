package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.StagedFile
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val CONFIGURATOR_ID = "vita3k"
private const val PACKAGE_VITA3K_PLUS = "org.vita3kplus.emulator"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
private const val CONFIG_YML_PATH =
    "/sdcard/Android/data/$PACKAGE_VITA3K_PLUS/files/vita/config.yml"
private const val OVERLAY_PREFS_PATH =
    "/data/data/$PACKAGE_VITA3K_PLUS/shared_prefs/overlay_settings.xml"
private const val SHARED_PREFS_FILE_MODE = "0660"

private val EXISTING_SAVE_PATHS: List<String> = listOf(
    "/sdcard/Android/data/$PACKAGE_VITA3K_PLUS/files/vita/ux0/user/00/savedata",
    "/sdcard/Android/data/$PACKAGE_VITA3K_PLUS/files/ux0/user/00/savedata",
)

/**
 * Auto-configurator for Vita3K+ (`org.vita3kplus.emulator`).
 *
 * Grants `MANAGE_EXTERNAL_STORAGE`, skips initial setup and welcome dialogs,
 * redirects `pref-path` into `<ROMs>/psvita/saves/` when no pre-existing saves
 * are detected, and hides the on-screen touch overlay when a controller is
 * attached.
 */
class Vita3kConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_VITA3K_PLUS

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)
        if (!context.root.allowAppOp(pkg, APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to allow $APPOP_MANAGE_EXTERNAL_STORAGE")
        }

        val psvita = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.PSVITA,
            createIfMissing = true,
        )

        val hasExistingSaves = context.root.anyPathHasFiles(EXISTING_SAVE_PATHS)
        val savesPath = if (hasExistingSaves) {
            null
        } else {
            val systemFolderName = File(psvita.posixPath).name
            context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$systemFolderName/saves",
                createIfMissing = true,
            ).posixPath
        }

        val configYml = buildVita3kConfigYml(savesPath)
        val overlayXml = buildVita3kOverlaySettingsXml()

        // Vita3K+ 1.4 AppNavigation checks AppStorage before reading native config.yml.
        val stagedFiles = listOf(
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "vita3k_app_",
                content = renderSharedPrefsXml(listOf(SharedPrefEntry.BoolPref("initial_setup_completed", true))),
                destPath = privatePrefsPath(pkg, "vita3k_app"),
                fileMode = SHARED_PREFS_FILE_MODE,
            ),
            StagedFile(
                localFile = stageTextFile(context.cacheDir, "vita3k_config_", configYml),
                destPath = CONFIG_YML_PATH,
            ),
            StagedFile(
                localFile = stageTextFile(context.cacheDir, "vita3k_overlay_", overlayXml),
                destPath = OVERLAY_PREFS_PATH,
                fileMode = SHARED_PREFS_FILE_MODE,
            ),
        )

        val committed = context.root.commitFiles(
            packageName = pkg,
            targetUid = context.targetUid,
            stagedFiles = stagedFiles,
        )
        if (!committed) {
            warnings.add("Failed to commit Vita3K+ configuration files")
        }

        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = if (committed) {
                "Configured Vita3K+ (${if (savesPath != null) "saves at $savesPath" else "kept existing saves"})"
            } else {
                "Failed to write Vita3K+ configuration"
            },
            warnings = warnings,
        )
    }
}

internal fun buildVita3kConfigYml(savesPath: String?): String =
    buildString {
        appendLine("initial-setup: true")
        appendLine("show-welcome: false")
        appendLine("user-id: \"00\"")
        if (savesPath != null) {
            val normalized = "${savesPath.trimEnd('/')}/"
            appendLine("pref-path: \"${yamlDoubleQuoteEscape(normalized)}\"")
        }
    }

internal fun buildVita3kOverlaySettingsXml(): String =
    buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <boolean name=\"global:config:hide_overlay_on_controller\" value=\"true\" />")
        appendLine("    <int name=\"global:config:overlay_mask\" value=\"0\" />")
        appendLine("</map>")
    }

private fun yamlDoubleQuoteEscape(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

private fun stageTextFile(cacheDir: File, prefix: String, content: String): File {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val tempFile = File.createTempFile(prefix, ".tmp", cacheDir)
    tempFile.writeText(content, Charsets.UTF_8)
    return tempFile
}
