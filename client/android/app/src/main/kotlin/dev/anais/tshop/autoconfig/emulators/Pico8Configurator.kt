package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.StagedFile
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val CONFIGURATOR_ID = "pico8"
private const val PACKAGE_PICO8 = "io.wip.pico8"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
private const val FILES_DIR = "/data/data/$PACKAGE_PICO8/files"
private const val DONT_ASK_STORAGE_PATH = "$FILES_DIR/dont-ask-for-storage"
private const val SETTINGS_CFG_PATH = "$FILES_DIR/settings.cfg"

private val EXISTING_SAVE_PATHS: List<String> = listOf(
    "/data/data/$PACKAGE_PICO8/files/cdata",
    "/sdcard/Documents/pico8/cdata",
)

/**
 * Auto-configurator for PICO-8 Native (`io.wip.pico8`).
 *
 * Grants `MANAGE_EXTERNAL_STORAGE`, suppresses the first-run storage prompt via
 * the `dont-ask-for-storage` sentinel, sets `controls_mode=0` (auto-hide touch
 * controls when a controller is connected), and points `custom_root_path` at
 * `<ROMs>/pico8` when no pre-existing `cdata` saves exist.
 */
class Pico8Configurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_PICO8

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)
        if (!context.root.allowAppOp(pkg, APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to allow $APPOP_MANAGE_EXTERNAL_STORAGE")
        }

        val pico8 = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.PICO8,
            createIfMissing = true,
        )

        val hasExistingSaves = context.root.anyPathHasFiles(EXISTING_SAVE_PATHS)
        val customRootPath = if (hasExistingSaves) null else pico8.posixPath

        val stagedFiles = listOf(
            StagedFile(
                localFile = stageTextFile(context.cacheDir, "pico8_sentinel_", ""),
                destPath = DONT_ASK_STORAGE_PATH,
            ),
            StagedFile(
                localFile = stageTextFile(
                    context.cacheDir,
                    "pico8_settings_",
                    buildPico8SettingsCfg(customRootPath),
                ),
                destPath = SETTINGS_CFG_PATH,
            ),
        )

        val committed = context.root.commitFiles(
            packageName = pkg,
            targetUid = context.targetUid,
            stagedFiles = stagedFiles,
        )
        if (!committed) {
            warnings.add("Failed to commit PICO-8 configuration files")
        }

        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = if (committed) {
                "Configured PICO-8 (${if (customRootPath != null) "root $customRootPath" else "kept existing cdata"})"
            } else {
                "Failed to write PICO-8 configuration"
            },
            warnings = warnings,
        )
    }
}

internal fun buildPico8SettingsCfg(customRootPath: String?): String =
    buildString {
        appendLine("[settings]")
        if (customRootPath != null) {
            appendLine("custom_root_path=\"${godotStringEscape(customRootPath)}\"")
        }
        appendLine("controls_mode=0")
    }

private fun godotStringEscape(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

private fun stageTextFile(cacheDir: File, prefix: String, content: String): File {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val tempFile = File.createTempFile(prefix, ".tmp", cacheDir)
    tempFile.writeText(content, Charsets.UTF_8)
    return tempFile
}
