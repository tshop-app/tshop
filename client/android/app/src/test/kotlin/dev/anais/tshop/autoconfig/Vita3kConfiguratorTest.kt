package dev.anais.tshop.autoconfig

import dev.anais.tshop.autoconfig.emulators.Vita3kConfigurator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Vita3kConfiguratorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun configuresFreshInstallWithColocatedPrefPathAndNativeOverlayDefaults() {
        val romsRoot = tempFolder.newFolder("roms_vita")
        val cacheDir = tempFolder.newFolder("cache_vita")
        val root = Wave2RecordingRootFs()
        val context = wave2Context("org.vita3kplus.emulator", romsRoot, cacheDir, thorOdinDevice(), root = root)

        val configurator = Vita3kConfigurator()
        assertTrue(configurator.postConfigCanApply(context))
        val result = configurator.applyConfig(context)

        assertTrue(result.applied)
        assertEquals("vita3k", result.configuratorId)
        assertEquals(listOf("org.vita3kplus.emulator"), root.forceStoppedPackages)
        assertEquals(
            listOf("org.vita3kplus.emulator" to "MANAGE_EXTERNAL_STORAGE"),
            root.allowedAppOps,
        )

        val expectedSaves = File(romsRoot, "psvita/saves").absolutePath
        assertTrue(File(expectedSaves).isDirectory)

        val configYml = root.fileText("/sdcard/Android/data/org.vita3kplus.emulator/files/config.yml")
        assertNotNull(configYml)
        assertTrue(configYml!!.contains("initial-setup: true"))
        assertTrue(configYml.contains("show-welcome: false"))
        assertTrue(configYml.contains("user-id: \"00\""))
        assertTrue(configYml.contains("pref-path: \"$expectedSaves/\""))

        val bindings = configYml.lineSequence().filter { it.startsWith("keyboard-") }
            .associate { it.substringBefore(':') to it.substringAfter(": ") }
        assertEquals(66, bindings.size)
        assertEquals("ShiftRight", bindings["keyboard-button-select"])
        assertEquals("Unbound", bindings["keyboard-alternate-pinch-out-alt"])

        val appPrefs = root.fileRecord("/data/data/org.vita3kplus.emulator/shared_prefs/vita3k_app.xml")!!
        assertEquals("0660", appPrefs.fileMode)
        parseXml(appPrefs.text)
        assertTrue(appPrefs.text.contains("<boolean name=\"initial_setup_completed\" value=\"true\" />"))

        assertNull(root.fileRecord("/data/data/org.vita3kplus.emulator/shared_prefs/overlay_settings.xml"))
    }

    @Test
    fun preservesRetainedConfigWithPotentialCustomVitaFs() {
        val pkg = "org.vita3kplus.emulator"
        val root = Wave2RecordingRootFs(existingSavePaths = setOf("/sdcard/Android/data/$pkg/files/config.yml"))
        val context = wave2Context(pkg, tempFolder.newFolder(), tempFolder.newFolder(), thorOdinDevice(), root = root)

        val result = Vita3kConfigurator().applyConfig(context)

        assertFalse(result.applied)
        assertTrue(root.forceStoppedPackages.isEmpty())
        assertTrue(root.allowedAppOps.isEmpty())
    }

    @Test
    fun skipsPrefPathRedirectionWhenPreExistingSavesDetected() {
        val romsRoot = tempFolder.newFolder("roms_vita_existing")
        val cacheDir = tempFolder.newFolder("cache_vita_existing")
        val root = Wave2RecordingRootFs(
            existingSavePaths = setOf(
                "/sdcard/Android/data/org.vita3kplus.emulator/files/vita/ux0/user/00/savedata",
            ),
        )
        val context = wave2Context(
            "org.vita3kplus.emulator",
            romsRoot,
            cacheDir,
            genericSingleScreenDevice(),
            root = root,
        )

        val result = Vita3kConfigurator().applyConfig(context)

        assertTrue(result.applied)
        val configYml = root.fileText("/sdcard/Android/data/org.vita3kplus.emulator/files/config.yml")!!
        assertTrue(configYml.contains("initial-setup: true"))
        assertTrue(configYml.contains("show-welcome: false"))
        assertTrue(configYml.contains("user-id: \"00\""))
        assertFalse(configYml.contains("pref-path:"))
        assertFalse(File(romsRoot, "psvita/saves").exists())
    }
}
