package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.Armsx3Configurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Armsx3ConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writesExactArmsx2XmlFilenameWithPs3RomsAndSystemDir() {
        val romsRoot = tempFolder.newFolder("roms_ps3")
        val cacheDir = tempFolder.newFolder("cache_ps3")
        val root = Wave2RecordingRootFs()
        val saf = Wave2RecordingSafGranter()
        val context = wave2Context(
            "com.armsx3",
            romsRoot,
            cacheDir,
            thorXboxDevice(),
            root = root,
            saf = saf,
        )

        val result = Armsx3Configurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("armsx3", result.configuratorId)
        assertEquals(listOf("com.armsx3"), root.forceStoppedPackages)
        assertEquals(listOf("com.armsx3" to "MANAGE_EXTERNAL_STORAGE"), root.allowedAppOps)
        assertEquals(2, saf.grants.size)

        val ps3Path = File(romsRoot, "ps3").absolutePath
        val ps3SavesPath = File(romsRoot, "ps3/saves").absolutePath
        assertTrue(File(ps3SavesPath).isDirectory)

        val record = root.fileRecord("/data/data/com.armsx3/shared_prefs/ARMSX2.xml")
        assertNotNull(record)
        assertEquals("0660", record!!.fileMode)
        val xml = record.text
        parseXml(xml)
        assertTrue(xml.contains("<boolean name=\"setupComplete\" value=\"true\" />"))
        assertTrue(xml.contains("<string name=\"romsDirs\">[\"$ps3Path\"]</string>"))
        assertTrue(xml.contains("<string name=\"systemDir\">$ps3SavesPath</string>"))
        assertTrue(xml.contains("<float name=\"touch.opacity\" value=\"0.0\" />"))
        assertTrue(xml.contains("<boolean name=\"pad_router_all_p1\" value=\"true\" />"))
    }

    @Test
    fun omitsSystemDirWhenPreExistingSavedataDetected() {
        val romsRoot = tempFolder.newFolder("roms_ps3_existing")
        val cacheDir = tempFolder.newFolder("cache_ps3_existing")
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf(
                "/storage/emulated/0/ARMSX3/config/dev_hdd0/home/00000001/savedata",
            ),
        )
        val saf = Wave2RecordingSafGranter()
        val context = wave2Context(
            "com.armsx3",
            romsRoot,
            cacheDir,
            genericSingleScreenDevice(),
            root = root,
            saf = saf,
        )

        val result = Armsx3Configurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals(1, saf.grants.size)
        val xml = root.fileText("/data/data/com.armsx3/shared_prefs/ARMSX2.xml")!!
        parseXml(xml)
        assertFalse(xml.contains("name=\"systemDir\""))
        assertFalse(File(romsRoot, "ps3/saves").exists())
    }
}
