package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.GbaDuoConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GbaDuoConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun configuresSafOnlyThorOdinDualScreenWithSaveFolderAndCompanion() {
        val romsRoot = tempFolder.newFolder("roms_gbaduo_odin")
        val cacheDir = tempFolder.newFolder("cache_gbaduo_odin")
        val root = Wave2RecordingRootFs()
        val saf = Wave2RecordingSafGranter()
        val context = wave2Context(
            "com.khumam.gbaduo",
            romsRoot,
            cacheDir,
            thorOdinDevice(),
            root = root,
            saf = saf,
        )

        val result = GbaDuoConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("gba-duo", result.configuratorId)
        assertEquals(listOf("com.khumam.gbaduo"), root.forceStoppedPackages)
        // SAF-only: must never call pm grant or appops!
        assertTrue(root.grantedPermissions.isEmpty())
        assertTrue(root.allowedAppOps.isEmpty())
        assertEquals(2, saf.grants.size)
        assertTrue(saf.grants.all { it.first == "com.khumam.gbaduo" })

        val gbaUri = saf.grants[0].second
        val savesUri = saf.grants[1].second

        val libraryXml = root.fileText("/data/data/com.khumam.gbaduo/shared_prefs/library.xml")!!
        parseXml(libraryXml)
        assertTrue(libraryXml.contains("<string name=\"folder_uris\">[\"$gbaUri\"]</string>"))
        assertTrue(libraryXml.contains("<string name=\"folder_uri\">$gbaUri</string>"))

        val saveFolderXml = root.fileText("/data/data/com.khumam.gbaduo/shared_prefs/save_folder.xml")!!
        parseXml(saveFolderXml)
        assertTrue(saveFolderXml.contains("<string name=\"tree_uri\">$savesUri</string>"))

        val controlsXml = root.fileText("/data/data/com.khumam.gbaduo/shared_prefs/controls.xml")!!
        parseXml(controlsXml)
        assertTrue(controlsXml.contains("<boolean name=\"touch_overlay\" value=\"false\" />"))
        assertTrue(controlsXml.contains("\"version\":1"))
        assertTrue(controlsXml.contains("\"hotkey\":109"))
        // Thor Odin: A (East) = 96, B (South) = 97
        assertTrue(controlsXml.contains("\"A\":96"))
        assertTrue(controlsXml.contains("\"B\":97"))
        assertTrue(controlsXml.contains("\"QUICK_SAVE\":{\"key\":103,\"hotkey\":true}"))
        assertTrue(controlsXml.contains("\"QUICK_LOAD\":{\"key\":102,\"hotkey\":true}"))
        assertTrue(controlsXml.contains("\"FAST_FORWARD\":{\"key\":105,\"hotkey\":true}"))
        assertTrue(controlsXml.contains("\"REWIND\":{\"key\":104,\"hotkey\":true}"))

        val companionXml = root.fileText("/data/data/com.khumam.gbaduo/shared_prefs/companion.xml")
        assertNotNull(companionXml)
        parseXml(companionXml!!)
        assertTrue(companionXml.contains("<string name=\"mode\">active</string>"))
    }

    @Test
    fun mapsXboxFaceButtonsAndOmitsCompanionOnSingleScreenAndSkipsSaveFolderWhenExistingSavesFound() {
        val romsRoot = tempFolder.newFolder("roms_gbaduo_xbox")
        val cacheDir = tempFolder.newFolder("cache_gbaduo_xbox")
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf("/data/data/com.khumam.gbaduo/files/saves"),
        )
        val saf = Wave2RecordingSafGranter()
        val context = wave2Context(
            "com.khumam.gbaduo",
            romsRoot,
            cacheDir,
            genericSingleScreenDevice(),
            root = root,
            saf = saf,
        )

        val result = GbaDuoConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals(1, saf.grants.size)
        assertNull(root.fileText("/data/data/com.khumam.gbaduo/shared_prefs/save_folder.xml"))
        assertNull(root.fileText("/data/data/com.khumam.gbaduo/shared_prefs/companion.xml"))
        assertFalse(File(romsRoot, "gba/saves").exists())

        val controlsXml = root.fileText("/data/data/com.khumam.gbaduo/shared_prefs/controls.xml")!!
        // Xbox/generic layout: A (East) = 97, B (South) = 96
        assertTrue(controlsXml.contains("\"A\":97"))
        assertTrue(controlsXml.contains("\"B\":96"))
    }
}
