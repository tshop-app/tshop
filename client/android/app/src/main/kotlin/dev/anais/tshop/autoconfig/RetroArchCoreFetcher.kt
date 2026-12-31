package dev.anais.tshop.autoconfig

import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

private const val TAG = "RetroArchCoreFetcher"
private const val CORE_FILE_MODE = "0755"
private const val INFO_FILE_MODE = "0644"
private const val DEFAULT_DOWNLOAD_TIMEOUT_MS = 30_000
private const val DEFAULT_DOWNLOAD_CONCURRENCY = 4
private const val EXTRACT_BUFFER_SIZE = 32 * 1024

const val LIBRETRO_CORES_BASE_URL =
    "https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/"
const val LIBRETRO_INFO_ZIP_URL =
    "https://buildbot.libretro.com/assets/frontend/info.zip"

val STARTER_CORE_FILES: List<String> = listOf(
    "nestopia_libretro_android.so",
    "snes9x_libretro_android.so",
    "gambatte_libretro_android.so",
    "mgba_libretro_android.so",
    "genesis_plus_gx_libretro_android.so",
    "picodrive_libretro_android.so",
    "mednafen_pce_libretro_android.so",
    "mednafen_pce_fast_libretro_android.so",
    "fbneo_libretro_android.so",
    "mame2003_plus_libretro_android.so",
    "mednafen_vb_libretro_android.so",
    "swanstation_libretro_android.so",
    "mupen64plus_next_gles3_libretro_android.so",
    "mednafen_saturn_libretro_android.so",
    "flycast_libretro_android.so",
    "melondsds_libretro_android.so",
    "dosbox_pure_libretro_android.so",
    "puae_libretro_android.so",
    "scummvm_libretro_android.so",
    "stella_libretro_android.so",
    "opera_libretro_android.so",
)

private val defaultCoreFetchExecutor: ExecutorService =
    Executors.newSingleThreadExecutor(daemonThreadFactory("tshop-retroarch-cores"))

/** Summary of a background starter core and `.info` download pass. */
data class CoreFetchResult(
    val installedCores: List<String>,
    val failedCores: List<String>,
    val infoFilesInstalled: Int,
)

private data class CoreDownloadOutcome(
    val coreName: String,
    val extractedFiles: List<File>,
    val succeeded: Boolean,
)

/**
 * Downloads RetroArch `arm64-v8a` starter cores and libretro `.info` metadata
 * directly from the upstream libretro buildbot and commits them into
 * RetroArch's private `cores/` and `info/` directories via [RootFs].
 */
open class RetroArchCoreFetcher(
    private val executor: ExecutorService = defaultCoreFetchExecutor,
    private val cores: List<String> = STARTER_CORE_FILES,
    private val downloadConcurrency: Int = DEFAULT_DOWNLOAD_CONCURRENCY,
    private val downloadTimeoutMs: Int = DEFAULT_DOWNLOAD_TIMEOUT_MS,
) {
    /**
     * Submits [fetchAndInstallSync] to the background [executor] so RetroArch
     * installation is never blocked by network downloads.
     */
    open fun launchAsync(context: PostConfigContext): Future<CoreFetchResult> =
        executor.submit(Callable { fetchAndInstallSync(context) })

    /**
     * Downloads starter `.so.zip` archives with bounded concurrency plus
     * `info.zip`, safely extracts valid entries, and commits them via [RootFs].
     *
     * Individual download or archive errors are isolated and recorded in
     * [CoreFetchResult.failedCores]; this method never throws.
     */
    open fun fetchAndInstallSync(context: PostConfigContext): CoreFetchResult {
        val workDir = File(
            context.cacheDir,
            "retroarch_core_fetch_${System.nanoTime()}_${UUID.randomUUID()}",
        )
        val zipsDir = File(workDir, "zips")
        val coresStageDir = File(workDir, "cores")
        val infoStageDir = File(workDir, "info")

        return try {
            zipsDir.mkdirs()
            coresStageDir.mkdirs()
            infoStageDir.mkdirs()

            val coreOutcomes = downloadAndExtractCores(context, zipsDir, coresStageDir)
            val candidateInstalled = mutableListOf<String>()
            val failedCores = mutableListOf<String>()
            val stagedCores = mutableListOf<StagedFile>()

            for (outcome in coreOutcomes) {
                if (outcome.succeeded && outcome.extractedFiles.isNotEmpty()) {
                    candidateInstalled.add(outcome.coreName)
                    for (soFile in outcome.extractedFiles) {
                        stagedCores.add(
                            StagedFile(
                                localFile = soFile,
                                destPath = "/data/data/${context.packageName}/cores/${soFile.name}",
                                fileMode = CORE_FILE_MODE,
                            ),
                        )
                    }
                } else {
                    failedCores.add(outcome.coreName)
                }
            }

            val installedCores = if (stagedCores.isEmpty()) {
                emptyList()
            } else {
                val committed = runCatching {
                    context.root.commitFiles(
                        packageName = context.packageName,
                        targetUid = context.targetUid,
                        stagedFiles = stagedCores,
                    )
                }.getOrElse { err ->
                    safeLogWarn("Failed committing RetroArch cores", err)
                    false
                }
                if (committed) {
                    candidateInstalled
                } else {
                    failedCores.addAll(candidateInstalled)
                    emptyList()
                }
            }

            val infoFilesInstalled = downloadAndInstallInfoFiles(context, zipsDir, infoStageDir)

            safeLogInfo(
                "Installed ${installedCores.size}/${cores.size} RetroArch cores, " +
                    "$infoFilesInstalled info files (failed=${failedCores.size})",
            )

            CoreFetchResult(
                installedCores = installedCores,
                failedCores = failedCores,
                infoFilesInstalled = infoFilesInstalled,
            )
        } catch (t: Throwable) {
            safeLogWarn("Unexpected error fetching RetroArch cores", t)
            CoreFetchResult(
                installedCores = emptyList(),
                failedCores = cores.toList(),
                infoFilesInstalled = 0,
            )
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun downloadAndExtractCores(
        context: PostConfigContext,
        zipsDir: File,
        coresStageDir: File,
    ): List<CoreDownloadOutcome> {
        if (cores.isEmpty()) {
            return emptyList()
        }
        val poolSize = downloadConcurrency.coerceIn(1, cores.size)
        if (poolSize == 1) {
            return cores.map { core ->
                downloadAndExtractSingleCore(context, core, zipsDir, coresStageDir)
            }
        }

        val workerPool = Executors.newFixedThreadPool(
            poolSize,
            daemonThreadFactory("tshop-ra-core-dl"),
        )
        return try {
            val futures = cores.map { core ->
                core to workerPool.submit(
                    Callable {
                        downloadAndExtractSingleCore(context, core, zipsDir, coresStageDir)
                    },
                )
            }
            futures.map { (core, future) ->
                runCatching { future.get() }.getOrElse { err ->
                    safeLogWarn("Core download task failed for $core", err)
                    CoreDownloadOutcome(core, emptyList(), succeeded = false)
                }
            }
        } finally {
            workerPool.shutdownNow()
        }
    }

    private fun downloadAndExtractSingleCore(
        context: PostConfigContext,
        coreFileName: String,
        zipsDir: File,
        coresStageDir: File,
    ): CoreDownloadOutcome {
        val zipFile = File(zipsDir, "$coreFileName.zip")
        val coreExtractDir = File(coresStageDir, coreFileName)
        val url = "$LIBRETRO_CORES_BASE_URL$coreFileName.zip"
        return try {
            coreExtractDir.mkdirs()
            val downloaded = context.http.downloadToFile(
                url = url,
                destFile = zipFile,
                timeoutMs = downloadTimeoutMs,
            )
            if (!downloaded || !zipFile.isFile) {
                return CoreDownloadOutcome(coreFileName, emptyList(), succeeded = false)
            }
            val extracted = extractFlatFilesSafely(
                zipFile = zipFile,
                destDir = coreExtractDir,
                requiredSuffix = ".so",
            )
            CoreDownloadOutcome(
                coreName = coreFileName,
                extractedFiles = extracted,
                succeeded = extracted.isNotEmpty(),
            )
        } catch (t: Throwable) {
            safeLogWarn("Failed downloading/extracting core $coreFileName", t)
            CoreDownloadOutcome(coreFileName, emptyList(), succeeded = false)
        } finally {
            runCatching { zipFile.delete() }
        }
    }

    private fun downloadAndInstallInfoFiles(
        context: PostConfigContext,
        zipsDir: File,
        infoStageDir: File,
    ): Int {
        val infoZipFile = File(zipsDir, "info.zip")
        return try {
            val downloaded = context.http.downloadToFile(
                url = LIBRETRO_INFO_ZIP_URL,
                destFile = infoZipFile,
                timeoutMs = downloadTimeoutMs,
            )
            if (!downloaded || !infoZipFile.isFile) {
                return 0
            }
            val extracted = extractFlatFilesSafely(
                zipFile = infoZipFile,
                destDir = infoStageDir,
                requiredSuffix = ".info",
            )
            if (extracted.isEmpty()) {
                return 0
            }
            val stagedInfoFiles = extracted.map { infoFile ->
                StagedFile(
                    localFile = infoFile,
                    destPath = "/data/data/${context.packageName}/info/${infoFile.name}",
                    fileMode = INFO_FILE_MODE,
                )
            }
            val committed = context.root.commitFiles(
                packageName = context.packageName,
                targetUid = context.targetUid,
                stagedFiles = stagedInfoFiles,
            )
            if (committed) stagedInfoFiles.size else 0
        } catch (t: Throwable) {
            safeLogWarn("Failed downloading/installing RetroArch info.zip", t)
            0
        } finally {
            runCatching { infoZipFile.delete() }
        }
    }
}

internal fun extractFlatFilesSafely(
    zipFile: File,
    destDir: File,
    requiredSuffix: String,
): List<File> {
    val destRootCanonical = destDir.canonicalFile
    val destRootPrefix = destRootCanonical.path.trimEnd(File.separatorChar) + File.separatorChar
    val extracted = mutableListOf<File>()
    val seenNames = HashSet<String>()
    val lowerSuffix = requiredSuffix.lowercase(Locale.ROOT)
    val buffer = ByteArray(EXTRACT_BUFFER_SIZE)

    ZipInputStream(FileInputStream(zipFile)).use { zis ->
        while (true) {
            val entry: ZipEntry = zis.nextEntry ?: break
            try {
                if (entry.isDirectory) {
                    continue
                }
                val safeBaseName = validateAndResolveFlatEntryName(
                    entryName = entry.name,
                    destRootCanonical = destRootCanonical,
                    destRootPrefix = destRootPrefix,
                    lowerSuffix = lowerSuffix,
                ) ?: continue

                if (!seenNames.add(safeBaseName)) {
                    continue
                }

                val targetFile = File(destRootCanonical, safeBaseName)
                val targetCanonical = targetFile.canonicalFile
                if (!targetCanonical.path.startsWith(destRootPrefix)) {
                    safeLogWarn("Blocked Zip Slip target outside staging dir: ${entry.name}")
                    continue
                }

                FileOutputStream(targetCanonical).use { out ->
                    while (true) {
                        val read = zis.read(buffer)
                        if (read <= 0) {
                            break
                        }
                        out.write(buffer, 0, read)
                    }
                }
                extracted.add(targetCanonical)
            } finally {
                zis.closeEntry()
            }
        }
    }
    return extracted
}

private fun validateAndResolveFlatEntryName(
    entryName: String,
    destRootCanonical: File,
    destRootPrefix: String,
    lowerSuffix: String,
): String? {
    if (entryName.isBlank() ||
        entryName.startsWith("/") ||
        entryName.startsWith("\\") ||
        entryName.indexOf('\\') >= 0 ||
        entryName.indexOf('\u0000') >= 0 ||
        entryName.indexOf('\n') >= 0 ||
        entryName.indexOf('\r') >= 0
    ) {
        safeLogWarn("Rejected unsafe zip entry path: $entryName")
        return null
    }

    val segments = entryName.split('/')
    if (segments.any { it == ".." }) {
        safeLogWarn("Rejected zip traversal entry: $entryName")
        return null
    }

    val resolvedEntry = File(destRootCanonical, entryName).canonicalFile
    if (!resolvedEntry.path.startsWith(destRootPrefix)) {
        safeLogWarn("Rejected Zip Slip entry escaping root: $entryName")
        return null
    }

    val baseName = segments.lastOrNull().orEmpty()
    if (baseName.isEmpty() || baseName == "." || baseName == "..") {
        return null
    }
    if (!baseName.lowercase(Locale.ROOT).endsWith(lowerSuffix)) {
        return null
    }
    return baseName
}

private fun daemonThreadFactory(prefix: String): ThreadFactory {
    val counter = AtomicInteger(1)
    return ThreadFactory { runnable ->
        Thread(runnable, "$prefix-${counter.getAndIncrement()}").apply {
            isDaemon = true
        }
    }
}

private fun safeLogInfo(message: String) {
    runCatching {
        Log.i(TAG, message)
    }
}

private fun safeLogWarn(message: String, throwable: Throwable? = null) {
    runCatching {
        if (throwable != null) {
            Log.w(TAG, message, throwable)
        } else {
            Log.w(TAG, message)
        }
    }
}
