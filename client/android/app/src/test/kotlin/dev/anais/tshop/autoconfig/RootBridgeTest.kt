package dev.anais.tshop.autoconfig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private const val EXPECTED_SU_PROBE_TIMEOUT_SECONDS = 20L

class RootBridgeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun unifiedBridgePrefersPServiceOverSuWhenBothAvailable() {
        val pservice = FakeBackendDriver(
            backend = RootBackend.PSERVICE,
            available = true,
            scriptReply = Result.success("OK\n"),
        )
        val su = FakeBackendDriver(
            backend = RootBackend.SU,
            available = true,
            scriptReply = Result.success("OK\n"),
        )
        val bridge = UnifiedRootBridge(pservice = pservice, su = su)

        assertEquals(RootBackend.PSERVICE, bridge.detectBackend())
        assertTrue(bridge.hasRootPowers())
        assertTrue(bridge.isPServiceAvailable())
        assertEquals(0, su.probeCount)

        val scriptResult = bridge.runScript(tempFolder.root, "echo OK")
        assertTrue(scriptResult.isSuccess)
        assertEquals(1, pservice.runScriptCalls)
        assertEquals(0, su.runScriptCalls)

        val apk = tempFolder.newFile("app.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val installResult = bridge.installApk(tempFolder.root, apk)
        assertTrue(installResult.isSuccess)
        assertEquals(1, pservice.installCalls)
        assertEquals(0, su.installCalls)
    }

    @Test
    fun unifiedBridgeFallsBackToSuWhenPServiceUnavailable() {
        val pservice = FakeBackendDriver(
            backend = RootBackend.PSERVICE,
            available = false,
        )
        val su = FakeBackendDriver(
            backend = RootBackend.SU,
            available = true,
            scriptReply = Result.success("OK"),
        )
        val bridge = UnifiedRootBridge(pservice = pservice, su = su)

        assertEquals(RootBackend.SU, bridge.detectBackend())
        assertTrue(bridge.hasRootPowers())
        assertFalse(bridge.isPServiceAvailable())

        val scriptResult = bridge.runScript(tempFolder.root, "echo OK")
        assertEquals("OK", scriptResult.getOrNull())
        assertEquals(0, pservice.runScriptCalls)
        assertEquals(1, su.runScriptCalls)

        val apk = tempFolder.newFile("emu.apk").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        assertTrue(bridge.installApk(tempFolder.root, apk).isSuccess)
        assertEquals(1, su.installCalls)
    }

    @Test
    fun unifiedBridgeReturnsNoneAndFailsExecutionsWhenNoBackendAvailable() {
        val bridge = UnifiedRootBridge(
            pservice = FakeBackendDriver(RootBackend.PSERVICE, available = false),
            su = FakeBackendDriver(RootBackend.SU, available = false),
        )

        assertEquals(RootBackend.NONE, bridge.detectBackend())
        assertFalse(bridge.hasRootPowers())
        assertFalse(bridge.isPServiceAvailable())
        assertTrue(bridge.runScript(tempFolder.root, "echo hi").isFailure)
        val apk = tempFolder.newFile("none.apk").apply { writeBytes(byteArrayOf(7)) }
        assertTrue(bridge.installApk(tempFolder.root, apk).isFailure)
    }

    @Test
    fun suBridgeProbesWith20sTimeoutCachesPositiveAndRetriesNegative() {
        val calls = mutableListOf<Pair<List<String>, Long>>()
        var nextResult = RootExecResult(succeeded = false, output = "Permission denied", exitCode = 1)
        val su = SuBridge(
            processRunner = { cmd, timeout ->
                calls.add(cmd to timeout)
                nextResult
            },
        )

        assertFalse(su.isAvailable())
        assertEquals(1, calls.size)
        assertEquals(listOf("su", "-c", "id && (su --help 2>&1 || :)"), calls[0].first)
        assertEquals(EXPECTED_SU_PROBE_TIMEOUT_SECONDS, calls[0].second)

        // Non-root uid must still fail and remain uncached.
        nextResult = RootExecResult(succeeded = true, output = "uid=2000(shell) gid=2000(shell)", exitCode = 0)
        assertFalse(su.isAvailable())
        assertEquals(2, calls.size)

        // Granting root succeeds and caches positive result.
        nextResult = RootExecResult(succeeded = true, output = "uid=0(root) gid=0(root)", exitCode = 0)
        assertTrue(su.isAvailable())
        assertEquals(3, calls.size)

        // Subsequent checks use cached positive result without re-running `su`.
        assertTrue(su.isAvailable())
        assertEquals(3, calls.size)
    }

    @Test
    fun suBridgeUsesGlobalMountsOnlyWhenSupported() {
        for (supported in listOf(false, true)) {
            val calls = mutableListOf<List<String>>()
            val su = SuBridge(processRunner = { cmd, _ ->
                calls.add(cmd)
                val help = if (supported) "-M, --mount-master" else "unknown option"
                RootExecResult(succeeded = true, output = "uid=0(root)\n$help", exitCode = 0)
            })
            assertTrue(su.isAvailable())
            assertTrue(su.runScript(tempFolder.root, "echo OK").isSuccess)
            val prefix = if (supported) listOf("su", "--mount-master", "-c") else listOf("su", "-c")
            assertEquals(prefix, calls.single { it.last().startsWith("sh ") }.dropLast(1))
        }
    }

    @Test
    fun suBridgeRunsCacheScriptAndCleansUpTempFileOnSuccessAndFailure() {
        val cacheDir = tempFolder.newFolder("cache")
        var observedScriptPath: String? = null
        var observedScriptContent: String? = null
        var shouldSucceed = true

        val su = SuBridge(
            processRunner = { cmd, _ ->
                assertEquals("su", cmd[0])
                assertEquals("-c", cmd[1])
                assertTrue(cmd[2].startsWith("sh "))
                val path = cmd[2].removePrefix("sh ")
                observedScriptPath = path
                observedScriptContent = File(path).readText(Charsets.UTF_8)
                if (shouldSucceed) {
                    RootExecResult(succeeded = true, output = "OK\n", exitCode = 0)
                } else {
                    RootExecResult(succeeded = false, output = "boom", exitCode = 1)
                }
            },
        )

        val ok = su.runScript(cacheDir, "#!/system/bin/sh\necho OK\n")
        assertTrue(ok.isSuccess)
        assertEquals("OK\n", ok.getOrNull())
        assertEquals("#!/system/bin/sh\necho OK\n", observedScriptContent)
        assertFalse("Temp script should be deleted after success", File(observedScriptPath!!).exists())

        shouldSucceed = false
        val fail = su.runScript(cacheDir, "#!/system/bin/sh\nexit 1\n")
        assertTrue(fail.isFailure)
        assertEquals("boom", fail.exceptionOrNull()?.message)
        val failedPath = requireNotNull(observedScriptPath)
        assertFalse("Temp script should be deleted after failure", File(failedPath).exists())
        assertTrue(cacheDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun suBridgeInstallApkValidatesInputAndParsesPmInstallReply() {
        val cacheDir = tempFolder.newFolder("su_install_cache")
        val apkFile = tempFolder.newFile("azahar.apk").apply {
            writeBytes(ByteArray(256) { it.toByte() })
        }
        var capturedScript = ""
        var replyLine = "OK\n"

        val su = SuBridge(
            processRunner = { cmd, _ ->
                val path = cmd[2].removePrefix("sh ")
                capturedScript = File(path).readText(Charsets.UTF_8)
                RootExecResult(succeeded = true, output = replyLine, exitCode = 0)
            },
        )

        val success = su.installApk(cacheDir, apkFile)
        assertTrue(success.isSuccess)
        assertTrue(capturedScript.contains("pm install -r -d -S 256"))
        assertTrue(capturedScript.contains(apkFile.absolutePath))

        replyLine = "ERR:Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]\n"
        val rejected = su.installApk(cacheDir, apkFile)
        assertTrue(rejected.isFailure)
        assertEquals("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]", rejected.exceptionOrNull()?.message)

        val emptyApk = tempFolder.newFile("empty.apk")
        assertTrue(su.installApk(cacheDir, emptyApk).isFailure)
        assertTrue(su.installApk(cacheDir, File(cacheDir, "missing.apk")).isFailure)
    }
}

private class FakeBackendDriver(
    override val backend: RootBackend,
    var available: Boolean,
    var scriptReply: Result<String> = Result.success("OK"),
    var installReply: Result<Unit> = Result.success(Unit),
) : RootBackendDriver {
    var probeCount: Int = 0
    var runScriptCalls: Int = 0
    var installCalls: Int = 0

    override fun isAvailable(): Boolean {
        probeCount++
        return available
    }

    override fun runScript(cacheDir: File, scriptContent: String): Result<String> {
        runScriptCalls++
        return scriptReply
    }

    override fun installApk(cacheDir: File, apkFile: File): Result<Unit> {
        installCalls++
        return installReply
    }
}
