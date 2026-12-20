package dev.anais.tshop.autoconfig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BiosScannerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun prefersRomsBiosOverSiblingFallbackAndMatchesCaseInsensitively() {
        val root = tempFolder.newFolder("sd_root")
        val roms = File(root, "ROMs").apply { mkdir() }
        val primaryBios = File(roms, "bios").apply { mkdir() }
        val siblingBios = File(root, "BIOS").apply { mkdir() }

        val primaryGba = File(primaryBios, "GBA_BIOS.BIN").apply { writeText("primary") }
        File(siblingBios, "gba_bios.bin").apply { writeText("sibling") }
        val siblingWiiU = File(siblingBios, "KEYS.TXT").apply { writeText("wiiu") }

        val scanner = BiosScanner(roms.absolutePath)
        assertEquals(primaryBios.absolutePath, scanner.findBiosDirectory()?.absolutePath)
        assertEquals(
            listOf(primaryBios.absolutePath, siblingBios.absolutePath),
            scanner.allBiosDirectories().map { it.absolutePath },
        )

        // Primary <ROMs>/bios wins when present in both directories.
        assertEquals(primaryGba.absolutePath, scanner.findGbaBios()?.absolutePath)
        // Sibling <ROMs-parent>/BIOS still satisfies files missing from <ROMs>/bios.
        assertEquals(siblingWiiU.absolutePath, scanner.findWiiUKeys()?.absolutePath)
    }

    @Test
    fun fallsBackToSiblingBiosDirectoryWhenRomsBiosIsAbsent() {
        val root = tempFolder.newFolder("sd_sibling_only")
        val roms = File(root, "ROMs").apply { mkdir() }
        val siblingBios = File(root, "BIOS").apply { mkdir() }
        val saturn = File(siblingBios, "SEGA_101.BIN").apply { writeText("saturn") }

        val scanner = BiosScanner(roms.absolutePath)
        assertEquals(siblingBios.absolutePath, scanner.findBiosDirectory()?.absolutePath)
        assertEquals(saturn.absolutePath, scanner.findSaturnBios()?.absolutePath)
    }

    @Test
    fun typedHelpersMatchExpectedFilesAndDistinguishPs1FromPs2() {
        val roms = tempFolder.newFolder("roms_typed")
        val bios = File(roms, "bios").apply { mkdir() }

        // Only PS1 BIOS present -> PS2 finder must NOT match 4-digit scph5501.bin.
        val ps1 = File(bios, "scph5501.bin").apply { writeText("ps1") }
        val scanner = BiosScanner(roms.absolutePath)
        assertEquals(ps1.absolutePath, scanner.findPs1Bios()?.absolutePath)
        assertNull(scanner.findPs2Bios())

        // Adding 5-digit PS2 BIOS matches findPs2Bios.
        val ps2 = File(bios, "SCPH-39001.BIN").apply { writeText("ps2") }
        assertEquals(ps2.absolutePath, scanner.findPs2Bios()?.absolutePath)

        // NDS requires all 3 files.
        val bios7 = File(bios, "bios7.bin").apply { writeText("7") }
        val bios9 = File(bios, "BIOS9.BIN").apply { writeText("9") }
        assertNull(scanner.findNdsBiosSet())
        val firmware = File(bios, "firmware.bin").apply { writeText("fw") }
        val ndsSet = scanner.findNdsBiosSet()
        assertNotNull(ndsSet)
        assertEquals(bios7.absolutePath, ndsSet!!.bios7.absolutePath)
        assertEquals(bios9.absolutePath, ndsSet.bios9.absolutePath)
        assertEquals(firmware.absolutePath, ndsSet.firmware.absolutePath)

        // Dreamcast: boot required, flash optional.
        assertNull(scanner.findDreamcastBios())
        val dcBoot = File(bios, "DC_BOOT.BIN").apply { writeText("boot") }
        val dcBootOnly = scanner.findDreamcastBios()
        assertNotNull(dcBootOnly)
        assertEquals(dcBoot.absolutePath, dcBootOnly!!.boot.absolutePath)
        assertNull(dcBootOnly.flash)
        val dcFlash = File(bios, "dc_flash.bin").apply { writeText("flash") }
        assertEquals(dcFlash.absolutePath, scanner.findDreamcastBios()!!.flash?.absolutePath)

        // Switch keys: prod.keys required, title.keys optional.
        assertNull(scanner.findSwitchKeys())
        val prodKeys = File(bios, "prod.keys").apply { writeText("prod") }
        val prodOnly = scanner.findSwitchKeys()
        assertNotNull(prodOnly)
        assertEquals(prodKeys.absolutePath, prodOnly!!.prodKeys.absolutePath)
        assertNull(prodOnly.titleKeys)
        val titleKeys = File(bios, "TITLE.KEYS").apply { writeText("title") }
        assertEquals(titleKeys.absolutePath, scanner.findSwitchKeys()!!.titleKeys?.absolutePath)
    }

    @Test
    fun missingDirectoriesAndBlankPathsAreSilentlyIgnored() {
        val missingScanner = BiosScanner(File(tempFolder.root, "does-not-exist/ROMs").absolutePath)
        assertNull(missingScanner.findBiosDirectory())
        assertTrue(missingScanner.allBiosDirectories().isEmpty())
        assertNull(missingScanner.findFile("gba_bios.bin"))
        assertTrue(missingScanner.findMatching { true }.isEmpty())
        assertNull(missingScanner.findPs2Bios())
        assertNull(missingScanner.findNdsBiosSet())
        assertNull(missingScanner.findDreamcastBios())
        assertNull(missingScanner.findSwitchKeys())
        assertNull(missingScanner.findWiiUKeys())
        assertNull(missingScanner.findGbaBios())
        assertNull(missingScanner.findPs1Bios())
        assertNull(missingScanner.findSaturnBios())

        val blankScanner = BiosScanner("   ")
        assertNull(blankScanner.findBiosDirectory())
        assertNull(blankScanner.findPs1Bios())
    }
}
