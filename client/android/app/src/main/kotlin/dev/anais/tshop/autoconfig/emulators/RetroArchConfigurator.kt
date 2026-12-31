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
import dev.anais.tshop.autoconfig.RetroArchCoreFetcher
import dev.anais.tshop.autoconfig.StagedFile
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipFile

const val RETROARCH_PACKAGE_NAME = "com.retroarch.aarch64"

private const val CONFIGURATOR_ID = "retroarch"
private const val PERMISSION_READ_EXTERNAL_STORAGE = "android.permission.READ_EXTERNAL_STORAGE"
private const val PERMISSION_WRITE_EXTERNAL_STORAGE = "android.permission.WRITE_EXTERNAL_STORAGE"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"

private const val RETROARCH_EXTERNAL_FILES_DIR =
    "/sdcard/Android/data/$RETROARCH_PACKAGE_NAME/files"
private const val RETROARCH_CFG_DEST_PATH = "$RETROARCH_EXTERNAL_FILES_DIR/retroarch.cfg"
private const val RETROARCH_CONFIG_DIR = "/storage/emulated/0/RetroArch/config"
private const val RETROARCH_REMAPS_DIR = "/storage/emulated/0/RetroArch/config/remaps"
private const val RETROARCH_AUTOCONFIG_DIR =
    "/data/data/$RETROARCH_PACKAGE_NAME/autoconfig/android"
private const val RETROARCH_OZONE_ASSETS_DIR =
    "/data/data/$RETROARCH_PACKAGE_NAME/assets/ozone"
internal const val RETROARCH_LIBRETRO_DIR = "/data/user/0/$RETROARCH_PACKAGE_NAME/cores/"
private const val RETROARCH_LIBRETRO_INFO_PATH = "/data/user/0/$RETROARCH_PACKAGE_NAME/info"

private const val APK_OZONE_ASSETS_PREFIX = "assets/assets/ozone/"
private const val OZONE_ICONS_SUBPATH = "png/icons/"
private const val EXTRACT_BUFFER_SIZE = 32 * 1024

// Genesis Plus GX: RETRO_DEVICE_MDPAD_6B = RETRO_DEVICE_SUBCLASS(RETRO_DEVICE_JOYPAD, 1) = (1 << 8) | 1.
private const val GENESIS_PLUS_GX_DEVICE_MDPAD_6B = "257"

private const val EXTERNAL_FILE_MODE = "0660"
private const val PRIVATE_CONFIG_FILE_MODE = "0644"

private const val KEYCODE_BUTTON_THUMBL = 106
private const val KEYCODE_BUTTON_THUMBR = 107

private const val THOR_VENDOR_ID = 8224
private const val THOR_ODIN_PRODUCT_ID = 273
private const val THOR_XBOX_PRODUCT_ID = 274

private val PREEXISTING_SAVE_PATHS: List<String> = listOf(
    "/storage/emulated/0/RetroArch/saves",
    "/storage/emulated/0/RetroArch/states",
    "$RETROARCH_EXTERNAL_FILES_DIR/saves",
    "$RETROARCH_EXTERNAL_FILES_DIR/states",
)

private val STANDARD_RETROPAD_CORE_NAMES: List<String> = listOf(
    "Nestopia",
    "Snes9x",
    "Gambatte",
    "mGBA",
    "PicoDrive",
    "Beetle PCE",
    "Beetle PCE Fast",
    "FinalBurn Neo",
    "MAME 2003-Plus",
    "Beetle VB",
    "SwanStation",
    "Flycast",
    "DOSBox-pure",
    "PUAE",
    "ScummVM",
    "Stella",
    "Opera",
)

private data class StagedConfigSpec(
    val relativeStageName: String,
    val destPath: String,
    val content: String,
    val fileMode: String,
)

/**
 * Post-install configurator for RetroArch AArch64 (`com.retroarch.aarch64`).
 *
 * Writes `retroarch.cfg` (Ozone menu, hidden touch overlay, ROM/BIOS wiring,
 * co-located saves unless pre-existing saves are detected, EmuDeck hotkeys),
 * dual-mode AYN Thor autoconfig profiles when running on Thor, and essential
 * per-core overrides/remaps synchronously in a single batched [RootFs] commit,
 * then kicks off [RetroArchCoreFetcher] asynchronously in the background.
 */
class RetroArchConfigurator(
    private val coreFetcher: RetroArchCoreFetcher? = RetroArchCoreFetcher(),
    private val launchCoresAsync: Boolean = true,
) : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == RETROARCH_PACKAGE_NAME

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val warnings = mutableListOf<String>()

        context.root.forceStop(context.packageName)

        if (!context.root.allowAppOp(context.packageName, APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to allow $APPOP_MANAGE_EXTERNAL_STORAGE")
        }
        if (!context.root.grantPermission(context.packageName, PERMISSION_READ_EXTERNAL_STORAGE)) {
            warnings.add("Failed to grant $PERMISSION_READ_EXTERNAL_STORAGE")
        }
        if (!context.root.grantPermission(context.packageName, PERMISSION_WRITE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to grant $PERMISSION_WRITE_EXTERNAL_STORAGE")
        }

        val hasExistingSaves = context.root.anyPathHasFiles(PREEXISTING_SAVE_PATHS)
        val biosDir = context.storage.bios.findBiosDirectory()?.absolutePath
            ?: "${context.storage.romsRootPath.trimEnd('/')}/bios"

        val specs = buildAllConfigSpecs(
            romsRootPath = context.storage.romsRootPath,
            biosDir = biosDir,
            device = context.device,
            hasExistingSaves = hasExistingSaves,
        )

        val stageDir = File(
            context.cacheDir,
            "retroarch_cfg_${System.nanoTime()}_${UUID.randomUUID()}",
        )
        var ozoneAssetCount = 0
        val committed = try {
            stageDir.mkdirs()
            val stagedFiles = mutableListOf<StagedFile>()
            for (spec in specs) {
                val localFile = File(stageDir, spec.relativeStageName)
                localFile.parentFile?.mkdirs()
                localFile.writeText(spec.content, Charsets.UTF_8)
                stagedFiles.add(
                    StagedFile(
                        localFile = localFile,
                        destPath = spec.destPath,
                        fileMode = spec.fileMode,
                    ),
                )
            }
            try {
                stagedFiles.addAll(stageRetroArchPlaylists(context.storage.romsRootPath, stageDir))
            } catch (e: Exception) {
                warnings.add("Could not import RetroArch playlists: ${e.message}")
            }
            val ozoneAssets = stageOzoneUiAssetsFromApk(
                apkPath = context.apkPath,
                stageDir = File(stageDir, "ozone_assets"),
                warnings = warnings,
            )
            ozoneAssetCount = ozoneAssets.size
            stagedFiles.addAll(ozoneAssets)

            context.root.commitFiles(
                packageName = context.packageName,
                targetUid = context.targetUid,
                stagedFiles = stagedFiles,
            )
        } finally {
            runCatching { stageDir.deleteRecursively() }
        }

        if (!committed) {
            warnings.add("Failed to commit RetroArch configuration files")
            return PostConfigResult(
                configuratorId = id,
                applied = false,
                summary = "Failed to write RetroArch configuration",
                warnings = warnings,
            )
        }

        if (launchCoresAsync && coreFetcher != null) {
            coreFetcher.launchAsync(context)
        }

        val saveNote = if (hasExistingSaves) {
            "preserved existing save directories"
        } else {
            "co-located saves with ROMs"
        }
        val ozoneNote = if (ozoneAssetCount > 0) ", $ozoneAssetCount Ozone assets" else ""
        return PostConfigResult(
            configuratorId = id,
            applied = true,
            summary = "Configured RetroArch (${specs.size} files$ozoneNote, $saveNote)",
            warnings = warnings,
        )
    }
}

private fun buildAllConfigSpecs(
    romsRootPath: String,
    biosDir: String,
    device: DeviceProfile,
    hasExistingSaves: Boolean,
): List<StagedConfigSpec> {
    val specs = mutableListOf<StagedConfigSpec>()

    specs.add(
        StagedConfigSpec(
            relativeStageName = "retroarch.cfg",
            destPath = RETROARCH_CFG_DEST_PATH,
            content = buildRetroArchCfg(
                romsRootPath = romsRootPath,
                biosDir = biosDir,
                device = device,
                hasExistingSaves = hasExistingSaves,
            ),
            fileMode = EXTERNAL_FILE_MODE,
        ),
    )

    if (device.isAynThor) {
        specs.add(
            StagedConfigSpec(
                relativeStageName = "autoconfig/AYN_Thor_Xbox.cfg",
                destPath = "$RETROARCH_AUTOCONFIG_DIR/AYN_Thor_Xbox.cfg",
                content = buildAynThorXboxAutoconfig(),
                fileMode = PRIVATE_CONFIG_FILE_MODE,
            ),
        )
        specs.add(
            StagedConfigSpec(
                relativeStageName = "autoconfig/AYN_Thor_Odin.cfg",
                destPath = "$RETROARCH_AUTOCONFIG_DIR/AYN_Thor_Odin.cfg",
                content = buildAynThorOdinAutoconfig(),
                fileMode = PRIVATE_CONFIG_FILE_MODE,
            ),
        )
    }

    specs.addAll(buildCoreOverrideAndRemapSpecs())
    return specs
}

private fun buildRetroArchCfg(
    romsRootPath: String,
    biosDir: String,
    device: DeviceProfile,
    hasExistingSaves: Boolean,
): String {
    // In RetroArch's default RetroPad layout, East = A = OK and South = B = Cancel
    // (Nintendo convention). Therefore:
    // - Nintendo layout (isNintendoLayout == true) -> menu_swap_ok_cancel_buttons = "false"
    // - Xbox layout (isNintendoLayout == false)    -> menu_swap_ok_cancel_buttons = "true"
    val swapOkCancel = if (device.isNintendoLayout) "false" else "true"

    val entries = linkedMapOf(
        "rgui_browser_directory" to romsRootPath,
        "playlist_directory" to PLAYLIST_DIR,
        "system_directory" to biosDir,
    )

    if (!hasExistingSaves) {
        entries["savefiles_in_content_dir"] = "true"
        entries["savestates_in_content_dir"] = "true"
        entries["sort_savefiles_enable"] = "false"
        entries["sort_savestates_enable"] = "false"
    }

    entries["input_overlay_enable"] = "false"
    entries["menu_driver"] = "ozone"
    entries["menu_swap_ok_cancel_buttons"] = swapOkCancel
    entries["input_autodetect_enable"] = "true"
    // Non-forced Left Analog: RetroArch stops mirroring the D-pad when a core requests analog input.
    entries["input_player1_analog_dpad_mode"] = "1"
    entries["libretro_directory"] = RETROARCH_LIBRETRO_DIR
    entries["libretro_info_path"] = RETROARCH_LIBRETRO_INFO_PATH
    entries["rewind_enable"] = "false"

    // EmuDeck baseline hotkeys shared across all Android handhelds.
    entries["input_enable_hotkey_btn"] = KEYCODE_BUTTON_SELECT.toString()
    entries["input_menu_toggle_btn"] = "h0down"
    entries["input_menu_toggle_gamepad_combo"] = "9"
    entries["input_save_state_btn"] = KEYCODE_BUTTON_R1.toString()
    entries["input_load_state_btn"] = KEYCODE_BUTTON_L1.toString()
    entries["input_state_slot_increase_btn"] = "h0right"
    entries["input_state_slot_decrease_btn"] = "h0left"
    entries["input_runahead_toggle_btn"] = "h0up"
    entries["input_exit_emulator_btn"] = KEYCODE_BUTTON_START.toString()

    if (device.isAynThor) {
        // Leave mode-dependent face-button & trigger hotkeys "nul" in retroarch.cfg so
        // AYN_Thor_Xbox.cfg and AYN_Thor_Odin.cfg take effect dynamically when switching
        // Thor Controller Style.
        entries["input_toggle_fast_forward_axis"] = "nul"
        entries["input_rewind_axis"] = "nul"
        entries["input_pause_toggle_btn"] = "nul"
        entries["input_screenshot_btn"] = "nul"
        entries["input_fps_toggle_btn"] = "nul"
        entries["input_disk_next_btn"] = "nul"
    } else {
        val face = device.faceButtons
        val gamepad = device.activeGamepad
        when {
            gamepad != null && gamepad.hasLTriggerAxis && gamepad.hasRTriggerAxis -> {
                entries["input_toggle_fast_forward_axis"] = "+7"
                entries["input_rewind_axis"] = "+6"
            }

            gamepad != null && gamepad.hasBrakeAxis && gamepad.hasGasAxis -> {
                entries["input_toggle_fast_forward_axis"] = "+9"
                entries["input_rewind_axis"] = "+8"
            }

            else -> {
                entries["input_toggle_fast_forward_btn"] = KEYCODE_BUTTON_R2.toString()
                entries["input_rewind_btn"] = KEYCODE_BUTTON_L2.toString()
            }
        }
        entries["input_pause_toggle_btn"] = face.south.toString()
        entries["input_screenshot_btn"] = face.east.toString()
        entries["input_fps_toggle_btn"] = face.west.toString()
        entries["input_disk_next_btn"] = face.north.toString()
    }

    return formatCfg(entries)
}

private fun buildAynThorXboxAutoconfig(): String = formatCfg(
    linkedMapOf(
        "input_driver" to "android",
        "input_device" to "Xbox Wireless Controller",
        "input_vendor_id" to THOR_VENDOR_ID.toString(),
        "input_product_id" to THOR_XBOX_PRODUCT_ID.toString(),
        "input_b_btn" to "96",
        "input_a_btn" to "97",
        "input_y_btn" to "99",
        "input_x_btn" to "100",
        "input_select_btn" to KEYCODE_BUTTON_SELECT.toString(),
        "input_start_btn" to KEYCODE_BUTTON_START.toString(),
        "input_up_btn" to "h0up",
        "input_down_btn" to "h0down",
        "input_left_btn" to "h0left",
        "input_right_btn" to "h0right",
        "input_l_btn" to KEYCODE_BUTTON_L1.toString(),
        "input_r_btn" to KEYCODE_BUTTON_R1.toString(),
        "input_l2_axis" to "+6",
        "input_r2_axis" to "+7",
        "input_l3_btn" to KEYCODE_BUTTON_THUMBL.toString(),
        "input_r3_btn" to KEYCODE_BUTTON_THUMBR.toString(),
        "input_l_x_plus_axis" to "+0",
        "input_l_x_minus_axis" to "-0",
        "input_l_y_plus_axis" to "+1",
        "input_l_y_minus_axis" to "-1",
        "input_r_x_plus_axis" to "+2",
        "input_r_x_minus_axis" to "-2",
        "input_r_y_plus_axis" to "+3",
        "input_r_y_minus_axis" to "-3",
        "input_toggle_fast_forward_axis" to "+7",
        "input_rewind_axis" to "+6",
        "input_pause_toggle_btn" to "96",
        "input_screenshot_btn" to "97",
        "input_fps_toggle_btn" to "99",
        "input_disk_next_btn" to "100",
    ),
)

private fun buildAynThorOdinAutoconfig(): String = formatCfg(
    linkedMapOf(
        "input_driver" to "android",
        "input_device" to "Odin Controller",
        "input_vendor_id" to THOR_VENDOR_ID.toString(),
        "input_product_id" to THOR_ODIN_PRODUCT_ID.toString(),
        "input_b_btn" to "97",
        "input_a_btn" to "96",
        "input_y_btn" to "100",
        "input_x_btn" to "99",
        "input_select_btn" to KEYCODE_BUTTON_SELECT.toString(),
        "input_start_btn" to KEYCODE_BUTTON_START.toString(),
        "input_up_btn" to "h0up",
        "input_down_btn" to "h0down",
        "input_left_btn" to "h0left",
        "input_right_btn" to "h0right",
        "input_l_btn" to KEYCODE_BUTTON_L1.toString(),
        "input_r_btn" to KEYCODE_BUTTON_R1.toString(),
        "input_l2_axis" to "+8",
        "input_r2_axis" to "+9",
        "input_l3_btn" to KEYCODE_BUTTON_THUMBL.toString(),
        "input_r3_btn" to KEYCODE_BUTTON_THUMBR.toString(),
        "input_l_x_plus_axis" to "+0",
        "input_l_x_minus_axis" to "-0",
        "input_l_y_plus_axis" to "+1",
        "input_l_y_minus_axis" to "-1",
        "input_r_x_plus_axis" to "+2",
        "input_r_x_minus_axis" to "-2",
        "input_r_y_plus_axis" to "+3",
        "input_r_y_minus_axis" to "-3",
        "input_toggle_fast_forward_axis" to "+9",
        "input_rewind_axis" to "+8",
        "input_pause_toggle_btn" to "97",
        "input_screenshot_btn" to "96",
        "input_fps_toggle_btn" to "100",
        "input_disk_next_btn" to "99",
    ),
)

private fun buildCoreOverrideAndRemapSpecs(): List<StagedConfigSpec> {
    val specs = mutableListOf<StagedConfigSpec>()

    // N64 (Mupen64Plus-Next): Early polling fix for Android frontend launches + C-buttons on
    // right stick and Z trigger on L2.
    specs.add(
        coreConfigSpec(
            coreName = "Mupen64Plus-Next",
            extension = "cfg",
            content = formatCfg(
                linkedMapOf(
                    "input_poll_type_behavior" to "0",
                ),
            ),
        ),
    )
    specs.add(
        coreConfigSpec(
            coreName = "Mupen64Plus-Next",
            extension = "opt",
            content = formatCfg(
                linkedMapOf(
                    "mupen64plus-alt-map" to "False",
                ),
            ),
        ),
    )
    specs.add(
        coreRemapSpec(
            coreName = "Mupen64Plus-Next",
            content = buildStandardRetroPadRemap(),
        ),
    )

    // Sega Saturn (Beetle Saturn): remap core defaults (B/A/R -> A/B/C, Y/X/L -> X/Y/Z)
    // to the 6-button layout (Y/B/A -> A/B/C, L1/X/R1 -> X/Y/Z, L2/R2 -> L/R).
    specs.add(
        coreRemapSpec(
            coreName = "Beetle Saturn",
            content = buildBeetleSaturnRemap(),
        ),
    )

    // Sega Genesis / Mega Drive (Genesis Plus GX): select 6-button Mega Drive controller
    // (RETRO_DEVICE_MDPAD_6B = 257), which natively maps Y/B/A -> A/B/C and L1/X/R1 -> X/Y/Z.
    specs.add(
        coreRemapSpec(
            coreName = "Genesis Plus GX",
            content = buildGenesisPlusGxSixButtonRemap(),
        ),
    )

    // Nintendo DS (melonDS DS): Blow Mic -> L2 (core L3 = 14), Toggle Screen Layout -> R2
    // (core R3 = 15) so EmuDeck DS hotkeys work without stick clicks.
    specs.add(
        coreRemapSpec(
            coreName = "melonDS DS",
            content = buildMelonDsDsRemap(),
        ),
    )

    // Clean baseline 1:1 RetroPad remaps for the remaining starter cores.
    for (coreName in STANDARD_RETROPAD_CORE_NAMES) {
        specs.add(
            coreRemapSpec(
                coreName = coreName,
                content = buildStandardRetroPadRemap(),
            ),
        )
    }

    return specs
}

private fun coreConfigSpec(
    coreName: String,
    extension: String,
    content: String,
): StagedConfigSpec {
    val safeStageSegment = coreName.replace(' ', '_')
    return StagedConfigSpec(
        relativeStageName = "config/$safeStageSegment/$safeStageSegment.$extension",
        destPath = "$RETROARCH_CONFIG_DIR/$coreName/$coreName.$extension",
        content = content,
        fileMode = EXTERNAL_FILE_MODE,
    )
}

private fun coreRemapSpec(
    coreName: String,
    content: String,
): StagedConfigSpec {
    val safeStageSegment = coreName.replace(' ', '_')
    return StagedConfigSpec(
        relativeStageName = "remaps/$safeStageSegment/$safeStageSegment.rmp",
        destPath = "$RETROARCH_REMAPS_DIR/$coreName/$coreName.rmp",
        content = content,
        fileMode = EXTERNAL_FILE_MODE,
    )
}

private fun buildStandardRetroPadRemap(): String = formatCfg(
    linkedMapOf(
        "input_libretro_device_p1" to "1",
        "input_player1_btn_a" to "8",
        "input_player1_btn_b" to "0",
        "input_player1_btn_x" to "9",
        "input_player1_btn_y" to "1",
        "input_player1_btn_l" to "10",
        "input_player1_btn_r" to "11",
        "input_player1_btn_l2" to "12",
        "input_player1_btn_r2" to "13",
        "input_player1_btn_l3" to "14",
        "input_player1_btn_r3" to "15",
        "input_player1_btn_select" to "2",
        "input_player1_btn_start" to "3",
        "input_player1_btn_up" to "4",
        "input_player1_btn_down" to "5",
        "input_player1_btn_left" to "6",
        "input_player1_btn_right" to "7",
        "input_player1_stk_l_x+" to "16",
        "input_player1_stk_l_x-" to "17",
        "input_player1_stk_l_y+" to "18",
        "input_player1_stk_l_y-" to "19",
        "input_player1_stk_r_x+" to "20",
        "input_player1_stk_r_x-" to "21",
        "input_player1_stk_r_y+" to "22",
        "input_player1_stk_r_y-" to "23",
        "input_remap_port_p1" to "0",
    ),
)

private fun buildBeetleSaturnRemap(): String = formatCfg(
    linkedMapOf(
        "input_libretro_device_p1" to "1",
        // Beetle Saturn defaults: B(0)=A, A(8)=B, R1(11)=C, Y(1)=X, X(9)=Y, L1(10)=Z, L2(12)=L, R2(13)=R.
        // Remap to 6-button layout: Y/B/A -> Saturn A/B/C (0/8/11), L1/X/R1 -> Saturn X/Y/Z (1/9/10).
        "input_player1_btn_y" to "0",
        "input_player1_btn_b" to "8",
        "input_player1_btn_a" to "11",
        "input_player1_btn_l" to "1",
        "input_player1_btn_x" to "9",
        "input_player1_btn_r" to "10",
        "input_player1_btn_l2" to "12",
        "input_player1_btn_r2" to "13",
        "input_player1_btn_select" to "2",
        "input_player1_btn_start" to "3",
        "input_player1_btn_up" to "4",
        "input_player1_btn_down" to "5",
        "input_player1_btn_left" to "6",
        "input_player1_btn_right" to "7",
        "input_remap_port_p1" to "0",
    ),
)

private fun buildGenesisPlusGxSixButtonRemap(): String = formatCfg(
    linkedMapOf(
        "input_libretro_device_p1" to GENESIS_PLUS_GX_DEVICE_MDPAD_6B,
        // Genesis Plus GX DEVICE_PAD6B natively maps Y(1)=A, B(0)=B, A(8)=C, L1(10)=X, X(9)=Y, R1(11)=Z.
        "input_player1_btn_y" to "1",
        "input_player1_btn_b" to "0",
        "input_player1_btn_a" to "8",
        "input_player1_btn_l" to "10",
        "input_player1_btn_x" to "9",
        "input_player1_btn_r" to "11",
        "input_player1_btn_l2" to "12",
        "input_player1_btn_r2" to "13",
        "input_player1_btn_select" to "2",
        "input_player1_btn_start" to "3",
        "input_player1_btn_up" to "4",
        "input_player1_btn_down" to "5",
        "input_player1_btn_left" to "6",
        "input_player1_btn_right" to "7",
        "input_remap_port_p1" to "0",
    ),
)

private fun buildMelonDsDsRemap(): String = formatCfg(
    linkedMapOf(
        "input_libretro_device_p1" to "1",
        "input_player1_btn_a" to "8",
        "input_player1_btn_b" to "0",
        "input_player1_btn_x" to "9",
        "input_player1_btn_y" to "1",
        "input_player1_btn_l" to "10",
        "input_player1_btn_r" to "11",
        // Remap Blow Mic (core L3 = 14) -> L2 and Toggle Screen Layout (core R3 = 15) -> R2.
        "input_player1_btn_l2" to "14",
        "input_player1_btn_r2" to "15",
        "input_player1_btn_select" to "2",
        "input_player1_btn_start" to "3",
        "input_player1_btn_up" to "4",
        "input_player1_btn_down" to "5",
        "input_player1_btn_left" to "6",
        "input_player1_btn_right" to "7",
        "input_remap_port_p1" to "0",
    ),
)

private fun stageOzoneUiAssetsFromApk(
    apkPath: String?,
    stageDir: File,
    warnings: MutableList<String>,
): List<StagedFile> {
    if (apkPath.isNullOrBlank()) {
        return emptyList()
    }
    val apkFile = File(apkPath)
    if (!apkFile.isFile || !apkFile.canRead()) {
        return emptyList()
    }

    return try {
        stageDir.mkdirs()
        val stageRootCanonical = stageDir.canonicalFile
        val stageRootPrefix = stageRootCanonical.path.trimEnd(File.separatorChar) + File.separatorChar
        val buffer = ByteArray(EXTRACT_BUFFER_SIZE)
        val staged = mutableListOf<StagedFile>()

        ZipFile(apkFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) {
                    continue
                }
                val relativePath = resolveSafeOzoneAssetRelativePath(entry.name) ?: continue
                if (!isEssentialOzoneUiAsset(relativePath)) {
                    continue
                }

                val targetFile = File(stageRootCanonical, relativePath).canonicalFile
                if (!targetFile.path.startsWith(stageRootPrefix)) {
                    continue
                }
                targetFile.parentFile?.mkdirs()

                zip.getInputStream(entry).use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) {
                                break
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }

                staged.add(
                    StagedFile(
                        localFile = targetFile,
                        destPath = "$RETROARCH_OZONE_ASSETS_DIR/$relativePath",
                        fileMode = PRIVATE_CONFIG_FILE_MODE,
                    ),
                )
            }
        }
        staged
    } catch (t: Throwable) {
        warnings.add("Failed to pre-extract RetroArch Ozone assets: ${t.message ?: t.javaClass.simpleName}")
        emptyList()
    }
}

private fun resolveSafeOzoneAssetRelativePath(entryName: String): String? {
    if (!entryName.startsWith(APK_OZONE_ASSETS_PREFIX)) {
        return null
    }
    val relative = entryName.removePrefix(APK_OZONE_ASSETS_PREFIX)
    if (relative.isEmpty() ||
        relative.startsWith("/") ||
        relative.indexOf('\\') >= 0 ||
        relative.indexOf('\u0000') >= 0 ||
        relative.indexOf('\n') >= 0 ||
        relative.indexOf('\r') >= 0
    ) {
        return null
    }
    val segments = relative.split('/')
    if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
        return null
    }
    return relative
}

private fun isEssentialOzoneUiAsset(relativePath: String): Boolean {
    if (!relativePath.startsWith(OZONE_ICONS_SUBPATH)) {
        // Fonts (regular.ttf, bold.ttf), sidebar icons, theme cursors/switches/checkmarks.
        return true
    }
    val iconFileName = relativePath.removePrefix(OZONE_ICONS_SUBPATH)
    // All Ozone menu/status/footer glyphs use lowercase prefixes (menu_*, input_*, battery-*, clock, etc.),
    // whereas the ~650 per-system playlist icons start with uppercase system names.
    return iconFileName.isNotEmpty() && iconFileName[0] in 'a'..'z'
}

private fun formatCfg(entries: Map<String, String>): String = buildString {
    for ((key, value) in entries) {
        append(key)
        append(" = \"")
        append(escapeCfgValue(value))
        appendLine("\"")
    }
}

private fun escapeCfgValue(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")
