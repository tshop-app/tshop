package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val CONFIGURATOR_ID = "vita3k"
private const val PACKAGE_VITA3K_PLUS = "org.vita3kplus.emulator"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
// Android initialize_session sets config_path to storageRootPath; only VitaFS defaults to vita/.
private const val CONFIG_YML_PATH =
    "/sdcard/Android/data/$PACKAGE_VITA3K_PLUS/files/config.yml"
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
 * are detected, and leaves the app's controller-aware
 * overlay defaults and any retained layout untouched.
 */
class Vita3kConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_VITA3K_PLUS

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        // A retained config can point to an existing VitaFS outside the default save paths.
        if (context.root.anyPathHasFiles(listOf(CONFIG_YML_PATH))) {
            return PostConfigResult(id, applied = false, summary = "Kept existing Vita3K+ configuration")
        }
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

        // Vita3K+ 1.4 AppNavigation checks AppStorage before reading native config.yml.
        val stagedFiles = listOf(
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "vita3k_app_",
                content = renderSharedPrefsXml(listOf(SharedPrefEntry.BoolPref("initial_setup_completed", true))),
                destPath = privatePrefsPath(pkg, "vita3k_app"),
                fileMode = SHARED_PREFS_FILE_MODE,
            ),
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "vita3k_config_",
                content = configYml,
                destPath = CONFIG_YML_PATH,
                fileMode = NintendoConstants.EXTERNAL_FILE_MODE,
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

// Vita3K+ v1.4-Corrected config.cpp checks IsScalar() on every CONFIG_KEYBOARD
// entry before it applies defaults. One missing key rejects the entire file.
// Match the app-generated physical key names; all alternate bindings are Unbound.
private val keyboardDefaults = """
    button-select: ShiftRight
    button-start: Enter
    button-up: ArrowUp
    button-right: ArrowRight
    button-down: ArrowDown
    button-left: ArrowLeft
    button-l1: KeyQ
    button-r1: KeyE
    button-l2: KeyU
    button-r2: KeyO
    button-l3: KeyF
    button-r3: KeyH
    button-triangle: KeyV
    button-circle: KeyC
    button-cross: KeyX
    button-square: KeyZ
    leftstick-left: KeyA
    leftstick-right: KeyD
    leftstick-up: KeyW
    leftstick-down: KeyS
    rightstick-left: KeyJ
    rightstick-right: KeyL
    rightstick-up: KeyI
    rightstick-down: KeyK
    button-psbutton: KeyP
    gui-fullscreen: F11
    gui-toggle-touch: KeyT
    gui-tilt: Unbound
    toggle-texture-replacement: Unbound
    take-screenshot: Unbound
    pinch-modifier: Unbound
    alternate-pinch-in: Unbound
    alternate-pinch-out: Unbound
""".trimIndent()

internal fun buildVita3kConfigYml(savesPath: String?): String =
    buildString {
        for (binding in keyboardDefaults.lineSequence()) {
            appendLine("keyboard-$binding")
            appendLine("keyboard-${binding.substringBefore(':')}-alt: Unbound")
        }
        appendLine("initial-setup: true")
        appendLine("show-welcome: false")
        appendLine("user-id: \"00\"")
        if (savesPath != null) {
            val normalized = "${savesPath.trimEnd('/')}/"
            appendLine("pref-path: \"${yamlDoubleQuoteEscape(normalized)}\"")
        }
    }

private fun yamlDoubleQuoteEscape(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")
