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

private const val CEMU_CONFIGURATOR_ID = "cemu"
private const val CEMU_PACKAGE = "info.cemu.cemu"
private const val CEMU_PLUS_PACKAGE = "info.cemu.cemuplus"
private const val DEFAULT_GAMEPAD_NAME = "Gamepad"

// Cemu AndroidController axis codes (`src/input/api/Controller.h`).
private const val CEMU_AXIS_X_POS = 38
private const val CEMU_AXIS_Y_POS = 39
private const val CEMU_AXIS_Z_POS = 40
private const val CEMU_AXIS_RZ_POS = 43
private const val CEMU_AXIS_X_NEG = 44
private const val CEMU_AXIS_Y_NEG = 45
private const val CEMU_AXIS_Z_NEG = 46
private const val CEMU_AXIS_RZ_NEG = 49

private val CEMU_PACKAGES: Set<String> = setOf(
    CEMU_PACKAGE,
    CEMU_PLUS_PACKAGE,
)

/**
 * Post-install configurator for the Cemu Wii U emulator family
 * (`info.cemu.cemu`, `info.cemu.cemuplus`).
 */
class CemuConfigurator : EmulatorConfigurator {
    override val id: String = CEMU_CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName in CEMU_PACKAGES

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val isCemuPlus = pkg == CEMU_PLUS_PACKAGE
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)

        val wiiuFolder = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.WIIU,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, wiiuFolder.safTreeUri)) {
            warnings.add("Failed to grant SAF URI for ${wiiuFolder.posixPath}")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(
            paths = existingSaveProbePaths(pkg),
            ignoreNames = SAVE_CHECK_IGNORE_NAMES,
        )

        val customRootUri: String?
        val savesPosixPath: String?
        if (!hasExistingSaves) {
            val wiiuDirName = File(wiiuFolder.posixPath).name
            val savesFolder = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$wiiuDirName/saves",
                createIfMissing = true,
            )
            if (!context.saf.grantPersistableTreeUri(pkg, savesFolder.safTreeUri)) {
                warnings.add("Failed to grant SAF URI for ${savesFolder.posixPath}")
            }
            customRootUri = savesFolder.safTreeUri
            savesPosixPath = savesFolder.posixPath
        } else {
            customRootUri = null
            savesPosixPath = null
        }

        val appSettingsJson = buildAppSettingsJson(
            customRootUri = customRootUri,
            isDualScreen = context.device.isDualScreen,
            isCemuPlus = isCemuPlus,
        )
        val settingsXml = buildSettingsXml(wiiuFolder.posixPath)
        val controllerXml = buildControllerProfileXml(context.device)

        val stagedFiles = mutableListOf(
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "cemu_datastore_",
                content = appSettingsJson,
                destPath = privateFilesPath(pkg, "datastore/appSettings.json"),
                fileMode = NintendoConstants.PRIVATE_FILE_MODE,
            ),
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "cemu_settings_",
                content = settingsXml,
                destPath = externalFilesPath(pkg, "settings.xml"),
                fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
            ),
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "cemu_controller_",
                content = controllerXml,
                destPath = externalFilesPath(pkg, "controllerProfiles/controller0.xml"),
                fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
            ),
        )

        if (savesPosixPath != null) {
            stagedFiles.add(
                stageTextFile(
                    cacheDir = context.cacheDir,
                    prefix = "cemu_saf_settings_",
                    content = settingsXml,
                    destPath = "$savesPosixPath/settings.xml",
                    fileMode = NintendoConstants.PRIVATE_FILE_MODE,
                ),
            )
            stagedFiles.add(
                stageTextFile(
                    cacheDir = context.cacheDir,
                    prefix = "cemu_saf_controller_",
                    content = controllerXml,
                    destPath = "$savesPosixPath/controllerProfiles/controller0.xml",
                    fileMode = NintendoConstants.PRIVATE_FILE_MODE,
                ),
            )
        }

        val committed = context.root.commitFiles(pkg, context.targetUid, stagedFiles)
        if (!committed) {
            warnings.add("Failed to commit Cemu configuration files for $pkg")
        }

        val wiiuKeys = context.storage.bios.findWiiUKeys()
        if (wiiuKeys != null) {
            if (!context.root.installFileIntoPackage(
                    packageName = pkg,
                    targetUid = context.targetUid,
                    sourcePath = wiiuKeys.absolutePath,
                    destPath = externalFilesPath(pkg, "keys.txt"),
                    fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
                )
            ) {
                warnings.add("Failed to install keys.txt into external storage for $pkg")
            }
            if (savesPosixPath != null) {
                if (!context.root.installFileIntoPackage(
                        packageName = pkg,
                        targetUid = context.targetUid,
                        sourcePath = wiiuKeys.absolutePath,
                        destPath = "$savesPosixPath/keys.txt",
                        fileMode = NintendoConstants.PRIVATE_FILE_MODE,
                    )
                ) {
                    warnings.add("Failed to install keys.txt into $savesPosixPath for $pkg")
                }
            }
        }

        val saveNote = if (customRootUri != null) "co-located saves" else "existing saves preserved"
        val keysNote = if (wiiuKeys != null) "keys installed" else "no keys"
        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = "Configured Cemu ($pkg) with ${wiiuFolder.posixPath} ($saveNote, $keysNote)",
            warnings = warnings,
        )
    }
}

private fun existingSaveProbePaths(packageName: String): List<String> = listOf(
    externalFilesPath(packageName, "mlc01/usr/save"),
    "/data/data/$packageName/no_backup/cemu-saf-mirror/mlc01/usr/save",
)

private fun buildAppSettingsJson(
    customRootUri: String?,
    isDualScreen: Boolean,
    isCemuPlus: Boolean,
): String {
    val rootUriJson = if (customRootUri != null) jsonQuoted(customRootUri) else "null"
    return buildString {
        appendLine("{")
        appendLine("  \"storageSettings\": {")
        appendLine("    \"customRootUri\": $rootUriJson")
        appendLine("  },")
        appendLine("  \"inputOverlaySettings\": {")
        appendLine("    \"isOverlayEnabled\": false")
        appendLine("  },")
        appendLine("  \"emulationSettings\": {")
        if (isDualScreen) {
            appendLine("    \"isPadOnExternalDisplay\": true,")
            if (isCemuPlus) {
                appendLine("    \"isPadVisible\": true,")
                appendLine("    \"isSecondScreenDefaultApplied\": true")
            } else {
                appendLine("    \"isPadVisible\": true")
            }
        } else {
            appendLine("    \"isPadOnExternalDisplay\": false,")
            appendLine("    \"isPadVisible\": false")
        }
        appendLine("  },")
        if (isCemuPlus) {
            appendLine("  \"guiSettings\": {")
            appendLine("    \"isSetupWizardCompleted\": true")
            appendLine("  },")
        }
        appendLine("  \"hotkeySettings\": {")
        appendLine("    \"TOGGLE_MENU\": {")
        appendLine("      \"keys\": [$KEYCODE_BUTTON_SELECT, ${NintendoConstants.KEYCODE_DPAD_DOWN}]")
        appendLine("    },")
        appendLine("    \"QUIT\": {")
        appendLine("      \"keys\": [$KEYCODE_BUTTON_SELECT, $KEYCODE_BUTTON_START]")
        appendLine("    }")
        appendLine("  }")
        appendLine("}")
    }
}

private fun buildSettingsXml(wiiuPosixPath: String): String =
    buildString {
        appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        appendLine("<content>")
        appendLine("    <GamePaths>")
        appendLine("        <Entry>${escapeXml(wiiuPosixPath)}</Entry>")
        appendLine("    </GamePaths>")
        appendLine("</content>")
    }

private fun buildControllerProfileXml(device: DeviceProfile): String {
    val face = device.faceButtons
    val uuid = device.activeGamepad?.descriptor.orEmpty()
    val displayName = device.activeGamepad?.name?.takeIf { it.isNotBlank() } ?: DEFAULT_GAMEPAD_NAME
    val mappings = listOf(
        1 to face.east,
        2 to face.south,
        3 to face.north,
        4 to face.west,
        5 to KEYCODE_BUTTON_L1,
        6 to KEYCODE_BUTTON_R1,
        7 to KEYCODE_BUTTON_L2,
        8 to KEYCODE_BUTTON_R2,
        9 to KEYCODE_BUTTON_START,
        10 to KEYCODE_BUTTON_SELECT,
        11 to NintendoConstants.KEYCODE_DPAD_UP,
        12 to NintendoConstants.KEYCODE_DPAD_DOWN,
        13 to NintendoConstants.KEYCODE_DPAD_LEFT,
        14 to NintendoConstants.KEYCODE_DPAD_RIGHT,
        15 to NintendoConstants.KEYCODE_BUTTON_THUMBL,
        16 to NintendoConstants.KEYCODE_BUTTON_THUMBR,
        17 to CEMU_AXIS_Y_NEG,
        18 to CEMU_AXIS_Y_POS,
        19 to CEMU_AXIS_X_NEG,
        20 to CEMU_AXIS_X_POS,
        21 to CEMU_AXIS_RZ_NEG,
        22 to CEMU_AXIS_RZ_POS,
        23 to CEMU_AXIS_Z_NEG,
        24 to CEMU_AXIS_Z_POS,
    )
    return buildString {
        appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        appendLine("<emulated_controller>")
        appendLine("    <type>Wii U GamePad</type>")
        appendLine("    <controller>")
        appendLine("        <api>Android</api>")
        appendLine("        <uuid>${escapeXml(uuid)}</uuid>")
        appendLine("        <display_name>${escapeXml(displayName)}</display_name>")
        appendLine("        <mappings>")
        for ((vpadId, buttonCode) in mappings) {
            appendLine("            <entry>")
            appendLine("                <mapping>$vpadId</mapping>")
            appendLine("                <button>$buttonCode</button>")
            appendLine("            </entry>")
        }
        appendLine("        </mappings>")
        appendLine("    </controller>")
        appendLine("</emulated_controller>")
    }
}
