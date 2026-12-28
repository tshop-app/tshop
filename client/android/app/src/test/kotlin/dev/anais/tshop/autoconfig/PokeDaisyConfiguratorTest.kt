package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.PokeDaisyConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Properties

class PokeDaisyConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun configuresDualScreenThorWithRomsFoldersSavesAndNativeHotkeys() {
        val romsRoot = tempFolder.newFolder("roms_pokedaisy")
        val cacheDir = tempFolder.newFolder("cache_pokedaisy")
        val root = Wave2RecordingRootFs()
        val context = wave2Context("com.pokedaisy.app", romsRoot, cacheDir, thorOdinDevice(), root = root)

        val result = PokeDaisyConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("pokedaisy", result.configuratorId)
        assertEquals(listOf("com.pokedaisy.app"), root.forceStoppedPackages)
        assertEquals(listOf("com.pokedaisy.app" to "MANAGE_EXTERNAL_STORAGE"), root.allowedAppOps)

        val gbaPath = File(romsRoot, "gba").absolutePath
        val ndsPath = File(romsRoot, "nds").absolutePath
        val n3dsPath = File(romsRoot, "n3ds").absolutePath
        val ndsSavesPath = File(romsRoot, "nds/saves").absolutePath
        assertTrue(File(ndsSavesPath).isDirectory)

        val record = root.fileRecord("/data/data/com.pokedaisy.app/shared_prefs/pokedaisy.xml")
        assertNotNull(record)
        assertEquals("0660", record!!.fileMode)
        val xml = record.text
        parseXml(xml)

        assertTrue(xml.contains("<boolean name=\"setup_done\" value=\"true\" />"))
        assertTrue(xml.contains("<boolean name=\"app_view_asked\" value=\"true\" />"))
        assertTrue(xml.contains("<boolean name=\"crash_reports_asked\" value=\"true\" />"))
        assertFalse(xml.contains("guide_notice_ok"))
        assertTrue(xml.contains("<string name=\"roms_folders\">$gbaPath\n$ndsPath\n$n3dsPath</string>"))
        assertTrue(xml.contains("<string name=\"saves_dir_override\">$ndsSavesPath</string>"))
        assertTrue(xml.contains("<string name=\"states_dir_override\">$ndsSavesPath/states</string>"))
        assertTrue(xml.contains("<int name=\"touch_controls\" value=\"0\" />"))
        assertTrue(xml.contains("<boolean name=\"dual_screen_launcher\" value=\"true\" />"))
        assertTrue(xml.contains("<boolean name=\"single_screen\" value=\"false\" />"))

        assertTrue(xml.contains("<boolean name=\"hotkeys_enabled\" value=\"true\" />"))
        assertFalse(xml.contains("exit_game"))
        val props = Properties()
        props.load(root.fileText("/sdcard/Android/data/com.pokedaisy.app/files/hotkeys.properties")!!.reader())
        assertEquals("BUTTON_SELECT+BUTTON_START", props.getProperty("exit_game"))
        assertEquals("BUTTON_SELECT+DPAD_DOWN", props.getProperty("quick_menu"))
        assertEquals("BUTTON_SELECT+BUTTON_R1", props.getProperty("save_state"))
        assertEquals("BUTTON_SELECT+BUTTON_L1", props.getProperty("load_state"))
        assertEquals("BUTTON_START+BUTTON_R1", props.getProperty("slot_next"))
        assertEquals("BUTTON_START+BUTTON_L1", props.getProperty("slot_prev"))
        assertEquals("BUTTON_SELECT+BUTTON_R2", props.getProperty("ff_hold"))
        assertEquals("BUTTON_SELECT+BUTTON_L2", props.getProperty("rewind_hold"))
    }

    @Test
    fun honorsRememberedInternalControlsDirectory() {
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf("/data/data/com.pokedaisy.app/files/storage-internal"),
        )
        val context = wave2Context(
            "com.pokedaisy.app", tempFolder.newFolder(), tempFolder.newFolder(), thorOdinDevice(), root = root,
        )

        assertTrue(PokeDaisyConfigurator().applyConfig(context).applied)
        assertNotNull(root.fileRecord("/data/data/com.pokedaisy.app/files/hotkeys.properties"))
        assertNull(root.fileRecord("/sdcard/Android/data/com.pokedaisy.app/files/hotkeys.properties"))
    }

    @Test
    fun omitsDualScreenFlagsOnSingleScreenAndSkipsSavesOverrideWhenExistingSavesFound() {
        val romsRoot = tempFolder.newFolder("roms_pokedaisy_single")
        val cacheDir = tempFolder.newFolder("cache_pokedaisy_single")
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf(
                "/data/data/com.pokedaisy.app/files/saves",
                "/sdcard/Android/data/com.pokedaisy.app/files/hotkeys.properties",
            ),
        )
        val context = wave2Context(
            "com.pokedaisy.app",
            romsRoot,
            cacheDir,
            genericSingleScreenDevice(),
            root = root,
        )

        val result = PokeDaisyConfigurator().applyConfig(context)

        assertTrue(result.applied)
        val xml = root.fileText("/data/data/com.pokedaisy.app/shared_prefs/pokedaisy.xml")!!
        parseXml(xml)
        assertNull(root.fileRecord("/sdcard/Android/data/com.pokedaisy.app/files/hotkeys.properties"))
        assertNull(root.fileRecord("/data/data/com.pokedaisy.app/files/hotkeys.properties"))
        assertFalse(xml.contains("dual_screen_launcher"))
        assertFalse(xml.contains("single_screen"))
        assertFalse(xml.contains("saves_dir_override"))
        assertFalse(xml.contains("states_dir_override"))
        assertFalse(File(romsRoot, "nds/saves").exists())
    }
}
