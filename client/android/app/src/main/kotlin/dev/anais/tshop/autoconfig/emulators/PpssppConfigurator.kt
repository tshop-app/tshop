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

private const val CONFIGURATOR_ID = "ppsspp"
private const val PPSSPP_PACKAGE = "org.ppsspp.ppsspp"
private const val PPSSPP_DUO_PACKAGE = "org.ppsspp.ppssppduo"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
private const val SHARED_PREFS_FILE_MODE = "0660"

private const val SHARED_PSP_BASE = "/storage/emulated/0/PSP"
private const val SHARED_PSP_SYSTEM_DIR = "$SHARED_PSP_BASE/SYSTEM"

private const val DEVICE_ID_PAD_0 = 10
private const val KEYCODE_DPAD_UP = 19
private const val KEYCODE_DPAD_DOWN = 20
private const val KEYCODE_DPAD_LEFT = 21
private const val KEYCODE_DPAD_RIGHT = 22

// PPSSPP Android axis keycodes: 4000 + axis * 2 + (negative ? 1 : 0)
private const val AXIS_X_POS = 4000
private const val AXIS_X_NEG = 4001
private const val AXIS_Y_POS = 4002
private const val AXIS_Y_NEG = 4003
private const val AXIS_HAT_X_POS = 4030
private const val AXIS_HAT_X_NEG = 4031
private const val AXIS_HAT_Y_POS = 4032
private const val AXIS_HAT_Y_NEG = 4033

private val SUPPORTED_PACKAGES: Set<String> = setOf(
    PPSSPP_PACKAGE,
    PPSSPP_DUO_PACKAGE,
)

private val SHARED_SAVE_PATHS: List<String> = listOf(
    "$SHARED_PSP_BASE/SAVEDATA",
    "$SHARED_PSP_BASE/PPSSPP_STATE",
)

/**
 * Post-install configurator for PPSSPP and PPSSPP Duo.
 *
 * Points PPSSPP's Memory Stick root to `<ROMs>/psp` (unless pre-existing saves
 * are detected), hides on-screen touch controls, writes gamepad + EmuDeck
 * chorded hotkeys to `controls.ini`, and configures dual-screen preferences on
 * PPSSPP Duo when running on a dual-screen handheld.
 */
class PpssppConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName in SUPPORTED_PACKAGES

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        if (!context.root.forceStop(pkg)) {
            warnings.add("force-stop failed for $pkg")
        }
        if (!context.root.allowAppOp(pkg, APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("allowAppOp($APPOP_MANAGE_EXTERNAL_STORAGE) failed for $pkg")
        }

        val pspFolder = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.PSP,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, pspFolder.safTreeUri)) {
            warnings.add("SAF tree grant failed for ${pspFolder.safTreeUri}")
        }

        val appSavePaths = listOf(
            "/sdcard/Android/data/$pkg/files/PSP/SAVEDATA",
            "/sdcard/Android/data/$pkg/files/PSP/PPSSPP_STATE",
        )
        // PPSSPP creates .nomedia even in otherwise empty save directories.
        val hasSharedSaves = context.root.anyPathHasFiles(SHARED_SAVE_PATHS, SAVE_CHECK_IGNORE_NAMES)
        val hasAppSaves = context.root.anyPathHasFiles(appSavePaths, SAVE_CHECK_IGNORE_NAMES)
        val hasExistingSaves = hasSharedSaves || hasAppSaves

        val stagedFiles = mutableListOf<StagedFile>()
        val systemBase: String

        if (!hasExistingSaves) {
            stagedFiles.add(
                StagedFile(
                    localFile = stageTextFile(
                        cacheDir = context.cacheDir,
                        prefix = "ppsspp_memstick_",
                        suffix = ".txt",
                        // PPSSPP opens the entire file verbatim. It needs the root
                        // document within the granted tree, without a trailing newline.
                        content = "${pspFolder.safTreeUri}/document/${pspFolder.safTreeUri.substringAfterLast('/')}",
                    ),
                    destPath = "/data/data/$pkg/files/memstick_dir.txt",
                ),
            )
            systemBase = "${pspFolder.posixPath}/PSP/SYSTEM"
        } else {
            systemBase =
                if (hasSharedSaves) {
                    SHARED_PSP_SYSTEM_DIR
                } else {
                    "/sdcard/Android/data/$pkg/files/PSP/SYSTEM"
                }
        }

        stagedFiles.add(
            StagedFile(
                localFile = stageTextFile(
                    cacheDir = context.cacheDir,
                    prefix = "ppsspp_ini_",
                    suffix = ".ini",
                    content = buildPpssppIni(pspFolder.posixPath),
                ),
                destPath = "$systemBase/ppsspp.ini",
            ),
        )
        stagedFiles.add(
            StagedFile(
                localFile = stageTextFile(
                    cacheDir = context.cacheDir,
                    prefix = "ppsspp_controls_",
                    suffix = ".ini",
                    content = buildControlsIni(context.device.faceButtons),
                ),
                destPath = "$systemBase/controls.ini",
            ),
        )

        if (pkg == PPSSPP_DUO_PACKAGE && context.device.isDualScreen) {
            stagedFiles.add(
                StagedFile(
                    localFile = stageTextFile(
                        cacheDir = context.cacheDir,
                        prefix = "ppsspp_duo_",
                        suffix = ".xml",
                        content = buildPpssppDuoPrefsXml(),
                    ),
                    destPath = "/data/data/$PPSSPP_DUO_PACKAGE/shared_prefs/ppsspp_duo.xml",
                    fileMode = SHARED_PREFS_FILE_MODE,
                ),
            )
        }

        val committed = context.root.commitFiles(pkg, context.targetUid, stagedFiles)
        if (!committed) {
            warnings.add("commitFiles failed for $pkg")
        }

        val saveNote =
            if (hasExistingSaves) {
                "preserved existing saves"
            } else {
                "memstick=${pspFolder.posixPath}"
            }
        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = "Configured $pkg ($saveNote)",
            warnings = warnings,
        )
    }
}

internal fun buildPpssppIni(pspRomDir: String): String =
    buildString {
        appendLine("[General]")
        appendLine("CurrentDirectory = $pspRomDir")
        appendLine()
        appendLine("[Control]")
        appendLine("ShowTouchControls = False")
    }

internal fun buildControlsIni(face: FaceButtonKeyCodes): String {
    fun pad(code: Int): String = "$DEVICE_ID_PAD_0-$code"
    fun chord(first: Int, second: Int): String = "${pad(first)}:${pad(second)}"

    return buildString {
        appendLine("[ControlMapping]")
        appendLine("Up = ${pad(KEYCODE_DPAD_UP)},${pad(AXIS_HAT_Y_NEG)}")
        appendLine("Down = ${pad(KEYCODE_DPAD_DOWN)},${pad(AXIS_HAT_Y_POS)}")
        appendLine("Left = ${pad(KEYCODE_DPAD_LEFT)},${pad(AXIS_HAT_X_NEG)}")
        appendLine("Right = ${pad(KEYCODE_DPAD_RIGHT)},${pad(AXIS_HAT_X_POS)}")
        appendLine("Cross = ${pad(face.south)}")
        appendLine("Circle = ${pad(face.east)}")
        appendLine("Square = ${pad(face.west)}")
        appendLine("Triangle = ${pad(face.north)}")
        appendLine("Start = ${pad(KEYCODE_BUTTON_START)}")
        appendLine("Select = ${pad(KEYCODE_BUTTON_SELECT)}")
        appendLine("L = ${pad(KEYCODE_BUTTON_L1)}")
        appendLine("R = ${pad(KEYCODE_BUTTON_R1)}")
        appendLine("An.Up = ${pad(AXIS_Y_NEG)}")
        appendLine("An.Down = ${pad(AXIS_Y_POS)}")
        appendLine("An.Left = ${pad(AXIS_X_NEG)}")
        appendLine("An.Right = ${pad(AXIS_X_POS)}")
        appendLine("Pause = ${chord(KEYCODE_BUTTON_SELECT, KEYCODE_DPAD_DOWN)}")
        appendLine("Save State = ${chord(KEYCODE_BUTTON_SELECT, KEYCODE_BUTTON_R1)}")
        appendLine("Load State = ${chord(KEYCODE_BUTTON_SELECT, KEYCODE_BUTTON_L1)}")
        appendLine("Next Slot = ${chord(KEYCODE_BUTTON_START, KEYCODE_BUTTON_R1)}")
        appendLine("Previous Slot = ${chord(KEYCODE_BUTTON_START, KEYCODE_BUTTON_L1)}")
        appendLine("SpeedToggle = ${chord(KEYCODE_BUTTON_SELECT, KEYCODE_BUTTON_R2)}")
        appendLine("Rewind = ${chord(KEYCODE_BUTTON_SELECT, KEYCODE_BUTTON_L2)}")
        appendLine("Screenshot = ${chord(KEYCODE_BUTTON_SELECT, face.east)}")
        appendLine("Exit App = ${chord(KEYCODE_BUTTON_SELECT, KEYCODE_BUTTON_START)}")
    }
}

internal fun buildPpssppDuoPrefsXml(): String =
    buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <boolean name=\"game_on_second_display\" value=\"false\" />")
        appendLine("    <boolean name=\"gesture_hint_shown\" value=\"true\" />")
        appendLine("    <boolean name=\"remember_per_game\" value=\"true\" />")
        appendLine("</map>")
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
