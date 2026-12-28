package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.FaceButtonKeyCodes
import dev.anais.tshop.autoconfig.GamepadDeviceInfo
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_L2
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_R2
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_SELECT
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_START
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.StagedFile
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val CONFIGURATOR_ID = "flycast"
private const val FLYCAST_PACKAGE = "com.flycast.emulator.dualscreen"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
private const val SHARED_PREFS_FILE_MODE = "0660"
private const val FLYCAST_PREFS_PATH =
    "/data/data/$FLYCAST_PACKAGE/shared_prefs/${FLYCAST_PACKAGE}_preferences.xml"
private const val FLYCAST_DEFAULT_HOME_DIR = "/sdcard/Android/data/$FLYCAST_PACKAGE/files"
private const val DEFAULT_GAMEPAD_NAME = "Gamepad"

private const val KEYCODE_DPAD_UP = 19
private const val KEYCODE_DPAD_DOWN = 20
private const val KEYCODE_DPAD_LEFT = 21
private const val KEYCODE_DPAD_RIGHT = 22

private const val AXIS_X = 0
private const val AXIS_Y = 1
private const val AXIS_HAT_X = 15
private const val AXIS_HAT_Y = 16
private const val AXIS_LTRIGGER = 17
private const val AXIS_RTRIGGER = 18
private const val AXIS_GAS = 22
private const val AXIS_BRAKE = 23

private val EXISTING_SAVE_DIRS: List<String> = listOf(
    "$FLYCAST_DEFAULT_HOME_DIR/data",
    "/storage/emulated/0/Flycast/data",
)

private val NON_SAVE_DATA_FILENAMES: Set<String> = setOf(
    "dc_boot.bin",
    "dc_flash.bin",
    ".nomedia",
)

private val UNSAFE_FILENAME_CHAR_REGEX = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")

/**
 * Post-install configurator for Flycast Dual Screen (`com.flycast.emulator.dualscreen`).
 *
 * Points Flycast's `home_directory` to `<ROMs>/dreamcast/saves` (unless
 * pre-existing VMU/savestate files are found), writes `emu.cfg` with the
 * Dreamcast ROM folder and hidden touch controls when a pad is present (plus secondary VMU
 * screen output on dual-screen handhelds), installs any user-supplied Dreamcast
 * BIOS files into `data/`, and writes an Android gamepad mapping aligned to the
 * active handheld face-button layout.
 */
class FlycastConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == FLYCAST_PACKAGE

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        if (!context.root.forceStop(pkg)) {
            warnings.add("force-stop failed for $pkg")
        }
        if (!context.root.allowAppOp(pkg, APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("allowAppOp($APPOP_MANAGE_EXTERNAL_STORAGE) failed for $pkg")
        }

        val dcFolder = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.DREAMCAST,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, dcFolder.safTreeUri)) {
            warnings.add("SAF tree grant failed for ${dcFolder.safTreeUri}")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(
            paths = EXISTING_SAVE_DIRS,
            ignoreNames = NON_SAVE_DATA_FILENAMES,
        )
        val stagedFiles = mutableListOf<StagedFile>()
        val homeDir: String

        if (!hasExistingSaves) {
            val dcDirName = File(dcFolder.posixPath).name
            val dcSaves = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$dcDirName/saves",
                createIfMissing = true,
            )
            if (!context.saf.grantPersistableTreeUri(pkg, dcSaves.safTreeUri)) {
                warnings.add("SAF tree grant failed for ${dcSaves.safTreeUri}")
            }
            homeDir = dcSaves.posixPath
            stagedFiles.add(
                StagedFile(
                    localFile = stageTextFile(
                        cacheDir = context.cacheDir,
                        prefix = "flycast_prefs_",
                        suffix = ".xml",
                        content = buildFlycastPrefsXml(homeDir),
                    ),
                    destPath = FLYCAST_PREFS_PATH,
                    fileMode = SHARED_PREFS_FILE_MODE,
                ),
            )
        } else {
            homeDir = FLYCAST_DEFAULT_HOME_DIR
        }

        stagedFiles.add(
            StagedFile(
                localFile = stageTextFile(
                    cacheDir = context.cacheDir,
                    prefix = "flycast_emu_",
                    suffix = ".cfg",
                    content = buildFlycastEmuCfg(
                        contentPath = dcFolder.posixPath,
                        isDualScreen = context.device.isDualScreen,
                        hasGamepad = context.device.activeGamepad != null,
                    ),
                ),
                destPath = "$homeDir/emu.cfg",
            ),
        )

        val padName = context.device.activeGamepad?.name?.takeIf { it.isNotBlank() } ?: DEFAULT_GAMEPAD_NAME
        val sanitizedPadName = sanitizeDeviceName(padName)
        stagedFiles.add(
            StagedFile(
                localFile = stageTextFile(
                    cacheDir = context.cacheDir,
                    prefix = "flycast_map_",
                    suffix = ".cfg",
                    content = buildFlycastMappingCfg(
                        padName = padName,
                        face = context.device.faceButtons,
                        gamepad = context.device.activeGamepad,
                    ),
                ),
                destPath = "$homeDir/mappings/Android_$sanitizedPadName.cfg",
            ),
        )

        val committed = context.root.commitFiles(pkg, context.targetUid, stagedFiles)
        if (!committed) {
            warnings.add("commitFiles failed for $pkg")
        }

        val dcBios = context.storage.bios.findDreamcastBios()
        if (dcBios != null) {
            if (!context.root.installFileIntoPackage(
                    packageName = pkg,
                    targetUid = context.targetUid,
                    sourcePath = dcBios.boot.absolutePath,
                    destPath = "$homeDir/data/dc_boot.bin",
                )
            ) {
                warnings.add("failed to install dc_boot.bin")
            }
            val flashFile = dcBios.flash
            if (flashFile != null &&
                !context.root.installFileIntoPackage(
                    packageName = pkg,
                    targetUid = context.targetUid,
                    sourcePath = flashFile.absolutePath,
                    destPath = "$homeDir/data/dc_flash.bin",
                )
            ) {
                warnings.add("failed to install dc_flash.bin")
            }
        }

        val saveNote =
            if (hasExistingSaves) {
                "preserved existing saves"
            } else {
                "home=$homeDir"
            }
        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = "Configured $pkg ($saveNote)",
            warnings = warnings,
        )
    }
}

internal fun buildFlycastPrefsXml(homeDirectory: String): String =
    buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <string name=\"home_directory\">${xmlEscapeText(homeDirectory)}</string>")
        appendLine("</map>")
    }

internal fun buildFlycastEmuCfg(
    contentPath: String,
    isDualScreen: Boolean,
    hasGamepad: Boolean,
): String =
    buildString {
        appendLine("[config]")
        appendLine("Dreamcast.ContentPath = $contentPath")
        if (isDualScreen) {
            appendLine("rend.VmuSecondaryScreen = yes")
        }
        if (hasGamepad) {
            appendLine("[input]")
            appendLine("VirtualGamepadTransparency = 100")
        }
    }

internal fun buildFlycastMappingCfg(
    padName: String,
    face: FaceButtonKeyCodes,
    gamepad: GamepadDeviceInfo?,
): String {
    val leftTriggerAxis =
        if (gamepad != null && !gamepad.hasLTriggerAxis && gamepad.hasBrakeAxis) {
            AXIS_BRAKE
        } else {
            AXIS_LTRIGGER
        }
    val rightTriggerAxis =
        if (gamepad != null && !gamepad.hasRTriggerAxis && gamepad.hasGasAxis) {
            AXIS_GAS
        } else {
            AXIS_RTRIGGER
        }

    return buildString {
        appendLine("[emulator]")
        appendLine("mapping_name = $padName")
        appendLine("version = 3")
        appendLine()
        appendLine("[digital]")
        appendLine("bind0 = ${face.south}:btn_a")
        appendLine("bind1 = ${face.east}:btn_b")
        appendLine("bind2 = ${face.west}:btn_x")
        appendLine("bind3 = ${face.north}:btn_y")
        appendLine("bind4 = $KEYCODE_BUTTON_START:btn_start")
        appendLine("bind5 = $KEYCODE_DPAD_UP:btn_dpad1_up")
        appendLine("bind6 = $KEYCODE_DPAD_DOWN:btn_dpad1_down")
        appendLine("bind7 = $KEYCODE_DPAD_LEFT:btn_dpad1_left")
        appendLine("bind8 = $KEYCODE_DPAD_RIGHT:btn_dpad1_right")
        appendLine("bind9 = $KEYCODE_BUTTON_L2:btn_trigger_left")
        appendLine("bind10 = $KEYCODE_BUTTON_R2:btn_trigger_right")
        appendLine("bind11 = $KEYCODE_BUTTON_SELECT:btn_menu")
        appendLine()
        appendLine("[analog]")
        appendLine("bind0 = $AXIS_X-:btn_analog_left")
        appendLine("bind1 = $AXIS_X+:btn_analog_right")
        appendLine("bind2 = $AXIS_Y-:btn_analog_up")
        appendLine("bind3 = $AXIS_Y+:btn_analog_down")
        appendLine("bind4 = $AXIS_HAT_Y-:btn_dpad1_up")
        appendLine("bind5 = $AXIS_HAT_Y+:btn_dpad1_down")
        appendLine("bind6 = $AXIS_HAT_X-:btn_dpad1_left")
        appendLine("bind7 = $AXIS_HAT_X+:btn_dpad1_right")
        appendLine("bind8 = $leftTriggerAxis+:btn_trigger_left")
        appendLine("bind9 = $rightTriggerAxis+:btn_trigger_right")
    }
}

internal fun sanitizeDeviceName(name: String): String {
    val sanitized = UNSAFE_FILENAME_CHAR_REGEX.replace(name, "-")
    return sanitized.ifBlank { DEFAULT_GAMEPAD_NAME }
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
