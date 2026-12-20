package dev.anais.tshop.autoconfig

import java.io.File
import java.util.Locale

private const val BIOS_DIRECTORY_NAME = "bios"
private const val NDS_BIOS7_NAME = "bios7.bin"
private const val NDS_BIOS9_NAME = "bios9.bin"
private const val NDS_FIRMWARE_NAME = "firmware.bin"
private const val DREAMCAST_BOOT_NAME = "dc_boot.bin"
private const val DREAMCAST_FLASH_NAME = "dc_flash.bin"
private const val SWITCH_PROD_KEYS_NAME = "prod.keys"
private const val SWITCH_TITLE_KEYS_NAME = "title.keys"
private const val WIIU_KEYS_NAME = "keys.txt"
private const val GBA_BIOS_NAME = "gba_bios.bin"

private val PS1_BIOS_CANDIDATES: Array<String> = arrayOf(
    "scph5501.bin",
    "scph5500.bin",
    "scph5502.bin",
    "scph1001.bin",
)

private val SATURN_BIOS_CANDIDATES: Array<String> = arrayOf(
    "sega_101.bin",
    "mpr-17933.bin",
)

/**
 * Matches PS2 BIOS filenames (`SCPH-39001.bin`, `SCPH70012.bin`, `ps2_bios.bin`)
 * while excluding 4-digit PS1 BIOS files (`scph5501.bin`, `scph1001.bin`).
 */
private val PS2_BIOS_FILENAME_REGEX = Regex("^(?:scph[-_]?\\d{5}.*|ps2_.*)\\.bin$")

/** Complete set of Nintendo DS BIOS and firmware files required for custom BIOS mode. */
data class NdsBiosSet(
    val bios7: File,
    val bios9: File,
    val firmware: File,
)

/** Dreamcast BIOS boot ROM with optional flash NVRAM image. */
data class DreamcastBios(
    val boot: File,
    val flash: File?,
)

/** Nintendo Switch decryption key files (`prod.keys` and optional `title.keys`). */
data class SwitchKeys(
    val prodKeys: File,
    val titleKeys: File?,
)

/**
 * Discovers user-supplied BIOS and key files in `<ROMs>/bios` with fallback
 * to a sibling `<ROMs-parent>/BIOS` directory.
 *
 * Strictly silent when files or directories are missing — never throws.
 */
class BiosScanner(
    private val romsRootPath: String,
) {
    /** Returns the highest-priority existing BIOS directory, or `null` if none exists. */
    fun findBiosDirectory(): File? = allBiosDirectories().firstOrNull()

    /**
     * Returns all existing BIOS search directories in priority order:
     * 1. `<ROMs>/bios` (case-insensitive)
     * 2. `<ROMs-parent>/BIOS` (case-insensitive sibling fallback)
     */
    fun allBiosDirectories(): List<File> =
        runCatching {
            if (romsRootPath.isBlank()) {
                return@runCatching emptyList()
            }
            val romsRoot = File(romsRootPath)
            val result = mutableListOf<File>()
            val seenPaths = LinkedHashSet<String>()

            findCaseInsensitiveChildDir(romsRoot, BIOS_DIRECTORY_NAME)?.let { dir ->
                val key = canonicalKey(dir)
                if (seenPaths.add(key)) {
                    result.add(dir)
                }
            }

            val parentDir = romsRoot.parentFile
            if (parentDir != null) {
                val romsKey = canonicalKey(romsRoot)
                findCaseInsensitiveChildDir(parentDir, BIOS_DIRECTORY_NAME)?.let { sibling ->
                    val key = canonicalKey(sibling)
                    if (key != romsKey && seenPaths.add(key)) {
                        result.add(sibling)
                    }
                }
            }

            result
        }.getOrDefault(emptyList())

    /**
     * Searches BIOS directories in priority order for any filename in
     * [exactNames] (case-insensitive) and returns the first match.
     */
    fun findFile(vararg exactNames: String): File? {
        if (exactNames.isEmpty()) {
            return null
        }
        return runCatching {
            val wantedLower = exactNames.map { it.lowercase(Locale.ROOT) }
            for (dir in allBiosDirectories()) {
                val filesByLowerName = indexRegularFiles(dir)
                for (candidate in wantedLower) {
                    val match = filesByLowerName[candidate]
                    if (match != null) {
                        return@runCatching match
                    }
                }
            }
            null
        }.getOrNull()
    }

    /**
     * Returns all regular files across BIOS directories (in priority order)
     * whose filename matches [predicate].
     */
    fun findMatching(predicate: (String) -> Boolean): List<File> =
        runCatching {
            val matches = mutableListOf<File>()
            val seenPaths = LinkedHashSet<String>()
            for (dir in allBiosDirectories()) {
                val files =
                    dir.listFiles()
                        .orEmpty()
                        .filter { it.isFile }
                        .sortedWith(
                            compareBy<File>(
                                { it.name.lowercase(Locale.ROOT) },
                                { it.name },
                            ),
                        )
                for (file in files) {
                    if (predicate(file.name) && seenPaths.add(canonicalKey(file))) {
                        matches.add(file)
                    }
                }
            }
            matches
        }.getOrDefault(emptyList())

    fun findPs2Bios(): File? =
        findMatching { name ->
            PS2_BIOS_FILENAME_REGEX.matches(name.lowercase(Locale.ROOT))
        }.firstOrNull()

    fun findNdsBiosSet(): NdsBiosSet? {
        val bios7 = findFile(NDS_BIOS7_NAME) ?: return null
        val bios9 = findFile(NDS_BIOS9_NAME) ?: return null
        val firmware = findFile(NDS_FIRMWARE_NAME) ?: return null
        return NdsBiosSet(bios7 = bios7, bios9 = bios9, firmware = firmware)
    }

    fun findDreamcastBios(): DreamcastBios? {
        val boot = findFile(DREAMCAST_BOOT_NAME) ?: return null
        val flash = findFile(DREAMCAST_FLASH_NAME)
        return DreamcastBios(boot = boot, flash = flash)
    }

    fun findSwitchKeys(): SwitchKeys? {
        val prodKeys = findFile(SWITCH_PROD_KEYS_NAME) ?: return null
        val titleKeys = findFile(SWITCH_TITLE_KEYS_NAME)
        return SwitchKeys(prodKeys = prodKeys, titleKeys = titleKeys)
    }

    fun findWiiUKeys(): File? = findFile(WIIU_KEYS_NAME)

    fun findGbaBios(): File? = findFile(GBA_BIOS_NAME)

    fun findPs1Bios(): File? = findFile(*PS1_BIOS_CANDIDATES)

    fun findSaturnBios(): File? = findFile(*SATURN_BIOS_CANDIDATES)
}

private fun findCaseInsensitiveChildDir(parent: File, childName: String): File? {
    if (!parent.exists() || !parent.isDirectory) {
        return null
    }
    val children = parent.listFiles()
    if (children != null) {
        val exact = children.firstOrNull { it.isDirectory && it.name == childName }
        if (exact != null) {
            return exact
        }
        return children
            .filter { it.isDirectory && it.name.equals(childName, ignoreCase = true) }
            .sortedBy { it.name }
            .firstOrNull()
    }
    val direct = File(parent, childName)
    return direct.takeIf { it.exists() && it.isDirectory }
}

private fun indexRegularFiles(dir: File): Map<String, File> {
    val map = LinkedHashMap<String, File>()
    val files =
        dir.listFiles()
            .orEmpty()
            .filter { it.isFile }
            .sortedBy { it.name }
    for (file in files) {
        val key = file.name.lowercase(Locale.ROOT)
        if (!map.containsKey(key)) {
            map[key] = file
        }
    }
    return map
}

private fun canonicalKey(file: File): String =
    runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
