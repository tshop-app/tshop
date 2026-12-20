package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.FaceButtonKeyCodes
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

private const val CONFIGURATOR_ID = "armsx2"
private const val ARMSX2_PACKAGE = "com.armsx2"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
private const val SHARED_PREFS_FILE_MODE = "0660"
private const val ARMSX2_PREFS_PATH = "/data/data/$ARMSX2_PACKAGE/shared_prefs/ARMSX2.xml"
private const val ARMSX2_DEFAULT_FILES_DIR = "/sdcard/Android/data/$ARMSX2_PACKAGE/files"
private const val PCSX2_INI_FILENAME = "PCSX2-Android.ini"

private const val KEYCODE_DPAD_UP = 19
private const val KEYCODE_DPAD_DOWN = 20
private const val KEYCODE_DPAD_LEFT = 21
private const val KEYCODE_DPAD_RIGHT = 22
private const val KEYCODE_BUTTON_THUMBL = 106
private const val KEYCODE_BUTTON_THUMBR = 107

private val EXISTING_SAVE_PATHS: List<String> = listOf(
    "$ARMSX2_DEFAULT_FILES_DIR/memcards",
    "$ARMSX2_DEFAULT_FILES_DIR/sstates",
    "/storage/emulated/0/ARMSX2/memcards",
)

/**
 * Post-install configurator for ARMSX2 (`com.armsx2`).
 *
 * Skips onboarding, wires `<ROMs>/ps2` (`romsDirs`) and co-located
 * `<ROMs>/ps2/saves` (`systemDir`, skipped when pre-existing saves exist),
 * hides touch controls, binds DualShock 2 controls + EmuDeck chord hotkeys in
 * both `ARMSX2.xml` and `PCSX2-Android.ini`, and wires any user-supplied PS2
 * BIOS found by `BiosScanner`.
 */
class Armsx2Configurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == ARMSX2_PACKAGE

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        if (!context.root.forceStop(pkg)) {
            warnings.add("force-stop failed for $pkg")
        }
        if (!context.root.allowAppOp(pkg, APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("allowAppOp($APPOP_MANAGE_EXTERNAL_STORAGE) failed for $pkg")
        }

        val ps2Folder = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.PS2,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, ps2Folder.safTreeUri)) {
            warnings.add("SAF tree grant failed for ${ps2Folder.safTreeUri}")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(EXISTING_SAVE_PATHS)
        val systemDirOverride: String?
        val iniBase: String

        if (!hasExistingSaves) {
            val ps2DirName = File(ps2Folder.posixPath).name
            val ps2Saves = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$ps2DirName/saves",
                createIfMissing = true,
            )
            if (!context.saf.grantPersistableTreeUri(pkg, ps2Saves.safTreeUri)) {
                warnings.add("SAF tree grant failed for ${ps2Saves.safTreeUri}")
            }
            systemDirOverride = ps2Saves.posixPath
            iniBase = ps2Saves.posixPath
        } else {
            systemDirOverride = null
            iniBase = ARMSX2_DEFAULT_FILES_DIR
        }

        val ps2Bios = context.storage.bios.findPs2Bios()
        val biosDir = ps2Bios?.parentFile?.absolutePath
        val biosPath = ps2Bios?.absolutePath

        val stagedFiles = listOf(
            StagedFile(
                localFile = stageTextFile(
                    cacheDir = context.cacheDir,
                    prefix = "armsx2_prefs_",
                    suffix = ".xml",
                    content = buildArmsx2PrefsXml(
                        romsSafTreeUri = ps2Folder.safTreeUri,
                        systemDir = systemDirOverride,
                        biosDir = biosDir,
                        biosPath = biosPath,
                        face = context.device.faceButtons,
                    ),
                ),
                destPath = ARMSX2_PREFS_PATH,
                fileMode = SHARED_PREFS_FILE_MODE,
            ),
            StagedFile(
                localFile = stageTextFile(
                    cacheDir = context.cacheDir,
                    prefix = "armsx2_pcsx2_",
                    suffix = ".ini",
                    content = buildPcsx2AndroidIni(
                        isNintendoLayout = context.device.isNintendoLayout,
                    ),
                ),
                destPath = "$iniBase/$PCSX2_INI_FILENAME",
            ),
        )

        val committed = context.root.commitFiles(pkg, context.targetUid, stagedFiles)
        if (!committed) {
            warnings.add("commitFiles failed for $pkg")
        }

        val saveNote =
            if (hasExistingSaves) {
                "preserved existing saves"
            } else {
                "systemDir=$systemDirOverride"
            }
        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = "Configured $pkg ($saveNote)",
            warnings = warnings,
        )
    }
}

internal fun buildArmsx2PrefsXml(
    romsSafTreeUri: String,
    systemDir: String?,
    biosDir: String?,
    biosPath: String?,
    face: FaceButtonKeyCodes,
): String =
    buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <boolean name=\"setupComplete\" value=\"true\" />")
        appendLine(
            "    <string name=\"romsDirs\">[\"${xmlEscapeText(jsonEscape(romsSafTreeUri))}\"]</string>",
        )
        if (systemDir != null) {
            appendLine("    <string name=\"systemDir\">${xmlEscapeText(systemDir)}</string>")
        }
        appendLine("    <int name=\"touch.visibilityMode\" value=\"0\" />")
        if (biosDir != null && biosPath != null) {
            appendLine("    <string name=\"biosDir\">${xmlEscapeText(biosDir)}</string>")
            appendLine("    <string name=\"bios\">${xmlEscapeText(biosPath)}</string>")
        }
        appendLine("    <int name=\"pad.map.dpad_up\" value=\"$KEYCODE_DPAD_UP\" />")
        appendLine("    <int name=\"pad.map.dpad_down\" value=\"$KEYCODE_DPAD_DOWN\" />")
        appendLine("    <int name=\"pad.map.dpad_left\" value=\"$KEYCODE_DPAD_LEFT\" />")
        appendLine("    <int name=\"pad.map.dpad_right\" value=\"$KEYCODE_DPAD_RIGHT\" />")
        appendLine("    <int name=\"pad.map.cross\" value=\"${face.south}\" />")
        appendLine("    <int name=\"pad.map.circle\" value=\"${face.east}\" />")
        appendLine("    <int name=\"pad.map.square\" value=\"${face.west}\" />")
        appendLine("    <int name=\"pad.map.triangle\" value=\"${face.north}\" />")
        appendLine("    <int name=\"pad.map.l1\" value=\"$KEYCODE_BUTTON_L1\" />")
        appendLine("    <int name=\"pad.map.r1\" value=\"$KEYCODE_BUTTON_R1\" />")
        appendLine("    <int name=\"pad.map.l2\" value=\"$KEYCODE_BUTTON_L2\" />")
        appendLine("    <int name=\"pad.map.r2\" value=\"$KEYCODE_BUTTON_R2\" />")
        appendLine("    <int name=\"pad.map.l3\" value=\"$KEYCODE_BUTTON_THUMBL\" />")
        appendLine("    <int name=\"pad.map.r3\" value=\"$KEYCODE_BUTTON_THUMBR\" />")
        appendLine("    <int name=\"pad.map.select\" value=\"$KEYCODE_BUTTON_SELECT\" />")
        appendLine("    <int name=\"pad.map.start\" value=\"$KEYCODE_BUTTON_START\" />")
        appendLine("    <int name=\"pad.menu.keycode\" value=\"$KEYCODE_DPAD_DOWN\" />")
        appendLine("    <int name=\"pad.menu.keycode.mod\" value=\"$KEYCODE_BUTTON_SELECT\" />")
        appendLine("    <int name=\"pad.savestate.keycode\" value=\"$KEYCODE_BUTTON_R1\" />")
        appendLine("    <int name=\"pad.savestate.keycode.mod\" value=\"$KEYCODE_BUTTON_SELECT\" />")
        appendLine("    <int name=\"pad.loadstate.keycode\" value=\"$KEYCODE_BUTTON_L1\" />")
        appendLine("    <int name=\"pad.loadstate.keycode.mod\" value=\"$KEYCODE_BUTTON_SELECT\" />")
        appendLine("    <int name=\"pad.cycleslot.keycode\" value=\"$KEYCODE_BUTTON_R1\" />")
        appendLine("    <int name=\"pad.cycleslot.keycode.mod\" value=\"$KEYCODE_BUTTON_START\" />")
        appendLine("    <int name=\"pad.prevslot.keycode\" value=\"$KEYCODE_BUTTON_L1\" />")
        appendLine("    <int name=\"pad.prevslot.keycode.mod\" value=\"$KEYCODE_BUTTON_START\" />")
        appendLine("    <int name=\"pad.fastforwardtoggle.keycode\" value=\"$KEYCODE_BUTTON_R2\" />")
        appendLine("    <int name=\"pad.fastforwardtoggle.keycode.mod\" value=\"$KEYCODE_BUTTON_SELECT\" />")
        appendLine("    <int name=\"pad.slowdown.keycode\" value=\"$KEYCODE_BUTTON_L2\" />")
        appendLine("    <int name=\"pad.slowdown.keycode.mod\" value=\"$KEYCODE_BUTTON_SELECT\" />")
        appendLine("    <int name=\"pad.screenshot.keycode\" value=\"${face.east}\" />")
        appendLine("    <int name=\"pad.screenshot.keycode.mod\" value=\"$KEYCODE_BUTTON_SELECT\" />")
        appendLine("    <int name=\"pad.closegame.keycode\" value=\"$KEYCODE_BUTTON_START\" />")
        appendLine("    <int name=\"pad.closegame.keycode.mod\" value=\"$KEYCODE_BUTTON_SELECT\" />")
        appendLine("    <int name=\"pad.resup.keycode\" value=\"$KEYCODE_DPAD_UP\" />")
        appendLine("    <int name=\"pad.resup.keycode.mod\" value=\"$KEYCODE_BUTTON_START\" />")
        appendLine("    <int name=\"pad.resdown.keycode\" value=\"$KEYCODE_DPAD_DOWN\" />")
        appendLine("    <int name=\"pad.resdown.keycode.mod\" value=\"$KEYCODE_BUTTON_START\" />")
        appendLine("</map>")
    }

internal fun buildPcsx2AndroidIni(isNintendoLayout: Boolean): String {
    val sdlSouth = if (isNintendoLayout) "SDL-0/B" else "SDL-0/A"
    val sdlEast = if (isNintendoLayout) "SDL-0/A" else "SDL-0/B"
    return buildString {
        appendLine("[Hotkeys]")
        appendLine("OpenPauseMenu = SDL-0/Back & SDL-0/DPadDown")
        appendLine("SaveStateToSlot = SDL-0/Back & SDL-0/RightShoulder")
        appendLine("LoadStateFromSlot = SDL-0/Back & SDL-0/LeftShoulder")
        appendLine("NextSaveStateSlot = SDL-0/Start & SDL-0/RightShoulder")
        appendLine("PreviousSaveStateSlot = SDL-0/Start & SDL-0/LeftShoulder")
        appendLine("ToggleTurbo = SDL-0/Back & SDL-0/+RightTrigger")
        appendLine("ToggleSlowMotion = SDL-0/Back & SDL-0/+LeftTrigger")
        appendLine("TogglePause = SDL-0/Back & $sdlSouth")
        appendLine("Screenshot = SDL-0/Back & $sdlEast")
        appendLine("ShutdownVM = SDL-0/Back & SDL-0/Start")
        appendLine("IncreaseUpscaleMultiplier = SDL-0/Start & SDL-0/DPadUp")
        appendLine("DecreaseUpscaleMultiplier = SDL-0/Start & SDL-0/DPadDown")
        appendLine("ToggleSoftwareRendering = SDL-0/Start & SDL-0/DPadLeft")
        appendLine("CycleAspectRatio = SDL-0/Start & SDL-0/DPadRight")
    }
}

private fun stageTextFile(
    cacheDir: File,
    prefix: String,
    suffix: String,
    content: String,
): File {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val file = File.createTempFile(prefix, suffix, cacheDir)
    file.writeText(content, Charsets.UTF_8)
    return file
}

private fun jsonEscape(value: String): String =
    buildString(value.length + 4) {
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

private fun xmlEscapeText(value: String): String =
    buildString(value.length + 4) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }
