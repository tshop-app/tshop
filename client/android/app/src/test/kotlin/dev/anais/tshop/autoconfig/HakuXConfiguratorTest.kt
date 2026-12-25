package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.HakuXConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HakuXConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun configuresSafOnlyWithExistingCaseInsensitiveXboxFolderAndInstallsBiosFiles() {
        val romsRoot = tempFolder.newFolder("roms_hakux")
        val cacheDir = tempFolder.newFolder("cache_hakux")
        val existingXboxDir = File(romsRoot, "Xbox").apply { mkdirs() }
        val biosDir = File(romsRoot, "bios").apply { mkdirs() }
        val mcpx = File(biosDir, "mcpx_1.0.bin").apply { writeBytes(ByteArray(8) { 1 }) }
        val flash = File(biosDir, "Complex_4627v1.03.bin").apply { writeBytes(ByteArray(8) { 2 }) }
        val hdd = File(biosDir, "xbox_hdd.qcow2").apply { writeBytes(ByteArray(8) { 3 }) }

        val root = Wave2RecordingRootFs()
        val saf = Wave2RecordingSafGranter()
        val context = wave2Context(
            "com.rfandango.haku_x",
            romsRoot,
            cacheDir,
            thorOdinDevice(),
            root = root,
            saf = saf,
        )

        val result = HakuXConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("haku-x", result.configuratorId)
        assertEquals(listOf("com.rfandango.haku_x"), root.forceStoppedPackages)
        // SAF-only: no storage permissions or appops!
        assertTrue(root.grantedPermissions.isEmpty())
        assertTrue(root.allowedAppOps.isEmpty())

        assertEquals(1, saf.grants.size)
        val grantedUri = saf.grants.single().second
        assertTrue(grantedUri.endsWith("%2FXbox"))
        assertTrue(existingXboxDir.isDirectory)

        val record = root.fileRecord("/data/data/com.rfandango.haku_x/shared_prefs/x1box_prefs.xml")
        assertNotNull(record)
        assertEquals("0660", record!!.fileMode)
        val xml = record.text
        parseXml(xml)
        assertTrue(xml.contains("<boolean name=\"setup_complete\" value=\"true\" />"))
        assertTrue(xml.contains("<boolean name=\"previous_version_migrated\" value=\"true\" />"))
        assertTrue(xml.contains("<string name=\"gamesFolders\">$grantedUri</string>"))
        assertTrue(xml.contains("<string name=\"gamesFolderUri\">$grantedUri</string>"))
        assertTrue(xml.contains("<string name=\"mcpxPath\">/data/data/com.rfandango.haku_x/files/mcpx_1.0.bin</string>"))
        assertTrue(xml.contains("<string name=\"flashPath\">/data/data/com.rfandango.haku_x/files/flash.bin</string>"))
        assertTrue(xml.contains("<string name=\"hddPath\">/data/data/com.rfandango.haku_x/files/hdd.img</string>"))

        val installedByDest = root.installedFiles.associateBy { it.destPath }
        assertEquals(mcpx.absolutePath, installedByDest["/data/data/com.rfandango.haku_x/files/mcpx_1.0.bin"]?.sourcePath)
        assertEquals(flash.absolutePath, installedByDest["/data/data/com.rfandango.haku_x/files/flash.bin"]?.sourcePath)
        assertEquals(hdd.absolutePath, installedByDest["/data/data/com.rfandango.haku_x/files/hdd.img"]?.sourcePath)
    }

    @Test
    fun silentlySkipsAbsentBiosFilesAndPreservesExistingHddImage() {
        val romsRoot = tempFolder.newFolder("roms_hakux_nobios")
        val cacheDir = tempFolder.newFolder("cache_hakux_nobios")
        val biosDir = File(romsRoot, "bios").apply { mkdirs() }
        File(biosDir, "hdd.img").writeBytes(ByteArray(8) { 9 })

        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf("/data/data/com.rfandango.haku_x/files/hdd.img"),
        )
        val saf = Wave2RecordingSafGranter()
        val context = wave2Context(
            "com.rfandango.haku_x",
            romsRoot,
            cacheDir,
            genericSingleScreenDevice(),
            root = root,
            saf = saf,
        )

        val result = HakuXConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertTrue(result.warnings.isEmpty())
        assertTrue(File(romsRoot, "xbox").isDirectory)
        assertTrue(root.installedFiles.isEmpty())

        val xml = root.fileText("/data/data/com.rfandango.haku_x/shared_prefs/x1box_prefs.xml")!!
        parseXml(xml)
        assertFalse(xml.contains("mcpxPath"))
        assertFalse(xml.contains("flashPath"))
        assertFalse(xml.contains("hddPath"))
    }
}
