package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.ROM_SYSTEM_BY_EXTENSION
import dev.anais.tshop.autoconfig.RomScanner
import dev.anais.tshop.autoconfig.StagedFile
import dev.anais.tshop.autoconfig.SystemId
import org.json.JSONObject
import java.io.File

internal const val PLAYLIST_DIR = "/storage/emulated/0/RetroArch/playlists"

private data class Playlist(
    val database: String,
    val core: String,
    val displayName: String,
    val extensions: String,
) {
    val accepted = extensions.split('|').toSet()
}

// Refresh matches the .info display_name, not the shorter core/remap name.
private const val GENESIS = "Sega - MS/GG/MD/CD (Genesis Plus GX)"
private const val PCE = "NEC - PC Engine / SuperGrafx / CD (Beetle PCE)"
private const val GB = "Nintendo - Game Boy / Color (Gambatte)"
private val arcade = Playlist("FBNeo - Arcade Games", "fbneo", "Arcade (FinalBurn Neo)", "zip|7z")
private val playlists = mapOf(
    SystemId.NES to Playlist("Nintendo - Nintendo Entertainment System", "nestopia", "Nintendo - NES / Famicom (Nestopia)", "nes|fds|unf|unif|zip|7z"),
    SystemId.SNES to Playlist("Nintendo - Super Nintendo Entertainment System", "snes9x", "Nintendo - SNES / SFC (Snes9x)", "sfc|smc|fig|swc|zip|7z"),
    SystemId.N64 to Playlist("Nintendo - Nintendo 64", "mupen64plus_next_gles3", "Nintendo - Nintendo 64 (Mupen64Plus-Next GLES3)", "n64|z64|v64|zip|7z"),
    SystemId.GB to Playlist("Nintendo - Game Boy", "gambatte", GB, "gb|dmg|zip|7z"),
    SystemId.GBC to Playlist("Nintendo - Game Boy Color", "gambatte", GB, "gbc|zip|7z"),
    SystemId.GBA to Playlist("Nintendo - Game Boy Advance", "mgba", "Nintendo - Game Boy Advance (mGBA)", "gba|agb|zip|7z"),
    SystemId.NDS to Playlist("Nintendo - Nintendo DS", "melondsds", "Nintendo - DS (melonDS DS)", "nds|dsi|ids|zip|7z"),
    SystemId.VIRTUALBOY to Playlist("Nintendo - Virtual Boy", "mednafen_vb", "Nintendo - Virtual Boy (Beetle VB)", "vb|vboy|zip|7z"),
    SystemId.GENESIS to Playlist("Sega - Mega Drive - Genesis", "genesis_plus_gx", GENESIS, "gen|md|smd|bin|zip|7z"),
    SystemId.MASTERSYSTEM to Playlist("Sega - Master System - Mark III", "genesis_plus_gx", GENESIS, "sms|zip|7z"),
    SystemId.GAMEGEAR to Playlist("Sega - Game Gear", "genesis_plus_gx", GENESIS, "gg|zip|7z"),
    SystemId.SEGACD to Playlist("Sega - Mega-CD - Sega CD", "genesis_plus_gx", GENESIS, "cue|iso|chd|m3u"),
    SystemId.SEGA32X to Playlist("Sega - 32X", "picodrive", "Sega - MS/GG/MD/CD/32X (PicoDrive)", "32x|bin|zip|7z"),
    SystemId.SATURN to Playlist("Sega - Saturn", "mednafen_saturn", "Sega - Saturn (Beetle Saturn)", "cue|ccd|chd|toc|m3u"),
    SystemId.DREAMCAST to Playlist("Sega - Dreamcast", "flycast", "Sega - Dreamcast/Naomi (Flycast)", "gdi|cdi|cue|chd|m3u"),
    SystemId.PSX to Playlist("Sony - PlayStation", "swanstation", "Sony - PlayStation (SwanStation)", "cue|chd|iso|pbp|img|m3u"),
    SystemId.PCENGINE to Playlist("NEC - PC Engine - TurboGrafx 16", "mednafen_pce", PCE, "pce|sgx|zip|7z"),
    SystemId.PCENGINECD to Playlist("NEC - PC Engine CD - TurboGrafx-CD", "mednafen_pce", PCE, "chd|cue|ccd|toc|m3u"),
    SystemId.ARCADE to arcade,
    SystemId.FBNEO to arcade,
    SystemId.NEOGEO to Playlist("SNK - Neo Geo", "fbneo", "Arcade (FinalBurn Neo)", "zip|7z"),
    SystemId.MAME to Playlist("MAME 2003-Plus", "mame2003_plus", "Arcade (MAME 2003-Plus)", "zip"),
    SystemId.DOS to Playlist("DOS", "dosbox_pure", "DOS (DOSBox-Pure)", "zip|dosz|iso|chd|cue|m3u"),
    SystemId.AMIGA to Playlist("Commodore - Amiga", "puae", "Commodore - Amiga (PUAE)", "adf|adz|dms|ipf|hdf|lha|m3u|zip|7z"),
    SystemId.SCUMMVM to Playlist("ScummVM", "scummvm", "ScummVM", "scummvm"),
    SystemId.ATARI2600 to Playlist("Atari - 2600", "stella", "Atari - 2600 (Stella)", "a26|bin|zip|7z"),
    SystemId.THREE_DO to Playlist("The 3DO Company - 3DO", "opera", "The 3DO Company - 3DO (Opera)", "iso|chd|cue"),
)

internal fun stageRetroArchPlaylists(romsRoot: String, stageDir: File): List<StagedFile> {
    val games = mutableMapOf<Playlist, MutableList<File>>()
    val directories = mutableMapOf<Playlist, MutableSet<File>>()
    RomScanner().visitFiles(romsRoot) { file, folderSystem, directory ->
        val extension = file.extension.lowercase()
        val system = ROM_SYSTEM_BY_EXTENSION[extension] ?: folderSystem
        val playlist = playlists[system] ?: return@visitFiles
        if (extension !in playlist.accepted) return@visitFiles
        games.getOrPut(playlist) { mutableListOf() }.add(file)
        if (system == folderSystem) {
            directories.getOrPut(playlist) { mutableSetOf() }.add(directory)
        }
    }

    return games.map { (playlist, files) ->
        // RetroArch stores only one refresh directory. Prefer a dedicated system
        // folder; for loose ROMs, restrict refresh to unambiguous extensions.
        val systemDir = directories[playlist]?.minByOrNull { it.path }
        val scanDir = systemDir ?: File(romsRoot).canonicalFile
        val extensions = if (systemDir != null) playlist.extensions else {
            playlist.accepted.filter { playlists[ROM_SYSTEM_BY_EXTENSION[it]] == playlist }.joinToString("|")
        }
        val name = "${playlist.database}.lpl"
        val local = File(stageDir, name)
        val corePath = "$RETROARCH_LIBRETRO_DIR${playlist.core}_libretro_android.so"
        val header = JSONObject()
            .put("version", "1.5")
            .put("default_core_path", corePath)
            .put("default_core_name", playlist.displayName)
            .put("scan_content_dir", scanDir.path)
            .put("scan_file_exts", extensions)
            .put("scan_search_recursively", true)
            .put("scan_search_archives", false)
            .put("scan_overwrite_playlist", false)
        val discs = referencedDiscs(files)
        val sorted = files.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        local.bufferedWriter().use { writer ->
            writer.write(header.toString().dropLast(1) + ",\"items\":[\n")
            var first = true
            for (file in sorted) {
                if (file in discs && !file.extension.equals("m3u", true)) continue
                if (!first) writer.write(",\n")
                first = false
                val item = JSONObject()
                    .put("path", file.path)
                    .put("label", file.nameWithoutExtension)
                    .put("core_path", corePath)
                    .put("core_name", playlist.displayName)
                    .put("crc32", "00000000|crc")
                    .put("db_name", name)
                writer.write(item.toString())
            }
            writer.write("\n]}\n")
        }
        StagedFile(local, "$PLAYLIST_DIR/$name", "0660", skipIfExists = true)
    }
}

private fun referencedDiscs(files: List<File>): Set<File> = buildSet {
    for (file in files) {
        if (!file.extension.equals("m3u", true) || file.length() > 1024 * 1024) continue
        file.useLines { lines ->
            for (line in lines) {
                val path = line.removePrefix("\uFEFF").trim().replace('\\', '/')
                if (path.isNotEmpty() && !path.startsWith('#')) {
                    add(file.resolveSibling(path).normalize())
                }
            }
        }
    }
}
