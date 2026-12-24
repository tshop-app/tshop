package dev.anais.tshop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SuBridgeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun buildsInstallCommandStreamingApkThroughStdinAndEscapingQuotes() {
        assertEquals(
            "cat '/data/user/0/dev.anais.tshop/cache/app.apk' | pm install -r -d -S 4096",
            buildSuInstallCommand("/data/user/0/dev.anais.tshop/cache/app.apk", 4096L),
        )
        assertEquals(
            "cat '/tmp/it'\\''s.apk' | pm install -r -d -S 12",
            buildSuInstallCommand("/tmp/it's.apk", 12L),
        )
    }

    @Test
    fun findsExecutableSuBinaryPreferringPathOrderAndSkippingNonExecutable() {
        val dirNonExec = tempFolder.newFolder("nonexec")
        val nonExecSu = File(dirNonExec, "su").apply {
            writeText("#!/bin/sh\n")
            setExecutable(false)
        }
        assertFalse(nonExecSu.canExecute())

        val dirAsDirectory = tempFolder.newFolder("isdir")
        File(dirAsDirectory, "su").mkdir()

        val dirFallback = tempFolder.newFolder("fallback")
        val fallbackSu = File(dirFallback, "su").apply {
            writeText("#!/bin/sh\n")
            setExecutable(true)
        }

        val dirPathWinner = tempFolder.newFolder("pathwin")
        val pathSu = File(dirPathWinner, "su").apply {
            writeText("#!/bin/sh\n")
            setExecutable(true)
        }

        val foundFromPath = findSuBinary(
            pathEnv = listOf(dirNonExec, dirAsDirectory, dirPathWinner).joinToString(File.pathSeparator) { it.absolutePath },
            fallbackDirs = listOf(dirFallback.absolutePath),
        )
        assertEquals(pathSu.absolutePath, foundFromPath?.absolutePath)

        val foundFromFallback = findSuBinary(
            pathEnv = dirNonExec.absolutePath,
            fallbackDirs = listOf(dirAsDirectory.absolutePath, dirFallback.absolutePath),
        )
        assertEquals(fallbackSu.absolutePath, foundFromFallback?.absolutePath)

        val missing = findSuBinary(
            pathEnv = dirNonExec.absolutePath,
            fallbackDirs = listOf(dirAsDirectory.absolutePath),
        )
        assertNull(missing)
    }

    @Test
    fun parsesRootIdAndPmInstallOutputs() {
        assertTrue(isRootIdOutput("uid=0(root) gid=0(root) context=u:r:magisk:s0"))
        assertTrue(isRootIdOutput("uid=0"))
        assertFalse(isRootIdOutput("uid=10162(u0_a162) gid=10162(u0_a162)"))
        assertFalse(isRootIdOutput("uid=0123(other)"))
        assertFalse(isRootIdOutput("Permission denied"))

        assertTrue(isPmInstallSuccess("Success\n"))
        assertTrue(isPmInstallSuccess("WARNING: linker noise\r\nSuccess\r\n"))
        assertFalse(isPmInstallSuccess("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]"))
        assertFalse(isPmInstallSuccess("Not a Success"))

        assertEquals(
            "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]",
            extractPmInstallFailureDetail(
                "WARNING: something\nFailure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]\ndone",
                exitCode = 1,
            ),
        )
        assertEquals("Permission denied", extractPmInstallFailureDetail("Permission denied\n", exitCode = 13))
        assertEquals("su pm install failed (exit 13)", extractPmInstallFailureDetail("   \n  ", exitCode = 13))
    }

    @Test
    fun cachesPositiveProbeAndBacksOffAfterDenialUntilWindowExpires() {
        val fakeSu = tempFolder.newFile("su")
        var now = 1_000L
        var probeCalls = 0
        var grantRoot = false

        val installer = SuRootInstaller(
            suBinaryFinder = SuBinaryFinder { fakeSu },
            runner = SuCommandRunner { _, command, _ ->
                probeCalls++
                assertEquals("id", command)
                if (grantRoot) {
                    SuCommandResult(0, "uid=0(root) gid=0(root)\n")
                } else {
                    SuCommandResult(13, "Permission denied\n")
                }
            },
            clockMs = { now },
            failBackoffMs = 30_000L,
        )

        assertTrue(installer.hasSuBinary())
        assertFalse(installer.isAvailable())
        assertEquals(1, probeCalls)

        // Within backoff window -> no second su invocation.
        now += 10_000L
        assertFalse(installer.isAvailable())
        assertEquals(1, probeCalls)

        // After backoff window expires and user grants Magisk -> succeeds and caches.
        now += 25_000L
        grantRoot = true
        assertTrue(installer.isAvailable())
        assertEquals(2, probeCalls)

        // Subsequent checks use cache without re-running su.
        now += 60_000L
        assertTrue(installer.isAvailable())
        assertEquals(2, probeCalls)
    }

    @Test
    fun installsApkViaSuAndPreservesCacheOnDefinitivePmRejection() {
        val fakeSu = tempFolder.newFile("su")
        val apkFile = tempFolder.newFile("sample.apk").apply { writeBytes(ByteArray(32) { 1 }) }
        val commands = mutableListOf<String>()
        var nextResult = SuCommandResult(0, "Success\n")

        val installer = SuRootInstaller(
            suBinaryFinder = SuBinaryFinder { fakeSu },
            runner = SuCommandRunner { _, command, _ ->
                commands.add(command)
                if (command == "id") {
                    SuCommandResult(0, "uid=0(root)\n")
                } else {
                    nextResult
                }
            },
            clockMs = { 5_000L },
        )

        assertTrue(installer.isAvailable())
        val ok = installer.installApk(apkFile)
        assertTrue(ok.isSuccess)
        assertEquals(
            listOf("id", buildSuInstallCommand(apkFile.absolutePath, 32L)),
            commands,
        )

        // Definitive pm rejection fails with the INSTALL_FAILED_* message and keeps root cached.
        nextResult = SuCommandResult(1, "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]\n")
        val rejected = installer.installApk(apkFile)
        assertTrue(rejected.isFailure)
        val detail = rejected.exceptionOrNull()?.message
        assertTrue(InstallFailureClassifier.isDefinitivePmInstallFailure(detail))
        assertTrue(installer.isAvailable())
        assertEquals(1, commands.count { it == "id" })
    }

    @Test
    fun invalidatesCacheOnNonDefinitiveSuErrorAndRejectsInvalidApkFiles() {
        val fakeSu = tempFolder.newFile("su")
        val apkFile = tempFolder.newFile("sample.apk").apply { writeBytes(ByteArray(16) { 2 }) }
        val emptyApk = tempFolder.newFile("empty.apk")
        var now = 10_000L
        var probeCount = 0

        val installer = SuRootInstaller(
            suBinaryFinder = SuBinaryFinder { fakeSu },
            runner = SuCommandRunner { _, command, _ ->
                if (command == "id") {
                    probeCount++
                    SuCommandResult(0, "uid=0(root)\n")
                } else {
                    SuCommandResult(13, "Permission denied\n")
                }
            },
            clockMs = { now },
            failBackoffMs = 30_000L,
        )

        assertTrue(installer.installApk(File(tempFolder.root, "missing.apk")).isFailure)
        assertTrue(installer.installApk(emptyApk).isFailure)
        assertEquals(0, probeCount)

        assertTrue(installer.isAvailable())
        assertEquals(1, probeCount)

        // Revoked root -> fails with non-definitive error and invalidates cache with backoff.
        val denied = installer.installApk(apkFile)
        assertTrue(denied.isFailure)
        assertFalse(InstallFailureClassifier.isDefinitivePmInstallFailure(denied.exceptionOrNull()?.message))

        now += 5_000L
        assertFalse(installer.isAvailable())
        assertEquals(1, probeCount)
    }

    @Test
    fun runProcessCommandExecutesSuDashCAndEnforcesTimeouts() {
        val fakeSu = tempFolder.newFile("fake_su.sh").apply {
            writeText(
                """
                #!/bin/sh
                if [ "${'$'}1" = "-c" ]; then
                  shift
                  exec /bin/sh -c "${'$'}1"
                fi
                exit 2
                """.trimIndent() + "\n",
            )
            setExecutable(true)
        }

        val ok = runProcessCommand(fakeSu, "echo 'Success'", timeoutMs = 5_000L)
        assertFalse(ok.timedOut)
        assertEquals(0, ok.exitCode)
        assertTrue(isPmInstallSuccess(ok.output))

        val timedOut = runProcessCommand(fakeSu, "sleep 5", timeoutMs = 150L)
        assertTrue(timedOut.timedOut)
    }
}
