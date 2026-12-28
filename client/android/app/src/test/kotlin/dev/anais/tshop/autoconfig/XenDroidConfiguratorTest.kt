package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.XenDroidConfigurator
import dev.anais.tshop.autoconfig.emulators.encodeXenDroidPreferencesProto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class XenDroidConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writesTomlAndValidDataStoreProtobufWithColocatedContentRoot() {
        val romsRoot = tempFolder.newFolder("roms_xendroid")
        val cacheDir = tempFolder.newFolder("cache_xendroid")
        val existingXbox360 = File(romsRoot, "Xbox360").apply { mkdirs() }
        val root = Wave2RecordingRootFs()
        val context = wave2Context("xendroid.compose", romsRoot, cacheDir, thorXboxDevice(), root = root)

        val result = XenDroidConfigurator().applyConfig(context)

        assertTrue(result.applied)
        assertEquals("xendroid", result.configuratorId)
        assertEquals(listOf("xendroid.compose"), root.forceStoppedPackages)
        assertEquals(listOf("xendroid.compose" to "MANAGE_EXTERNAL_STORAGE"), root.allowedAppOps)

        val savesPath = File(existingXbox360, "saves").absolutePath
        assertTrue(File(savesPath).isDirectory)

        val toml = root.fileText("/sdcard/Android/data/xendroid.compose/files/compose/xenia-canary.config.toml")!!
        assertTrue(toml.contains("[HID]"))
        assertTrue(toml.contains("hid = \"android\""))
        assertFalse(toml.contains("show_touch_overlay"))
        assertTrue(toml.contains("vibration = true"))
        assertTrue(toml.contains("[Storage]"))
        assertTrue(toml.contains("content_root = \"$savesPath\""))

        val pbBytes = root.fileBytes(
            "/data/data/xendroid.compose/files/datastore/xendroid_prefs.preferences_pb",
        )
        assertNotNull(pbBytes)
        val decoded = decodePreferencesProto(pbBytes!!)
        assertEquals(existingXbox360.absolutePath, decoded["game_dir_path"])
        assertFalse(decoded.containsKey("touch_overlay_default_seeded"))
        assertEquals(1, decoded.size)
    }

    @Test
    fun skipsContentRootRedirectionWhenPreExistingContentSavesFound() {
        val romsRoot = tempFolder.newFolder("roms_xendroid_existing")
        val cacheDir = tempFolder.newFolder("cache_xendroid_existing")
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf("/sdcard/Android/data/xendroid.compose/files/compose/content"),
        )
        val context = wave2Context(
            "xendroid.compose",
            romsRoot,
            cacheDir,
            genericSingleScreenDevice(),
            root = root,
        )

        val result = XenDroidConfigurator().applyConfig(context)

        assertTrue(result.applied)
        val toml = root.fileText("/sdcard/Android/data/xendroid.compose/files/compose/xenia-canary.config.toml")!!
        assertFalse(toml.contains("show_touch_overlay"))
        assertFalse(toml.contains("[Storage]"))
        assertFalse(toml.contains("content_root"))
        assertFalse(File(romsRoot, "xbox360/saves").exists())

        val decoded = decodePreferencesProto(
            root.fileBytes("/data/data/xendroid.compose/files/datastore/xendroid_prefs.preferences_pb")!!,
        )
        assertEquals(File(romsRoot, "xbox360").absolutePath, decoded["game_dir_path"])
        assertFalse(decoded.containsKey("touch_overlay_default_seeded"))
    }

    @Test
    fun keepsRetainedXenDroidConfiguration() {
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf("/sdcard/Android/data/xendroid.compose/files/compose/xenia-canary.config.toml"),
        )
        val context = wave2Context(
            "xendroid.compose", tempFolder.newFolder(), tempFolder.newFolder(), thorOdinDevice(), root = root,
        )

        assertFalse(XenDroidConfigurator().applyConfig(context).applied)
        assertTrue(root.forceStoppedPackages.isEmpty())
    }

    @Test
    fun encodesMultiByteVarintPathsAndUtf8CharactersCleanlyInProtobuf() {
        val longUtf8Path = "/storage/9C33-6BBD/My Games/" + "日本語_".repeat(30) + "xbox360"
        assertTrue(longUtf8Path.toByteArray(Charsets.UTF_8).size > 128)

        val encoded = encodeXenDroidPreferencesProto(longUtf8Path)
        val decoded = decodePreferencesProto(encoded)
        assertEquals(longUtf8Path, decoded["game_dir_path"])
        assertFalse(decoded.containsKey("touch_overlay_default_seeded"))
    }
}

private fun decodePreferencesProto(bytes: ByteArray): Map<String, Any> {
    val result = LinkedHashMap<String, Any>()
    var offset = 0
    while (offset < bytes.size) {
        val (tag, nextOffset) = readVarint(bytes, offset)
        offset = nextOffset
        assertEquals("Expected PreferenceMap.preferences field 1 length-delimited", 0x0A, tag)
        val (entryLen, entryStart) = readVarint(bytes, offset)
        val entryEnd = entryStart + entryLen
        offset = entryEnd

        var key: String? = null
        var value: Any? = null
        var entryPos = entryStart
        while (entryPos < entryEnd) {
            val (entryTag, afterEntryTag) = readVarint(bytes, entryPos)
            entryPos = afterEntryTag
            when (entryTag) {
                0x0A -> {
                    val (keyLen, keyStart) = readVarint(bytes, entryPos)
                    key = String(bytes, keyStart, keyLen, Charsets.UTF_8)
                    entryPos = keyStart + keyLen
                }
                0x12 -> {
                    val (valLen, valStart) = readVarint(bytes, entryPos)
                    val valEnd = valStart + valLen
                    entryPos = valEnd
                    var valPos = valStart
                    while (valPos < valEnd) {
                        val (valTag, afterValTag) = readVarint(bytes, valPos)
                        valPos = afterValTag
                        when (valTag) {
                            0x08 -> {
                                val (boolInt, afterBool) = readVarint(bytes, valPos)
                                value = boolInt != 0
                                valPos = afterBool
                            }
                            0x2A -> {
                                val (strLen, strStart) = readVarint(bytes, valPos)
                                value = String(bytes, strStart, strLen, Charsets.UTF_8)
                                valPos = strStart + strLen
                            }
                            else -> error("Unexpected Value tag: $valTag")
                        }
                    }
                }
                else -> error("Unexpected Entry tag: $entryTag")
            }
        }
        assertNotNull(key)
        assertNotNull(value)
        result[key!!] = value!!
    }
    return result
}

private fun readVarint(bytes: ByteArray, start: Int): Pair<Int, Int> {
    var result = 0
    var shift = 0
    var index = start
    while (true) {
        val b = bytes[index++].toInt() and 0xFF
        result = result or ((b and 0x7F) shl shift)
        if ((b and 0x80) == 0) {
            return result to index
        }
        shift += 7
    }
}
