package dev.anais.tshop.autoconfig

import dev.anais.tshop.ControllerLayoutSnapshot
import dev.anais.tshop.GLYPH_MODE_DIRECT
import dev.anais.tshop.SOURCE_DEFAULT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AutoConfigRegistryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun findsMatchingConfiguratorAndProbesCanConfigurePackageWithoutRomsRoot() {
        val azahar = FakeConfigurator(
            id = "azahar",
            packages = setOf("org.azahar_emu.azahar", "io.github.rfandango.azahar"),
        )
        val dolphin = FakeConfigurator(
            id = "dolphin",
            packages = setOf("org.dolphinemu.dolphinemu"),
        )
        val registry = AutoConfigRegistry(listOf(azahar, dolphin))
        val device = sampleDeviceProfile()

        assertTrue(registry.canConfigurePackage("org.azahar_emu.azahar", device))
        assertTrue(registry.canConfigurePackage("org.dolphinemu.dolphinemu", device))
        assertFalse(registry.canConfigurePackage("com.unknown.app", device))
        assertFalse(registry.canConfigurePackage("   ", device))

        val context = sampleContext("org.azahar_emu.azahar", tempFolder.newFolder("cache"))
        assertEquals(listOf(azahar), registry.findMatchingConfigurators(context))
        assertEquals(azahar, registry.findConfigurator(context))
    }

    @Test
    fun runPostInstallExecutesMatchingConfiguratorAndReturnsNullWhenUnmatched() {
        val azahar = FakeConfigurator(
            id = "azahar",
            packages = setOf("org.azahar_emu.azahar"),
        )
        val registry = AutoConfigRegistry(listOf(azahar))
        val cache = tempFolder.newFolder("run_cache")

        val applied = registry.runPostInstall(sampleContext("org.azahar_emu.azahar", cache))
        assertNotNull(applied)
        assertEquals("azahar", applied!!.configuratorId)
        assertTrue(applied.applied)
        assertEquals(1, azahar.applyCount)

        val unmatched = registry.runPostInstall(sampleContext("org.other.app", cache))
        assertNull(unmatched)
        assertEquals(1, azahar.applyCount)
    }

    @Test
    fun runPostInstallIsolatesExceptionsAndNeverThrows() {
        val crashing = FakeConfigurator(
            id = "crashing",
            packages = setOf("org.crashing.emu"),
            throwOnApply = IllegalStateException("disk exploded"),
        )
        val brokenProbe = FakeConfigurator(
            id = "broken-probe",
            packages = setOf("org.healthy.emu"),
            throwOnProbe = RuntimeException("probe blew up"),
        )
        val healthy = FakeConfigurator(
            id = "healthy",
            packages = setOf("org.healthy.emu"),
        )
        val registry = AutoConfigRegistry(listOf(crashing, brokenProbe, healthy))
        val cache = tempFolder.newFolder("fault_cache")

        val crashResult = registry.runPostInstall(sampleContext("org.crashing.emu", cache))
        assertNotNull(crashResult)
        assertEquals("crashing", crashResult!!.configuratorId)
        assertFalse(crashResult.applied)
        assertTrue(crashResult.summary.contains("disk exploded"))
        assertEquals(listOf("disk exploded"), crashResult.warnings)

        // Broken probe does not prevent subsequent healthy configurator from matching.
        assertTrue(registry.canConfigurePackage("org.healthy.emu", sampleDeviceProfile()))
        val healthyResult = registry.runPostInstall(sampleContext("org.healthy.emu", cache))
        assertNotNull(healthyResult)
        assertTrue(healthyResult!!.applied)
        assertEquals("healthy", healthyResult.configuratorId)
    }

    @Test
    fun defaultRegistryHasDisjointPackageClaims() {
        val expectedClaims = mapOf(
            // Wave 1: Nintendo
            "org.azahar_emu.azahar" to "azahar",
            "io.github.rfandango.azahar" to "azahar",
            "org.dolphinemu.dolphinemu" to "dolphin",
            "me.magnum.melonds" to "melonds",
            "me.magnum.melondualds" to "melonds",
            "dev.eden.eden_emulator" to "eden",
            "dev.igawa6.edenduo" to "eden",
            "dev.eden.eden_emulator.dualscreen.debug" to "eden",
            "info.cemu.cemu" to "cemu",
            "info.cemu.cemu.watermelonu" to "cemu",
            "info.cemu.cemuplus" to "cemu",
            // Wave 1: RetroArch
            "com.retroarch.aarch64" to "retroarch",
            // Wave 1: Sony / Sega
            "org.ppsspp.ppsspp" to "ppsspp",
            "org.ppsspp.ppssppduo" to "ppsspp",
            "com.armsx2" to "armsx2",
            "com.flycast.emulator.dualscreen" to "flycast",
            // Wave 2
            "org.citra.emu" to "citra-mmj",
            "org.vita3kplus.emulator" to "vita3k",
            "io.github.kyannon.gbads" to "gba-ds",
            "com.khumam.gbaduo" to "gba-duo",
            "io.wip.pico8" to "pico8",
            "com.armsx3" to "armsx3",
            "com.rfandango.haku_x" to "haku-x",
            "xendroid.compose" to "xendroid",
            "com.pokedaisy.app" to "pokedaisy",
        )
        val registeredIds = AutoConfigRegistry.default.configurators.map { it.id }
        assertEquals("Expected 18 registered configurators", 18, registeredIds.size)
        assertEquals("All configurator IDs must be unique", registeredIds.size, registeredIds.toSet().size)
        assertEquals(
            "Every registered configurator must be covered by expectedClaims",
            registeredIds.toSet(),
            expectedClaims.values.toSet(),
        )

        val cache = tempFolder.newFolder("default_registry_cache")
        val device = sampleDeviceProfile()
        for ((pkg, expectedId) in expectedClaims) {
            val matches = AutoConfigRegistry.default.findMatchingConfigurators(sampleContext(pkg, cache))
            assertEquals(
                "Exactly one configurator must claim $pkg (found ${matches.map { it.id }})",
                listOf(expectedId),
                matches.map { it.id },
            )
            assertTrue(
                "canConfigurePackage must be true for $pkg",
                AutoConfigRegistry.default.canConfigurePackage(pkg, device),
            )
        }
        val wiidsMatches =
            AutoConfigRegistry.default.findMatchingConfigurators(sampleContext("io.github.maddex712.wiids", cache))
        assertTrue(
            "WiiDS (io.github.maddex712.wiids) must not be claimed by Dolphin (found ${wiidsMatches.map { it.id }})",
            wiidsMatches.isEmpty(),
        )
    }
}

private class FakeConfigurator(
    override val id: String,
    private val packages: Set<String>,
    private val throwOnProbe: Throwable? = null,
    private val throwOnApply: Throwable? = null,
) : EmulatorConfigurator {
    var applyCount: Int = 0

    override fun postConfigCanApply(context: PostConfigContext): Boolean {
        if (throwOnProbe != null) {
            throw throwOnProbe
        }
        return context.packageName in packages
    }

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        applyCount++
        if (throwOnApply != null) {
            throw throwOnApply
        }
        return PostConfigResult(
            configuratorId = id,
            applied = true,
            summary = "Configured ${context.packageName}",
        )
    }
}

private fun sampleDeviceProfile(): DeviceProfile =
    DeviceProfile(
        capabilities = emptySet(),
        controllerLayout = ControllerLayoutSnapshot(
            glyphMode = GLYPH_MODE_DIRECT,
            source = SOURCE_DEFAULT,
            builtInDisconnected = false,
            hasAttachedController = true,
            requiresController = false,
        ),
        activeGamepad = null,
        displays = listOf(DisplayProfile(0, 1920, 1080, 420, true)),
        socModel = null,
        gpuVendor = null,
        gpuRenderer = null,
        manufacturer = "Generic",
        model = "Handheld",
        board = "generic",
    )

private fun sampleContext(packageName: String, cacheDir: File): PostConfigContext =
    PostConfigContext(
        packageName = packageName,
        versionCode = 100L,
        versionName = "1.0.0",
        targetUid = 10123,
        device = sampleDeviceProfile(),
        storage = RomStorageContext(
            romsRootPath = "/storage/emulated/0/ROMs",
            romsVolumeId = PRIMARY_VOLUME_ID,
        ),
        root = StubRootFs,
        saf = StubSafGranter,
        http = StubHttpClient,
        cacheDir = cacheDir,
    )

private object StubRootFs : RootFs {
    override fun forceStop(packageName: String): Boolean = true

    override fun commitFiles(
        packageName: String,
        targetUid: Int,
        stagedFiles: List<StagedFile>,
    ): Boolean = true

    override fun installFileIntoPackage(
        packageName: String,
        targetUid: Int,
        sourcePath: String,
        destPath: String,
        fileMode: String,
        dirMode: String?,
    ): Boolean = true

    override fun grantPermission(packageName: String, permission: String): Boolean = true

    override fun allowAppOp(packageName: String, op: String): Boolean = true

    override fun anyPathHasFiles(paths: List<String>, ignoreNames: Set<String>): Boolean = false

    override fun readFileIfExists(path: String): String? = null
}

private object StubSafGranter : SafGranter {
    override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean = true
}

private object StubHttpClient : AutoConfigHttpClient {
    override fun downloadToFile(url: String, destFile: File, timeoutMs: Int): Boolean = true
}
