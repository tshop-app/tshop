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

private const val AZAHAR_CONFIGURATOR_ID = "azahar"
private const val AZAHAR_PACKAGE = "org.azahar_emu.azahar"
private const val AZAHAR_RF_PACKAGE = "io.github.rfandango.azahar"
private const val LEGACY_CITRA_SDMC_PATH = "/storage/emulated/0/citra-emu/sdmc"

private val AZAHAR_PACKAGES: Set<String> = setOf(
    AZAHAR_PACKAGE,
    AZAHAR_RF_PACKAGE,
)

/**
 * Post-install configurator for the Azahar 3DS emulator family
 * (`org.azahar_emu.azahar`, `io.github.rfandango.azahar`).
 */
class AzaharConfigurator : EmulatorConfigurator {
    override val id: String = AZAHAR_CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName in AZAHAR_PACKAGES

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)
        if (!context.root.allowAppOp(pkg, NintendoConstants.APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to grant MANAGE_EXTERNAL_STORAGE to $pkg")
        }

        val n3dsFolder = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.N3DS,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, n3dsFolder.safTreeUri)) {
            warnings.add("Failed to grant SAF URI for ${n3dsFolder.posixPath}")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(
            paths = existingSaveProbePaths(pkg),
            ignoreNames = SAVE_CHECK_IGNORE_NAMES,
        )

        val citraDirectoryUri: String?
        val configIniDestPath: String
        val configIniFileMode: String
        if (!hasExistingSaves) {
            val n3dsDirName = File(n3dsFolder.posixPath).name
            val savesFolder = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$n3dsDirName/saves",
                createIfMissing = true,
            )
            if (!context.saf.grantPersistableTreeUri(pkg, savesFolder.safTreeUri)) {
                warnings.add("Failed to grant SAF URI for ${savesFolder.posixPath}")
            }
            citraDirectoryUri = savesFolder.safTreeUri
            configIniDestPath = "${savesFolder.posixPath}/config/config.ini"
            configIniFileMode = NintendoConstants.PRIVATE_FILE_MODE
        } else {
            citraDirectoryUri = null
            configIniDestPath = externalFilesPath(pkg, "config/config.ini")
            configIniFileMode = NintendoConstants.EXTERNAL_FILE_MODE
        }

        val prefsXml = buildPreferencesXml(
            n3dsTreeUri = n3dsFolder.safTreeUri,
            citraDirectoryUri = citraDirectoryUri,
        )
        val configIni = buildConfigIni(context.device)

        val stagedFiles = listOf(
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "azahar_prefs_",
                content = prefsXml,
                destPath = privatePrefsPath(pkg),
                fileMode = NintendoConstants.SHARED_PREFS_FILE_MODE,
                dirMode = NintendoConstants.SHARED_PREFS_DIR_MODE,
            ),
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "azahar_config_",
                content = configIni,
                destPath = configIniDestPath,
                fileMode = configIniFileMode,
            ),
        )

        val committed = context.root.commitFiles(pkg, context.targetUid, stagedFiles)
        if (!committed) {
            warnings.add("Failed to commit Azahar configuration files for $pkg")
        }

        val saveNote = if (citraDirectoryUri != null) "co-located saves" else "existing saves preserved"
        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = "Configured Azahar ($pkg) with ${n3dsFolder.posixPath} ($saveNote)",
            warnings = warnings,
        )
    }
}

private fun existingSaveProbePaths(packageName: String): List<String> = listOf(
    externalFilesPath(packageName, "sdmc"),
    externalFilesPath(packageName, "nand"),
    externalFilesPath(packageName, "states"),
    LEGACY_CITRA_SDMC_PATH,
)

private fun buildPreferencesXml(
    n3dsTreeUri: String,
    citraDirectoryUri: String?,
): String {
    val entries = mutableListOf<SharedPrefEntry>(
        SharedPrefEntry.BoolPref("FirstApplicationLaunch", false),
        SharedPrefEntry.BoolPref("InputMapping_Migrated", true),
    )
    if (citraDirectoryUri != null) {
        entries.add(SharedPrefEntry.StringPref("CITRA_DIRECTORY", citraDirectoryUri))
    }
    entries.add(SharedPrefEntry.StringPref("game_path", n3dsTreeUri))
    entries.add(SharedPrefEntry.BoolPref("EmulationMenuSettings_ShowOverlay", false))
    return renderSharedPrefsXml(entries)
}

private fun buildConfigIni(device: DeviceProfile): String {
    val face = device.faceButtons
    return buildString {
        if (device.isDualScreen) {
            appendLine("[Layout]")
            appendLine("layout_option = 2")
            appendLine("secondary_display_layout = 2")
            appendLine("enable_secondary_display = true")
            appendLine()
        }
        appendLine("[Controls]")
        appendLine("button_a = ${gamepadKey(face.east)}")
        appendLine("button_b = ${gamepadKey(face.south)}")
        appendLine("button_x = ${gamepadKey(face.north)}")
        appendLine("button_y = ${gamepadKey(face.west)}")
        appendLine("button_l = ${gamepadKey(KEYCODE_BUTTON_L1)}")
        appendLine("button_r = ${gamepadKey(KEYCODE_BUTTON_R1)}")
        appendLine("button_zl = ${gamepadKey(KEYCODE_BUTTON_L2)}")
        appendLine("button_zr = ${gamepadKey(KEYCODE_BUTTON_R2)}")
        appendLine("button_start = ${gamepadKey(KEYCODE_BUTTON_START)}")
        appendLine("button_select = ${gamepadKey(KEYCODE_BUTTON_SELECT)}")
        appendLine("dpad_up = ${gamepadAxis(NintendoConstants.AXIS_HAT_Y, -1)}")
        appendLine("dpad_down = ${gamepadAxis(NintendoConstants.AXIS_HAT_Y, 1)}")
        appendLine("dpad_left = ${gamepadAxis(NintendoConstants.AXIS_HAT_X, -1)}")
        appendLine("dpad_right = ${gamepadAxis(NintendoConstants.AXIS_HAT_X, 1)}")
        appendLine("circlepad_up = ${gamepadAxis(NintendoConstants.AXIS_Y, -1)}")
        appendLine("circlepad_down = ${gamepadAxis(NintendoConstants.AXIS_Y, 1)}")
        appendLine("circlepad_left = ${gamepadAxis(NintendoConstants.AXIS_X, -1)}")
        appendLine("circlepad_right = ${gamepadAxis(NintendoConstants.AXIS_X, 1)}")
        appendLine("cstick_up = ${gamepadAxis(NintendoConstants.AXIS_RZ, -1)}")
        appendLine("cstick_down = ${gamepadAxis(NintendoConstants.AXIS_RZ, 1)}")
        appendLine("cstick_left = ${gamepadAxis(NintendoConstants.AXIS_Z, -1)}")
        appendLine("cstick_right = ${gamepadAxis(NintendoConstants.AXIS_Z, 1)}")
        appendLine("hotkey_enable = ${gamepadKey(KEYCODE_BUTTON_SELECT)}")
        appendLine("hotkey_quicksave = ${gamepadKey(KEYCODE_BUTTON_R1)}")
        appendLine("hotkey_quickload = ${gamepadKey(KEYCODE_BUTTON_L1)}")
        appendLine("hotkey_turbo_toggle = ${gamepadKey(KEYCODE_BUTTON_R2)}")
        appendLine("hotkey_pause_resume = ${gamepadKey(face.south)}")
        appendLine("hotkey_close = ${gamepadKey(KEYCODE_BUTTON_START)}")
        appendLine("hotkey_swap = ${gamepadKey(face.west)}")
        appendLine("hotkey_cycle_layout = ${gamepadKey(face.north)}")
    }
}

private fun gamepadKey(keyCode: Int): String = "engine:gamepad,code:$keyCode"

private fun gamepadAxis(axis: Int, direction: Int): String =
    "engine:gamepad,axis:$axis,threshold:0.5,direction:$direction"
