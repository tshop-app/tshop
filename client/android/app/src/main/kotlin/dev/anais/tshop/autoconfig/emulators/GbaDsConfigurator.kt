package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.DeviceProfile
import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.StagedFile
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val CONFIGURATOR_ID = "gba-ds"
private const val PACKAGE_GBA_DS = "io.github.kyannon.gbads"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
private const val DEFAULT_DATA_DIR = "/storage/emulated/0/GBA DS"
private const val DATA_FOLDER_CFG_PATH = "/data/data/$PACKAGE_GBA_DS/files/data-folder.cfg"
private const val GBA_BIOS_FILENAME = "gba_bios.bin"

private val EXISTING_SAVE_PATHS: List<String> = listOf(
    "/storage/emulated/0/GBA DS/saves",
    "/storage/emulated/0/GBA DS/states",
    "/sdcard/Android/data/$PACKAGE_GBA_DS/files/saves",
)

/**
 * Auto-configurator for GBA DS (`io.github.kyannon.gbads`).
 *
 * Grants `MANAGE_EXTERNAL_STORAGE`, configures `data-folder.cfg`, `gba-ds.cfg`,
 * and EmuDeck-compatible `hotkeys.cfg`, keeps battery saves alongside ROMs when
 * no pre-existing saves exist, aligns A/B layout and dual-screen mode to
 * [DeviceProfile], and wires `gba_bios.bin` if present.
 */
class GbaDsConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_GBA_DS

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)
        if (!context.root.allowAppOp(pkg, APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to allow $APPOP_MANAGE_EXTERNAL_STORAGE")
        }

        val gba = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.GBA,
            createIfMissing = true,
        )

        val hasExistingSaves = context.root.anyPathHasFiles(EXISTING_SAVE_PATHS)
        val gbaSavesPath: String?
        val dataDir: String
        if (hasExistingSaves) {
            gbaSavesPath = null
            dataDir = DEFAULT_DATA_DIR
        } else {
            val systemFolderName = File(gba.posixPath).name
            val gbaSaves = context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$systemFolderName/saves",
                createIfMissing = true,
            )
            gbaSavesPath = gbaSaves.posixPath
            dataDir = gbaSaves.posixPath
        }

        var biosInstalled = false
        val gbaBios = context.storage.bios.findGbaBios()
        if (gbaBios != null) {
            biosInstalled = context.root.installFileIntoPackage(
                packageName = pkg,
                targetUid = context.targetUid,
                sourcePath = gbaBios.absolutePath,
                destPath = "$dataDir/bios/$GBA_BIOS_FILENAME",
            )
            if (!biosInstalled) {
                warnings.add("Failed to install $GBA_BIOS_FILENAME")
            }
        }

        val stagedFiles = mutableListOf<StagedFile>()
        if (gbaSavesPath != null) {
            stagedFiles.add(
                StagedFile(
                    localFile = stageTextFile(
                        context.cacheDir,
                        "gbads_data_folder_",
                        buildGbaDsDataFolderCfg(gbaSavesPath),
                    ),
                    destPath = DATA_FOLDER_CFG_PATH,
                ),
            )
        }

        val gbaDsCfg = buildGbaDsConfigCfg(
            romsPath = gba.posixPath,
            savesPath = gbaSavesPath,
            device = context.device,
            biosInstalled = biosInstalled,
        )
        stagedFiles.add(
            StagedFile(
                localFile = stageTextFile(context.cacheDir, "gbads_cfg_", gbaDsCfg),
                destPath = "$dataDir/gba-ds.cfg",
            ),
        )

        // GBA DS 1.9.6 loads menu overrides from states/. A populated states/
        // also prevents first-run language setup. Keep any user hotkeys on reinstall.
        val hotkeysPath = "$dataDir/states/hotkeys.cfg"
        if (!context.root.anyPathHasFiles(listOf(hotkeysPath))) {
            stagedFiles.add(
                stageTextFile(context.cacheDir, "gbads_hotkeys_", buildGbaDsHotkeysCfg(), hotkeysPath),
            )
        }
        // library.c shows this notice based on GammaOS alone, even with one panel.
        if (!context.device.isDualScreen && context.device.model.contains("GammaOS")) {
            stagedFiles.add(
                stageTextFile(context.cacheDir, "gbads_noted_", "", "$dataDir/states/gammaos-dualstack-noted"),
            )
        }

        val committed = context.root.commitFiles(
            packageName = pkg,
            targetUid = context.targetUid,
            stagedFiles = stagedFiles,
        )
        if (!committed) {
            warnings.add("Failed to commit GBA DS configuration files")
        }

        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = if (committed) {
                "Configured GBA DS for ${gba.posixPath}"
            } else {
                "Failed to write GBA DS configuration"
            },
            warnings = warnings,
        )
    }
}

// android_data_setup moves data_dir_now to data_dir (default: internal storage).
// Seed both so first launch neither moves files nor falls back to the default.
internal fun buildGbaDsDataFolderCfg(dataDir: String): String =
    "data_dir = $dataDir\ndata_dir_now = $dataDir\n"

internal fun buildGbaDsConfigCfg(
    romsPath: String,
    savesPath: String?,
    device: DeviceProfile,
    biosInstalled: Boolean,
): String =
    buildString {
        appendLine("rom_dir = $romsPath")
        if (savesPath != null) {
            appendLine("save_dir = $romsPath")
            appendLine("state_dir = $savesPath/states")
        }
        appendLine("ab_swap = ${if (device.isNintendoLayout) "0" else "1"}")
        appendLine("layout = ${if (device.isDualScreen) "dual" else "single"}")
        if (biosInstalled) {
            appendLine("gba_bios = 1")
        }
    }

internal fun buildGbaDsHotkeysCfg(): String =
    buildString {
        appendLine("hotkey = select")
        // The menu combo would consume Select+Start before hotkey_quit.
        appendLine("menu_combo = none")
        appendLine("hotkey_quick_menu = down")
        appendLine("hotkey_shader = x")
        appendLine("hotkey_save_state = r")
        appendLine("hotkey_load_state = l")
        appendLine("hotkey_fast_forward_toggle = r2")
        appendLine("hotkey_rewind_toggle = l2")
        appendLine("hotkey_quit = start")
        appendLine("hotkey_swap_screens = y")
    }

private fun stageTextFile(cacheDir: File, prefix: String, content: String): File {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val tempFile = File.createTempFile(prefix, ".tmp", cacheDir)
    tempFile.writeText(content, Charsets.UTF_8)
    return tempFile
}
