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
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val EDEN_CONFIGURATOR_ID = "eden"
private const val EDEN_PACKAGE = "dev.eden.eden_emulator"
private const val EDEN_DUO_PACKAGE = "dev.igawa6.edenduo"
private const val EDEN_DUAL_SCREEN_DEBUG_PACKAGE = "dev.eden.eden_emulator.dualscreen.debug"
private const val EDEN_DUO_DUAL_SCREEN_PREFS_NAME = "eden_duo_dual_screen"
private const val DUAL_SCREEN_MODE_PHYSICAL = 0

private val EDEN_PACKAGES: Set<String> = setOf(
    EDEN_PACKAGE,
    EDEN_DUO_PACKAGE,
    EDEN_DUAL_SCREEN_DEBUG_PACKAGE,
)

/**
 * Post-install configurator for the Eden Nintendo Switch emulator family
 * (`dev.eden.eden_emulator`, `dev.igawa6.edenduo`,
 * `dev.eden.eden_emulator.dualscreen.debug`).
 */
class EdenConfigurator : EmulatorConfigurator {
    override val id: String = EDEN_CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName in EDEN_PACKAGES

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)
        if (!context.root.allowAppOp(pkg, NintendoConstants.APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to grant MANAGE_EXTERNAL_STORAGE to $pkg")
        }

        val switchFolder = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.SWITCH,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, switchFolder.safTreeUri)) {
            warnings.add("Failed to grant SAF URI for ${switchFolder.posixPath}")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(
            paths = existingSaveProbePaths(pkg),
            ignoreNames = SAVE_CHECK_IGNORE_NAMES,
        )

        val nandPosixPath: String?
        val sdmcPosixPath: String?
        if (!hasExistingSaves) {
            val switchDirName = File(switchFolder.posixPath).name
            val nandFolder = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$switchDirName/saves/nand",
                createIfMissing = true,
            )
            val sdmcFolder = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$switchDirName/saves/sdmc",
                createIfMissing = true,
            )
            nandPosixPath = nandFolder.posixPath
            sdmcPosixPath = sdmcFolder.posixPath
        } else {
            nandPosixPath = null
            sdmcPosixPath = null
        }

        val prefsXml = buildPreferencesXml(switchFolder.safTreeUri)
        val configIni = buildConfigIni(
            device = context.device,
            nandDirectory = nandPosixPath,
            sdmcDirectory = sdmcPosixPath,
        )

        val stagedFiles = mutableListOf(
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "eden_prefs_",
                content = prefsXml,
                destPath = privatePrefsPath(pkg),
                fileMode = NintendoConstants.SHARED_PREFS_FILE_MODE,
                dirMode = NintendoConstants.SHARED_PREFS_DIR_MODE,
            ),
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "eden_config_",
                content = configIni,
                destPath = externalFilesPath(pkg, "config/config.ini"),
                fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
            ),
        )

        if (pkg == EDEN_DUO_PACKAGE && context.device.isDualScreen) {
            stagedFiles.add(
                stageTextFile(
                    cacheDir = context.cacheDir,
                    prefix = "eden_duo_ds_",
                    content = buildEdenDuoDualScreenPrefsXml(),
                    destPath = privatePrefsPath(pkg, EDEN_DUO_DUAL_SCREEN_PREFS_NAME),
                    fileMode = NintendoConstants.SHARED_PREFS_FILE_MODE,
                    dirMode = NintendoConstants.SHARED_PREFS_DIR_MODE,
                ),
            )
        }

        val committed = context.root.commitFiles(pkg, context.targetUid, stagedFiles)
        if (!committed) {
            warnings.add("Failed to commit Eden configuration files for $pkg")
        }

        val switchKeys = context.storage.bios.findSwitchKeys()
        if (switchKeys != null) {
            if (!context.root.installFileIntoPackage(
                    packageName = pkg,
                    targetUid = context.targetUid,
                    sourcePath = switchKeys.prodKeys.absolutePath,
                    destPath = externalFilesPath(pkg, "keys/prod.keys"),
                    fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
                )
            ) {
                warnings.add("Failed to install prod.keys for $pkg")
            }
            val titleKeys = switchKeys.titleKeys
            if (titleKeys != null) {
                if (!context.root.installFileIntoPackage(
                        packageName = pkg,
                        targetUid = context.targetUid,
                        sourcePath = titleKeys.absolutePath,
                        destPath = externalFilesPath(pkg, "keys/title.keys"),
                        fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
                    )
                ) {
                    warnings.add("Failed to install title.keys for $pkg")
                }
            }
        }

        val saveNote = if (nandPosixPath != null) "co-located saves" else "existing saves preserved"
        val keysNote = if (switchKeys != null) "keys installed" else "no keys"
        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = "Configured Eden ($pkg) with ${switchFolder.posixPath} ($saveNote, $keysNote)",
            warnings = warnings,
        )
    }
}

private fun existingSaveProbePaths(packageName: String): List<String> = listOf(
    externalFilesPath(packageName, "nand/user/save"),
    externalFilesPath(packageName, "sdmc"),
)

private fun buildPreferencesXml(switchTreeUri: String): String =
    renderSharedPrefsXml(
        listOf(
            SharedPrefEntry.BoolPref("FirstApplicationLaunch", false),
            SharedPrefEntry.StringPref("game_path", switchTreeUri),
        ),
    )

private fun buildEdenDuoDualScreenPrefsXml(): String =
    renderSharedPrefsXml(
        listOf(
            SharedPrefEntry.IntPref("dual_screen_mode", DUAL_SCREEN_MODE_PHYSICAL),
            SharedPrefEntry.BoolPref("swap_screens", false),
        ),
    )

private fun buildConfigIni(
    device: DeviceProfile,
    nandDirectory: String?,
    sdmcDirectory: String?,
): String {
    val face = device.faceButtons
    return buildString {
        appendLine("[Android]")
        appendLine("show_input_overlay = false")
        appendLine("show_input_overlay\\default = false")

        if (nandDirectory != null && sdmcDirectory != null) {
            appendLine()
            appendLine("[Data Storage]")
            appendLine("nand_directory = $nandDirectory")
            appendLine("nand_directory\\default = false")
            appendLine("sdmc_directory = $sdmcDirectory")
            appendLine("sdmc_directory\\default = false")
        }

        appendLine()
        appendLine("[Controls]")
        appendLine("player_0_connected = true")
        appendLine("player_0_connected\\default = false")
        appendLine("player_0_type = 0")
        appendLine("player_0_type\\default = false")
        appendControlEntry("player_0_button_a", "\"engine:android,code:${face.east}\"")
        appendControlEntry("player_0_button_b", "\"engine:android,code:${face.south}\"")
        appendControlEntry("player_0_button_x", "\"engine:android,code:${face.north}\"")
        appendControlEntry("player_0_button_y", "\"engine:android,code:${face.west}\"")
        appendControlEntry("player_0_button_l", "\"engine:android,code:$KEYCODE_BUTTON_L1\"")
        appendControlEntry("player_0_button_r", "\"engine:android,code:$KEYCODE_BUTTON_R1\"")
        appendControlEntry("player_0_button_zl", "\"engine:android,code:$KEYCODE_BUTTON_L2\"")
        appendControlEntry("player_0_button_zr", "\"engine:android,code:$KEYCODE_BUTTON_R2\"")
        appendControlEntry("player_0_button_plus", "\"engine:android,code:$KEYCODE_BUTTON_START\"")
        appendControlEntry("player_0_button_minus", "\"engine:android,code:$KEYCODE_BUTTON_SELECT\"")
        appendControlEntry("player_0_button_dup", "\"engine:android,code:${NintendoConstants.KEYCODE_DPAD_UP}\"")
        appendControlEntry("player_0_button_ddown", "\"engine:android,code:${NintendoConstants.KEYCODE_DPAD_DOWN}\"")
        appendControlEntry("player_0_button_dleft", "\"engine:android,code:${NintendoConstants.KEYCODE_DPAD_LEFT}\"")
        appendControlEntry("player_0_button_dright", "\"engine:android,code:${NintendoConstants.KEYCODE_DPAD_RIGHT}\"")
        appendControlEntry(
            "player_0_lstick",
            "\"engine:android,axis_x:${NintendoConstants.AXIS_X},axis_y:${NintendoConstants.AXIS_Y},deadzone:0.15,range:0.95\"",
        )
        appendControlEntry(
            "player_0_rstick",
            "\"engine:android,axis_x:${NintendoConstants.AXIS_Z},axis_y:${NintendoConstants.AXIS_RZ},deadzone:0.15,range:0.95\"",
        )
    }
}

private fun StringBuilder.appendControlEntry(key: String, value: String) {
    appendLine("$key = $value")
    appendLine("$key\\default = false")
}
