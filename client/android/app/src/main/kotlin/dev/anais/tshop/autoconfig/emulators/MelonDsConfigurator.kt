package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.DeviceProfile
import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_L1
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_R1
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_R2
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_SELECT
import dev.anais.tshop.autoconfig.KEYCODE_BUTTON_START
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.SystemId

private const val MELONDS_CONFIGURATOR_ID = "melonds"
private const val MELONDS_PACKAGE = "me.magnum.melonds"
private const val WATERMELONDS_PACKAGE = "me.magnum.melondualds"
private const val SOFT_INPUT_HIDE_WHEN_CONTROLLER = "hide_system_buttons_when_controller_connected"
private const val SAVE_STATE_LOCATION_SAVE_DIR = "save_dir"
private const val EXTERNAL_DISPLAY_MODE_DUAL_DS = "melon_dual_ds"

private val MELONDS_PACKAGES: Set<String> = setOf(
    MELONDS_PACKAGE,
    WATERMELONDS_PACKAGE,
)

private sealed class MelonAssignment {
    data object None : MelonAssignment()

    data class Key(val keyCode: Int) : MelonAssignment()

    data class Axis(val axisCode: Int, val direction: String) : MelonAssignment()

    data class Chord(val keyCode: Int, val modifierKeyCode: Int) : MelonAssignment()
}

private data class MelonInputEntry(
    val input: String,
    val assignment: MelonAssignment,
    val altAssignment: MelonAssignment = MelonAssignment.None,
)

/**
 * Post-install configurator for the melonDS family (`me.magnum.melonds` and
 * WatermelonDS `me.magnum.melondualds`).
 */
class MelonDsConfigurator : EmulatorConfigurator {
    override val id: String = MELONDS_CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName in MELONDS_PACKAGES

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val isWatermelon = pkg == WATERMELONDS_PACKAGE
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)

        val ndsFolder = context.storage.resolver.resolveSystem(
            romsRootPath = context.storage.romsRootPath,
            volumeId = context.storage.romsVolumeId,
            systemId = SystemId.NDS,
            createIfMissing = true,
        )
        if (!context.saf.grantPersistableTreeUri(pkg, ndsFolder.safTreeUri)) {
            warnings.add("Failed to grant SAF URI for ${ndsFolder.posixPath}")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(
            paths = existingSaveProbePaths(pkg),
            ignoreNames = SAVE_CHECK_IGNORE_NAMES,
        )

        val ndsBios = context.storage.bios.findNdsBiosSet()
        val biosTreeUri =
            if (ndsBios != null) {
                val biosDir = ndsBios.bios7.parentFile
                if (biosDir != null) {
                    val uri = buildSafTreeUriForDirectory(
                        resolver = context.storage.resolver,
                        volumeId = context.storage.romsVolumeId,
                        directory = biosDir,
                    )
                    if (!context.saf.grantPersistableTreeUri(pkg, uri)) {
                        warnings.add("Failed to grant SAF URI for NDS BIOS directory ${biosDir.absolutePath}")
                    }
                    uri
                } else {
                    null
                }
            } else {
                null
            }

        val prefsXml = buildPreferencesXml(
            versionCode = context.versionCode,
            ndsTreeUri = ndsFolder.safTreeUri,
            redirectSaves = !hasExistingSaves,
            biosTreeUri = biosTreeUri,
            enableWatermelonDualScreen = isWatermelon && context.device.isDualScreen,
        )
        val controllerJson = buildControllerConfigJson(
            device = context.device,
            isWatermelon = isWatermelon,
        )

        val stagedFiles = listOf(
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "melonds_prefs_",
                content = prefsXml,
                destPath = privatePrefsPath(pkg),
                fileMode = NintendoConstants.SHARED_PREFS_FILE_MODE,
                dirMode = NintendoConstants.SHARED_PREFS_DIR_MODE,
            ),
            stageTextFile(
                cacheDir = context.cacheDir,
                prefix = "melonds_controller_",
                content = controllerJson,
                destPath = privateFilesPath(pkg, "controller_config.json"),
                fileMode = NintendoConstants.PRIVATE_FILE_MODE,
            ),
        )

        val committed = context.root.commitFiles(pkg, context.targetUid, stagedFiles)
        if (!committed) {
            warnings.add("Failed to commit melonDS configuration files for $pkg")
        }

        val biosNote = if (biosTreeUri != null) "custom BIOS" else "FreeBIOS"
        val saveNote = if (!hasExistingSaves) "co-located saves" else "existing saves preserved"
        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = "Configured melonDS ($pkg) with ${ndsFolder.posixPath} ($biosNote, $saveNote)",
            warnings = warnings,
        )
    }
}

private fun existingSaveProbePaths(packageName: String): List<String> = listOf(
    externalFilesPath(packageName, "saves"),
    externalFilesPath(packageName, "savestates"),
    privateFilesPath(packageName, "saves"),
)

private fun buildPreferencesXml(
    versionCode: Long,
    ndsTreeUri: String,
    redirectSaves: Boolean,
    biosTreeUri: String?,
    enableWatermelonDualScreen: Boolean,
): String {
    val entries = mutableListOf<SharedPrefEntry>(
        SharedPrefEntry.LongPref("last_version", versionCode),
        SharedPrefEntry.StringSetPref("rom_search_dirs", listOf(ndsTreeUri)),
        SharedPrefEntry.StringPref("soft_input_behaviour", SOFT_INPUT_HIDE_WHEN_CONTROLLER),
    )
    if (redirectSaves) {
        entries.add(SharedPrefEntry.BoolPref("use_rom_dir", true))
        entries.add(SharedPrefEntry.StringPref("save_state_location", SAVE_STATE_LOCATION_SAVE_DIR))
    }
    if (biosTreeUri != null) {
        entries.add(SharedPrefEntry.BoolPref("use_custom_bios", true))
        entries.add(SharedPrefEntry.StringSetPref("bios_dir", listOf(biosTreeUri)))
    } else {
        entries.add(SharedPrefEntry.BoolPref("use_custom_bios", false))
    }
    if (enableWatermelonDualScreen) {
        entries.add(SharedPrefEntry.StringPref("external_display_mode", EXTERNAL_DISPLAY_MODE_DUAL_DS))
    }
    return renderSharedPrefsXml(entries)
}

private fun buildControllerConfigJson(
    device: DeviceProfile,
    isWatermelon: Boolean,
): String {
    val face = device.faceButtons
    val entries = mutableListOf(
        MelonInputEntry("A", MelonAssignment.Key(face.east)),
        MelonInputEntry("B", MelonAssignment.Key(face.south)),
        MelonInputEntry("X", MelonAssignment.Key(face.north)),
        MelonInputEntry("Y", MelonAssignment.Key(face.west)),
        MelonInputEntry(
            input = "UP",
            assignment = MelonAssignment.Key(NintendoConstants.KEYCODE_DPAD_UP),
            altAssignment = MelonAssignment.Axis(NintendoConstants.AXIS_Y, "NEGATIVE"),
        ),
        MelonInputEntry(
            input = "DOWN",
            assignment = MelonAssignment.Key(NintendoConstants.KEYCODE_DPAD_DOWN),
            altAssignment = MelonAssignment.Axis(NintendoConstants.AXIS_Y, "POSITIVE"),
        ),
        MelonInputEntry(
            input = "LEFT",
            assignment = MelonAssignment.Key(NintendoConstants.KEYCODE_DPAD_LEFT),
            altAssignment = MelonAssignment.Axis(NintendoConstants.AXIS_X, "NEGATIVE"),
        ),
        MelonInputEntry(
            input = "RIGHT",
            assignment = MelonAssignment.Key(NintendoConstants.KEYCODE_DPAD_RIGHT),
            altAssignment = MelonAssignment.Axis(NintendoConstants.AXIS_X, "POSITIVE"),
        ),
        MelonInputEntry("L", MelonAssignment.Key(KEYCODE_BUTTON_L1)),
        MelonInputEntry("R", MelonAssignment.Key(KEYCODE_BUTTON_R1)),
        MelonInputEntry("START", MelonAssignment.Key(KEYCODE_BUTTON_START)),
        MelonInputEntry("SELECT", MelonAssignment.Key(KEYCODE_BUTTON_SELECT)),
    )

    if (isWatermelon) {
        entries.add(MelonInputEntry("QUICK_SAVE", MelonAssignment.Chord(KEYCODE_BUTTON_R1, KEYCODE_BUTTON_SELECT)))
        entries.add(MelonInputEntry("QUICK_LOAD", MelonAssignment.Chord(KEYCODE_BUTTON_L1, KEYCODE_BUTTON_SELECT)))
        entries.add(MelonInputEntry("FAST_FORWARD", MelonAssignment.Chord(KEYCODE_BUTTON_R2, KEYCODE_BUTTON_SELECT)))
        entries.add(MelonInputEntry("PAUSE", MelonAssignment.Chord(face.south, KEYCODE_BUTTON_SELECT)))
        entries.add(MelonInputEntry("EXIT_GAME", MelonAssignment.Chord(KEYCODE_BUTTON_START, KEYCODE_BUTTON_SELECT)))
        entries.add(MelonInputEntry("SCREENSHOT", MelonAssignment.Chord(face.east, KEYCODE_BUTTON_SELECT)))
        entries.add(MelonInputEntry("SWAP_SCREENS", MelonAssignment.Chord(face.north, KEYCODE_BUTTON_SELECT)))
        entries.add(MelonInputEntry("CYCLE_LAYOUT", MelonAssignment.Chord(face.west, KEYCODE_BUTTON_SELECT)))
        entries.add(MelonInputEntry("HINGE", MelonAssignment.Chord(NintendoConstants.KEYCODE_DPAD_UP, KEYCODE_BUTTON_START)))
    }

    val noneType = if (isWatermelon) "none" else "None"
    return buildString {
        appendLine("{")
        appendLine("  \"inputMapper\": [")
        for ((index, entry) in entries.withIndex()) {
            val comma = if (index < entries.lastIndex) "," else ""
            appendLine("    {")
            appendLine("      \"input\": ${jsonQuoted(entry.input)},")
            appendLine("      \"assignment\": ${renderAssignmentJson(entry.assignment, noneType)},")
            appendLine("      \"altAssignment\": ${renderAssignmentJson(entry.altAssignment, noneType)}")
            appendLine("    }$comma")
        }
        if (isWatermelon) {
            appendLine("  ],")
            appendLine("  \"slot2AnalogMapping\": null")
        } else {
            appendLine("  ]")
        }
        appendLine("}")
    }
}

private fun renderAssignmentJson(
    assignment: MelonAssignment,
    noneType: String,
): String =
    when (assignment) {
        is MelonAssignment.None ->
            """{"type": "$noneType"}"""

        is MelonAssignment.Key ->
            """{"type": "key", "deviceId": null, "keyCode": ${assignment.keyCode}}"""

        is MelonAssignment.Axis ->
            """{"type": "axis", "deviceId": null, "axisCode": ${assignment.axisCode}, "direction": ${jsonQuoted(assignment.direction)}}"""

        is MelonAssignment.Chord ->
            """{"type": "chord", "deviceId": null, "keyCode": ${assignment.keyCode}, "modifierKeyCode": ${assignment.modifierKeyCode}}"""
    }
