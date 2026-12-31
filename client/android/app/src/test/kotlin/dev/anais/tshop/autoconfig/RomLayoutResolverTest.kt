package dev.anais.tshop.autoconfig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files

class RomLayoutResolverTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val resolver = RomLayoutResolver()

    @Test
    fun scaffoldRomsFolderCreatesEsdeTreeAndIsIdempotent() {
        val romsRoot = tempFolder.newFolder("ROMs")

        val firstCreated = resolver.scaffoldRomsFolder(romsRoot.absolutePath)
        assertEquals(ESDE_SCAFFOLD_FOLDERS.size, firstCreated)
        for (folder in ESDE_SCAFFOLD_FOLDERS) {
            val child = File(romsRoot, folder)
            assertTrue("Expected directory $folder", child.exists() && child.isDirectory)
            assertFalse("Expected real directory, not symlink: $folder", Files.isSymbolicLink(child.toPath()))
        }
        assertTrue(File(romsRoot, "pcengine").isDirectory)
        assertTrue(File(romsRoot, "pcenginecd").isDirectory)
        assertTrue(File(romsRoot, "tg16").isDirectory)
        assertTrue(File(romsRoot, "tg-cd").isDirectory)

        val secondCreated = resolver.scaffoldRomsFolder(romsRoot.absolutePath)
        assertEquals(0, secondCreated)

        // Pre-existing differently cased BIOS directory should not be duplicated.
        val otherRoot = tempFolder.newFolder("ROMsExistingBios")
        File(otherRoot, "BIOS").mkdir()
        val created = resolver.scaffoldRomsFolder(otherRoot.absolutePath)
        assertEquals(ESDE_SCAFFOLD_FOLDERS.size - 1, created)
    }

    @Test
    fun hasRecognizedRomSubfoldersDistinguishesSystemFoldersFromEmptyOrBiosOnly() {
        val emptyDir = tempFolder.newFolder("empty")
        assertFalse(resolver.hasRecognizedRomSubfolders(emptyDir))

        val biosOnly = tempFolder.newFolder("bios_only")
        File(biosOnly, "bios").mkdir()
        File(biosOnly, ".hidden").mkdir()
        assertFalse(resolver.hasRecognizedRomSubfolders(biosOnly))

        val withAlias = tempFolder.newFolder("with_alias")
        File(withAlias, "Nintendo 3DS").mkdir()
        assertTrue(resolver.hasRecognizedRomSubfolders(withAlias))

        val withCanonical = tempFolder.newFolder("with_canonical")
        File(withCanonical, "snes").mkdir()
        assertTrue(resolver.hasRecognizedRomSubfolders(withCanonical))
    }

    @Test
    fun listDirectorySortsCaseInsensitivelyFiltersHiddenAndFlagsRecognizedFolders() {
        val parent = tempFolder.newFolder("browse_root")
        File(parent, ".trash").mkdir()
        File(parent, "regular_file.txt").writeText("ignore me")
        File(parent, "zeta").mkdir()
        val romsDir = File(parent, "ROMs").apply { mkdir() }
        File(romsDir, "ps1").mkdir()
        File(parent, "alpha").mkdir()

        val entries = resolver.listDirectory(parent.absolutePath)
        assertEquals(listOf("alpha", "ROMs", "zeta"), entries.map { it.name })
        assertFalse(entries[0].hasRecognizedRomSubfolders)
        assertTrue(entries[1].hasRecognizedRomSubfolders)
        assertFalse(entries[2].hasRecognizedRomSubfolders)

        assertTrue(resolver.listDirectory(File(parent, "missing").absolutePath).isEmpty())
    }

    @Test
    fun isDirectoryEmptyReturnsTrueOnlyWhenThereAreNoEntries() {
        val emptyDir = tempFolder.newFolder("empty")
        assertTrue(resolver.isDirectoryEmpty(emptyDir.absolutePath))

        val withLooseFile = tempFolder.newFolder("loose_file")
        File(withLooseFile, "Game.gba").writeText("rom")
        assertTrue(resolver.listDirectory(withLooseFile.absolutePath).isEmpty())
        assertFalse(resolver.isDirectoryEmpty(withLooseFile.absolutePath))

        val withSubdirectory = tempFolder.newFolder("subdirectory")
        File(withSubdirectory, "n3ds").mkdir()
        assertFalse(resolver.isDirectoryEmpty(withSubdirectory.absolutePath))
    }

    @Test
    fun isDirectoryEmptyIncludesHiddenFilesAndDirectories() {
        val withHiddenFile = tempFolder.newFolder("hidden_file")
        File(withHiddenFile, ".nomedia").writeText("")
        assertFalse(resolver.isDirectoryEmpty(withHiddenFile.absolutePath))

        val withHiddenDirectory = tempFolder.newFolder("hidden_directory")
        File(withHiddenDirectory, ".hidden").mkdir()
        assertFalse(resolver.isDirectoryEmpty(withHiddenDirectory.absolutePath))
    }

    @Test
    fun isDirectoryEmptyRejectsMissingNonDirectoryAndInvalidPaths() {
        assertThrows(IOException::class.java) {
            resolver.isDirectoryEmpty(File(tempFolder.root, "missing").absolutePath)
        }
        val regularFile = tempFolder.newFile("not_a_directory")
        assertThrows(IOException::class.java) {
            resolver.isDirectoryEmpty(regularFile.absolutePath)
        }
        assertThrows(IllegalArgumentException::class.java) {
            resolver.isDirectoryEmpty("")
        }
    }

    @Test
    fun isDirectoryEmptyRejectsUnreadableDirectory() {
        val unreadable = tempFolder.newFolder("unreadable")
        assertTrue(unreadable.setReadable(false, false))
        try {
            assumeFalse("Privileged test process can still read directory", unreadable.canRead())
            assertThrows(IOException::class.java) {
                resolver.isDirectoryEmpty(unreadable.absolutePath)
            }
        } finally {
            unreadable.setReadable(true, false)
        }
    }

    @Test
    fun createDirectoryValidatesNamesAndIsIdempotent() {
        val parent = tempFolder.newFolder("create_parent")
        val created = resolver.createDirectory(parent.absolutePath, "My ROMs")
        val expected = File(parent, "My ROMs")
        assertEquals(expected.absolutePath, created)
        assertTrue(expected.exists() && expected.isDirectory)

        // Idempotent when directory already exists.
        assertEquals(expected.absolutePath, resolver.createDirectory(parent.absolutePath, "My ROMs"))

        // Rejects invalid names and existing regular files.
        val regularFile = File(parent, "not_a_dir").apply { writeText("hi") }
        assertThrowsIllegalArgument { resolver.createDirectory(parent.absolutePath, regularFile.name) }
        assertThrowsIllegalArgument { resolver.createDirectory(parent.absolutePath, "") }
        assertThrowsIllegalArgument { resolver.createDirectory(parent.absolutePath, "   ") }
        assertThrowsIllegalArgument { resolver.createDirectory(parent.absolutePath, ".") }
        assertThrowsIllegalArgument { resolver.createDirectory(parent.absolutePath, "..") }
        assertThrowsIllegalArgument { resolver.createDirectory(parent.absolutePath, "a/b") }
        assertThrowsIllegalArgument { resolver.createDirectory(parent.absolutePath, "a\\b") }
        assertThrowsIllegalArgument { resolver.createDirectory(parent.absolutePath, "bad\u0000name") }
        assertThrowsIllegalArgument { resolver.createDirectory(parent.absolutePath, "bad\nname") }
    }

    @Test
    fun resolveSystemMatchesAliasesCaseInsensitivelyAndPrefersPopulatedOverMetadataOnly() {
        val romsRoot = tempFolder.newFolder("ROMs_aliases")

        // Empty n3ds/ with only metadata files alongside populated 3DS/ with a real ROM.
        val n3ds = File(romsRoot, "n3ds").apply { mkdir() }
        File(n3ds, "metadata.pegasus.txt").writeText("collection: 3DS")
        File(n3ds, "systeminfo.txt").writeText("info")
        File(n3ds, "README.txt").writeText("readme")
        File(n3ds, ".DS_Store").writeText("hidden")

        val threeDs = File(romsRoot, "3DS").apply { mkdir() }
        File(threeDs, "Link Between Worlds.3ds").writeText("rom")

        val resolved3ds = resolver.resolveSystem(
            romsRootPath = romsRoot.absolutePath,
            volumeId = "6664-3431",
            systemId = SystemId.N3DS,
        )
        assertEquals(threeDs.absolutePath, resolved3ds.posixPath)
        assertTrue(resolved3ds.exists)
        assertTrue(resolved3ds.safTreeUri.endsWith("3DS"))

        // Case-insensitive alias match for PS1 -> PSX.
        val ps1Dir = File(romsRoot, "PS1").apply { mkdir() }
        val resolvedPsx = resolver.resolveSystem(
            romsRootPath = romsRoot.absolutePath,
            volumeId = PRIMARY_VOLUME_ID,
            systemId = SystemId.PSX,
        )
        assertEquals(ps1Dir.absolutePath, resolvedPsx.posixPath)
        assertTrue(resolvedPsx.exists)

        // When no alias exists, uses canonicalDir and respects createIfMissing.
        val missingGc = resolver.resolveSystem(
            romsRootPath = romsRoot.absolutePath,
            volumeId = PRIMARY_VOLUME_ID,
            systemId = SystemId.GC,
            createIfMissing = false,
        )
        assertEquals(File(romsRoot, "gc").absolutePath, missingGc.posixPath)
        assertFalse(missingGc.exists)

        val createdGc = resolver.resolveSystem(
            romsRootPath = romsRoot.absolutePath,
            volumeId = PRIMARY_VOLUME_ID,
            systemId = SystemId.GC,
            createIfMissing = true,
        )
        assertEquals(File(romsRoot, "gc").absolutePath, createdGc.posixPath)
        assertTrue(createdGc.exists)
    }

    @Test
    fun recognizesAndResolvesTg16AndTgCdFoldersAlongsidePcEngine() {
        val cocoonOnly = tempFolder.newFolder("cocoon_tgcd")
        val tgCdOnly = File(cocoonOnly, "tg-cd").apply { mkdir() }
        assertTrue(resolver.hasRecognizedRomSubfolders(cocoonOnly))
        val resolvedOnly = resolver.resolveSystem(
            romsRootPath = cocoonOnly.absolutePath,
            volumeId = PRIMARY_VOLUME_ID,
            systemId = SystemId.PCENGINECD,
        )
        assertEquals(tgCdOnly.absolutePath, resolvedOnly.posixPath)
        assertTrue(resolvedOnly.exists)

        // After scaffolding, empty pcengine/ and pcenginecd/ coexist with tg16/ and tg-cd/.
        // Putting ROMs in tg16/ or tg-cd/ resolves to those populated folders.
        val scaffolded = tempFolder.newFolder("scaffolded_tg")
        resolver.scaffoldRomsFolder(scaffolded.absolutePath)
        val tg16Dir = File(scaffolded, "tg16")
        val tgCdDir = File(scaffolded, "tg-cd")
        File(tg16Dir, "Bonk.pce").writeText("rom")
        File(tgCdDir, "Rondo.chd").writeText("rom")

        val resolvedTg16 = resolver.resolveSystem(
            romsRootPath = scaffolded.absolutePath,
            volumeId = PRIMARY_VOLUME_ID,
            systemId = SystemId.PCENGINE,
        )
        assertEquals(tg16Dir.absolutePath, resolvedTg16.posixPath)

        val resolvedTgCd = resolver.resolveSystem(
            romsRootPath = scaffolded.absolutePath,
            volumeId = PRIMARY_VOLUME_ID,
            systemId = SystemId.PCENGINECD,
        )
        assertEquals(tgCdDir.absolutePath, resolvedTgCd.posixPath)
    }

    @Test
    fun resolveSubfolderCreatesNestedSaveFoldersAndEncodesSafTreeUri() {
        val fakeVolumeRoot = File(tempFolder.root, "storage/6664-3431/My ROMs").apply { mkdirs() }
        val saves = resolver.resolveSubfolder(
            romsRootPath = fakeVolumeRoot.absolutePath,
            volumeId = "6664-3431",
            relativeSubpath = "n3ds/saves",
            createIfMissing = true,
        )
        assertTrue(saves.exists)
        assertEquals(File(fakeVolumeRoot, "n3ds/saves").absolutePath, saves.posixPath)
    }

    @Test
    fun buildSafTreeUriAndRelativePathHandlePrimarySdCardAndSpaces() {
        assertEquals(
            "content://com.android.externalstorage.documents/tree/primary%3AROMs%2Fn3ds",
            resolver.buildSafTreeUri("primary", "ROMs/n3ds"),
        )
        assertEquals(
            "content://com.android.externalstorage.documents/tree/9C33-6BBD%3AMy%20ROMs%2FNintendo%203DS",
            resolver.buildSafTreeUri("9C33-6BBD", "/My ROMs/Nintendo 3DS/"),
        )
        assertEquals(
            "content://com.android.externalstorage.documents/tree/primary%3A",
            resolver.buildSafTreeUri("primary", ""),
        )

        assertEquals(
            "ROMs/n3ds/saves",
            resolver.relativePathFromRomsRoot("/storage/emulated/0/ROMs", "primary", "n3ds/saves"),
        )
        assertEquals(
            "My ROMs/gc",
            resolver.relativePathFromRomsRoot("/sdcard/My ROMs", "primary", "gc"),
        )
        assertEquals(
            "ROMs/ps2",
            resolver.relativePathFromRomsRoot("/storage/6664-3431/ROMs", "6664-3431", "ps2"),
        )
        assertEquals(
            "n3ds",
            resolver.relativePathFromRomsRoot("/storage/6664-3431", "6664-3431", "n3ds"),
        )
        assertEquals(
            "ROMs/snes",
            resolver.computeRelativePath("/storage/emulated/0", "/storage/emulated/0/ROMs/snes"),
        )
        assertEquals(
            "ROMs/snes",
            resolver.computeRelativePath("/storage/emulated/0", "/sdcard/ROMs/snes"),
        )

        assertEquals("primary", inferVolumeIdFromPath("/storage/emulated/0/ROMs"))
        assertEquals("primary", inferVolumeIdFromPath("/sdcard/ROMs"))
        assertEquals("6664-3431", inferVolumeIdFromPath("/storage/6664-3431/ROMs"))
    }

    @Test
    fun findSuggestedRomPathsFindsExistingCandidatesAndPreservesActualCase() {
        val volumeRoot = tempFolder.newFolder("vol_root")
        val roms = File(volumeRoot, "roms").apply { mkdir() }
        val esdeRoms = File(volumeRoot, "ES-DE/ROMs").apply { mkdirs() }

        val suggestions = resolver.findSuggestedRomPaths(volumeRoot)
        assertEquals(listOf(roms.absolutePath, esdeRoms.absolutePath), suggestions)
    }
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
