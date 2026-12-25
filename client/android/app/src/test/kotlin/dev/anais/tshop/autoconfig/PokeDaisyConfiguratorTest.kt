package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.PokeDaisyConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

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
        assertTrue(xml.contains("<boolean name=\"guide_notice_ok\" value=\"true\" />"))
        assertTrue(xml.contains("<string name=\"roms_folders\">$gbaPath\n$ndsPath\n$n3dsPath</string>"))
        assertTrue(xml.contains("<string name=\"saves_dir_override\">$ndsSavesPath</string>"))
        assertTrue(xml.contains("<string name=\"states_dir_override\">$ndsSavesPath/states</string>"))
        assertTrue(xml.contains("<int name=\"touch_controls\" value=\"0\" />"))
        assertTrue(xml.contains("<boolean name=\"dual_screen_launcher\" value=\"true\" />"))
        assertTrue(xml.contains("<boolean name=\"single_screen\" value=\"false\" />"))

        assertTrue(xml.contains("<boolean name=\"hotkeys_enabled\" value=\"true\" />"))
        assertTrue(xml.contains("<string name=\"exit_game\">BUTTON_SELECT+BUTTON_START</string>"))
        assertTrue(xml.contains("<string name=\"quick_menu\">BUTTON_SELECT+DPAD_DOWN</string>"))
        assertTrue(xml.contains("<string name=\"save_state\">BUTTON_SELECT+BUTTON_R1</string>"))
        assertTrue(xml.contains("<string name=\"load_state\">BUTTON_SELECT+BUTTON_L1</string>"))
        assertTrue(xml.contains("<string name=\"slot_next\">BUTTON_START+BUTTON_R1</string>"))
        assertTrue(xml.contains("<string name=\"slot_prev\">BUTTON_START+BUTTON_L1</string>"))
        assertTrue(xml.contains("<string name=\"ff_hold\">BUTTON_SELECT+BUTTON_R2</string>"))
        assertTrue(xml.contains("<string name=\"rewind_hold\">BUTTON_SELECT+BUTTON_L2</string>"))
    }

    @Test
    fun omitsDualScreenFlagsOnSingleScreenAndSkipsSavesOverrideWhenExistingSavesFound() {
        val romsRoot = tempFolder.newFolder("roms_pokedaisy_single")
        val cacheDir = tempFolder.newFolder("cache_pokedaisy_single")
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf("/data/data/com.pokedaisy.app/files/saves"),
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
        assertFalse(xml.contains("dual_screen_launcher"))
        assertFalse(xml.contains("single_screen"))
        assertFalse(xml.contains("saves_dir_override"))
        assertFalse(xml.contains("states_dir_override"))
        assertFalse(File(romsRoot, "nds/saves").exists())
    }
}
