package dev.anais.tshop.autoconfig

import dev.anais.tshop.ControllerLayoutSnapshot
import dev.anais.tshop.GLYPH_MODE_DIRECT
import dev.anais.tshop.SOURCE_DEFAULT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val RETROARCH_PKG = "com.retroarch.aarch64"

private data class RecordedCommitFile(
    val destPath: String,
    val fileMode: String,
    val bytes: ByteArray,
)

class RetroArchCoreFetcherTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun starterCoreListContainsAllTwentyOneExpectedCores() {
        assertEquals(21, STARTER_CORE_FILES.size)
        assertTrue(STARTER_CORE_FILES.contains("nestopia_libretro_android.so"))
        assertTrue(STARTER_CORE_FILES.contains("snes9x_libretro_android.so"))
        assertTrue(STARTER_CORE_FILES.contains("mednafen_pce_libretro_android.so"))
        assertTrue(STARTER_CORE_FILES.contains("mednafen_pce_fast_libretro_android.so"))
        assertTrue(STARTER_CORE_FILES.contains("mupen64plus_next_gles3_libretro_android.so"))
        assertTrue(STARTER_CORE_FILES.contains("melondsds_libretro_android.so"))
        assertTrue(STARTER_CORE_FILES.contains("scummvm_libretro_android.so"))
        assertTrue(STARTER_CORE_FILES.contains("stella_libretro_android.so"))
        assertTrue(STARTER_CORE_FILES.contains("opera_libretro_android.so"))
    }

    @Test
    fun starterCoreSetupInstallsAtari2600And3doCores() {
        val cacheDir = tempFolder.newFolder("starter_setup_cache")
        val archives = buildMap {
            for (coreFile in STARTER_CORE_FILES) {
                put(
                    "$LIBRETRO_CORES_BASE_URL$coreFile.zip",
                    buildZipBytes(coreFile to "ELF-$coreFile".toByteArray()),
                )
            }
            put(
                LIBRETRO_INFO_ZIP_URL,
                buildZipBytes(
                    "stella_libretro.info" to "display_name = \"Atari - 2600 (Stella)\"\n".toByteArray(),
                    "opera_libretro.info" to "display_name = \"The 3DO Company - 3DO (Opera)\"\n".toByteArray(),
                ),
            )
        }
        val http = FakeZipHttpClient(archives)
        val rootFs = RecordingFetcherRootFs()
        val context = createTestContext(cacheDir, rootFs, http)

        val result = RetroArchCoreFetcher().fetchAndInstallSync(context)

        assertTrue(result.failedCores.isEmpty())
        assertEquals(STARTER_CORE_FILES, result.installedCores)
        assertTrue("stella_libretro_android.so" in result.installedCores)
        assertTrue("opera_libretro_android.so" in result.installedCores)

        val committedByPath = rootFs.committedFiles.associateBy { it.destPath }
        assertEquals(
            "0755",
            committedByPath["/data/data/$RETROARCH_PKG/cores/stella_libretro_android.so"]?.fileMode,
        )
        assertEquals(
            "0755",
            committedByPath["/data/data/$RETROARCH_PKG/cores/opera_libretro_android.so"]?.fileMode,
        )
        assertEquals(
            "0644",
            committedByPath["/data/data/$RETROARCH_PKG/info/stella_libretro.info"]?.fileMode,
        )
        assertEquals(
            "0644",
            committedByPath["/data/data/$RETROARCH_PKG/info/opera_libretro.info"]?.fileMode,
        )
    }

    @Test
    fun fetchesAndCommitsCoresWith0755AndInfoWith0644AndCleansTempDir() {
        val cacheDir = tempFolder.newFolder("cache")
        val snesBytes = "ELF-SNES9X".toByteArray()
        val mgbaBytes = "ELF-MGBA".toByteArray()
        val snesInfo = "display_name = \"Nintendo - SNES / SFC (Snes9x)\"\n".toByteArray()
        val mgbaInfo = "display_name = \"Nintendo - Game Boy Advance (mGBA)\"\n".toByteArray()

        val http = FakeZipHttpClient(
            mapOf(
                "${LIBRETRO_CORES_BASE_URL}snes9x_libretro_android.so.zip" to
                    buildZipBytes("snes9x_libretro_android.so" to snesBytes),
                "${LIBRETRO_CORES_BASE_URL}mgba_libretro_android.so.zip" to
                    buildZipBytes("mgba_libretro_android.so" to mgbaBytes),
                LIBRETRO_INFO_ZIP_URL to buildZipBytes(
                    "snes9x_libretro.info" to snesInfo,
                    "info/mgba_libretro.info" to mgbaInfo,
                    "README.txt" to "ignore me".toByteArray(),
                ),
            ),
        )
        val rootFs = RecordingFetcherRootFs()
        val context = createTestContext(cacheDir, rootFs, http)
        val fetcher = RetroArchCoreFetcher(
            cores = listOf("snes9x_libretro_android.so", "mgba_libretro_android.so"),
        )

        val result = fetcher.fetchAndInstallSync(context)

        assertEquals(
            listOf("snes9x_libretro_android.so", "mgba_libretro_android.so"),
            result.installedCores,
        )
        assertTrue(result.failedCores.isEmpty())
        assertEquals(2, result.infoFilesInstalled)

        val committedByPath = rootFs.committedFiles.associateBy { it.destPath }
        val snesCommit = committedByPath["/data/data/$RETROARCH_PKG/cores/snes9x_libretro_android.so"]
        val mgbaCommit = committedByPath["/data/data/$RETROARCH_PKG/cores/mgba_libretro_android.so"]
        val snesInfoCommit = committedByPath["/data/data/$RETROARCH_PKG/info/snes9x_libretro.info"]
        val mgbaInfoCommit = committedByPath["/data/data/$RETROARCH_PKG/info/mgba_libretro.info"]

        assertEquals("0755", snesCommit?.fileMode)
        assertEquals("ELF-SNES9X", snesCommit?.bytes?.decodeToString())
        assertEquals("0755", mgbaCommit?.fileMode)
        assertEquals("ELF-MGBA", mgbaCommit?.bytes?.decodeToString())

        assertEquals("0644", snesInfoCommit?.fileMode)
        assertEquals("display_name = \"Nintendo - SNES / SFC (Snes9x)\"\n", snesInfoCommit?.bytes?.decodeToString())
        assertEquals("0644", mgbaInfoCommit?.fileMode)
        assertEquals("display_name = \"Nintendo - Game Boy Advance (mGBA)\"\n", mgbaInfoCommit?.bytes?.decodeToString())
        assertFalse(committedByPath.containsKey("/data/data/$RETROARCH_PKG/info/README.txt"))

        // Working directories and temporary zip files must be cleaned up.
        assertEquals(0, cacheDir.listFiles().orEmpty().size)
    }

    @Test
    fun partialNetworkFailureDoesNotAbortOtherCores() {
        val cacheDir = tempFolder.newFolder("partial_cache")
        val http = FakeZipHttpClient(
            archives = mapOf(
                "${LIBRETRO_CORES_BASE_URL}nestopia_libretro_android.so.zip" to
                    buildZipBytes("nestopia_libretro_android.so" to "NES".toByteArray()),
                "${LIBRETRO_CORES_BASE_URL}gambatte_libretro_android.so.zip" to
                    buildZipBytes("gambatte_libretro_android.so" to "GB".toByteArray()),
            ),
            throwingUrls = setOf("${LIBRETRO_CORES_BASE_URL}snes9x_libretro_android.so.zip"),
        )
        val rootFs = RecordingFetcherRootFs()
        val context = createTestContext(cacheDir, rootFs, http)
        val fetcher = RetroArchCoreFetcher(
            cores = listOf(
                "nestopia_libretro_android.so",
                "snes9x_libretro_android.so",
                "fbneo_libretro_android.so",
                "gambatte_libretro_android.so",
            ),
        )

        val result = fetcher.fetchAndInstallSync(context)

        assertEquals(
            listOf("nestopia_libretro_android.so", "gambatte_libretro_android.so"),
            result.installedCores,
        )
        assertEquals(
            listOf("snes9x_libretro_android.so", "fbneo_libretro_android.so"),
            result.failedCores,
        )
        assertEquals(0, result.infoFilesInstalled)
        assertEquals(0, cacheDir.listFiles().orEmpty().size)
    }

    @Test
    fun rejectsZipSlipEntriesSafelyWithoutWritingOutsideTempDir() {
        val cacheDir = tempFolder.newFolder("zipslip_cache")
        val evilOutside = File(cacheDir.parentFile, "evil.so")
        evilOutside.delete()

        val http = FakeZipHttpClient(
            mapOf(
                "${LIBRETRO_CORES_BASE_URL}snes9x_libretro_android.so.zip" to buildZipBytes(
                    "../../evil.so" to "MALICIOUS".toByteArray(),
                    "snes9x_libretro_android.so" to "GOOD-CORE".toByteArray(),
                ),
                "${LIBRETRO_CORES_BASE_URL}mgba_libretro_android.so.zip" to buildZipBytes(
                    "../../../only_evil.so" to "MALICIOUS2".toByteArray(),
                    "/abs/evil.so" to "MALICIOUS3".toByteArray(),
                ),
                LIBRETRO_INFO_ZIP_URL to buildZipBytes(
                    "../../evil.info" to "BAD-INFO".toByteArray(),
                    "snes9x_libretro.info" to "GOOD-INFO".toByteArray(),
                ),
            ),
        )
        val rootFs = RecordingFetcherRootFs()
        val context = createTestContext(cacheDir, rootFs, http)
        val fetcher = RetroArchCoreFetcher(
            cores = listOf("snes9x_libretro_android.so", "mgba_libretro_android.so"),
        )

        val result = fetcher.fetchAndInstallSync(context)

        assertEquals(listOf("snes9x_libretro_android.so"), result.installedCores)
        assertEquals(listOf("mgba_libretro_android.so"), result.failedCores)
        assertEquals(1, result.infoFilesInstalled)
        assertFalse(evilOutside.exists())

        val paths = rootFs.committedFiles.map { it.destPath }.toSet()
        assertTrue("/data/data/$RETROARCH_PKG/cores/snes9x_libretro_android.so" in paths)
        assertTrue("/data/data/$RETROARCH_PKG/info/snes9x_libretro.info" in paths)
        assertFalse(paths.any { it.contains("evil") })
        assertEquals(0, cacheDir.listFiles().orEmpty().size)
    }

    @Test
    fun launchAsyncExecutesOnBackgroundExecutor() {
        val cacheDir = tempFolder.newFolder("async_cache")
        val http = FakeZipHttpClient(
            mapOf(
                "${LIBRETRO_CORES_BASE_URL}snes9x_libretro_android.so.zip" to
                    buildZipBytes("snes9x_libretro_android.so" to "ASYNC".toByteArray()),
            ),
        )
        val rootFs = RecordingFetcherRootFs()
        val context = createTestContext(cacheDir, rootFs, http)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val fetcher = RetroArchCoreFetcher(
                executor = executor,
                cores = listOf("snes9x_libretro_android.so"),
            )
            val future = fetcher.launchAsync(context)
            val result = future.get(5, TimeUnit.SECONDS)
            assertEquals(listOf("snes9x_libretro_android.so"), result.installedCores)
            assertTrue(result.failedCores.isEmpty())
        } finally {
            executor.shutdownNow()
        }
    }
}

private class FakeZipHttpClient(
    private val archives: Map<String, ByteArray>,
    private val throwingUrls: Set<String> = emptySet(),
) : AutoConfigHttpClient {
    override fun downloadToFile(url: String, destFile: File, timeoutMs: Int): Boolean {
        if (url in throwingUrls) {
            throw RuntimeException("Simulated network error for $url")
        }
        val payload = archives[url] ?: return false
        destFile.parentFile?.mkdirs()
        destFile.writeBytes(payload)
        return true
    }
}

private class RecordingFetcherRootFs : RootFs {
    val committedFiles = mutableListOf<RecordedCommitFile>()

    override fun forceStop(packageName: String): Boolean = true

    @Synchronized
    override fun commitFiles(
        packageName: String,
        targetUid: Int,
        stagedFiles: List<StagedFile>,
    ): Boolean {
        for (staged in stagedFiles) {
            committedFiles.add(
                RecordedCommitFile(
                    destPath = staged.destPath,
                    fileMode = staged.fileMode,
                    bytes = staged.localFile.readBytes(),
                ),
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

    override fun grantPermission(packageName: String, permission: String): Boolean = true

    override fun allowAppOp(packageName: String, op: String): Boolean = true

    override fun anyPathHasFiles(paths: List<String>, ignoreNames: Set<String>): Boolean = false

    override fun readFileIfExists(path: String): String? = null
}

private fun buildZipBytes(vararg entries: Pair<String, ByteArray>): ByteArray {
    val baos = ByteArrayOutputStream()
    ZipOutputStream(baos).use { zos ->
        for ((name, data) in entries) {
            zos.putNextEntry(ZipEntry(name))
            zos.write(data)
            zos.closeEntry()
        }
    }
    return baos.toByteArray()
}

private fun createTestContext(
    cacheDir: File,
    rootFs: RootFs,
    httpClient: AutoConfigHttpClient,
): PostConfigContext = PostConfigContext(
    packageName = RETROARCH_PKG,
    versionCode = 1L,
    versionName = "1.19.1",
    targetUid = 10150,
    device = DeviceProfile(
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
    ),
    storage = RomStorageContext(
        romsRootPath = "/storage/emulated/0/ROMs",
        romsVolumeId = PRIMARY_VOLUME_ID,
    ),
    root = rootFs,
    saf = object : SafGranter {
        override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean = true
    },
    http = httpClient,
    cacheDir = cacheDir,
)
