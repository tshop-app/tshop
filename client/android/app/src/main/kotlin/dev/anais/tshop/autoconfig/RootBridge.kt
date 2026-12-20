package dev.anais.tshop.autoconfig

import android.content.Context
import android.util.Log
import dev.anais.tshop.PServiceBridge
import dev.anais.tshop.buildInstallScript
import java.io.File
import java.util.concurrent.TimeUnit

private const val TAG = "RootBridge"
private const val SU_BINARY = "su"
private const val SU_PROBE_TIMEOUT_SECONDS = 20L
private const val SU_SCRIPT_TIMEOUT_SECONDS = 60L
private const val SU_INSTALL_TIMEOUT_SECONDS = 120L
private const val SU_SCRIPT_PREFIX = "tshop_su_"
private const val SU_SCRIPT_SUFFIX = ".sh"
private const val OK_MARKER = "OK"
private const val ERR_PREFIX = "ERR:"

/**
 * Available root execution backends checked in priority order.
 */
enum class RootBackend(val wireName: String) {
    PSERVICE("pservice"),
    SU("su"),
    NONE("none"),
}

/**
 * Structured outcome of a root command execution.
 */
data class RootExecResult(
    val succeeded: Boolean,
    val output: String,
    val exitCode: Int = if (succeeded) 0 else 1,
)

/**
 * Low-level process executor seam used by [SuBridge] for JVM unit testing.
 */
fun interface SuProcessRunner {
    fun run(command: List<String>, timeoutSeconds: Long): RootExecResult
}

/**
 * Concrete root backend driver (e.g. `PServiceBridge` or `su`).
 */
interface RootBackendDriver {
    val backend: RootBackend

    fun isAvailable(): Boolean

    fun runScript(cacheDir: File, scriptContent: String): Result<String>

    fun installApk(cacheDir: File, apkFile: File): Result<Unit>
}

/**
 * Unified root execution bridge selecting `PServiceBridge` first, then `su`,
 * and falling back to [RootBackend.NONE] when neither can execute as `uid=0`.
 */
interface RootBridge {
    fun detectBackend(): RootBackend

    fun hasRootPowers(): Boolean

    fun isPServiceAvailable(): Boolean

    fun runScript(context: Context, scriptContent: String): Result<String>

    fun runScript(cacheDir: File, scriptContent: String): Result<String>

    fun installApk(context: Context, apkFile: File): Result<Unit>

    fun installApk(cacheDir: File, apkFile: File): Result<Unit>

    companion object {
        val default: RootBridge = UnifiedRootBridge()
    }
}

/**
 * Default [RootBridge] implementation checking [pservice] first, then [su].
 */
class UnifiedRootBridge(
    private val pservice: RootBackendDriver = PServiceRootBackend(),
    private val su: RootBackendDriver = SuBridge(),
) : RootBridge {
    override fun detectBackend(): RootBackend {
        return when {
            pservice.isAvailable() -> RootBackend.PSERVICE
            su.isAvailable() -> RootBackend.SU
            else -> RootBackend.NONE
        }
    }

    override fun hasRootPowers(): Boolean = detectBackend() != RootBackend.NONE

    override fun isPServiceAvailable(): Boolean = pservice.isAvailable()

    override fun runScript(context: Context, scriptContent: String): Result<String> =
        runScript(context.cacheDir, scriptContent)

    override fun runScript(cacheDir: File, scriptContent: String): Result<String> {
        return when (detectBackend()) {
            RootBackend.PSERVICE -> pservice.runScript(cacheDir, scriptContent)
            RootBackend.SU -> su.runScript(cacheDir, scriptContent)
            RootBackend.NONE -> Result.failure(
                IllegalStateException("No root backend available"),
            )
        }
    }

    override fun installApk(context: Context, apkFile: File): Result<Unit> =
        installApk(context.cacheDir, apkFile)

    override fun installApk(cacheDir: File, apkFile: File): Result<Unit> {
        return when (detectBackend()) {
            RootBackend.PSERVICE -> pservice.installApk(cacheDir, apkFile)
            RootBackend.SU -> su.installApk(cacheDir, apkFile)
            RootBackend.NONE -> Result.failure(
                IllegalStateException("No root backend available"),
            )
        }
    }
}

/**
 * [RootBackendDriver] wrapping AYN stock [PServiceBridge].
 */
class PServiceRootBackend : RootBackendDriver {
    override val backend: RootBackend = RootBackend.PSERVICE

    override fun isAvailable(): Boolean = PServiceBridge.isAvailable()

    override fun runScript(cacheDir: File, scriptContent: String): Result<String> =
        PServiceBridge.runScript(cacheDir, scriptContent)

    override fun installApk(cacheDir: File, apkFile: File): Result<Unit> =
        PServiceBridge.installApk(cacheDir, apkFile)

    fun exec(cacheDir: File, command: String): RootExecResult {
        val script = "#!/system/bin/sh\n$command\n"
        val result = runScript(cacheDir, script)
        return result.fold(
            onSuccess = { output -> RootExecResult(succeeded = true, output = output, exitCode = 0) },
            onFailure = { err ->
                RootExecResult(
                    succeeded = false,
                    output = err.message.orEmpty(),
                    exitCode = 1,
                )
            },
        )
    }
}

/**
 * [RootBackendDriver] backed by standard `su` (Magisk, KernelSU, APatch).
 *
 * Probes root identity and mount-master support using a 20-second timeout so interactive superuser
 * grant dialogs can be accepted. Caches only positive probes so denied or
 * transient failures can be retried on a later probe.
 */
class SuBridge(
    private val processRunner: SuProcessRunner = DefaultSuProcessRunner,
    private val probeTimeoutSeconds: Long = SU_PROBE_TIMEOUT_SECONDS,
    private val scriptTimeoutSeconds: Long = SU_SCRIPT_TIMEOUT_SECONDS,
    private val installTimeoutSeconds: Long = SU_INSTALL_TIMEOUT_SECONDS,
) : RootBackendDriver {
    private val execLock = Any()
    private val probeLock = Any()

    @Volatile
    private var scriptCommand = listOf(SU_BINARY, "-c")

    @Volatile
    private var cachedAvailable: Boolean = false

    override val backend: RootBackend = RootBackend.SU

    override fun isAvailable(): Boolean {
        if (cachedAvailable) {
            return true
        }
        synchronized(probeLock) {
            if (cachedAvailable) {
                return true
            }
            val probe = processRunner.run(
                command = listOf(SU_BINARY, "-c", "id && (su --help 2>&1 || :)"),
                timeoutSeconds = probeTimeoutSeconds,
            )
            if (probe.succeeded && probe.output.contains("uid=0")) {
                // Magisk otherwise inherits Android's per-app mount namespace. Writes
                // to another package's /data/data can succeed in a private tmpfs.
                if (probe.output.contains("--mount-master")) {
                    scriptCommand = listOf(SU_BINARY, "--mount-master", "-c")
                }
                cachedAvailable = true
                return true
            }
            return false
        }
    }

    override fun runScript(cacheDir: File, scriptContent: String): Result<String> =
        runScriptWithTimeout(cacheDir, scriptContent, scriptTimeoutSeconds)

    override fun installApk(cacheDir: File, apkFile: File): Result<Unit> {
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
        if (rawPath.indexOf('\u0000') >= 0 || rawPath.indexOf('\n') >= 0 || rawPath.indexOf('\r') >= 0) {
            return Result.failure(IllegalArgumentException("Invalid APK path"))
        }

        val script = buildInstallScript(rawPath, apkSize)
        val scriptResult = runScriptWithTimeout(cacheDir, script, installTimeoutSeconds)
        val reply = scriptResult.getOrElse { return Result.failure(it) }
        return parseInstallReply(reply, "su")
    }

    private fun runScriptWithTimeout(
        cacheDir: File,
        scriptContent: String,
        timeoutSeconds: Long,
    ): Result<String> {
        return synchronized(execLock) {
            var tempScript: File? = null
            try {
                val scriptFile = File.createTempFile(
                    SU_SCRIPT_PREFIX,
                    SU_SCRIPT_SUFFIX,
                    cacheDir,
                )
                tempScript = scriptFile
                val scriptPath = scriptFile.absolutePath
                if (isUnsafeScriptPath(scriptPath)) {
                    return@synchronized Result.failure(
                        IllegalStateException("Unsafe cacheDir path for su script"),
                    )
                }
                scriptFile.writeText(scriptContent, Charsets.UTF_8)
                val execResult = processRunner.run(
                    command = scriptCommand + "sh $scriptPath",
                    timeoutSeconds = timeoutSeconds,
                )
                if (!execResult.succeeded) {
                    val detail = execResult.output.trim()
                        .ifEmpty { "su exited with code ${execResult.exitCode}" }
                    return@synchronized Result.failure(IllegalStateException(detail))
                }
                Result.success(execResult.output)
            } catch (t: Throwable) {
                safeLogWarn("SuBridge runScript failed", t)
                Result.failure(t)
            } finally {
                runCatching { tempScript?.delete() }
            }
        }
    }
}

private object DefaultSuProcessRunner : SuProcessRunner {
    override fun run(command: List<String>, timeoutSeconds: Long): RootExecResult {
        var process: Process? = null
        return try {
            val started = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            process = started
            val outputBuffer = StringBuilder()
            val readerThread = Thread {
                runCatching {
                    started.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        val chars = CharArray(4096)
                        while (true) {
                            val read = reader.read(chars)
                            if (read < 0) break
                            outputBuffer.append(chars, 0, read)
                        }
                    }
                }
            }
            readerThread.isDaemon = true
            readerThread.start()

            val finished = started.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                started.destroyForcibly()
                readerThread.join(1_000L)
                return RootExecResult(
                    succeeded = false,
                    output = "su command timed out after ${timeoutSeconds}s",
                    exitCode = -1,
                )
            }
            readerThread.join(2_000L)
            val exitCode = started.exitValue()
            RootExecResult(
                succeeded = exitCode == 0,
                output = outputBuffer.toString(),
                exitCode = exitCode,
            )
        } catch (t: Throwable) {
            RootExecResult(
                succeeded = false,
                output = t.message.orEmpty(),
                exitCode = -1,
            )
        } finally {
            runCatching { process?.destroy() }
        }
    }
}

private fun isUnsafeScriptPath(path: String): Boolean =
    path.isEmpty() || path.any { it.isWhitespace() || it == '\u0000' || it == '\'' || it == '"' }

internal fun parseInstallReply(reply: String, backendLabel: String): Result<Unit> {
    val firstLine = reply.lineSequence().firstOrNull()?.trim().orEmpty()
    return when {
        firstLine == OK_MARKER -> Result.success(Unit)
        firstLine.startsWith(ERR_PREFIX) -> {
            val detail = firstLine.removePrefix(ERR_PREFIX).trim()
                .ifEmpty { "pm install failed" }
            Result.failure(IllegalStateException(detail))
        }
        else -> Result.failure(
            IllegalStateException(
                "Unexpected $backendLabel reply: ${firstLine.ifEmpty { "<empty>" }}",
            ),
        )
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
