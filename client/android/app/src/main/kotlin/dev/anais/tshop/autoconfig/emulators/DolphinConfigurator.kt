package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.DeviceProfile
import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_L1
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_R1
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_SELECT
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_START
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val DOLPHIN_CONFIGURATOR_ID = "dolphin"
private const val DOLPHIN_PACKAGE = "org.dolphinemu.dolphinemu"
private const val DEFAULT_GAMEPAD_NAME = "Gamepad"
private const val LEGACY_DOLPHIN_GC_PATH = "/storage/emulated/0/dolphin-emu/GC"
private const val LEGACY_DOLPHIN_WII_TITLE_PATH = "/storage/emulated/0/dolphin-emu/Wii/title"
private const val TRIGGER_L_EXPR = "`Axis ${NintendoConstants.AXIS_LTRIGGER}+`|`Axis ${NintendoConstants.AXIS_BRAKE}+`"
private const val TRIGGER_R_EXPR = "`Axis ${NintendoConstants.AXIS_RTRIGGER}+`|`Axis ${NintendoConstants.AXIS_GAS}+`"

/**
 * Post-install configurator for Dolphin (`org.dolphinemu.dolphinemu`).
 *
 * Intentionally excludes `io.github.maddex712.wiids` (WiiDS), which is not a
 * Dolphin fork and does not read Dolphin INI configuration files.
 */
class DolphinConfigurator : EmulatorConfigurator {
    override val id: String = DOLPHIN_CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == DOLPHIN_PACKAGE

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)
        val canRedirect = context.root.allowAppOp(pkg, NintendoConstants.APPOP_MANAGE_EXTERNAL_STORAGE)
        if (!canRedirect) {
            warnings.add("Failed to grant MANAGE_EXTERNAL_STORAGE to $pkg")
        }

        val gcFolder = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.GC,
            createIfMissing = true,
        )
        val wiiFolder = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.WII,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, gcFolder.safTreeUri)) {
            warnings.add("Failed to grant SAF URI for ${gcFolder.posixPath}")
        }
        if (!context.saf.grantPersistableTreeUri(pkg, wiiFolder.safTreeUri)) {
            warnings.add("Failed to grant SAF URI for ${wiiFolder.posixPath}")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(
            paths = existingSaveProbePaths(pkg),
            ignoreNames = SAVE_CHECK_IGNORE_NAMES,
        )

        val gcSavesPosix: String?
        val wiiSavesPosix: String?
        if (canRedirect && !hasExistingSaves) {
            val gcDirName = File(gcFolder.posixPath).name
            val wiiDirName = File(wiiFolder.posixPath).name
            val gcSaves = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$gcDirName/saves",
                createIfMissing = true,
            )
            val wiiSaves = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$wiiDirName/saves",
                createIfMissing = true,
            )
            gcSavesPosix = gcSaves.posixPath
            wiiSavesPosix = wiiSaves.posixPath
        } else {
            gcSavesPosix = null
            wiiSavesPosix = null
        }

        val deviceString = buildDolphinDeviceString(context.device)
        val dolphinIni = buildDolphinIni(
            gcSafTreeUri = gcFolder.safTreeUri,
            wiiSafTreeUri = wiiFolder.safTreeUri,
            gcSavesPosix = gcSavesPosix,
            wiiSavesPosix = wiiSavesPosix,
        )
        val gcPadIni = buildGcPadIni(deviceString, context.device)
        val hotkeysIni = buildHotkeysIni(deviceString, context.device)

        val stagedFiles = listOf(
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "dolphin_ini_",
                content = dolphinIni,
                destPath = externalFilesPath(pkg, "Config/Dolphin.ini"),
                fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
            ),
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "dolphin_gcpad_",
                content = gcPadIni,
                destPath = externalFilesPath(pkg, "Config/GCPadNew.ini"),
                fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
            ),
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "dolphin_hotkeys_",
                content = hotkeysIni,
                destPath = externalFilesPath(pkg, "Config/Hotkeys.ini"),
                fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
            ),
        )

        val committed = context.root.commitFiles(pkg, context.targetUid, stagedFiles)
        if (!committed) {
            warnings.add("Failed to commit Dolphin configuration files for $pkg")
        }

        val saveNote = if (gcSavesPosix != null) "co-located saves" else "existing saves preserved"
        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = "Configured Dolphin ($pkg) with GC/Wii ROM paths ($saveNote)",
            warnings = warnings,
        )
    }
}

private fun existingSaveProbePaths(packageName: String): List<String> = listOf(
    externalFilesPath(packageName, "GC"),
    externalFilesPath(packageName, "Wii/title"),
    LEGACY_DOLPHIN_GC_PATH,
    LEGACY_DOLPHIN_WII_TITLE_PATH,
)

private fun buildDolphinDeviceString(device: DeviceProfile): String {
    val padName = device.activeGamepad?.name?.takeIf { it.isNotBlank() } ?: DEFAULT_GAMEPAD_NAME
    val padNum = device.activeGamepad?.controllerNumber ?: 0
    return "Android/$padNum/$padName"
}

private fun buildDolphinIni(
    gcSafTreeUri: String,
    wiiSafTreeUri: String,
    gcSavesPosix: String?,
    wiiSavesPosix: String?,
): String =
    buildString {
        appendLine("[Analytics]")
        appendLine("Enabled = False")
        appendLine("PermissionAsked = True")
        appendLine()
        appendLine("[General]")
        appendLine("ISOPath0 = $gcSafTreeUri")
        appendLine("ISOPath1 = $wiiSafTreeUri")
        appendLine("ISOPaths = 2")
        appendLine("RecursiveISOPaths = True")
        if (wiiSavesPosix != null) {
            appendLine("NANDRootPath = $wiiSavesPosix")
        }
        appendLine()
        appendLine("[Android]")
        appendLine("ShowInputOverlay = False")
        if (gcSavesPosix != null) {
            appendLine()
            appendLine("[Core]")
            appendLine("SlotA = 8")
            // GCIFolderAPathOverride is a literal NetPlay path, not an enable flag.
            appendLine("GCIFolderAPath = $gcSavesPosix")
        }
    }

private fun buildGcPadIni(deviceString: String, device: DeviceProfile): String {
    val face = device.faceButtons
    return buildString {
        appendLine("[GCPad1]")
        appendLine("Device = $deviceString")
        appendLine("Buttons/A = ${dolphinButton(face.south)}")
        appendLine("Buttons/B = ${dolphinButton(face.east)}")
        appendLine("Buttons/X = ${dolphinButton(face.west)}")
        appendLine("Buttons/Y = ${dolphinButton(face.north)}")
        appendLine("Buttons/Z = ${dolphinButton(KEYCODE_BUTTON_R1)}")
        appendLine("Buttons/Start = ${dolphinButton(KEYCODE_BUTTON_START)}")
        appendLine("Main Stick/Up = `Axis ${NintendoConstants.AXIS_Y}-`")
        appendLine("Main Stick/Down = `Axis ${NintendoConstants.AXIS_Y}+`")
        appendLine("Main Stick/Left = `Axis ${NintendoConstants.AXIS_X}-`")
        appendLine("Main Stick/Right = `Axis ${NintendoConstants.AXIS_X}+`")
        appendLine("C-Stick/Up = `Axis ${NintendoConstants.AXIS_RZ}-`")
        appendLine("C-Stick/Down = `Axis ${NintendoConstants.AXIS_RZ}+`")
        appendLine("C-Stick/Left = `Axis ${NintendoConstants.AXIS_Z}-`")
        appendLine("C-Stick/Right = `Axis ${NintendoConstants.AXIS_Z}+`")
        appendLine("Triggers/L = $TRIGGER_L_EXPR")
        appendLine("Triggers/R = $TRIGGER_R_EXPR")
        appendLine("Triggers/L-Analog = $TRIGGER_L_EXPR")
        appendLine("Triggers/R-Analog = $TRIGGER_R_EXPR")
        appendLine("D-Pad/Up = `Axis ${NintendoConstants.AXIS_HAT_Y}-`")
        appendLine("D-Pad/Down = `Axis ${NintendoConstants.AXIS_HAT_Y}+`")
        appendLine("D-Pad/Left = `Axis ${NintendoConstants.AXIS_HAT_X}-`")
        appendLine("D-Pad/Right = `Axis ${NintendoConstants.AXIS_HAT_X}+`")
    }
}

private fun buildHotkeysIni(deviceString: String, device: DeviceProfile): String {
    val face = device.faceButtons
    val select = dolphinButton(KEYCODE_BUTTON_SELECT)
    val start = dolphinButton(KEYCODE_BUTTON_START)
    val l1 = dolphinButton(KEYCODE_BUTTON_L1)
    val r1 = dolphinButton(KEYCODE_BUTTON_R1)
    val south = dolphinButton(face.south)
    return buildString {
        appendLine("[Hotkeys]")
        appendLine("Device = $deviceString")
        appendLine("General/Toggle Pause = $select & $south")
        appendLine("General/Exit = $select & $start")
        appendLine("Save State/Save to Selected Slot = $select & $r1")
        appendLine("Load State/Load from Selected Slot = $select & $l1")
        appendLine("Other State Hotkeys/Increase Selected State Slot = $start & $r1")
        appendLine("Other State Hotkeys/Decrease Selected State Slot = $start & $l1")
        appendLine("Emulation Speed/Disable Emulation Speed Limit = $start & ($TRIGGER_R_EXPR)")
        appendLine("Emulation Speed/Increase Emulation Speed = $select & ($TRIGGER_R_EXPR)")
        appendLine("Emulation Speed/Decrease Emulation Speed = $select & ($TRIGGER_L_EXPR)")
        appendLine("Internal Resolution/Increase IR = $start & `Axis ${NintendoConstants.AXIS_HAT_Y}-`")
        appendLine("Internal Resolution/Decrease IR = $start & `Axis ${NintendoConstants.AXIS_HAT_Y}+`")
        appendLine("Graphics Toggles/Toggle Aspect Ratio = $start & `Axis ${NintendoConstants.AXIS_HAT_X}+`")
    }
}

private fun dolphinButton(keyCode: Int): String = "`Button $keyCode`"
