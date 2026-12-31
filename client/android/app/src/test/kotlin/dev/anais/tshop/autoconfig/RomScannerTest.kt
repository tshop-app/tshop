package dev.anais.tshop.autoconfig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Locale

class RomScannerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scanner = RomScanner()

    @Test
    fun detectsNestedCaseInsensitiveUniqueFormatsAndReturnsSortedDeduplicatedSystems() {
        val root = tempFolder.newFolder("ROMs")
        listOf(
            "Unsorted/Handheld/Game.GBA",
            "Unsorted/Other/Second.agb",
            "Unsorted/Handheld/Game.NDS",
            "Unsorted/Handheld/Game.CCI",
            "Unsorted/Consoles/Game.Z64",
            "Unsorted/Consoles/Game.NES",
            "Unsorted/Consoles/Game.SFC",
        ).forEach { createFile(root, it) }

        assertEquals(
            listOf("gba", "n3ds", "n64", "nds", "nes", "snes"),
            scanner.scanRomSystems(root.path),
        )
    }

    @Test
    fun recognizesUniqueCartridgeAndSpecializedDiscExtensionsWithoutContext() {
        val extensionsBySystem = mapOf(
            "n3ds" to listOf("3ds", "cci", "cxi", "cia"),
            "nds" to listOf("nds"),
            "gba" to listOf("gba", "agb"),
            "gb" to listOf("gb"),
            "gbc" to listOf("gbc"),
            "nes" to listOf("nes", "fds", "unf", "unif"),
            "snes" to listOf("sfc", "smc"),
            "n64" to listOf("n64", "z64", "v64"),
            "genesis" to listOf("gen", "smd"),
            "mastersystem" to listOf("sms"),
            "gamegear" to listOf("gg"),
            "sega32x" to listOf("32x"),
            "virtualboy" to listOf("vb", "vboy"),
            "pcengine" to listOf("pce"),
            "atari2600" to listOf("a26"),
            "dreamcast" to listOf("gdi"),
            "gc" to listOf("gcm"),
            "wii" to listOf("wbfs"),
            "wiiu" to listOf("wud", "wux", "wua", "rpx"),
            "switch" to listOf("nsp", "nsz", "xci", "xcz"),
            "pico8" to listOf("p8", "p8.png"),
            "scummvm" to listOf("scummvm"),
            "xbox" to listOf("xbe"),
            "xbox360" to listOf("xex"),
        )
        for ((system, extensions) in extensionsBySystem) {
            for (extension in extensions) {
                val root = tempFolder.newFolder()
                createFile(root, "Unsorted/Game.${extension.uppercase(Locale.ROOT)}")
                assertEquals(extension, listOf(system), scanner.scanRomSystems(root.path))
            }
        }
    }

    @Test
    fun usesEveryExistingFolderAliasCaseInsensitivelyForAmbiguousFormats() {
        for (system in SystemId.entries) {
            for (alias in system.aliases) {
                val root = tempFolder.newFolder()
                createFile(root, "Collection/${alias.uppercase(Locale.ROOT)}/Region/Game.ZIP")
                assertEquals(
                    alias,
                    listOf(system.canonicalDir),
                    scanner.scanRomSystems(root.path),
                )
            }
        }
    }

    @Test
    fun detectsTg16AndTgCdFoldersAsPcEngineSystems() {
        val root = tempFolder.newFolder("ROMs_tg")
        createFile(root, "tg16/Bonk.zip")
        createFile(root, "tg-cd/Rondo.chd")

        assertEquals(
            listOf("pcengine", "pcenginecd"),
            scanner.scanRomSystems(root.path),
        )
    }

    @Test
    fun emptyScaffoldAndRomNamedDirectoriesDoNotCount() {
        val root = tempFolder.newFolder("ROMs")
        RomLayoutResolver().scaffoldRomsFolder(root.path)
        File(root, "Unsorted/not-a-file.gba").mkdirs()
        createFile(root, "Unsorted/not-a-file.gba/notes.txt")

        assertEquals(emptyList<String>(), scanner.scanRomSystems(root.path))
    }

    @Test
    fun ignoresMetadataGenericFilesAndHiddenFilesEvenInSystemFolders() {
        val root = tempFolder.newFolder("ROMs")
        listOf(
            "PS1/gamelist.xml",
            "PS1/metadata.pegasus.txt",
            "PS1/systeminfo.txt",
            "PS1/README.txt",
            "PS1/cover.png",
            "PS1/manual.pdf",
            "PS1/game.sav",
            "PS1/game.state",
            "PS1/.hidden.iso",
            "PS1/game.iso.txt",
            "PS1/game.zip.part",
            "Genesis/README.md",
            "Genesis/LICENSE.md",
            "Genesis/CHANGELOG.md",
            "Unsorted/README.md",
            "Unsorted/generic.rom",
            "Unsorted/game.png",
            ".hidden.gba",
        ).forEach { createFile(root, it) }

        assertEquals(emptyList<String>(), scanner.scanRomSystems(root.path))
    }

    @Test
    fun skipsBiosSaveArtworkAndHiddenDirectoriesAtEveryDepth() {
        val excluded = listOf(
            "BIOS", "Firmware", "Save", "Saves", "SaveData", "SaveState", "SaveStates",
            "State", "States", "Art", "Artwork", "Artworks", "BoxArt", "Covers",
            "Images", "Media", "Downloaded_Media", "Screenshots", "Snaps",
            "Thumbnails", "Videos", "Manuals", "Metadata", "__MACOSX", ".hidden",
        )
        val root = tempFolder.newFolder("ROMs")
        for (directory in excluded) {
            createFile(root, "$directory/More/Game.gba")
            createFile(root, "PS1/$directory/More/Game.bin")
            createFile(root, "Nintendo DS/Region/$directory/Game.nds")
        }

        assertEquals(emptyList<String>(), scanner.scanRomSystems(root.path))
    }

    @Test
    fun ignoresKnownLooseFirmwareFilesInsideSystemFolders() {
        val root = tempFolder.newFolder("ROMs")
        listOf(
            "PS1/scph5501.bin",
            "PS2/SCPH-39001.BIN",
            "PS2/ps2_bios.bin",
            "NDS/bios7.bin",
            "NDS/BIOS9.BIN",
            "NDS/firmware.bin",
            "GBA/gba_bios.bin",
            "Dreamcast/dc_boot.bin",
            "Dreamcast/dc_flash.bin",
            "Saturn/sega_101.bin",
            "Saturn/mpr-17933.bin",
            "Neo Geo/neogeo.zip",
        ).forEach { createFile(root, it) }

        assertEquals(emptyList<String>(), scanner.scanRomSystems(root.path))
    }

    @Test
    fun ambiguousFormatsWithoutSystemFolderNeverGuessAConsole() {
        val root = tempFolder.newFolder("ROMs")
        listOf("iso", "chd", "bin", "cue", "zip", "7z", "cso", "zso", "pbp")
            .forEach { createFile(root, "Unsorted/Region/Game.$it") }

        assertEquals(emptyList<String>(), scanner.scanRomSystems(root.path))
    }

    @Test
    fun ambiguousFormatsUseOnlyNearestRecognizedFolderContext() {
        val root = tempFolder.newFolder("ROMs")
        listOf(
            "Collection/PlayStation 2/Region/Game.ISO",
            "Collection/PS1/Region/Game.CHD",
            "Collection/PS1/Region/Game.BIN",
            "Collection/PS1/Region/Game.CUE",
            "Collection/GBA/Region/Game.ZIP",
            "Collection/SNES/Region/Game.7Z",
            "Collection/Wii/PSP/Region/Game.iso",
        ).forEach { createFile(root, it) }

        assertEquals(
            listOf("gba", "ps2", "psp", "psx", "snes"),
            scanner.scanRomSystems(root.path),
        )
    }

    @Test
    fun uniqueExtensionOverridesMisleadingSystemFolder() {
        val root = tempFolder.newFolder("ROMs")
        createFile(root, "PS2/Misfiled/Game.nds")

        assertEquals(listOf("nds"), scanner.scanRomSystems(root.path))
    }

    @Test
    fun dolphinOnlyFormatsWithoutContextReturnBothCandidatesForOneEmulator() {
        for (extension in listOf("RVZ", "WIA", "GCZ")) {
            val root = tempFolder.newFolder()
            createFile(root, "Unsorted/Game.$extension")

            assertEquals(listOf("gc", "wii"), scanner.scanRomSystems(root.path))
        }
    }

    @Test
    fun sharedSpecializedFormatsRequireCompatibleNearestSystemContext() {
        val root = tempFolder.newFolder("ROMs")
        listOf(
            "GameCube/Europe/Game.RVZ",
            "Wii/Japan/Game.WIA",
            "Wii/Japan/Another.GCZ",
            "PSP/Game.CSO",
            "PS2/Game.ZSO",
            "PS1/Game.PBP",
            "Dreamcast/Game.CDI",
            "PS Vita/Game.VPK",
            "Amiga/Game.ADF",
            "Genesis/Game.MD",
        ).forEach { createFile(root, it) }
        assertEquals(
            listOf("amiga", "dreamcast", "gc", "genesis", "ps2", "psp", "psvita", "psx", "wii"),
            scanner.scanRomSystems(root.path),
        )

        val incompatibleRoot = tempFolder.newFolder("OtherROMs")
        createFile(incompatibleRoot, "PS2/Game.rvz")
        createFile(incompatibleRoot, "GameCube/Game.cso")
        createFile(incompatibleRoot, "Wii/GameCube/SNES/Game.rvz")
        assertEquals(emptyList<String>(), scanner.scanRomSystems(incompatibleRoot.path))
    }

    @Test
    fun sharedPackagesAndDiscImagesRequireSupportedSystemContext() {
        for ((extension, system) in listOf(
            "pkg" to "ps3",
            "pkg" to "psvita",
            "img" to "psx",
            "img" to "ps2",
            "ccd" to "saturn",
            "ccd" to "segacd",
        )) {
            val root = tempFolder.newFolder()
            createFile(root, "$system/Game.${extension.uppercase(Locale.ROOT)}")
            assertEquals(listOf(system), scanner.scanRomSystems(root.path))
        }

        val unrelated = tempFolder.newFolder()
        createFile(unrelated, "Unsorted/Installer.pkg")
        createFile(unrelated, "Unsorted/Disk.img")
        createFile(unrelated, "GBA/Game.pkg")
        createFile(unrelated, "Wii/Game.ccd")
        assertEquals(emptyList<String>(), scanner.scanRomSystems(unrelated.path))
    }

    @Test
    fun selectedSystemRootProvidesContextButItsAncestorsDoNot() {
        val parent = tempFolder.newFolder("PS1")
        val root = File(parent, "Unsorted").apply { mkdir() }
        createFile(root, "Game.bin")

        assertEquals(emptyList<String>(), scanner.scanRomSystems(root.path))
        assertEquals(listOf("psx"), scanner.scanRomSystems(parent.path))
    }

    @Test
    fun explicitlySelectedExcludedDirectoryDoesNotCount() {
        val root = tempFolder.newFolder("BIOS")
        createFile(root, "Game.gba")

        assertEquals(emptyList<String>(), scanner.scanRomSystems(root.path))
    }

    @Test(timeout = 5000)
    fun skipsChildSymlinkLoopsEscapesAndLinksIntoExcludedDirectories() {
        val root = tempFolder.newFolder("ROMs")
        val outside = tempFolder.newFolder("ROMs-outside")
        val externalRom = createFile(outside, "Game.nds")
        val bios = requireNotNull(createFile(root, "BIOS/Game.gba").parentFile)
        createFile(root, "Game.nes")
        Files.createSymbolicLink(File(root, "loop").toPath(), root.toPath())
        Files.createSymbolicLink(File(root, "escape").toPath(), outside.toPath())
        Files.createSymbolicLink(File(root, "external.nds").toPath(), externalRom.toPath())
        Files.createSymbolicLink(File(root, "GBA").toPath(), bios.toPath())
        Files.createSymbolicLink(File(root, "missing.gba").toPath(), File(root, "missing").toPath())
        Files.createSymbolicLink(File(root, "self").toPath(), File(root, "self").toPath())

        assertEquals(listOf("nes"), scanner.scanRomSystems(root.path))
    }

    @Test
    fun supportsExplicitlySelectedRootSymlink() {
        val actualRoot = tempFolder.newFolder("actual-roms")
        createFile(actualRoot, "Unsorted/Game.gba")
        val linkedRoot = File(tempFolder.root, "linked-roms")
        Files.createSymbolicLink(linkedRoot.toPath(), actualRoot.toPath())

        assertEquals(listOf("gba"), scanner.scanRomSystems(linkedRoot.path))
    }

    @Test
    fun missingOrNonDirectoryRootThrowsInsteadOfReturningNoSystems() {
        assertThrows(IOException::class.java) {
            scanner.scanRomSystems(File(tempFolder.root, "missing").path)
        }
        val rootFile = tempFolder.newFile("not-a-directory")
        assertThrows(IOException::class.java) {
            scanner.scanRomSystems(rootFile.path)
        }
        assertThrows(IllegalArgumentException::class.java) {
            scanner.scanRomSystems("   ")
        }
    }

    @Test
    fun unreadableRootThrowsInsteadOfReturningNoSystems() {
        val root = tempFolder.newFolder("unreadable")
        assertTrue(root.setReadable(false, false))
        try {
            assumeFalse("Privileged test process can still read directory", root.canRead())
            assertThrows(IOException::class.java) { scanner.scanRomSystems(root.path) }
        } finally {
            root.setReadable(true, false)
        }
    }

    @Test
    fun unreadableSubdirectoryDoesNotReturnPartialSuccess() {
        val root = tempFolder.newFolder("ROMs")
        createFile(root, "Game.gba")
        val unreadable = File(root, "Unsorted").apply { mkdir() }
        assertTrue(unreadable.setReadable(false, false))
        try {
            assumeFalse("Privileged test process can still read directory", unreadable.canRead())
            assertThrows(IOException::class.java) { scanner.scanRomSystems(root.path) }
        } finally {
            unreadable.setReadable(true, false)
        }
    }
}

private fun createFile(root: File, path: String): File =
    File(root, path).apply {
        parentFile?.mkdirs()
        writeText("test fixture")
    }
