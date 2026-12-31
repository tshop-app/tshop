package dev.anais.tshop.autoconfig

import dev.anais.tshop.CAPABILITY_AYN_THOR
import dev.anais.tshop.CAPABILITY_DUAL_SCREEN
import dev.anais.tshop.ControllerLayoutSnapshot
import dev.anais.tshop.GLYPH_MODE_DIRECT
import dev.anais.tshop.GLYPH_MODE_SWAPPED
import dev.anais.tshop.MOORECHIP_ODIN_PRODUCT_ID
import dev.anais.tshop.MOORECHIP_VENDOR_ID
import dev.anais.tshop.MOORECHIP_XBOX_PRODUCT_ID
import dev.anais.tshop.SOURCE_DEFAULT
import dev.anais.tshop.SOURCE_MOORECHIP_NINTENDO
import dev.anais.tshop.SOURCE_MOORECHIP_XBOX
import dev.anais.tshop.autoconfig.emulators.RETROARCH_PACKAGE_NAME
import dev.anais.tshop.autoconfig.emulators.RetroArchConfigurator
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val RETROARCH_CFG_PATH =
    "/sdcard/Android/data/com.retroarch.aarch64/files/retroarch.cfg"
private const val RETROARCH_CONFIG_ROOT = "/storage/emulated/0/RetroArch/config"
private const val RETROARCH_REMAPS_ROOT = "/storage/emulated/0/RetroArch/config/remaps"
private const val THOR_XBOX_AUTOCONFIG_PATH =
    "/data/data/com.retroarch.aarch64/autoconfig/android/AYN_Thor_Xbox.cfg"
private const val THOR_ODIN_AUTOCONFIG_PATH =
    "/data/data/com.retroarch.aarch64/autoconfig/android/AYN_Thor_Odin.cfg"

private data class CommittedTextFile(
    val destPath: String,
    val fileMode: String,
    val content: String,
)

class RetroArchConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun importsGamesWithStarterCoresAndRefreshSettings() {
        val root = tempFolder.newFolder("roms")
        fun rom(path: String, data: String = "") = File(root, path).apply {
            parentFile?.mkdirs()
            writeText(data)
        }
        val gba = rom("Game Boy Advance/US/A \"game\".GBA")
        rom("Game Boy Advance/B.zip")
        rom("Game Boy Advance/saves/Ignore.gba")
        rom("bios/Ignore.gba")
        rom("Game Boy Advance/Ignore.sav")
        rom("PS1/Discs/First.chd")
        rom("PS1/Second.cue")
        rom("PS1/Second (Track 1).bin")
        rom("PS1/Game.m3u", "#EXTM3U\nDiscs/First.chd\nSecond.cue\n")
        rom("ps2/Ignore.iso")
        rom("Loose.sfc")
        rom("Unknown.zip")
        val fs = RecordingRetroArchRootFs()
        val context = buildContext(RETROARCH_PACKAGE_NAME, genericHandheldProfile(), root.path,
            tempFolder.newFolder("cache"), fs)
        val result = RetroArchConfigurator(coreFetcher = null).applyConfig(context)
        assertTrue(result.applied)
        assertTrue(result.warnings.toString(), result.warnings.isEmpty())
        val dir = "/storage/emulated/0/RetroArch/playlists"
        assertEquals(dir, parseCfg(fs.requireContent(RETROARCH_CFG_PATH))["playlist_directory"])
        assertEquals(3, fs.filesByPath.keys.count { it.endsWith(".lpl") })
        val name = "Nintendo - Game Boy Advance.lpl"
        val playlist = JSONObject(fs.requireContent("$dir/$name"))
        assertEquals(File(root, "Game Boy Advance").canonicalPath, playlist.getString("scan_content_dir"))
        assertTrue(playlist.getBoolean("scan_search_recursively"))
        assertFalse(playlist.getBoolean("scan_overwrite_playlist"))
        assertEquals("Nintendo - Game Boy Advance (mGBA)", playlist.getString("default_core_name"))
        val items = playlist.getJSONArray("items")
        assertEquals(2, items.length())
        val item = items.getJSONObject(0)
        assertEquals(gba.canonicalPath, item.getString("path"))
        assertEquals(gba.nameWithoutExtension, item.getString("label"))
        assertEquals(name, item.getString("db_name"))
        assertEquals("/data/user/0/com.retroarch.aarch64/cores/mgba_libretro_android.so", item.getString("core_path"))
        assertEquals(playlist.getString("default_core_path"), item.getString("core_path"))
        val psx = JSONObject(fs.requireContent("$dir/Sony - PlayStation.lpl")).getJSONArray("items")
        assertEquals(1, psx.length())
        assertTrue(psx.getJSONObject(0).getString("path").endsWith("/Game.m3u"))
        val snes = JSONObject(fs.requireContent("$dir/Nintendo - Super Nintendo Entertainment System.lpl"))
        assertFalse(snes.getString("scan_file_exts").contains("zip"))
        assertTrue(snes.getString("default_core_path").endsWith("/snes9x_libretro_android.so"))
    }

    @Test
    fun importsAtari2600And3doPlaylistsWithStarterCores() {
        val root = tempFolder.newFolder("roms_atari_3do")
        fun rom(path: String) = File(root, path).apply {
            parentFile?.mkdirs()
            writeText("")
        }
        rom("atari2600/Pitfall.a26")
        rom("atari2600/Combat.bin")
        rom("3do/Road Rash.chd")
        rom("3do/Star Control II.cue")
        rom("3do/Star Control II (Track 1).bin")

        val fs = RecordingRetroArchRootFs()
        val context = buildContext(
            RETROARCH_PACKAGE_NAME,
            genericHandheldProfile(),
            root.path,
            tempFolder.newFolder("cache_atari_3do"),
            fs,
        )
        val result = RetroArchConfigurator(coreFetcher = null).applyConfig(context)
        assertTrue(result.applied)
        assertTrue(result.warnings.toString(), result.warnings.isEmpty())

        val dir = "/storage/emulated/0/RetroArch/playlists"
        val atari = JSONObject(fs.requireContent("$dir/Atari - 2600.lpl"))
        assertEquals("Atari - 2600 (Stella)", atari.getString("default_core_name"))
        assertEquals(
            "/data/user/0/com.retroarch.aarch64/cores/stella_libretro_android.so",
            atari.getString("default_core_path"),
        )
        assertEquals(2, atari.getJSONArray("items").length())
        assertTrue("stella_libretro_android.so" in STARTER_CORE_FILES)

        val threeDo = JSONObject(fs.requireContent("$dir/The 3DO Company - 3DO.lpl"))
        assertEquals("The 3DO Company - 3DO (Opera)", threeDo.getString("default_core_name"))
        assertEquals(
            "/data/user/0/com.retroarch.aarch64/cores/opera_libretro_android.so",
            threeDo.getString("default_core_path"),
        )
        assertEquals(2, threeDo.getJSONArray("items").length())
        assertTrue("opera_libretro_android.so" in STARTER_CORE_FILES)
    }

    @Test
    fun missingRomDirectoryDoesNotBlockConfiguration() {
        val fs = RecordingRetroArchRootFs()
        val context = buildContext(
            RETROARCH_PACKAGE_NAME,
            genericHandheldProfile(),
            File(tempFolder.root, "missing").path,
            tempFolder.newFolder("cache"),
            fs,
        )
        val result = RetroArchConfigurator(coreFetcher = null).applyConfig(context)
        assertTrue(result.applied)
        assertTrue(result.warnings.any { it.contains("playlists") })
        assertTrue(RETROARCH_CFG_PATH in fs.filesByPath)
        assertFalse(fs.filesByPath.keys.any { it.endsWith(".lpl") })
    }

    @Test
    fun matchesOnlyRetroArchPackageAndIsRegisteredInDefaultRegistry() {
        val configurator = RetroArchConfigurator(coreFetcher = null, launchCoresAsync = false)
        val device = genericHandheldProfile()
        val cacheDir = tempFolder.newFolder("probe_cache")

        assertTrue(configurator.postConfigCanApply(buildContext(RETROARCH_PACKAGE_NAME, device, "/ROMs", cacheDir, RecordingRetroArchRootFs())))
        assertFalse(configurator.postConfigCanApply(buildContext("org.azahar_emu.azahar", device, "/ROMs", cacheDir, RecordingRetroArchRootFs())))
        assertTrue(AutoConfigRegistry.default.canConfigurePackage(RETROARCH_PACKAGE_NAME, device))
    }

    @Test
    fun configuresAynThorOdinStyleWithBothAutoconfigsAndNulModeDependentHotkeys() {
        val romsDir = tempFolder.newFolder("roms_odin")
        val biosDir = File(romsDir, "bios").apply { mkdirs() }
        val cacheDir = tempFolder.newFolder("cache_odin")
        val rootFs = RecordingRetroArchRootFs()
        val configurator = RetroArchConfigurator(coreFetcher = null, launchCoresAsync = false)

        val result = configurator.applyConfig(
            buildContext(
                packageName = RETROARCH_PACKAGE_NAME,
                device = retroArchThorOdinProfile(),
                romsRootPath = romsDir.absolutePath,
                cacheDir = cacheDir,
                rootFs = rootFs,
            ),
        )

        assertTrue(result.applied)
        assertEquals("retroarch", result.configuratorId)
        assertTrue(result.warnings.isEmpty())
        assertEquals(listOf(RETROARCH_PACKAGE_NAME), rootFs.forceStopped)
        assertEquals(listOf(RETROARCH_PACKAGE_NAME to "MANAGE_EXTERNAL_STORAGE"), rootFs.allowedAppOps)
        assertEquals(
            listOf(
                RETROARCH_PACKAGE_NAME to "android.permission.READ_EXTERNAL_STORAGE",
                RETROARCH_PACKAGE_NAME to "android.permission.WRITE_EXTERNAL_STORAGE",
            ),
            rootFs.grantedPermissions,
        )
        assertEquals(1, rootFs.commitBatchCount)

        val cfg = parseCfg(rootFs.requireContent(RETROARCH_CFG_PATH))
        assertEquals(romsDir.absolutePath, cfg["rgui_browser_directory"])
        assertEquals(biosDir.absolutePath, cfg["system_directory"])
        assertEquals("true", cfg["savefiles_in_content_dir"])
        assertEquals("true", cfg["savestates_in_content_dir"])
        assertEquals("false", cfg["sort_savefiles_enable"])
        assertEquals("false", cfg["sort_savestates_enable"])
        assertEquals("false", cfg["input_overlay_enable"])
        assertEquals("ozone", cfg["menu_driver"])
        assertEquals("false", cfg["menu_swap_ok_cancel_buttons"])
        assertEquals("true", cfg["input_autodetect_enable"])
        assertEquals("/data/user/0/com.retroarch.aarch64/cores/", cfg["libretro_directory"])
        assertEquals("/data/user/0/com.retroarch.aarch64/info", cfg["libretro_info_path"])
        assertEquals("false", cfg["rewind_enable"])

        // Baseline EmuDeck hotkeys
        assertEquals("109", cfg["input_enable_hotkey_btn"])
        assertEquals("h0down", cfg["input_menu_toggle_btn"])
        assertEquals("9", cfg["input_menu_toggle_gamepad_combo"])
        assertEquals("103", cfg["input_save_state_btn"])
        assertEquals("102", cfg["input_load_state_btn"])
        assertEquals("h0right", cfg["input_state_slot_increase_btn"])
        assertEquals("h0left", cfg["input_state_slot_decrease_btn"])
        assertEquals("h0up", cfg["input_runahead_toggle_btn"])
        assertEquals("108", cfg["input_exit_emulator_btn"])

        // Mode-dependent hotkeys left "nul" in retroarch.cfg so Thor autoconfigs supply them
        assertEquals("nul", cfg["input_toggle_fast_forward_axis"])
        assertEquals("nul", cfg["input_rewind_axis"])
        assertEquals("nul", cfg["input_pause_toggle_btn"])
        assertEquals("nul", cfg["input_screenshot_btn"])
        assertEquals("nul", cfg["input_fps_toggle_btn"])
        assertEquals("nul", cfg["input_disk_next_btn"])

        // Both Thor autoconfigs committed with mode 0644
        val xboxFile = rootFs.requireFile(THOR_XBOX_AUTOCONFIG_PATH)
        val odinFile = rootFs.requireFile(THOR_ODIN_AUTOCONFIG_PATH)
        assertEquals("0644", xboxFile.fileMode)
        assertEquals("0644", odinFile.fileMode)

        val xboxCfg = parseCfg(xboxFile.content)
        assertEquals("Xbox Wireless Controller", xboxCfg["input_device"])
        assertEquals("android", xboxCfg["input_driver"])
        assertEquals("8224", xboxCfg["input_vendor_id"])
        assertEquals("274", xboxCfg["input_product_id"])
        assertEquals("96", xboxCfg["input_b_btn"])
        assertEquals("97", xboxCfg["input_a_btn"])
        assertEquals("99", xboxCfg["input_y_btn"])
        assertEquals("100", xboxCfg["input_x_btn"])
        assertEquals("+6", xboxCfg["input_l2_axis"])
        assertEquals("+7", xboxCfg["input_r2_axis"])
        assertEquals("+7", xboxCfg["input_toggle_fast_forward_axis"])
        assertEquals("+6", xboxCfg["input_rewind_axis"])
        assertEquals("96", xboxCfg["input_pause_toggle_btn"])
        assertEquals("97", xboxCfg["input_screenshot_btn"])
        assertEquals("99", xboxCfg["input_fps_toggle_btn"])
        assertEquals("100", xboxCfg["input_disk_next_btn"])

        val odinCfg = parseCfg(odinFile.content)
        assertEquals("Odin Controller", odinCfg["input_device"])
        assertEquals("android", odinCfg["input_driver"])
        assertEquals("8224", odinCfg["input_vendor_id"])
        assertEquals("273", odinCfg["input_product_id"])
        assertEquals("97", odinCfg["input_b_btn"])
        assertEquals("96", odinCfg["input_a_btn"])
        assertEquals("100", odinCfg["input_y_btn"])
        assertEquals("99", odinCfg["input_x_btn"])
        assertEquals("+8", odinCfg["input_l2_axis"])
        assertEquals("+9", odinCfg["input_r2_axis"])
        assertEquals("+9", odinCfg["input_toggle_fast_forward_axis"])
        assertEquals("+8", odinCfg["input_rewind_axis"])
        assertEquals("97", odinCfg["input_pause_toggle_btn"])
        assertEquals("96", odinCfg["input_screenshot_btn"])
        assertEquals("100", odinCfg["input_fps_toggle_btn"])
        assertEquals("99", odinCfg["input_disk_next_btn"])
    }

    @Test
    fun configuresAynThorXboxStyleWithSwappedMenuOkCancel() {
        val romsDir = tempFolder.newFolder("roms_xbox")
        val cacheDir = tempFolder.newFolder("cache_xbox")
        val rootFs = RecordingRetroArchRootFs()
        val configurator = RetroArchConfigurator(coreFetcher = null, launchCoresAsync = false)

        val result = configurator.applyConfig(
            buildContext(
                packageName = RETROARCH_PACKAGE_NAME,
                device = retroArchThorXboxProfile(),
                romsRootPath = romsDir.absolutePath,
                cacheDir = cacheDir,
                rootFs = rootFs,
            ),
        )

        assertTrue(result.applied)
        val cfg = parseCfg(rootFs.requireContent(RETROARCH_CFG_PATH))
        assertEquals("true", cfg["menu_swap_ok_cancel_buttons"])
        assertNotNull(rootFs.filesByPath[THOR_XBOX_AUTOCONFIG_PATH])
        assertNotNull(rootFs.filesByPath[THOR_ODIN_AUTOCONFIG_PATH])
    }

    @Test
    fun configuresGenericHandheldDirectlyWithoutThorAutoconfigs() {
        val romsDir = tempFolder.newFolder("roms_generic")
        val cacheDir = tempFolder.newFolder("cache_generic")

        // Case 1: LTRIGGER/RTRIGGER analog triggers, Xbox layout
        val rootFsTrigger = RecordingRetroArchRootFs()
        val configurator = RetroArchConfigurator(coreFetcher = null, launchCoresAsync = false)
        configurator.applyConfig(
            buildContext(
                packageName = RETROARCH_PACKAGE_NAME,
                device = genericHandheldProfile(
                    nintendoLayout = false,
                    gamepad = GamepadDeviceInfo(
                        name = "Generic Gamepad",
                        descriptor = "generic",
                        vendorId = 1,
                        productId = 2,
                        controllerNumber = 1,
                        hasLTriggerAxis = true,
                        hasRTriggerAxis = true,
                        hasBrakeAxis = false,
                        hasGasAxis = false,
                    ),
                ),
                romsRootPath = romsDir.absolutePath,
                cacheDir = cacheDir,
                rootFs = rootFsTrigger,
            ),
        )

        val triggerCfg = parseCfg(rootFsTrigger.requireContent(RETROARCH_CFG_PATH))
        assertEquals("true", triggerCfg["menu_swap_ok_cancel_buttons"])
        assertEquals("+7", triggerCfg["input_toggle_fast_forward_axis"])
        assertEquals("+6", triggerCfg["input_rewind_axis"])
        assertEquals("96", triggerCfg["input_pause_toggle_btn"])
        assertEquals("97", triggerCfg["input_screenshot_btn"])
        assertEquals("99", triggerCfg["input_fps_toggle_btn"])
        assertEquals("100", triggerCfg["input_disk_next_btn"])
        assertNull(rootFsTrigger.filesByPath[THOR_XBOX_AUTOCONFIG_PATH])
        assertNull(rootFsTrigger.filesByPath[THOR_ODIN_AUTOCONFIG_PATH])

        // Case 2: BRAKE/GAS analog triggers, Nintendo layout
        val rootFsGasBrake = RecordingRetroArchRootFs()
        configurator.applyConfig(
            buildContext(
                packageName = RETROARCH_PACKAGE_NAME,
                device = genericHandheldProfile(
                    nintendoLayout = true,
                    gamepad = GamepadDeviceInfo(
                        name = "Retroid Pad",
                        descriptor = "retroid",
                        vendorId = 1,
                        productId = 3,
                        controllerNumber = 1,
                        hasLTriggerAxis = false,
                        hasRTriggerAxis = false,
                        hasBrakeAxis = true,
                        hasGasAxis = true,
                    ),
                ),
                romsRootPath = romsDir.absolutePath,
                cacheDir = cacheDir,
                rootFs = rootFsGasBrake,
            ),
        )
        val gasBrakeCfg = parseCfg(rootFsGasBrake.requireContent(RETROARCH_CFG_PATH))
        assertEquals("false", gasBrakeCfg["menu_swap_ok_cancel_buttons"])
        assertEquals("+9", gasBrakeCfg["input_toggle_fast_forward_axis"])
        assertEquals("+8", gasBrakeCfg["input_rewind_axis"])
        assertEquals("97", gasBrakeCfg["input_pause_toggle_btn"])
        assertEquals("96", gasBrakeCfg["input_screenshot_btn"])
        assertEquals("100", gasBrakeCfg["input_fps_toggle_btn"])
        assertEquals("99", gasBrakeCfg["input_disk_next_btn"])

        // Case 3: Digital triggers only
        val rootFsDigital = RecordingRetroArchRootFs()
        configurator.applyConfig(
            buildContext(
                packageName = RETROARCH_PACKAGE_NAME,
                device = genericHandheldProfile(nintendoLayout = false, gamepad = null),
                romsRootPath = romsDir.absolutePath,
                cacheDir = cacheDir,
                rootFs = rootFsDigital,
            ),
        )
        val digitalCfg = parseCfg(rootFsDigital.requireContent(RETROARCH_CFG_PATH))
        assertEquals("105", digitalCfg["input_toggle_fast_forward_btn"])
        assertEquals("104", digitalCfg["input_rewind_btn"])
        assertNull(digitalCfg["input_toggle_fast_forward_axis"])
        assertNull(digitalCfg["input_rewind_axis"])
    }

    @Test
    fun resolvesBiosDirectoryFromChildSiblingFallbackOrDefaultPath() {
        val configurator = RetroArchConfigurator(coreFetcher = null, launchCoresAsync = false)
        val cacheDir = tempFolder.newFolder("bios_cache")

        // 1. Present <ROMs>/BIOS
        val root1 = tempFolder.newFolder("sd1")
        val roms1 = File(root1, "ROMs").apply { mkdirs() }
        val childBios = File(roms1, "BIOS").apply { mkdirs() }
        val rootFs1 = RecordingRetroArchRootFs()
        configurator.applyConfig(
            buildContext(RETROARCH_PACKAGE_NAME, genericHandheldProfile(), roms1.absolutePath, cacheDir, rootFs1),
        )
        assertEquals(childBios.absolutePath, parseCfg(rootFs1.requireContent(RETROARCH_CFG_PATH))["system_directory"])

        // 2. Sibling <ROMs-parent>/BIOS fallback
        val root2 = tempFolder.newFolder("sd2")
        val roms2 = File(root2, "ROMs").apply { mkdirs() }
        val siblingBios = File(root2, "BIOS").apply { mkdirs() }
        val rootFs2 = RecordingRetroArchRootFs()
        configurator.applyConfig(
            buildContext(RETROARCH_PACKAGE_NAME, genericHandheldProfile(), roms2.absolutePath, cacheDir, rootFs2),
        )
        assertEquals(siblingBios.absolutePath, parseCfg(rootFs2.requireContent(RETROARCH_CFG_PATH))["system_directory"])

        // 3. Absent -> defaults to <ROMs>/bios
        val root3 = tempFolder.newFolder("sd3")
        val roms3 = File(root3, "ROMs").apply { mkdirs() }
        val rootFs3 = RecordingRetroArchRootFs()
        configurator.applyConfig(
            buildContext(RETROARCH_PACKAGE_NAME, genericHandheldProfile(), "${roms3.absolutePath}/", cacheDir, rootFs3),
        )
        assertEquals("${roms3.absolutePath}/bios", parseCfg(rootFs3.requireContent(RETROARCH_CFG_PATH))["system_directory"])
    }

    @Test
    fun skipsSaveDirectoryRedirectionWhenPreExistingSavesExist() {
        val romsDir = tempFolder.newFolder("roms_existing_saves")
        val cacheDir = tempFolder.newFolder("cache_existing_saves")
        val rootFs = RecordingRetroArchRootFs(hasExistingSaveFiles = true)
        val configurator = RetroArchConfigurator(coreFetcher = null, launchCoresAsync = false)

        val result = configurator.applyConfig(
            buildContext(RETROARCH_PACKAGE_NAME, retroArchThorOdinProfile(), romsDir.absolutePath, cacheDir, rootFs),
        )

        assertTrue(result.applied)
        assertEquals(
            listOf(
                "/storage/emulated/0/RetroArch/saves",
                "/storage/emulated/0/RetroArch/states",
                "/sdcard/Android/data/com.retroarch.aarch64/files/saves",
                "/sdcard/Android/data/com.retroarch.aarch64/files/states",
            ),
            rootFs.probedSavePaths,
        )

        val cfg = parseCfg(rootFs.requireContent(RETROARCH_CFG_PATH))
        assertNull(cfg["savefiles_in_content_dir"])
        assertNull(cfg["savestates_in_content_dir"])
        assertNull(cfg["sort_savefiles_enable"])
        assertNull(cfg["sort_savestates_enable"])
        assertEquals("ozone", cfg["menu_driver"])
    }

    @Test
    fun writesEssentialCoreOverridesAndRemapsForStarterCores() {
        val romsDir = tempFolder.newFolder("roms_cores")
        val cacheDir = tempFolder.newFolder("cache_cores")
        val rootFs = RecordingRetroArchRootFs()
        val configurator = RetroArchConfigurator(coreFetcher = null, launchCoresAsync = false)

        val result = configurator.applyConfig(
            buildContext(RETROARCH_PACKAGE_NAME, genericHandheldProfile(), romsDir.absolutePath, cacheDir, rootFs),
        )
        assertTrue(result.applied)

        val analogMode = "input_player1_analog_dpad_mode"
        assertEquals("1", parseCfg(rootFs.requireContent(RETROARCH_CFG_PATH))[analogMode])
        for ((path, file) in rootFs.filesByPath) {
            if (path.endsWith(".rmp")) {
                assertNull("$path should inherit non-forced left stick input", parseCfg(file.content)[analogMode])
            }
        }

        // Mupen64Plus-Next (.cfg and .opt in config/, .rmp in config/remaps/)
        val n64Cfg = parseCfg(rootFs.requireContent("$RETROARCH_CONFIG_ROOT/Mupen64Plus-Next/Mupen64Plus-Next.cfg"))
        assertEquals("0", n64Cfg["input_poll_type_behavior"])
        val n64Opt = parseCfg(rootFs.requireContent("$RETROARCH_CONFIG_ROOT/Mupen64Plus-Next/Mupen64Plus-Next.opt"))
        assertEquals("False", n64Opt["mupen64plus-alt-map"])
        val n64Rmp = parseCfg(rootFs.requireContent("$RETROARCH_REMAPS_ROOT/Mupen64Plus-Next/Mupen64Plus-Next.rmp"))
        assertEquals("12", n64Rmp["input_player1_btn_l2"])
        assertEquals("16", n64Rmp["input_player1_stk_l_x+"])
        assertEquals("17", n64Rmp["input_player1_stk_l_x-"])
        assertEquals("18", n64Rmp["input_player1_stk_l_y+"])
        assertEquals("19", n64Rmp["input_player1_stk_l_y-"])
        assertEquals("20", n64Rmp["input_player1_stk_r_x+"])
        assertEquals("21", n64Rmp["input_player1_stk_r_x-"])
        assertEquals("22", n64Rmp["input_player1_stk_r_y+"])
        assertEquals("23", n64Rmp["input_player1_stk_r_y-"])

        // Beetle Saturn (.rmp in config/remaps/): Y/B/A -> Saturn A/B/C (0/8/11), L1/X/R1 -> Saturn X/Y/Z (1/9/10)
        val saturnRmp = parseCfg(rootFs.requireContent("$RETROARCH_REMAPS_ROOT/Beetle Saturn/Beetle Saturn.rmp"))
        assertEquals("1", saturnRmp["input_libretro_device_p1"])
        assertEquals("0", saturnRmp["input_player1_btn_y"])
        assertEquals("8", saturnRmp["input_player1_btn_b"])
        assertEquals("11", saturnRmp["input_player1_btn_a"])
        assertEquals("1", saturnRmp["input_player1_btn_l"])
        assertEquals("9", saturnRmp["input_player1_btn_x"])
        assertEquals("10", saturnRmp["input_player1_btn_r"])
        assertEquals("12", saturnRmp["input_player1_btn_l2"])
        assertEquals("13", saturnRmp["input_player1_btn_r2"])

        // Genesis Plus GX (.rmp in config/remaps/): 6-button MD controller (device 257) + native 6-button layout
        assertNull(rootFs.filesByPath["$RETROARCH_CONFIG_ROOT/Genesis Plus GX/Genesis Plus GX.opt"])
        val genesisRmp = parseCfg(rootFs.requireContent("$RETROARCH_REMAPS_ROOT/Genesis Plus GX/Genesis Plus GX.rmp"))
        assertEquals("257", genesisRmp["input_libretro_device_p1"])
        assertEquals("1", genesisRmp["input_player1_btn_y"])
        assertEquals("0", genesisRmp["input_player1_btn_b"])
        assertEquals("8", genesisRmp["input_player1_btn_a"])
        assertEquals("10", genesisRmp["input_player1_btn_l"])
        assertEquals("9", genesisRmp["input_player1_btn_x"])
        assertEquals("11", genesisRmp["input_player1_btn_r"])

        // melonDS DS (.rmp in config/remaps/): Blow Mic -> L2 (14), Toggle Screen Layout -> R2 (15)
        val dsRmp = parseCfg(rootFs.requireContent("$RETROARCH_REMAPS_ROOT/melonDS DS/melonDS DS.rmp"))
        assertEquals("14", dsRmp["input_player1_btn_l2"])
        assertEquals("15", dsRmp["input_player1_btn_r2"])

        // Spot-check remaining starter core baseline .rmp files
        for (core in listOf("Nestopia", "Snes9x", "Gambatte", "mGBA", "Beetle PCE", "Beetle PCE Fast", "SwanStation", "Flycast", "ScummVM", "Stella", "Opera")) {
            val rmpPath = "$RETROARCH_REMAPS_ROOT/$core/$core.rmp"
            assertNotNull("Missing remap $rmpPath", rootFs.filesByPath[rmpPath])
        }
    }

    @Test
    fun preExtractsEssentialOzoneUiAssetsFromInstalledApkAndSkipsPlaylistIconsAndTraversal() {
        val romsDir = tempFolder.newFolder("roms_ozone")
        val cacheDir = tempFolder.newFolder("cache_ozone")
        val fakeApk = tempFolder.newFile("retroarch_base.apk")
        ZipOutputStream(FileOutputStream(fakeApk)).use { zos ->
            fun addEntry(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            addEntry("assets/assets/ozone/regular.ttf", "TTF-REGULAR")
            addEntry("assets/assets/ozone/bold.ttf", "TTF-BOLD")
            addEntry("assets/assets/ozone/png/sidebar/retroarch.png", "SIDEBAR")
            addEntry("assets/assets/ozone/png/dark/cursor_static.png", "DARK-CURSOR")
            addEntry("assets/assets/ozone/png/icons/menu_video.png", "MENU-VIDEO")
            addEntry("assets/assets/ozone/png/icons/input_BTN-R.png", "FOOTER-BTN")
            addEntry("assets/assets/ozone/png/icons/Nintendo - Super Nintendo.png", "PLAYLIST-ICON")
            addEntry("assets/assets/glui/font.ttf", "GLUI-FONT")
            addEntry("assets/assets/ozone/../../evil.png", "EVIL")
        }

        val rootFs = RecordingRetroArchRootFs()
        val configurator = RetroArchConfigurator(coreFetcher = null, launchCoresAsync = false)

        val result = configurator.applyConfig(
            buildContext(
                packageName = RETROARCH_PACKAGE_NAME,
                device = genericHandheldProfile(),
                romsRootPath = romsDir.absolutePath,
                cacheDir = cacheDir,
                rootFs = rootFs,
                apkPath = fakeApk.absolutePath,
            ),
        )

        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertEquals(1, rootFs.commitBatchCount)

        val ozoneRoot = "/data/data/$RETROARCH_PACKAGE_NAME/assets/ozone"
        assertEquals("TTF-REGULAR", rootFs.requireContent("$ozoneRoot/regular.ttf"))
        assertEquals("0644", rootFs.requireFile("$ozoneRoot/regular.ttf").fileMode)
        assertEquals("TTF-BOLD", rootFs.requireContent("$ozoneRoot/bold.ttf"))
        assertEquals("SIDEBAR", rootFs.requireContent("$ozoneRoot/png/sidebar/retroarch.png"))
        assertEquals("DARK-CURSOR", rootFs.requireContent("$ozoneRoot/png/dark/cursor_static.png"))
        assertEquals("MENU-VIDEO", rootFs.requireContent("$ozoneRoot/png/icons/menu_video.png"))
        assertEquals("FOOTER-BTN", rootFs.requireContent("$ozoneRoot/png/icons/input_BTN-R.png"))

        assertNull(rootFs.filesByPath["$ozoneRoot/png/icons/Nintendo - Super Nintendo.png"])
        assertNull(rootFs.filesByPath["/data/data/$RETROARCH_PACKAGE_NAME/assets/glui/font.ttf"])
        assertFalse(rootFs.filesByPath.keys.any { it.contains("evil") })
        assertEquals(0, cacheDir.listFiles().orEmpty().size)
    }

    @Test
    fun localConfigFinishesSynchronouslyWhileCoreFetcherRunsAsynchronously() {
        val romsDir = tempFolder.newFolder("roms_async")
        val cacheDir = tempFolder.newFolder("cache_async")
        val rootFs = RecordingRetroArchRootFs()
        val fetchStarted = CountDownLatch(1)
        val allowFetchToFinish = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()

        try {
            var launchedFuture: Future<CoreFetchResult>? = null
            val blockingFetcher = object : RetroArchCoreFetcher(executor = executor, cores = emptyList()) {
                override fun launchAsync(context: PostConfigContext): Future<CoreFetchResult> {
                    val future = executor.submit<CoreFetchResult> {
                        fetchStarted.countDown()
                        allowFetchToFinish.await(5, TimeUnit.SECONDS)
                        CoreFetchResult(
                            installedCores = listOf("snes9x_libretro_android.so"),
                            failedCores = emptyList(),
                            infoFilesInstalled = 1,
                        )
                    }
                    launchedFuture = future
                    return future
                }
            }
            val configurator = RetroArchConfigurator(
                coreFetcher = blockingFetcher,
                launchCoresAsync = true,
            )

            val result = configurator.applyConfig(
                buildContext(RETROARCH_PACKAGE_NAME, genericHandheldProfile(), romsDir.absolutePath, cacheDir, rootFs),
            )

            // applyConfig returned synchronously while the background fetch is still blocked.
            assertTrue(result.applied)
            assertNotNull(rootFs.filesByPath[RETROARCH_CFG_PATH])
            assertTrue(fetchStarted.await(5, TimeUnit.SECONDS))
            val future = requireNotNull(launchedFuture)
            assertFalse(future.isDone)

            allowFetchToFinish.countDown()
            val fetchResult = future.get(5, TimeUnit.SECONDS)
            assertEquals(listOf("snes9x_libretro_android.so"), fetchResult.installedCores)
        } finally {
            allowFetchToFinish.countDown()
            executor.shutdownNow()
        }
    }
}

private class RecordingRetroArchRootFs(
    private val hasExistingSaveFiles: Boolean = false,
) : RootFs {
    val forceStopped = mutableListOf<String>()
    val allowedAppOps = mutableListOf<Pair<String, String>>()
    val grantedPermissions = mutableListOf<Pair<String, String>>()
    val probedSavePaths = mutableListOf<String>()
    val filesByPath = LinkedHashMap<String, CommittedTextFile>()
    var commitBatchCount: Int = 0

    override fun forceStop(packageName: String): Boolean {
        forceStopped.add(packageName)
        return true
    }

    override fun commitFiles(
        packageName: String,
        targetUid: Int,
        stagedFiles: List<StagedFile>,
    ): Boolean {
        commitBatchCount++
        for (staged in stagedFiles) {
            if (staged.destPath.endsWith(".lpl")) assertTrue(staged.skipIfExists)
            filesByPath[staged.destPath] = CommittedTextFile(
                destPath = staged.destPath,
                fileMode = staged.fileMode,
                content = staged.localFile.readText(Charsets.UTF_8),
            )
        }
        return true
    }

    override fun installFileIntoPackage(
        packageName: String,
        targetUid: Int,
        sourcePath: String,
        destPath: String,
        fileMode: String,
        dirMode: String?,
    ): Boolean = true

    override fun grantPermission(packageName: String, permission: String): Boolean {
        grantedPermissions.add(packageName to permission)
        return true
    }

    override fun allowAppOp(packageName: String, op: String): Boolean {
        allowedAppOps.add(packageName to op)
        return true
    }

    override fun anyPathHasFiles(paths: List<String>, ignoreNames: Set<String>): Boolean {
        probedSavePaths.addAll(paths)
        return hasExistingSaveFiles
    }

    override fun readFileIfExists(path: String): String? = null

    fun requireFile(destPath: String): CommittedTextFile =
        requireNotNull(filesByPath[destPath]) { "Expected committed file at $destPath" }

    fun requireContent(destPath: String): String = requireFile(destPath).content
}

private fun parseCfg(content: String): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    for (rawLine in content.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) {
            continue
        }
        val sep = line.indexOf('=')
        if (sep <= 0) {
            continue
        }
        val key = line.substring(0, sep).trim()
        val rawValue = line.substring(sep + 1).trim()
        val value = rawValue.removeSurrounding("\"")
        map[key] = value
    }
    return map
}

private fun retroArchThorOdinProfile(): DeviceProfile = DeviceProfile(
    capabilities = setOf(CAPABILITY_AYN_THOR, CAPABILITY_DUAL_SCREEN),
    controllerLayout = ControllerLayoutSnapshot(
        glyphMode = GLYPH_MODE_DIRECT,
        source = SOURCE_MOORECHIP_NINTENDO,
        builtInDisconnected = false,
        hasAttachedController = true,
        requiresController = false,
    ),
    activeGamepad = GamepadDeviceInfo(
        name = "Odin Controller",
        descriptor = "moorechip-odin",
        vendorId = MOORECHIP_VENDOR_ID,
        productId = MOORECHIP_ODIN_PRODUCT_ID,
        controllerNumber = 1,
        hasLTriggerAxis = false,
        hasRTriggerAxis = false,
        hasBrakeAxis = true,
        hasGasAxis = true,
    ),
    displays = listOf(
        DisplayProfile(0, 1920, 1080, 420, true),
        DisplayProfile(2, 1280, 720, 320, false),
    ),
    socModel = "SM8550",
    gpuVendor = "Qualcomm",
    gpuRenderer = "Adreno 740",
    manufacturer = "AYN",
    model = "AYN Thor",
    board = "kalama",
)

private fun retroArchThorXboxProfile(): DeviceProfile = DeviceProfile(
    capabilities = setOf(CAPABILITY_AYN_THOR, CAPABILITY_DUAL_SCREEN),
    controllerLayout = ControllerLayoutSnapshot(
        glyphMode = GLYPH_MODE_SWAPPED,
        source = SOURCE_MOORECHIP_XBOX,
        builtInDisconnected = false,
        hasAttachedController = true,
        requiresController = false,
    ),
    activeGamepad = GamepadDeviceInfo(
        name = "Xbox Wireless Controller",
        descriptor = "moorechip-xbox",
        vendorId = MOORECHIP_VENDOR_ID,
        productId = MOORECHIP_XBOX_PRODUCT_ID,
        controllerNumber = 1,
        hasLTriggerAxis = true,
        hasRTriggerAxis = true,
        hasBrakeAxis = true,
        hasGasAxis = true,
    ),
    displays = listOf(
        DisplayProfile(0, 1920, 1080, 420, true),
        DisplayProfile(2, 1280, 720, 320, false),
    ),
    socModel = "SM8550",
    gpuVendor = "Qualcomm",
    gpuRenderer = "Adreno 740",
    manufacturer = "AYN",
    model = "AYN Thor",
    board = "kalama",
)

private fun genericHandheldProfile(
    nintendoLayout: Boolean = false,
    gamepad: GamepadDeviceInfo? = GamepadDeviceInfo(
        name = "Generic Pad",
        descriptor = "generic",
        vendorId = 1,
        productId = 1,
        controllerNumber = 1,
        hasLTriggerAxis = true,
        hasRTriggerAxis = true,
        hasBrakeAxis = false,
        hasGasAxis = false,
    ),
): DeviceProfile = DeviceProfile(
    capabilities = emptySet(),
    controllerLayout = ControllerLayoutSnapshot(
        glyphMode = if (nintendoLayout) "nintendo" else GLYPH_MODE_DIRECT,
        source = SOURCE_DEFAULT,
        builtInDisconnected = false,
        hasAttachedController = true,
        requiresController = false,
    ),
    activeGamepad = gamepad,
    displays = listOf(DisplayProfile(0, 1920, 1080, 400, true)),
    socModel = null,
    gpuVendor = null,
    gpuRenderer = null,
    manufacturer = "Generic",
    model = "Handheld",
    board = "generic",
)

private fun buildContext(
    packageName: String,
    device: DeviceProfile,
    romsRootPath: String,
    cacheDir: File,
    rootFs: RootFs,
    apkPath: String? = null,
): PostConfigContext = PostConfigContext(
    packageName = packageName,
    versionCode = 1L,
    versionName = "1.19.1",
    targetUid = 10150,
    device = device,
    storage = RomStorageContext(
        romsRootPath = romsRootPath,
        romsVolumeId = PRIMARY_VOLUME_ID,
    ),
    root = rootFs,
    saf = object : SafGranter {
        override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean = true
    },
    http = object : AutoConfigHttpClient {
        override fun downloadToFile(url: String, destFile: File, timeoutMs: Int): Boolean = false
    },
    cacheDir = cacheDir,
    apkPath = apkPath,
)
