package dev.anais.tshop.autoconfig

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RootFsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun validatesPackageNamesPathsAndShellSingleQuoting() {
        assertTrue(isValidPackageName("org.azahar_emu.azahar"))
        assertTrue(isValidPackageName("com.retroarch.aarch64"))
        assertTrue(isValidPackageName("me.magnum.melonds"))

        assertFalse(isValidPackageName(""))
        assertFalse(isValidPackageName("singleword"))
        assertFalse(isValidPackageName("org.bad;rm -rf /"))
        assertFalse(isValidPackageName("123.starts.with.digit"))
        assertFalse(isValidPackageName("org.has space.pkg"))

        assertEquals("/storage/emulated/0/ROMs", requireValidPath("/storage/emulated/0/ROMs"))
        assertThrowsIllegalArgument { requireValidPath("") }
        assertThrowsIllegalArgument { requireValidPath("/tmp/bad\u0000path") }
        assertThrowsIllegalArgument { requireValidPath("/tmp/bad\npath") }
        assertThrowsIllegalArgument { requireValidPath("/tmp/bad\rpath") }

        assertEquals("'/storage/6664-3431/My ROMs/3ds'", shellSingleQuote("/storage/6664-3431/My ROMs/3ds"))
        assertEquals("'/tmp/it'\\''s \$HOME;echo pwned'", shellSingleQuote("/tmp/it's \$HOME;echo pwned"))
    }

    @Test
    fun commitSkipsExistingPlaylistsButCreatesMissingOnes() {
        val source = tempFolder.newFile("source").apply { writeText("new") }
        val existing = tempFolder.newFile("My Games.lpl").apply { writeText("custom") }
        val missing = File(tempFolder.root, "More Games.lpl")
        val script = buildCommitFilesScript(
            packageName = "com.retroarch.aarch64",
            targetUid = 10150,
            stagedFiles = listOf(existing, missing).map {
                StagedFile(source, it.absolutePath, skipIfExists = true)
            },
        )
        assertEquals(0, ProcessBuilder("sh", "-c", script).start().waitFor())
        assertEquals("custom", existing.readText())
        assertEquals("new", missing.readText())
    }

    @Test
    fun buildCommitFilesScriptAppliesCorrectOwnershipModesAndRestoreconPerZone() {
        val localPrefs = tempFolder.newFile("prefs.xml")
        val localExt = tempFolder.newFile("retroarch.cfg")
        val localShared = tempFolder.newFile("config.ini")

        val script = buildCommitFilesScript(
            packageName = "org.azahar_emu.azahar",
            targetUid = 10150,
            stagedFiles = listOf(
                StagedFile(
                    localFile = localPrefs,
                    destPath = "/data/data/org.azahar_emu.azahar/shared_prefs/org.azahar_emu.azahar_preferences.xml",
                    fileMode = "0660",
                ),
                StagedFile(
                    localFile = localExt,
                    destPath = "/sdcard/Android/data/org.azahar_emu.azahar/files/Config/Dolphin.ini",
                ),
                StagedFile(
                    localFile = localShared,
                    destPath = "/storage/6664-3431/My ROMs/n3ds/saves/config/config.ini",
                ),
            ),
        )

        assertTrue(script.startsWith("#!/system/bin/sh\n"))

        // Private app data: shared_prefs dir gets 0771, uid:uid ownership, file 0660, restorecon.
        assertTrue(script.contains("mkdir -p '/data/data/org.azahar_emu.azahar/shared_prefs'"))
        assertTrue(script.contains("chown 10150:10150 '/data/data/org.azahar_emu.azahar/shared_prefs'"))
        assertTrue(script.contains("chmod 0771 '/data/data/org.azahar_emu.azahar/shared_prefs'"))
        assertTrue(
            script.contains(
                "chown 10150:10150 '/data/data/org.azahar_emu.azahar/shared_prefs/org.azahar_emu.azahar_preferences.xml'",
            ),
        )
        assertTrue(
            script.contains(
                "chmod 0660 '/data/data/org.azahar_emu.azahar/shared_prefs/org.azahar_emu.azahar_preferences.xml'",
            ),
        )
        assertTrue(script.contains("restorecon -RD '/data/data/org.azahar_emu.azahar/shared_prefs' 2>/dev/null || true"))

        // External Android/data: ext_data_rw with 1078 fallback, dir 2770, file 0660, no restorecon.
        assertTrue(script.contains("chown 10150:ext_data_rw '/sdcard/Android/data/org.azahar_emu.azahar'"))
        assertTrue(script.contains("chown 10150:1078 '/sdcard/Android/data/org.azahar_emu.azahar'"))
        assertTrue(script.contains("chmod 2770 '/sdcard/Android/data/org.azahar_emu.azahar/files/Config'"))
        assertTrue(script.contains("chmod 0660 '/sdcard/Android/data/org.azahar_emu.azahar/files/Config/Dolphin.ini'"))
        assertFalse(script.contains("restorecon -RD '/sdcard/Android/data"))

        // Shared user storage: mkdir + cp only, preserving spaces & leaving FUSE ownership alone.
        assertTrue(script.contains("mkdir -p '/storage/6664-3431/My ROMs/n3ds/saves/config'"))
        assertTrue(
            script.contains(
                "cp -f ${shellSingleQuote(localShared.absolutePath)} '/storage/6664-3431/My ROMs/n3ds/saves/config/config.ini'",
            ),
        )
        assertFalse(script.contains("chown 10150:10150 '/storage/6664-3431"))
        assertTrue(script.trimEnd().endsWith("echo 'OK'"))
    }

    @Test
    fun commitFilesRunsSingleBatchedScriptAndAlwaysDeletesStagedFiles() {
        val cacheDir = tempFolder.newFolder("rootfs_cache")
        val bridge = RecordingRootBridge(reply = Result.success("OK\n"))
        val rootFs = ShellRootFs(cacheDirProvider = { cacheDir }, rootBridge = bridge)

        val staged1 = File(cacheDir, "stage1.ini").apply { writeText("a=1") }
        val staged2 = File(cacheDir, "stage2.xml").apply { writeText("<map/>") }

        val ok = rootFs.commitFiles(
            packageName = "com.retroarch.aarch64",
            targetUid = 10200,
            stagedFiles = listOf(
                StagedFile(staged1, "/storage/emulated/0/Android/data/com.retroarch.aarch64/files/retroarch.cfg"),
                StagedFile(staged2, "/data/user/0/com.retroarch.aarch64/files/test.xml", fileMode = "0600"),
            ),
        )

        assertTrue(ok)
        assertEquals(1, bridge.scripts.size)
        assertFalse(staged1.exists())
        assertFalse(staged2.exists())

        // Staged files must also be deleted when rootBridge throws or fails.
        val staged3 = File(cacheDir, "stage3.cfg").apply { writeText("b=2") }
        val failingBridge = RecordingRootBridge(reply = Result.failure(IllegalStateException("binder dead")))
        val failingRootFs = ShellRootFs(cacheDirProvider = { cacheDir }, rootBridge = failingBridge)

        assertFalse(
            failingRootFs.commitFiles(
                packageName = "com.retroarch.aarch64",
                targetUid = 10200,
                stagedFiles = listOf(StagedFile(staged3, "/data/data/com.retroarch.aarch64/files/b.cfg")),
            ),
        )
        assertFalse("Staged file must be deleted even on failure", staged3.exists())
    }

    @Test
    fun installFileIntoPackageLeavesSourceUntouchedAndAppliesHygiene() {
        val cacheDir = tempFolder.newFolder("install_file_cache")
        val sourceBios = tempFolder.newFile("prod.keys").apply { writeText("key=value") }
        val bridge = RecordingRootBridge(reply = Result.success("OK"))
        val rootFs = ShellRootFs(cacheDirProvider = { cacheDir }, rootBridge = bridge)

        val ok = rootFs.installFileIntoPackage(
            packageName = "dev.eden.eden_emulator",
            targetUid = 10300,
            sourcePath = sourceBios.absolutePath,
            destPath = "/data/data/dev.eden.eden_emulator/files/keys/prod.keys",
            fileMode = "0600",
        )

        assertTrue(ok)
        assertTrue("Source file must remain untouched", sourceBios.exists())
        val script = bridge.scripts.single()
        assertTrue(script.contains("if [ ! -f ${shellSingleQuote(sourceBios.absolutePath)} ]"))
        assertTrue(script.contains("chown 10300:10300 '/data/data/dev.eden.eden_emulator/files/keys'"))
        assertTrue(script.contains("chmod 0700 '/data/data/dev.eden.eden_emulator/files/keys'"))
        assertTrue(script.contains("chmod 0600 '/data/data/dev.eden.eden_emulator/files/keys/prod.keys'"))
        assertTrue(script.contains("restorecon -RD '/data/data/dev.eden.eden_emulator/files' 2>/dev/null || true"))
    }

    @Test
    fun forceStopGrantPermissionAndAllowAppOpGenerateExpectedScripts() {
        val cacheDir = tempFolder.newFolder("ops_cache")
        val bridge = RecordingRootBridge(reply = Result.success("OK"))
        val rootFs = ShellRootFs(cacheDirProvider = { cacheDir }, rootBridge = bridge)

        assertTrue(rootFs.forceStop("org.dolphinemu.dolphinemu"))
        assertTrue(rootFs.grantPermission("com.retroarch.aarch64", "android.permission.READ_EXTERNAL_STORAGE"))
        assertTrue(rootFs.allowAppOp("org.azahar_emu.azahar", "MANAGE_EXTERNAL_STORAGE"))

        assertEquals(3, bridge.scripts.size)
        assertTrue(bridge.scripts[0].contains("am force-stop 'org.dolphinemu.dolphinemu'"))
        assertTrue(
            bridge.scripts[1].contains(
                "pm grant 'com.retroarch.aarch64' 'android.permission.READ_EXTERNAL_STORAGE'",
            ),
        )
        assertTrue(
            bridge.scripts[2].contains(
                "appops set 'org.azahar_emu.azahar' 'MANAGE_EXTERNAL_STORAGE' allow",
            ),
        )

        assertThrowsIllegalArgument { rootFs.forceStop("invalid pkg") }
        assertThrowsIllegalArgument { rootFs.grantPermission("com.retroarch.aarch64", "bad;perm") }
        assertThrowsIllegalArgument { rootFs.allowAppOp("com.retroarch.aarch64", "BAD OP") }
    }

    @Test
    fun anyPathHasFilesHandlesEmptyListIgnoreNamesAndFoundVsEmpty() {
        val cacheDir = tempFolder.newFolder("probe_cache")
        val bridge = RecordingRootBridge(reply = Result.success("FOUND\n"))
        val rootFs = ShellRootFs(cacheDirProvider = { cacheDir }, rootBridge = bridge)

        assertFalse(rootFs.anyPathHasFiles(emptyList()))
        assertEquals(0, bridge.scripts.size)

        assertTrue(
            rootFs.anyPathHasFiles(
                paths = listOf("/storage/emulated/0/RetroArch/saves", "/storage/emulated/0/PSP/SAVEDATA"),
                ignoreNames = setOf("metadata.pegasus.txt", "README.txt"),
            ),
        )
        val script = bridge.scripts.single()
        assertTrue(script.contains("'metadata.pegasus.txt') return 0 ;;"))
        assertTrue(script.contains("'readme.txt') return 0 ;;"))
        assertTrue(script.contains("while IFS= read -r F"))

        bridge.reply = Result.success("EMPTY\n")
        assertFalse(rootFs.anyPathHasFiles(listOf("/storage/emulated/0/RetroArch/saves")))
    }

    @Test
    fun failedSaveProbeDoesNotAuthorizeRedirection() {
        val bridge = RecordingRootBridge(reply = Result.failure(IllegalStateException("bridge unavailable")))
        val rootFs = ShellRootFs(cacheDirProvider = { tempFolder.root }, rootBridge = bridge)
        val paths = listOf("/sdcard/PSP/SAVEDATA")

        assertTrue(runCatching { rootFs.anyPathHasFiles(paths) }.isFailure)
        for (reply in listOf("", "ERR:save probe failed", "unexpected")) {
            bridge.reply = Result.success(reply)
            assertTrue(runCatching { rootFs.anyPathHasFiles(paths) }.isFailure)
        }
    }

    @Test
    fun readFileIfExistsReturnsContentOnOkNullOnMissingAndCleansTempFile() {
        val cacheDir = tempFolder.newFolder("read_cache")
        val bridge = RecordingRootBridge { script ->
            val outMatch = Regex("cat '[^']+' > '([^']+)'").find(script)
            val outPath = outMatch!!.groupValues[1]
            File(outPath).writeText("line1\nline2=value\n", Charsets.UTF_8)
            Result.success("OK\n")
        }
        val rootFs = ShellRootFs(cacheDirProvider = { cacheDir }, rootBridge = bridge)

        assertEquals("line1\nline2=value\n", rootFs.readFileIfExists("/data/data/org.example.app/files/a.ini"))
        assertTrue(cacheDir.listFiles().orEmpty().isEmpty())

        val missingBridge = RecordingRootBridge(reply = Result.success("MISSING\n"))
        val missingRootFs = ShellRootFs(cacheDirProvider = { cacheDir }, rootBridge = missingBridge)
        assertNull(missingRootFs.readFileIfExists("/data/data/org.example.app/files/missing.ini"))
        assertTrue(cacheDir.listFiles().orEmpty().isEmpty())
    }
}

private class RecordingRootBridge(
    var reply: Result<String> = Result.success("OK"),
    private val customHandler: ((String) -> Result<String>)? = null,
) : RootBridge {
    val scripts = mutableListOf<String>()

    override fun detectBackend(): RootBackend = RootBackend.PSERVICE

    override fun hasRootPowers(): Boolean = true

    override fun isPServiceAvailable(): Boolean = true

    override fun runScript(context: Context, scriptContent: String): Result<String> =
        runScript(File("/tmp"), scriptContent)

    override fun runScript(cacheDir: File, scriptContent: String): Result<String> {
        scripts.add(scriptContent)
        return customHandler?.invoke(scriptContent) ?: reply
    }

    override fun installApk(context: Context, apkFile: File): Result<Unit> = Result.success(Unit)

    override fun installApk(cacheDir: File, apkFile: File): Result<Unit> = Result.success(Unit)
}

private fun assertThrowsIllegalArgument(block: () -> Unit) {
    var threw = false
    try {
        block()
    } catch (_: IllegalArgumentException) {
        threw = true
    }
    assertTrue("Expected IllegalArgumentException", threw)
}
