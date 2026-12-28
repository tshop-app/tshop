package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.DeviceProfile
import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.StagedFile
import dev.anais.tshop.autoconfig.SystemId
import java.io.File

private const val CONFIGURATOR_ID = "pokedaisy"
private const val PACKAGE_POKEDAISY = "com.pokedaisy.app"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
private const val PREFS_PATH = "/data/data/$PACKAGE_POKEDAISY/shared_prefs/pokedaisy.xml"
private const val SHARED_PREFS_FILE_MODE = "0660"

private val EXISTING_SAVE_PATHS: List<String> = listOf(
    "/sdcard/Android/data/$PACKAGE_POKEDAISY/files/saves",
    "/data/data/$PACKAGE_POKEDAISY/files/saves",
)

/**
 * Auto-configurator for PokeDaisy (`com.pokedaisy.app`).
 *
 * Grants `MANAGE_EXTERNAL_STORAGE`, skips onboarding dialogs, wires GBA/NDS/3DS
 * ROM folders, redirects saves/states into `<ROMs>/nds/saves` when no
 * pre-existing saves exist, hides touch controls, enables dual-screen launcher
 * mode on dual-screen handhelds, and binds native EmuDeck chord hotkeys.
 */
class PokeDaisyConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_POKEDAISY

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
        val nds = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.NDS,
            createIfMissing = true,
        )
        val n3ds = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.N3DS,
            createIfMissing = true,
        )

        val hasExistingSaves = context.root.anyPathHasFiles(EXISTING_SAVE_PATHS)
        val savesDir = if (hasExistingSaves) {
            null
        } else {
            val ndsFolderName = File(nds.posixPath).name
            context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$ndsFolderName/saves",
                createIfMissing = true,
            ).posixPath
        }

        val prefsXml = buildPokeDaisyPrefsXml(
            gbaPath = gba.posixPath,
            ndsPath = nds.posixPath,
            n3dsPath = n3ds.posixPath,
            savesDir = savesDir,
            device = context.device,
        )

        val committed = context.root.commitFiles(
            packageName = pkg,
            targetUid = context.targetUid,
            stagedFiles = listOf(
                StagedFile(
                    localFile = stageTextFile(context.cacheDir, "pokedaisy_prefs_", prefsXml),
                    destPath = PREFS_PATH,
                    fileMode = SHARED_PREFS_FILE_MODE,
                ),
            ),
        )
        if (!committed) {
            warnings.add("Failed to commit $PREFS_PATH")
        }

        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = if (committed) {
                "Configured PokeDaisy for GBA/NDS/3DS ROM folders"
            } else {
                "Failed to write PokeDaisy configuration"
            },
            warnings = warnings,
        )
    }
}

internal fun buildPokeDaisyPrefsXml(
    gbaPath: String,
    ndsPath: String,
    n3dsPath: String,
    savesDir: String?,
    device: DeviceProfile,
): String {
    val romsFolders = "${xmlTextEscape(gbaPath)}\n${xmlTextEscape(ndsPath)}\n${xmlTextEscape(n3dsPath)}"
    return buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        appendLine("    <boolean name=\"setup_done\" value=\"true\" />")
        appendLine("    <boolean name=\"app_view_asked\" value=\"true\" />")
        appendLine("    <boolean name=\"crash_reports_asked\" value=\"true\" />")
        appendLine("    <boolean name=\"guide_notice_ok\" value=\"true\" />")
        appendLine("    <string name=\"roms_folders\">$romsFolders</string>")
        if (savesDir != null) {
            appendLine("    <string name=\"saves_dir_override\">${xmlTextEscape(savesDir)}</string>")
            appendLine("    <string name=\"states_dir_override\">${xmlTextEscape(savesDir)}/states</string>")
        }
        appendLine("    <int name=\"touch_controls\" value=\"0\" />")
        if (device.isDualScreen) {
            appendLine("    <boolean name=\"dual_screen_launcher\" value=\"true\" />")
            appendLine("    <boolean name=\"single_screen\" value=\"false\" />")
        }
        appendLine("    <boolean name=\"hotkeys_enabled\" value=\"true\" />")
        appendLine("    <string name=\"exit_game\">BUTTON_SELECT+BUTTON_START</string>")
        appendLine("    <string name=\"quick_menu\">BUTTON_SELECT+DPAD_DOWN</string>")
        appendLine("    <string name=\"save_state\">BUTTON_SELECT+BUTTON_R1</string>")
        appendLine("    <string name=\"load_state\">BUTTON_SELECT+BUTTON_L1</string>")
        appendLine("    <string name=\"slot_next\">BUTTON_START+BUTTON_R1</string>")
        appendLine("    <string name=\"slot_prev\">BUTTON_START+BUTTON_L1</string>")
        appendLine("    <string name=\"ff_hold\">BUTTON_SELECT+BUTTON_R2</string>")
        appendLine("    <string name=\"rewind_hold\">BUTTON_SELECT+BUTTON_L2</string>")
        appendLine("</map>")
    }
}

private fun xmlTextEscape(value: String): String =
    value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

private fun stageTextFile(cacheDir: File, prefix: String, content: String): File {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val tempFile = File.createTempFile(prefix, ".tmp", cacheDir)
    tempFile.writeText(content, Charsets.UTF_8)
    return tempFile
}
