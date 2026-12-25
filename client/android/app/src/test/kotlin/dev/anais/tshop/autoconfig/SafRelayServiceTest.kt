package dev.anais.tshop.autoconfig

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private const val SAMPLE_APK_PATH = "/data/app/dev.anais.tshop/base.apk"
private const val SAMPLE_TREE_URI =
    "content://com.android.externalstorage.documents/tree/6664-3431%3AROMs%2Fn3ds"

class SafRelayServiceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        SafRelayCoordinator.clearForTesting()
    }

    @Test
    fun coordinatorEnforcesSingleUseNonceAndCleansUpOnCancel() {
        val nonce = SafRelayCoordinator.generateNonce()
        assertTrue(nonce.isNotBlank())

        val future = SafRelayCoordinator.register(nonce)
        assertTrue(SafRelayCoordinator.isPending(nonce))

        val consumed = SafRelayCoordinator.consume(nonce)
        assertNotNull(consumed)
        assertFalse(SafRelayCoordinator.isPending(nonce))
        assertNull("Replayed nonce must be rejected", SafRelayCoordinator.consume(nonce))

        val cancelNonce = SafRelayCoordinator.generateNonce()
        val cancelFuture = SafRelayCoordinator.register(cancelNonce)
        SafRelayCoordinator.cancel(cancelNonce)
        assertFalse(SafRelayCoordinator.isPending(cancelNonce))
        assertTrue(cancelFuture.isDone)
        assertFalse(cancelFuture.get())
        assertFalse(future.isDone)
    }

    @Test
    fun processRelayRequestEnforcesSecurityInvariants() {
        var grantCount = 0

        // Missing or blank nonce is rejected.
        assertFalse(
            processRelayRequest(
                authority = EXTERNAL_STORAGE_AUTHORITY,
                targetPackage = "org.azahar_emu.azahar",
                nonce = null,
                coordinator = SafRelayCoordinator,
                performGrant = { grantCount++ },
            ),
        )
        assertEquals(0, grantCount)

        // Unknown nonce is rejected.
        assertFalse(
            processRelayRequest(
                authority = EXTERNAL_STORAGE_AUTHORITY,
                targetPackage = "org.azahar_emu.azahar",
                nonce = "forged-nonce",
                coordinator = SafRelayCoordinator,
                performGrant = { grantCount++ },
            ),
        )
        assertEquals(0, grantCount)

        // Unexpected URI authority is rejected and cancels the pending nonce.
        val badAuthNonce = SafRelayCoordinator.generateNonce()
        val badAuthFuture = SafRelayCoordinator.register(badAuthNonce)
        assertFalse(
            processRelayRequest(
                authority = "com.evil.provider",
                targetPackage = "org.azahar_emu.azahar",
                nonce = badAuthNonce,
                coordinator = SafRelayCoordinator,
                performGrant = { grantCount++ },
            ),
        )
        assertEquals(0, grantCount)
        assertFalse(badAuthFuture.get())

        // Invalid package name is rejected and cancels the pending nonce.
        val badPkgNonce = SafRelayCoordinator.generateNonce()
        val badPkgFuture = SafRelayCoordinator.register(badPkgNonce)
        assertFalse(
            processRelayRequest(
                authority = EXTERNAL_STORAGE_AUTHORITY,
                targetPackage = "not a pkg",
                nonce = badPkgNonce,
                coordinator = SafRelayCoordinator,
                performGrant = { grantCount++ },
            ),
        )
        assertEquals(0, grantCount)
        assertFalse(badPkgFuture.get())

        // Valid request invokes grantUriPermission, completes future true, and rejects replay.
        val validNonce = SafRelayCoordinator.generateNonce()
        val validFuture = SafRelayCoordinator.register(validNonce)
        assertTrue(
            processRelayRequest(
                authority = EXTERNAL_STORAGE_AUTHORITY,
                targetPackage = "org.azahar_emu.azahar",
                nonce = validNonce,
                coordinator = SafRelayCoordinator,
                performGrant = { pkg ->
                    assertEquals("org.azahar_emu.azahar", pkg)
                    grantCount++
                },
            ),
        )
        assertEquals(1, grantCount)
        assertTrue(validFuture.get())

        // Replaying the same nonce does not re-grant.
        assertFalse(
            processRelayRequest(
                authority = EXTERNAL_STORAGE_AUTHORITY,
                targetPackage = "org.azahar_emu.azahar",
                nonce = validNonce,
                coordinator = SafRelayCoordinator,
                performGrant = { grantCount++ },
            ),
        )
        assertEquals(1, grantCount)

        // Grant failure completes future false.
        val failNonce = SafRelayCoordinator.generateNonce()
        val failFuture = SafRelayCoordinator.register(failNonce)
        assertFalse(
            processRelayRequest(
                authority = EXTERNAL_STORAGE_AUTHORITY,
                targetPackage = "org.azahar_emu.azahar",
                nonce = failNonce,
                coordinator = SafRelayCoordinator,
                performGrant = { throw SecurityException("denied") },
            ),
        )
        assertFalse(failFuture.get())
    }

    @Test
    fun buildsSafRelayAndTakeScriptsWithUnquotedClasspathAndWhitelist() {
        val relayScript = buildSafRelayScript(
            apkPath = SAMPLE_APK_PATH,
            selfPackageName = "dev.anais.tshop.dev",
            targetPackage = "org.azahar_emu.azahar",
            treeUri = SAMPLE_TREE_URI,
            nonce = "abc123_nonce",
        )
        assertTrue(relayScript.startsWith("#!/system/bin/sh\n"))
        assertTrue(relayScript.contains("cmd deviceidle tempwhitelist -d 30000 'dev.anais.tshop.dev'"))
        assertTrue(
            relayScript.contains(
                "CLASSPATH=$SAMPLE_APK_PATH app_process /system/bin $SAF_GRANT_TOOL_CLASS relay 'dev.anais.tshop.dev' 'org.azahar_emu.azahar' '$SAMPLE_TREE_URI' 'abc123_nonce'",
            ),
        )

        val takeScript = buildSafTakeScript(
            apkPath = SAMPLE_APK_PATH,
            targetPackage = "org.azahar_emu.azahar",
            treeUri = SAMPLE_TREE_URI,
        )
        assertTrue(
            takeScript.contains(
                "CLASSPATH=$SAMPLE_APK_PATH app_process /system/bin $SAF_GRANT_TOOL_CLASS take 'org.azahar_emu.azahar' '$SAMPLE_TREE_URI'",
            ),
        )
    }

    @Test
    fun rootSafGranterCompletesRelayAndTakeEndToEnd() {
        val cacheDir = tempFolder.newFolder("saf_cache")
        val executedScripts = mutableListOf<String>()
        val bridge = FakeSafRootBridge { script ->
            executedScripts.add(script)
            if (script.contains(" relay ")) {
                val nonce = Regex("relay '[^']+' '[^']+' '[^']+' '([^']+)'")
                    .find(script)!!
                    .groupValues[1]
                // Simulate SafRelayService receiving the intent and granting the URI.
                processRelayRequest(
                    authority = EXTERNAL_STORAGE_AUTHORITY,
                    targetPackage = "org.azahar_emu.azahar",
                    nonce = nonce,
                    coordinator = SafRelayCoordinator,
                    performGrant = {},
                )
            }
            Result.success("OK\n")
        }

        val granter = RootSafGranter(
            selfPackageName = "dev.anais.tshop",
            apkPathProvider = { SAMPLE_APK_PATH },
            cacheDirProvider = { cacheDir },
            rootBridge = bridge,
            relayTimeoutMs = 1_000L,
        )

        assertTrue(granter.grantPersistableTreeUri("org.azahar_emu.azahar", SAMPLE_TREE_URI))
        assertEquals(2, executedScripts.size)
        assertTrue(executedScripts[0].contains(" relay "))
        assertTrue(executedScripts[1].contains(" take "))
    }

    @Test
    fun rootSafGranterFailsCleanlyOnTimeoutTakeErrorOrInvalidArgs() {
        val cacheDir = tempFolder.newFolder("saf_fail_cache")
        var callIndex = 0
        val timeoutBridge = FakeSafRootBridge {
            callIndex++
            // Never complete SafRelayCoordinator -> triggers timeout.
            Result.success("OK\n")
        }
        val granter = RootSafGranter(
            selfPackageName = "dev.anais.tshop",
            apkPathProvider = { SAMPLE_APK_PATH },
            cacheDirProvider = { cacheDir },
            rootBridge = timeoutBridge,
            relayTimeoutMs = 50L,
        )

        assertFalse(granter.grantPersistableTreeUri("org.azahar_emu.azahar", SAMPLE_TREE_URI))
        assertEquals("Should not run stage 3 take after relay timeout", 1, callIndex)

        // Invalid package or URI should fail before running any root script.
        assertFalse(granter.grantPersistableTreeUri("bad pkg", SAMPLE_TREE_URI))
        assertFalse(granter.grantPersistableTreeUri("org.azahar_emu.azahar", "file:///sdcard/ROMs"))
        assertEquals(1, callIndex)

        // Stage 3 `take` error returns false.
        val takeFailBridge = FakeSafRootBridge { script ->
            if (script.contains(" relay ")) {
                val nonce = Regex("relay '[^']+' '[^']+' '[^']+' '([^']+)'")
                    .find(script)!!
                    .groupValues[1]
                SafRelayCoordinator.consume(nonce)?.complete(true)
                Result.success("OK\n")
            } else {
                Result.success("ERR:takePersistableUriPermission failed\n")
            }
        }
        val takeFailGranter = RootSafGranter(
            selfPackageName = "dev.anais.tshop",
            apkPathProvider = { SAMPLE_APK_PATH },
            cacheDirProvider = { cacheDir },
            rootBridge = takeFailBridge,
            relayTimeoutMs = 500L,
        )
        assertFalse(takeFailGranter.grantPersistableTreeUri("org.azahar_emu.azahar", SAMPLE_TREE_URI))
    }

    @Test
    fun safGrantToolParsesCommandsAndFormatsSingleLineErrors() {
        val relay = parseSafGrantCommand(
            arrayOf("relay", "dev.anais.tshop", "org.azahar_emu.azahar", SAMPLE_TREE_URI, "nonce123"),
        ).getOrThrow()
        assertEquals(
            SafGrantCommand.Relay("dev.anais.tshop", "org.azahar_emu.azahar", SAMPLE_TREE_URI, "nonce123"),
            relay,
        )

        val take = parseSafGrantCommand(
            arrayOf("take", "org.azahar_emu.azahar", SAMPLE_TREE_URI),
        ).getOrThrow()
        assertEquals(
            SafGrantCommand.Take("org.azahar_emu.azahar", SAMPLE_TREE_URI),
            take,
        )

        assertTrue(parseSafGrantCommand(emptyArray()).isFailure)
        assertTrue(parseSafGrantCommand(arrayOf("unknown")).isFailure)
        assertTrue(parseSafGrantCommand(arrayOf("relay", "dev.anais.tshop")).isFailure)
        assertTrue(parseSafGrantCommand(arrayOf("take", "bad pkg", SAMPLE_TREE_URI)).isFailure)
        assertTrue(parseSafGrantCommand(arrayOf("take", "org.azahar_emu.azahar", "content://other/tree/a")).isFailure)

        assertEquals("ERR:first line second line", formatErrorLine("first line\nsecond line\r\n"))
        assertEquals("ERR:unknown error", formatErrorLine("   \n "))
    }
}

private class FakeSafRootBridge(
    private val handler: (String) -> Result<String>,
) : RootBridge {
    override fun detectBackend(): RootBackend = RootBackend.PSERVICE

    override fun hasRootPowers(): Boolean = true

    override fun isPServiceAvailable(): Boolean = true

    override fun runScript(context: Context, scriptContent: String): Result<String> =
        handler(scriptContent)

    override fun runScript(cacheDir: File, scriptContent: String): Result<String> =
        handler(scriptContent)

    override fun installApk(context: Context, apkFile: File): Result<Unit> = Result.success(Unit)

    override fun installApk(cacheDir: File, apkFile: File): Result<Unit> = Result.success(Unit)
}
