package dev.anais.tshop.autoconfig

import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import java.util.Locale

// Only extensions specific to a supported system belong here. In particular,
// ISO/CHD/BIN and archives do not identify a console, and MD is also Markdown.
internal val ROM_SYSTEM_BY_EXTENSION: Map<String, SystemId> = mapOf(
    "3ds" to SystemId.N3DS,
    "cci" to SystemId.N3DS,
    "cxi" to SystemId.N3DS,
    "cia" to SystemId.N3DS,
    "nds" to SystemId.NDS,
    "gba" to SystemId.GBA,
    "agb" to SystemId.GBA,
    "gb" to SystemId.GB,
    "gbc" to SystemId.GBC,
    "nes" to SystemId.NES,
    "fds" to SystemId.NES,
    "unf" to SystemId.NES,
    "unif" to SystemId.NES,
    "sfc" to SystemId.SNES,
    "smc" to SystemId.SNES,
    "n64" to SystemId.N64,
    "z64" to SystemId.N64,
    "v64" to SystemId.N64,
    "gen" to SystemId.GENESIS,
    "smd" to SystemId.GENESIS,
    "sms" to SystemId.MASTERSYSTEM,
    "gg" to SystemId.GAMEGEAR,
    "32x" to SystemId.SEGA32X,
    "vb" to SystemId.VIRTUALBOY,
    "vboy" to SystemId.VIRTUALBOY,
    "pce" to SystemId.PCENGINE,
    "a26" to SystemId.ATARI2600,
    "gdi" to SystemId.DREAMCAST,
    "gcm" to SystemId.GC,
    "wbfs" to SystemId.WII,
    "wud" to SystemId.WIIU,
    "wux" to SystemId.WIIU,
    "wua" to SystemId.WIIU,
    "rpx" to SystemId.WIIU,
    "nsp" to SystemId.SWITCH,
    "nsz" to SystemId.SWITCH,
    "xci" to SystemId.SWITCH,
    "xcz" to SystemId.SWITCH,
    "p8" to SystemId.PICO8,
    "scummvm" to SystemId.SCUMMVM,
    "xbe" to SystemId.XBOX,
    "xex" to SystemId.XBOX360,
)

private val CONTEXT_ONLY_ROM_EXTENSIONS: Set<String> = setOf(
    "iso", "chd", "bin", "cue", "zip", "7z",
)

// Dolphin-only containers identify the same emulator even without a folder.
// Return both candidate systems in that case; the installer deduplicates apps.
private val DOLPHIN_ROM_EXTENSIONS: Set<String> = setOf("rvz", "wia", "gcz")
private val DOLPHIN_SYSTEMS: Set<SystemId> = setOf(SystemId.GC, SystemId.WII)

// Other shared formats require a compatible *nearest* system folder. Never
// guess both PSP and PS2 from CSO, or guess from a generic archive or ISO.
private val CONTEXT_SYSTEMS_BY_EXTENSION: Map<String, Set<SystemId>> = mapOf(
    "rvz" to DOLPHIN_SYSTEMS,
    "wia" to DOLPHIN_SYSTEMS,
    "gcz" to DOLPHIN_SYSTEMS,
    "cso" to setOf(SystemId.PSP, SystemId.PS2),
    "zso" to setOf(SystemId.PSP, SystemId.PS2),
    "pbp" to setOf(SystemId.PSP, SystemId.PSX),
    "cdi" to setOf(SystemId.DREAMCAST, SystemId.SATURN, SystemId.PSX),
    "img" to setOf(SystemId.PSX, SystemId.PS2, SystemId.SATURN, SystemId.SEGACD),
    "ccd" to setOf(SystemId.PSX, SystemId.SATURN, SystemId.SEGACD),
    "pkg" to setOf(SystemId.PS3, SystemId.PSVITA),
    "md" to setOf(SystemId.GENESIS),
    "adf" to setOf(SystemId.AMIGA),
    "adz" to setOf(SystemId.AMIGA),
    "dms" to setOf(SystemId.AMIGA),
    "ipf" to setOf(SystemId.AMIGA),
    "vpk" to setOf(SystemId.PSVITA),
)

private val ROM_SYSTEM_BY_DIRECTORY: Map<String, SystemId> = buildMap {
    for (system in SystemId.entries) {
        put(system.canonicalDir.lowercase(Locale.ROOT), system)
        for (alias in system.aliases) {
            put(alias.lowercase(Locale.ROOT), system)
        }
    }
}

private val IGNORED_ROM_DIRECTORIES: Set<String> = setOf(
    "bios", "firmware", "save", "saves", "savedata", "savestate", "savestates",
    "state", "states", "art", "artwork", "artworks", "boxart", "covers",
    "images", "media", "downloaded_media", "screenshots", "snaps",
    "thumbnails", "videos", "manuals", "metadata", "__macosx",
)

private val IGNORED_ROM_FILE_NAMES: Set<String> = setOf(
    "dc_boot.bin", "dc_flash.bin", "sega_101.bin", "mpr-17933.bin", "neogeo.zip",
    "readme.md", "license.md", "changelog.md",
)

private val BIOS_ROM_FILE_PATTERN = Regex(
    "^(?:bios[^.]*|firmware[^.]*|.+_bios|scph[-_]?\\d+[^.]*)\\.bin$",
)

private data class RomScanDirectory(
    val directory: File,
    val system: SystemId?,
    val systemDirectory: File,
)

/**
 * Detects systems from actual files, without reading ROM contents or expanding
 * archives. Unique extensions take precedence over folder names; ambiguous
 * formats use only the nearest recognized [SystemId] folder within the root.
 * Dolphin-only containers without folder context return both GC/Wii candidates.
 *
 * Empty folders, metadata and unsupported formats are not evidence of ROMs.
 * The explicitly selected root may be a symlink (e.g. Android's /sdcard), but
 * child symlinks are skipped, including in-tree links into excluded folders.
 * Unreadable directories fail the scan instead of returning partial results.
 */
class RomScanner {
    fun scanRomSystems(romsRootPath: String): List<String> {
        val detectedSystems = sortedSetOf<String>()
        visitFiles(romsRootPath) { file, system, _ ->
            for (candidate in identifyRomSystems(file.name, system)) {
                detectedSystems.add(candidate.canonicalDir)
            }
        }
        return detectedSystems.toList()
    }

    internal fun visitFiles(
        romsRootPath: String,
        visit: (File, SystemId?, File) -> Unit,
    ) {
        require(romsRootPath.isNotBlank()) { "romsRootPath must not be blank" }
        val selectedRoot = File(romsRootPath)
        val root = selectedRoot.canonicalFile
        requireReadableDirectory(root)
        if (isIgnoredRomDirectory(selectedRoot.name) || isIgnoredRomDirectory(root.name)) {
            return
        }

        val rootPrefix = root.path.trimEnd(File.separatorChar) + File.separator
        val pending = ArrayDeque<RomScanDirectory>()
        pending.add(
            RomScanDirectory(
                directory = root,
                systemDirectory = root,
                system = ROM_SYSTEM_BY_DIRECTORY[selectedRoot.name.lowercase(Locale.ROOT)],
            ),
        )
        val visitedDirectories = mutableSetOf<String>()

        while (pending.isNotEmpty()) {
            val (directory, contextSystem, systemDirectory) = pending.removeLast()
            if (!visitedDirectories.add(directory.path)) {
                continue
            }
            requireReadableDirectory(directory)
            val children = directory.listFiles()
                ?: throw IOException("Could not read ROM directory: ${directory.path}")
            for (child in children) {
                if (child.name.startsWith(".")) {
                    continue
                }
                val isDirectory = child.isDirectory
                if (isDirectory && isIgnoredRomDirectory(child.name)) {
                    continue
                }
                if (!isDirectory && !child.isFile) {
                    continue
                }
                val canonical = child.canonicalFile
                if (canonical != child.absoluteFile || !canonical.path.startsWith(rootPrefix)) {
                    continue
                }
                if (isDirectory) {
                    val system = ROM_SYSTEM_BY_DIRECTORY[child.name.lowercase(Locale.ROOT)]
                    pending.add(RomScanDirectory(
                        canonical,
                        system ?: contextSystem,
                        if (system == null) systemDirectory else canonical,
                    ))
                } else {
                    val name = child.name.lowercase(Locale.ROOT)
                    if (name !in IGNORED_ROM_FILE_NAMES && !BIOS_ROM_FILE_PATTERN.matches(name)) {
                        visit(child, contextSystem, systemDirectory)
                    }
                }
            }
        }
    }
}

private fun identifyRomSystems(fileName: String, contextSystem: SystemId?): Set<SystemId> {
    val name = fileName.lowercase(Locale.ROOT)
    // PICO-8 PNG carts are identifiable by the compound extension; ordinary
    // PNG artwork must not count, even inside a recognized system folder.
    if (name.endsWith(".p8.png")) {
        return setOf(SystemId.PICO8)
    }
    val extension = name.substringAfterLast('.', "")
    ROM_SYSTEM_BY_EXTENSION[extension]?.let { return setOf(it) }
    if (contextSystem == null) {
        return if (extension in DOLPHIN_ROM_EXTENSIONS) DOLPHIN_SYSTEMS else emptySet()
    }
    if (extension in CONTEXT_ONLY_ROM_EXTENSIONS ||
        CONTEXT_SYSTEMS_BY_EXTENSION[extension]?.contains(contextSystem) == true
    ) {
        return setOf(contextSystem)
    }
    return emptySet()
}

private fun isIgnoredRomDirectory(name: String): Boolean =
    name.startsWith(".") || name.lowercase(Locale.ROOT) in IGNORED_ROM_DIRECTORIES

private fun requireReadableDirectory(directory: File) {
    if (!directory.isDirectory || !directory.canRead() || !directory.canExecute()) {
        throw IOException("ROM directory is missing or unreadable: ${directory.path}")
    }
}
