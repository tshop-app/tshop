package dev.anais.tshop.autoconfig

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File
import java.io.IOException
import java.util.Locale

const val PRIMARY_VOLUME_ID = "primary"
const val PRIMARY_STORAGE_ROOT = "/storage/emulated/0"
private const val SDCARD_SYMLINK_ROOT = "/sdcard"
private const val PRIMARY_SELF_ROOT = "/storage/self/primary"
private const val EXTERNAL_STORAGE_TREE_PREFIX =
    "content://com.android.externalstorage.documents/tree/"
private const val MAX_DIRECTORY_NAME_LENGTH = 255
private const val HEX_DIGITS = "0123456789ABCDEF"

/**
 * Standard lowercase ES-DE folder layout plus `bios/`, created when the user
 * chooses to scaffold an empty ROMs folder.
 */
val ESDE_SCAFFOLD_FOLDERS: List<String> = listOf(
    "bios",
    "3do",
    "amiga",
    "arcade",
    "atari2600",
    "dos",
    "dreamcast",
    "fbneo",
    "gb",
    "gba",
    "gbc",
    "gc",
    "genesis",
    "gamegear",
    "mame",
    "mastersystem",
    "n3ds",
    "n64",
    "nds",
    "neogeo",
    "nes",
    "pcengine",
    "pcenginecd",
    "pico8",
    "ps2",
    "ps3",
    "psp",
    "psvita",
    "psx",
    "saturn",
    "scummvm",
    "sega32x",
    "segacd",
    "snes",
    "switch",
    "tg16",
    "tg-cd",
    "virtualboy",
    "wii",
    "wiiu",
)

/** Common ROM folder locations probed on each mounted storage volume. */
val SUGGESTED_ROM_SUBDIRS: List<String> = listOf(
    "ROMs",
    "Roms",
    "roms",
    "Games",
    "ES-DE/ROMs",
)

private val IGNORED_METADATA_EXACT_NAMES: Set<String> = setOf(
    "systeminfo.txt",
    "readme.txt",
)

/**
 * Canonical ES-DE system identifiers paired with prioritized case-insensitive
 * folder aliases accepted when inspecting existing ROM collections.
 */
enum class SystemId(
    val canonicalDir: String,
    val aliases: List<String>,
) {
    N3DS("n3ds", listOf("n3ds", "3ds", "nintendo 3ds")),
    NDS("nds", listOf("nds", "ds", "nintendo ds")),
    GC("gc", listOf("gc", "gamecube", "ngc")),
    WII("wii", listOf("wii", "nintendo wii")),
    WIIU("wiiu", listOf("wiiu", "wii u", "nintendo wii u")),
    XBOX("xbox", listOf("xbox", "microsoft xbox")),
    XBOX360("xbox360", listOf("xbox360", "xbox 360", "microsoft xbox 360")),
    PSX("psx", listOf("psx", "ps1", "playstation", "playstation 1")),
    PS2("ps2", listOf("ps2", "playstation 2")),
    PS3("ps3", listOf("ps3", "playstation 3")),
    PSP("psp", listOf("psp", "playstation portable")),
    PSVITA("psvita", listOf("psvita", "vita", "ps vita")),
    DREAMCAST("dreamcast", listOf("dreamcast", "dc")),
    SATURN("saturn", listOf("saturn", "sega saturn")),
    N64("n64", listOf("n64", "nintendo 64")),
    SWITCH("switch", listOf("switch", "nswitch", "nintendo switch")),
    GBA("gba", listOf("gba", "game boy advance")),
    GB("gb", listOf("gb", "game boy")),
    GBC("gbc", listOf("gbc", "game boy color")),
    NES("nes", listOf("nes", "fc", "famicom", "nintendo entertainment system")),
    SNES("snes", listOf("snes", "sfc", "super famicom", "super nintendo")),
    GENESIS("genesis", listOf("genesis", "megadrive", "md", "sega genesis")),
    PICO8("pico8", listOf("pico8", "pico-8")),
    ARCADE("arcade", listOf("arcade")),
    FBNEO("fbneo", listOf("fbneo", "fba")),
    MAME("mame", listOf("mame")),
    NEOGEO("neogeo", listOf("neogeo", "neo geo")),
    DOS("dos", listOf("dos", "msdos", "pc")),
    AMIGA("amiga", listOf("amiga", "commodore amiga")),
    SCUMMVM("scummvm", listOf("scummvm")),
    PCENGINE("pcengine", listOf("pcengine", "pce", "tg16", "turbografx-16")),
    PCENGINECD("pcenginecd", listOf("pcenginecd", "pcecd", "tg-cd", "tgcd", "turbografx-cd")),
    VIRTUALBOY("virtualboy", listOf("virtualboy", "vb", "virtual boy")),
    MASTERSYSTEM("mastersystem", listOf("mastersystem", "sms", "master system")),
    GAMEGEAR("gamegear", listOf("gamegear", "gg", "game gear")),
    SEGA32X("sega32x", listOf("sega32x", "32x", "sega 32x")),
    SEGACD("segacd", listOf("segacd", "megacd", "sega cd")),
    ATARI2600("atari2600", listOf("atari2600", "2600", "atari 2600")),
    THREE_DO("3do", listOf("3do")),
}

private val RECOGNIZED_SYSTEM_DIR_NAMES: Set<String> = buildSet {
    for (system in SystemId.entries) {
        add(system.canonicalDir.lowercase(Locale.ROOT))
        for (alias in system.aliases) {
            add(alias.lowercase(Locale.ROOT))
        }
    }
}

/** Mounted storage volume reported to the controller-native folder chooser. */
data class StorageVolumeInfo(
    val volumeId: String,
    val label: String,
    val rootPath: String,
    val isRemovable: Boolean,
    val suggestedRomPaths: List<String>,
) {
    fun toChannelMap(): Map<String, Any> =
        mapOf(
            "volumeId" to volumeId,
            "label" to label,
            "rootPath" to rootPath,
            "isRemovable" to isRemovable,
            "suggestedRomPaths" to suggestedRomPaths,
        )
}

/** Subdirectory entry shown in the controller-native folder chooser. */
data class DirectoryEntry(
    val name: String,
    val path: String,
    val hasRecognizedRomSubfolders: Boolean,
) {
    fun toChannelMap(): Map<String, Any> =
        mapOf(
            "name" to name,
            "path" to path,
            "hasRecognizedRomSubfolders" to hasRecognizedRomSubfolders,
        )
}

/** Resolved ROM or save subfolder with both POSIX and SAF tree URI representations. */
data class ResolvedFolder(
    val posixPath: String,
    val volumeId: String,
    val relativePath: String,
    val safTreeUri: String,
    val exists: Boolean,
)

/**
 * Enumerates Android storage volumes, scaffolds ES-DE ROM folder layouts,
 * resolves case-insensitive system folder aliases, and builds SAF tree URIs.
 */
class RomLayoutResolver {
    /**
     * Enumerates mounted primary and removable storage volumes together with
     * any pre-existing suggested ROM directories found on each volume.
     */
    fun detectStorageVolumes(context: Context): List<StorageVolumeInfo> {
        val storageManager =
            context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        val discovered = mutableListOf<StorageVolumeInfo>()
        val seenVolumeIds = LinkedHashSet<String>()

        val volumes = storageManager?.storageVolumes.orEmpty()
        for (volume in volumes) {
            if (volume.state != Environment.MEDIA_MOUNTED) {
                continue
            }
            val isPrimary = volume.isPrimary
            val volumeId =
                if (isPrimary) {
                    PRIMARY_VOLUME_ID
                } else {
                    volume.uuid?.takeIf { it.isNotBlank() } ?: continue
                }
            if (!seenVolumeIds.add(volumeId)) {
                continue
            }
            val rootDir =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    volume.directory
                } else {
                    null
                }
            val rootPath =
                rootDir?.absolutePath
                    ?: if (isPrimary) PRIMARY_STORAGE_ROOT else "/storage/$volumeId"
            val label =
                runCatching { volume.getDescription(context) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: if (isPrimary) "Internal storage" else volumeId
            discovered.add(
                StorageVolumeInfo(
                    volumeId = volumeId,
                    label = label,
                    rootPath = rootPath,
                    isRemovable = volume.isRemovable,
                    suggestedRomPaths = findSuggestedRomPaths(File(rootPath)),
                ),
            )
        }

        if (discovered.isEmpty()) {
            val fallbackRoot = File(PRIMARY_STORAGE_ROOT)
            if (fallbackRoot.exists() && fallbackRoot.isDirectory) {
                discovered.add(
                    StorageVolumeInfo(
                        volumeId = PRIMARY_VOLUME_ID,
                        label = "Internal storage",
                        rootPath = fallbackRoot.absolutePath,
                        isRemovable = false,
                        suggestedRomPaths = findSuggestedRomPaths(fallbackRoot),
                    ),
                )
            }
        }

        return discovered
    }

    /**
     * Lists non-hidden direct subdirectories under [path] sorted
     * case-insensitively, annotating whether each contains recognized ROM
     * system subfolders.
     */
    fun listDirectory(path: String): List<DirectoryEntry> {
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory) {
            return emptyList()
        }
        val children = dir.listFiles() ?: return emptyList()
        return children
            .asSequence()
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedWith(
                compareBy<File>(
                    { it.name.lowercase(Locale.ROOT) },
                    { it.name },
                ),
            )
            .map { child ->
                DirectoryEntry(
                    name = child.name,
                    path = child.absolutePath,
                    hasRecognizedRomSubfolders = hasRecognizedRomSubfolders(child),
                )
            }
            .toList()
    }

    /**
     * Checks every direct entry, including loose files and hidden entries.
     * Missing, non-directory, or unreadable paths fail instead of appearing empty.
     */
    fun isDirectoryEmpty(path: String): Boolean {
        requireValidPath(path)
        val dir = File(path)
        if (!dir.isDirectory) {
            throw IOException("Directory does not exist or is not accessible: $path")
        }
        val entries = dir.list() ?: throw IOException("Failed to read directory: $path")
        return entries.isEmpty()
    }

    /**
     * Creates a direct child directory named [name] under [parentPath]
     * (idempotent when it already exists as a directory) and returns its
     * absolute POSIX path.
     */
    fun createDirectory(parentPath: String, name: String): String {
        requireValidPath(parentPath)
        validateDirectoryName(name)

        val parent = File(parentPath)
        require(parent.exists() && parent.isDirectory) {
            "Parent directory does not exist: $parentPath"
        }

        val target = File(parent, name)
        if (target.exists()) {
            require(target.isDirectory) {
                "Target path already exists and is not a directory: ${target.absolutePath}"
            }
            return target.absolutePath
        }
        if (!target.mkdir() && !target.isDirectory) {
            throw IOException("Failed to create directory: ${target.absolutePath}")
        }
        return target.absolutePath
    }

    /**
     * Creates the standard ES-DE subfolder tree plus `bios/` inside
     * [romsRootPath] and returns the number of newly created directories.
     */
    fun scaffoldRomsFolder(romsRootPath: String): Int {
        requireValidPath(romsRootPath)
        val root = File(romsRootPath)
        if (!root.exists() && !root.mkdirs() && !root.isDirectory) {
            throw IOException("Failed to create ROMs root directory: $romsRootPath")
        }
        require(root.isDirectory) {
            "ROMs root path is not a directory: $romsRootPath"
        }

        val existingLower =
            root.listFiles()
                .orEmpty()
                .map { it.name.lowercase(Locale.ROOT) }
                .toMutableSet()

        var createdCount = 0
        for (folder in ESDE_SCAFFOLD_FOLDERS) {
            val lower = folder.lowercase(Locale.ROOT)
            if (lower in existingLower) {
                continue
            }
            val child = File(root, folder)
            if (!child.exists() && child.mkdir()) {
                createdCount++
                existingLower.add(lower)
            }
        }
        return createdCount
    }

    /**
     * Returns `true` when [dir] directly contains at least one recognized
     * system ROM subfolder (excluding `bios/` alone).
     */
    fun hasRecognizedRomSubfolders(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) {
            return false
        }
        val children = dir.listFiles() ?: return false
        return children.any { child ->
            child.isDirectory &&
                !child.name.startsWith(".") &&
                child.name.lowercase(Locale.ROOT) in RECOGNIZED_SYSTEM_DIR_NAMES
        }
    }

    /**
     * Builds an Android `ExternalStorageProvider` SAF tree URI for [volumeId]
     * and [relativePath] using pure Kotlin RFC 3986 path-segment encoding.
     */
    fun buildSafTreeUri(volumeId: String, relativePath: String): String {
        val trimmedVolume = volumeId.trim().trimEnd(':')
        require(trimmedVolume.isNotEmpty()) { "volumeId must not be blank" }
        val normalizedRel = normalizeRelativePath(relativePath)
        val docId =
            if (normalizedRel.isEmpty()) {
                "$trimmedVolume:"
            } else {
                "$trimmedVolume:$normalizedRel"
            }
        return "$EXTERNAL_STORAGE_TREE_PREFIX${percentEncodePathSegment(docId)}"
    }

    /**
     * Computes the volume-relative path from [volumeRootPath] to [targetPath].
     */
    fun computeRelativePath(volumeRootPath: String, targetPath: String): String {
        val normalizedRoot = normalizePosixPath(volumeRootPath)
        val normalizedTarget = normalizePosixPath(targetPath)
        if (normalizedTarget == normalizedRoot) {
            return ""
        }
        val prefix = if (normalizedRoot == "/") "/" else "$normalizedRoot/"
        if (normalizedTarget.startsWith(prefix)) {
            return normalizeRelativePath(normalizedTarget.removePrefix(prefix))
        }
        if (normalizedRoot == PRIMARY_STORAGE_ROOT &&
            (normalizedTarget == SDCARD_SYMLINK_ROOT || normalizedTarget.startsWith("$SDCARD_SYMLINK_ROOT/"))
        ) {
            return normalizeRelativePath(normalizedTarget.removePrefix(SDCARD_SYMLINK_ROOT))
        }
        return normalizeRelativePath(normalizedTarget)
    }

    /**
     * Derives the SAF volume-relative path for [romsRootPath] (plus optional
     * [subPath]), stripping standard Android mount prefixes for [volumeId].
     */
    fun relativePathFromRomsRoot(
        romsRootPath: String,
        volumeId: String,
        subPath: String = "",
    ): String {
        val normalizedRoot = normalizePosixPath(romsRootPath)
        val baseRel = stripVolumeMountPrefix(normalizedRoot, volumeId)
        val normalizedSub = normalizeRelativePath(subPath)
        return when {
            baseRel.isEmpty() -> normalizedSub
            normalizedSub.isEmpty() -> baseRel
            else -> "$baseRel/$normalizedSub"
        }
    }

    /**
     * Resolves the folder for [systemId] inside [romsRootPath].
     *
     * Existing direct subdirectories are matched case-insensitively against
     * [SystemId.aliases]. When multiple aliases exist side by side, prefers
     * the first matching folder in alias order that contains non-metadata
     * files, falling back to the first existing match. If no alias exists,
     * uses [SystemId.canonicalDir], optionally creating it when
     * [createIfMissing] is `true`.
     */
    fun resolveSystem(
        romsRootPath: String,
        volumeId: String,
        systemId: SystemId,
        createIfMissing: Boolean = false,
    ): ResolvedFolder {
        val rootDir = File(romsRootPath)
        val existingDirs =
            rootDir.listFiles()
                .orEmpty()
                .filter { it.isDirectory && !it.name.startsWith(".") }

        val matches = mutableListOf<File>()
        val seenPaths = LinkedHashSet<String>()
        for (alias in systemId.aliases) {
            val matchingDir =
                existingDirs.firstOrNull { it.name.equals(alias, ignoreCase = true) }
            if (matchingDir != null && seenPaths.add(matchingDir.absolutePath)) {
                matches.add(matchingDir)
            }
        }

        val chosenDir =
            if (matches.isNotEmpty()) {
                matches.firstOrNull { hasNonMetadataFiles(it) } ?: matches.first()
            } else {
                val canonical = File(rootDir, systemId.canonicalDir)
                if (createIfMissing && !canonical.exists()) {
                    canonical.mkdirs()
                }
                canonical
            }

        val chosenName = chosenDir.name
        val relativePath = relativePathFromRomsRoot(romsRootPath, volumeId, chosenName)
        return ResolvedFolder(
            posixPath = chosenDir.absolutePath,
            volumeId = volumeId,
            relativePath = relativePath,
            safTreeUri = buildSafTreeUri(volumeId, relativePath),
            exists = chosenDir.exists() && chosenDir.isDirectory,
        )
    }

    /**
     * Resolves an arbitrary [relativeSubpath] inside [romsRootPath] (for
     * example `n3ds/saves` or `wiiu/saves`), optionally creating it when
     * [createIfMissing] is `true`.
     */
    fun resolveSubfolder(
        romsRootPath: String,
        volumeId: String,
        relativeSubpath: String,
        createIfMissing: Boolean = false,
    ): ResolvedFolder {
        val normalizedSub = normalizeRelativePath(relativeSubpath)
        val rootDir = File(romsRootPath)
        val targetDir =
            if (normalizedSub.isEmpty()) {
                rootDir
            } else {
                File(rootDir, normalizedSub)
            }
        if (createIfMissing && !targetDir.exists()) {
            targetDir.mkdirs()
        }
        val relativePath = relativePathFromRomsRoot(romsRootPath, volumeId, normalizedSub)
        return ResolvedFolder(
            posixPath = targetDir.absolutePath,
            volumeId = volumeId,
            relativePath = relativePath,
            safTreeUri = buildSafTreeUri(volumeId, relativePath),
            exists = targetDir.exists() && targetDir.isDirectory,
        )
    }

    internal fun findSuggestedRomPaths(volumeRoot: File): List<String> {
        if (!volumeRoot.exists() || !volumeRoot.isDirectory) {
            return emptyList()
        }
        val results = mutableListOf<String>()
        val seenLowerPaths = LinkedHashSet<String>()
        for (subdir in SUGGESTED_ROM_SUBDIRS) {
            val resolved = resolveExistingSubdirWithActualCase(volumeRoot, subdir) ?: continue
            val dedupeKey =
                runCatching { resolved.canonicalPath }
                    .getOrDefault(resolved.absolutePath)
                    .lowercase(Locale.ROOT)
            if (seenLowerPaths.add(dedupeKey)) {
                results.add(resolved.absolutePath)
            }
        }
        return results
    }
}

internal fun inferVolumeIdFromPath(path: String): String {
    val normalized = normalizePosixPath(path)
    if (normalized == PRIMARY_STORAGE_ROOT ||
        normalized.startsWith("$PRIMARY_STORAGE_ROOT/") ||
        normalized == SDCARD_SYMLINK_ROOT ||
        normalized.startsWith("$SDCARD_SYMLINK_ROOT/") ||
        normalized == PRIMARY_SELF_ROOT ||
        normalized.startsWith("$PRIMARY_SELF_ROOT/")
    ) {
        return PRIMARY_VOLUME_ID
    }
    if (normalized.startsWith("/storage/")) {
        val remainder = normalized.removePrefix("/storage/")
        val segment = remainder.substringBefore('/')
        if (segment.isNotEmpty() && segment != "emulated" && segment != "self") {
            return segment
        }
    }
    return PRIMARY_VOLUME_ID
}

private fun validateDirectoryName(name: String) {
    require(name.isNotBlank()) { "Directory name must not be blank" }
    require(name != "." && name != "..") { "Directory name must not be '.' or '..'" }
    require(name.length <= MAX_DIRECTORY_NAME_LENGTH) {
        "Directory name exceeds $MAX_DIRECTORY_NAME_LENGTH characters"
    }
    require(name.indexOf('/') < 0 && name.indexOf('\\') < 0) {
        "Directory name must not contain path separators"
    }
    require(name.none { ch -> ch == '\u0000' || ch.code < 0x20 || ch.code == 0x7F }) {
        "Directory name contains forbidden control characters"
    }
}

private fun resolveExistingSubdirWithActualCase(root: File, relativeSubdir: String): File? {
    val segments = relativeSubdir.split('/').filter { it.isNotEmpty() }
    var current = root
    for (segment in segments) {
        val children = current.listFiles()
        val matched =
            if (children != null) {
                children.firstOrNull { it.isDirectory && it.name == segment }
                    ?: children.firstOrNull { it.isDirectory && it.name.equals(segment, ignoreCase = true) }
            } else {
                File(current, segment).takeIf { it.exists() && it.isDirectory }
            }
        current = matched ?: return null
    }
    return current
}

private fun hasNonMetadataFiles(dir: File): Boolean {
    if (!dir.exists() || !dir.isDirectory) {
        return false
    }
    return runCatching {
        dir.walkTopDown()
            .onEnter { sub -> sub == dir || !sub.name.startsWith(".") }
            .any { file -> file.isFile && !isIgnoredMetadataFile(file.name) }
    }.getOrDefault(false)
}

private fun isIgnoredMetadataFile(fileName: String): Boolean {
    if (fileName.startsWith(".")) {
        return true
    }
    val lower = fileName.lowercase(Locale.ROOT)
    if (lower in IGNORED_METADATA_EXACT_NAMES) {
        return true
    }
    return lower.startsWith("metadata") && lower.endsWith(".txt")
}

private fun stripVolumeMountPrefix(normalizedPath: String, volumeId: String): String {
    val prefixes =
        if (volumeId == PRIMARY_VOLUME_ID) {
            listOf(PRIMARY_STORAGE_ROOT, SDCARD_SYMLINK_ROOT, PRIMARY_SELF_ROOT)
        } else {
            listOf("/storage/$volumeId", "/mnt/media_rw/$volumeId")
        }
    for (prefix in prefixes) {
        if (normalizedPath == prefix) {
            return ""
        }
        if (normalizedPath.startsWith("$prefix/")) {
            return normalizeRelativePath(normalizedPath.removePrefix("$prefix/"))
        }
    }
    return normalizeRelativePath(normalizedPath)
}

private fun normalizePosixPath(path: String): String {
    val collapsed = path.trim().replace(Regex("/+"), "/")
    return if (collapsed.length > 1) collapsed.trimEnd('/') else collapsed
}

private fun normalizeRelativePath(path: String): String {
    val segments = path.trim().split('/').filter { it.isNotEmpty() }
    return segments.joinToString("/")
}

private fun percentEncodePathSegment(value: String): String {
    val bytes = value.toByteArray(Charsets.UTF_8)
    val sb = StringBuilder(bytes.size + 8)
    for (b in bytes) {
        val code = b.toInt() and 0xFF
        val ch = code.toChar()
        if (isRfc3986Unreserved(ch)) {
            sb.append(ch)
        } else {
            sb.append('%')
            sb.append(HEX_DIGITS[code ushr 4])
            sb.append(HEX_DIGITS[code and 0x0F])
        }
    }
    return sb.toString()
}

private fun isRfc3986Unreserved(ch: Char): Boolean =
    (ch in 'A'..'Z') ||
        (ch in 'a'..'z') ||
        (ch in '0'..'9') ||
        ch == '-' ||
        ch == '.' ||
        ch == '_' ||
        ch == '~'
