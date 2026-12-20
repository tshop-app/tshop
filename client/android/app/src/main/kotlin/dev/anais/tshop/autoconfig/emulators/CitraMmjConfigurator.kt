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

private const val CONFIGURATOR_ID = "citra-mmj"
private const val PACKAGE_CITRA_MMJ = "org.citra.emu"
private const val PERMISSION_READ_EXTERNAL_STORAGE = "android.permission.READ_EXTERNAL_STORAGE"
private const val PERMISSION_WRITE_EXTERNAL_STORAGE = "android.permission.WRITE_EXTERNAL_STORAGE"
private const val USER_DIR = "/sdcard/Android/data/$PACKAGE_CITRA_MMJ/files/citra-emu"
private const val CONFIG_PATH = "$USER_DIR/config/config-mmj.ini"
private const val AES_KEYS_FILENAME = "aes_keys.txt"
private const val AES_KEYS_DEST_PATH = "$USER_DIR/sysdata/$AES_KEYS_FILENAME"
private const val KEYCODE_DPAD_UP = 19
private const val KEYCODE_DPAD_DOWN = 20
private const val KEYCODE_DPAD_LEFT = 21
private const val KEYCODE_DPAD_RIGHT = 22
private const val AXIS_X = 0
private const val AXIS_Y = 1
private const val AXIS_Z = 11
private const val AXIS_RZ = 14

/**
 * Auto-configurator for Citra MMJ (`org.citra.emu`).
 *
 * Grants legacy storage permissions, writes `config-mmj.ini` with the resolved
 * 3DS ROM folder, built-in gamepad mappings aligned to the handheld's physical
 * face buttons, touch-overlay suppression, dual-screen layout when present,
 * and wires user-supplied `aes_keys.txt` if found.
 */
class CitraMmjConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_CITRA_MMJ

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)
        if (!context.root.grantPermission(pkg, PERMISSION_READ_EXTERNAL_STORAGE)) {
            warnings.add("Failed to grant $PERMISSION_READ_EXTERNAL_STORAGE")
        }
        if (!context.root.grantPermission(pkg, PERMISSION_WRITE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to grant $PERMISSION_WRITE_EXTERNAL_STORAGE")
        }

        val n3ds = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.N3DS,
            createIfMissing = true,
        )

        val configText = buildCitraMmjConfigIni(
            romsPath = n3ds.posixPath,
            device = context.device,
        )
        val configFile = stageTextFile(context.cacheDir, "citra_mmj_config_", configText)
        val committed = context.root.commitFiles(
            packageName = pkg,
            targetUid = context.targetUid,
            stagedFiles = listOf(
                StagedFile(
                    localFile = configFile,
                    destPath = CONFIG_PATH,
                ),
            ),
        )
        if (!committed) {
            warnings.add("Failed to commit $CONFIG_PATH")
        }

        val aesKeys = context.storage.bios.findFile(AES_KEYS_FILENAME)
        if (aesKeys != null) {
            val installed = context.root.installFileIntoPackage(
                packageName = pkg,
                targetUid = context.targetUid,
                sourcePath = aesKeys.absolutePath,
                destPath = AES_KEYS_DEST_PATH,
            )
            if (!installed) {
                warnings.add("Failed to install $AES_KEYS_FILENAME")
            }
        }

        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = if (committed) {
                "Configured Citra MMJ for ${n3ds.posixPath}"
            } else {
                "Failed to write Citra MMJ configuration"
            },
            warnings = warnings,
        )
    }
}

internal fun buildCitraMmjConfigIni(
    romsPath: String,
    device: DeviceProfile,
): String {
    val face = device.faceButtons
    return buildString {
        appendLine("[General]")
        appendLine("game_storage_path = $romsPath")
        appendLine()
        appendLine("[Controls]")
        appendLine("input_overlay_hide = true")
        appendLine("button_a = code:${face.east},dir:+")
        appendLine("button_b = code:${face.south},dir:+")
        appendLine("button_x = code:${face.north},dir:+")
        appendLine("button_y = code:${face.west},dir:+")
        appendLine("button_up = code:$KEYCODE_DPAD_UP,dir:+")
        appendLine("button_down = code:$KEYCODE_DPAD_DOWN,dir:+")
        appendLine("button_left = code:$KEYCODE_DPAD_LEFT,dir:+")
        appendLine("button_right = code:$KEYCODE_DPAD_RIGHT,dir:+")
        appendLine("button_l = code:$KEYCODE_BUTTON_L1,dir:+")
        appendLine("button_r = code:$KEYCODE_BUTTON_R1,dir:+")
        appendLine("button_zl = code:$KEYCODE_BUTTON_L2,dir:+")
        appendLine("button_zr = code:$KEYCODE_BUTTON_R2,dir:+")
        appendLine("button_start = code:$KEYCODE_BUTTON_START,dir:+")
        appendLine("button_select = code:$KEYCODE_BUTTON_SELECT,dir:+")
        appendLine("circle_pad_up = code:$AXIS_Y,dir:-")
        appendLine("circle_pad_down = code:$AXIS_Y,dir:+")
        appendLine("circle_pad_left = code:$AXIS_X,dir:-")
        appendLine("circle_pad_right = code:$AXIS_X,dir:+")
        appendLine("c_stick_up = code:$AXIS_RZ,dir:-")
        appendLine("c_stick_down = code:$AXIS_RZ,dir:+")
        appendLine("c_stick_left = code:$AXIS_Z,dir:-")
        appendLine("c_stick_right = code:$AXIS_Z,dir:+")
        if (device.isDualScreen) {
            appendLine()
            appendLine("[Renderer]")
            appendLine("layout_option = 2")
            appendLine("screen_presentation_mode = 1")
        }
    }
}

private fun stageTextFile(cacheDir: File, prefix: String, content: String): File {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val tempFile = File.createTempFile(prefix, ".tmp", cacheDir)
    tempFile.writeText(content, Charsets.UTF_8)
    return tempFile
}
