package dev.anais.tshop

import android.os.SystemClock
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "SuBridge"
private const val FAIL_BACKOFF_MS = 30_000L
private const val PROBE_TIMEOUT_MS = 15_000L
private const val INSTALL_TIMEOUT_MS = 180_000L
private const val MAX_OUTPUT_BYTES = 64 * 1024
private const val STREAM_JOIN_TIMEOUT_MS = 2_000L
private const val TIMEOUT_JOIN_MS = 1_000L

private val DEFAULT_SU_DIRS = listOf(
    "/sbin",
    "/debug_ramdisk",
    "/system/bin",
    "/system/xbin",
    "/vendor/bin",
    "/su/bin",
    "/data/local/xbin",
    "/data/local/bin",
    "/product/bin",
    "/system_ext/bin",
)

internal data class SuCommandResult(
    val exitCode: Int,
    val output: String,
    val timedOut: Boolean = false,
)

internal fun interface SuCommandRunner {
    fun run(suBinary: File, command: String, timeoutMs: Long): SuCommandResult
}

internal fun interface SuBinaryFinder {
    fun find(): File?
}

/**
 * Bridge for silent root APK installation via standard Android `su` binaries
 * (MagiskSU, KernelSU, APatch, SuperSU, LineageOS `su`).
 *
 * Unlike [PServiceBridge], `su` may trigger an interactive Superuser prompt on
 * first use, so callers should probe availability only when the user initiates
 * an install rather than on app startup.
 */
object SuBridge {
    private val delegate = SuRootInstaller(
        suBinaryFinder = SuBinaryFinder { findSuBinary() },
        runner = SuCommandRunner(::runProcessCommand),
        clockMs = SystemClock::elapsedRealtime,
        logWarning = { message, error ->
            if (error != null) {
                Log.w(TAG, message, error)
            } else {
                Log.w(TAG, message)
            }
        },
    )

    /** Returns `true` if an executable `su` binary exists on the device without spawning a process. */
    fun hasSuBinary(): Boolean = delegate.hasSuBinary()

    /**
     * Probes whether `su` is present and grants `uid=0` to this app.
     *
     * Positive results are cached until an install fails with a non-definitive
     * transport/permission error; negative results back off for [FAIL_BACKOFF_MS]
     * so denied or unconfigured `su` daemons do not spam prompts.
     */
    fun isAvailable(): Boolean = delegate.isAvailable()

    /**
     * Installs [apkFile] silently via `su -c "cat '<path>' | pm install -r -d -S <size>"`.
     *
     * Definitive Android `pm install` rejections (`INSTALL_FAILED_*` /
     * `INSTALL_PARSE_FAILED_*`) are surfaced in the failure message while keeping
     * root availability cached; permission/transport errors invalidate the cache
     * so callers can fall back to [PackageInstallerBridge].
     */
    fun installApk(apkFile: File): Result<Unit> = delegate.installApk(apkFile)
}

internal class SuRootInstaller(
    private val suBinaryFinder: SuBinaryFinder,
    private val runner: SuCommandRunner,
    private val clockMs: () -> Long,
    private val failBackoffMs: Long = FAIL_BACKOFF_MS,
    private val probeTimeoutMs: Long = PROBE_TIMEOUT_MS,
    private val installTimeoutMs: Long = INSTALL_TIMEOUT_MS,
    private val logWarning: (String, Throwable?) -> Unit = { _, _ -> },
) {
    private val execLock = Any()
    private val probeLock = Any()

    @Volatile
    private var cachedSuBinary: File? = null

    @Volatile
    private var lastFailElapsedMs: Long? = null

    fun hasSuBinary(): Boolean = cachedSuBinary != null || suBinaryFinder.find() != null

    fun isAvailable(): Boolean {
        if (cachedSuBinary != null) {
            return true
        }
        synchronized(probeLock) {
            if (cachedSuBinary != null) {
                return true
            }
            val now = clockMs()
            val lastFail = lastFailElapsedMs
            if (lastFail != null && now - lastFail < failBackoffMs) {
                return false
            }
            val suBinary = suBinaryFinder.find()
            if (suBinary == null) {
                lastFailElapsedMs = now
                return false
            }
            val probe = runCatching {
                synchronized(execLock) {
                    runner.run(suBinary, "id", probeTimeoutMs)
                }
            }.getOrElse { error ->
                logWarning("su availability probe failed", error)
                lastFailElapsedMs = clockMs()
                return false
            }
            if (!probe.timedOut && probe.exitCode == 0 && isRootIdOutput(probe.output)) {
                cachedSuBinary = suBinary
                lastFailElapsedMs = null
                return true
            }
            lastFailElapsedMs = clockMs()
            return false
        }
    }

    fun installApk(apkFile: File): Result<Unit> {
        if (!apkFile.exists() || !apkFile.isFile) {
            return Result.failure(
                IllegalArgumentException("APK file does not exist: ${apkFile.absolutePath}"),
            )
        }
        val apkSize = apkFile.length()
        if (apkSize <= 0L) {
            return Result.failure(
                IllegalArgumentException("APK file is empty: ${apkFile.absolutePath}"),
            )
        }
        val rawPath = apkFile.absolutePath
        if (rawPath.indexOf('\u0000') >= 0) {
            return Result.failure(IllegalArgumentException("Invalid APK path"))
        }

        val suBinary = cachedSuBinary ?: suBinaryFinder.find()
            ?: run {
                invalidateCache()
                return Result.failure(IllegalStateException("su binary not found"))
            }

        val command = buildSuInstallCommand(rawPath, apkSize)
        val result = try {
            synchronized(execLock) {
                runner.run(suBinary, command, installTimeoutMs)
            }
        } catch (t: Throwable) {
            invalidateCache()
            logWarning("su pm install execution failed", t)
            return Result.failure(t)
        }

        if (result.timedOut) {
            invalidateCache()
            return Result.failure(IllegalStateException("su pm install timed out"))
        }

        if (result.exitCode == 0 && isPmInstallSuccess(result.output)) {
            return Result.success(Unit)
        }

        val detail = extractPmInstallFailureDetail(result.output, result.exitCode)
        if (!InstallFailureClassifier.isDefinitivePmInstallFailure(detail)) {
            invalidateCache()
        }
        return Result.failure(IllegalStateException(detail))
    }

    private fun invalidateCache() {
        synchronized(probeLock) {
            cachedSuBinary = null
            lastFailElapsedMs = clockMs()
        }
    }
}

internal fun findSuBinary(
    pathEnv: String? = System.getenv("PATH"),
    fallbackDirs: List<String> = DEFAULT_SU_DIRS,
): File? {
    val dirs = LinkedHashSet<String>()
    if (!pathEnv.isNullOrBlank()) {
        for (entry in pathEnv.split(File.pathSeparatorChar)) {
            val trimmed = entry.trim()
            if (trimmed.isNotEmpty()) {
                dirs.add(trimmed)
            }
        }
    }
    dirs.addAll(fallbackDirs)

    for (dir in dirs) {
        val candidate = File(dir, "su")
        if (candidate.exists() && candidate.isFile && candidate.canExecute()) {
            return candidate
        }
    }
    return null
}

internal fun buildSuInstallCommand(apkPath: String, apkSize: Long): String {
    val quotedPath = "'" + apkPath.replace("'", "'\\''") + "'"
    return "cat $quotedPath | pm install -r -d -S $apkSize"
}

private val ROOT_UID_REGEX = Regex("""(?:^|\s)uid=0(?:\(|$|\s)""")

internal fun isRootIdOutput(output: String): Boolean =
    ROOT_UID_REGEX.containsMatchIn(output)

internal fun isPmInstallSuccess(output: String): Boolean =
    output
        .replace('\r', '\n')
        .lineSequence()
        .any { line ->
            val trimmed = line.trim()
            trimmed == "Success" || trimmed.startsWith("Success ")
        }

internal fun extractPmInstallFailureDetail(output: String, exitCode: Int): String {
    val lines = output
        .replace('\r', '\n')
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toList()

    val definitiveLine = lines.firstOrNull { line ->
        InstallFailureClassifier.isDefinitivePmInstallFailure(line)
    }
    if (definitiveLine != null) {
        return definitiveLine
    }

    val failureLine = lines.firstOrNull { line ->
        line.startsWith("Failure", ignoreCase = true)
    }
    if (failureLine != null) {
        return failureLine
    }

    return lines.lastOrNull() ?: "su pm install failed (exit $exitCode)"
}

internal fun runProcessCommand(
    suBinary: File,
    command: String,
    timeoutMs: Long,
): SuCommandResult {
    val process = ProcessBuilder(suBinary.absolutePath, "-c", command)
        .redirectErrorStream(true)
        .start()

    // Never leave stdin open; su and child tools must not block awaiting input.
    runCatching { process.outputStream.close() }

    val outputBuffer = ByteArrayOutputStream()
    val readerThread = Thread(
        {
            runCatching {
                drainBounded(process.inputStream, outputBuffer, MAX_OUTPUT_BYTES)
            }
        },
        "tshop-su-reader",
    ).apply {
        isDaemon = true
        start()
    }

    val exitCode = AtomicInteger(-1)
    val finished = AtomicBoolean(false)
    val waiterThread = Thread(
        {
            try {
                exitCode.set(process.waitFor())
                finished.set(true)
            } catch (_: InterruptedException) {
                // Interrupted on timeout cleanup.
            }
        },
        "tshop-su-waiter",
    ).apply {
        isDaemon = true
        start()
    }

    try {
        waiterThread.join(timeoutMs)
        if (!finished.get()) {
            process.destroyForcibly()
            waiterThread.interrupt()
            waiterThread.join(TIMEOUT_JOIN_MS)
            readerThread.join(TIMEOUT_JOIN_MS)
            return SuCommandResult(
                exitCode = -1,
                output = outputBuffer.toString(Charsets.UTF_8.name()),
                timedOut = true,
            )
        }
        readerThread.join(STREAM_JOIN_TIMEOUT_MS)
        return SuCommandResult(
            exitCode = exitCode.get(),
            output = outputBuffer.toString(Charsets.UTF_8.name()),
            timedOut = false,
        )
    } finally {
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
        if (!finished.get()) {
            runCatching { process.destroyForcibly() }
        }
    }
}

private fun drainBounded(
    input: InputStream,
    target: ByteArrayOutputStream,
    maxBytes: Int,
) {
    val chunk = ByteArray(4096)
    var kept = 0
    while (true) {
        val read = input.read(chunk)
        if (read <= 0) {
            break
        }
        val remaining = maxBytes - kept
        if (remaining > 0) {
            val toWrite = minOf(read, remaining)
            target.write(chunk, 0, toWrite)
            kept += toWrite
        }
    }
}
