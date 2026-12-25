package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.EmulatorConfigurator
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.PostConfigResult
import dev.anais.tshop.autoconfig.ResolvedFolder
import dev.anais.tshop.autoconfig.RomStorageContext
import dev.anais.tshop.autoconfig.StagedFile
import java.io.ByteArrayOutputStream
import java.io.File

private const val CONFIGURATOR_ID = "xendroid"
private const val PACKAGE_XENDROID = "xendroid.compose"
private const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
private const val XBOX360_SUBFOLDER = "xbox360"
private const val TOML_CONFIG_PATH = "/data/data/$PACKAGE_XENDROID/files/xenia-canary.config.toml"
private const val DATASTORE_PREFS_PATH =
    "/data/data/$PACKAGE_XENDROID/files/datastore/xendroid_prefs.preferences_pb"
private const val PREF_GAME_DIR_PATH = "game_dir_path"
private const val PREF_TOUCH_OVERLAY_SEEDED = "touch_overlay_default_seeded"

private const val TAG_PREFERENCES_ENTRY = 0x0A // field 1, wire type 2 (length-delimited)
private const val TAG_ENTRY_KEY = 0x0A // field 1, wire type 2 (length-delimited)
private const val TAG_ENTRY_VALUE = 0x12 // field 2, wire type 2 (length-delimited)
private const val TAG_VALUE_BOOLEAN = 0x08 // field 1, wire type 0 (varint)
private const val TAG_VALUE_STRING = 0x2A // field 5, wire type 2 (length-delimited)

private val EXISTING_SAVE_PATHS: List<String> = listOf(
    "/sdcard/Android/data/$PACKAGE_XENDROID/files/content",
    "/data/data/$PACKAGE_XENDROID/files/content",
)

/**
 * Auto-configurator for XenDroid (`xendroid.compose`).
 *
 * Grants `MANAGE_EXTERNAL_STORAGE`, writes `xenia-canary.config.toml` with
 * Android HID input, touch-overlay disabled, and co-located `content_root`
 * (when no pre-existing content saves exist), and seeds the Jetpack
 * Preferences DataStore protobuf (`xendroid_prefs.preferences_pb`) with the
 * resolved `<ROMs>/xbox360` directory.
 */
class XenDroidConfigurator : EmulatorConfigurator {
    override val id: String = CONFIGURATOR_ID

    override fun postConfigCanApply(context: PostConfigContext): Boolean =
        context.packageName == PACKAGE_XENDROID

    override fun applyConfig(context: PostConfigContext): PostConfigResult {
        val pkg = context.packageName
        val warnings = mutableListOf<String>()

        context.root.forceStop(pkg)
        if (!context.root.allowAppOp(pkg, APPOP_MANAGE_EXTERNAL_STORAGE)) {
            warnings.add("Failed to allow $APPOP_MANAGE_EXTERNAL_STORAGE")
        }

        val xbox360 = resolveCaseInsensitiveSubfolder(context.storage, XBOX360_SUBFOLDER)
        val hasExistingSaves = context.root.anyPathHasFiles(EXISTING_SAVE_PATHS)
        val contentRootPath = if (hasExistingSaves) {
            null
        } else {
            val systemFolderName = File(xbox360.posixPath).name
            context.storage.resolver.resolveSubfolder(
                romsRootPath = context.storage.romsRootPath,
                volumeId = context.storage.romsVolumeId,
                relativeSubpath = "$systemFolderName/saves",
                createIfMissing = true,
            ).posixPath
        }

        val tomlText = buildXenDroidConfigToml(contentRootPath)
        val datastoreBytes = encodeXenDroidPreferencesProto(
            gameDirPath = xbox360.posixPath,
            touchOverlayDefaultSeeded = true,
        )

        val stagedFiles = listOf(
            StagedFile(
                localFile = stageTextFile(context.cacheDir, "xendroid_toml_", tomlText),
                destPath = TOML_CONFIG_PATH,
            ),
            StagedFile(
                localFile = stageBinaryFile(context.cacheDir, "xendroid_pb_", datastoreBytes),
                destPath = DATASTORE_PREFS_PATH,
            ),
        )

        val committed = context.root.commitFiles(
            packageName = pkg,
            targetUid = context.targetUid,
            stagedFiles = stagedFiles,
        )
        if (!committed) {
            warnings.add("Failed to commit XenDroid configuration files")
        }

        return PostConfigResult(
            configuratorId = id,
            applied = committed,
            summary = if (committed) {
                "Configured XenDroid for ${xbox360.posixPath}"
            } else {
                "Failed to write XenDroid configuration"
            },
            warnings = warnings,
        )
    }
}

internal fun buildXenDroidConfigToml(contentRootPath: String?): String =
    buildString {
        appendLine("[HID]")
        appendLine("hid = \"android\"")
        appendLine("show_touch_overlay = false")
        appendLine("vibration = true")
        if (contentRootPath != null) {
            appendLine()
            appendLine("[Storage]")
            appendLine("content_root = \"${tomlStringEscape(contentRootPath)}\"")
        }
    }

/**
 * Encodes an `androidx.datastore.preferences.PreferencesProto.PreferenceMap`
 * protobuf payload for XenDroid without any runtime protobuf dependency.
 */
internal fun encodeXenDroidPreferencesProto(
    gameDirPath: String,
    touchOverlayDefaultSeeded: Boolean,
): ByteArray {
    val out = ByteArrayOutputStream()
    out.writePreferenceEntry(PREF_GAME_DIR_PATH, encodeStringValue(gameDirPath))
    out.writePreferenceEntry(
        PREF_TOUCH_OVERLAY_SEEDED,
        encodeBooleanValue(touchOverlayDefaultSeeded),
    )
    return out.toByteArray()
}

private fun encodeStringValue(value: String): ByteArray {
    val bytes = value.toByteArray(Charsets.UTF_8)
    val out = ByteArrayOutputStream(bytes.size + 6)
    out.write(TAG_VALUE_STRING)
    out.writeVarint(bytes.size)
    out.write(bytes)
    return out.toByteArray()
}

private fun encodeBooleanValue(value: Boolean): ByteArray =
    byteArrayOf(TAG_VALUE_BOOLEAN.toByte(), if (value) 1 else 0)

private fun ByteArrayOutputStream.writePreferenceEntry(key: String, encodedValue: ByteArray) {
    val keyBytes = key.toByteArray(Charsets.UTF_8)
    val entry = ByteArrayOutputStream(keyBytes.size + encodedValue.size + 12)
    entry.write(TAG_ENTRY_KEY)
    entry.writeVarint(keyBytes.size)
    entry.write(keyBytes)
    entry.write(TAG_ENTRY_VALUE)
    entry.writeVarint(encodedValue.size)
    entry.write(encodedValue)
    val entryBytes = entry.toByteArray()
    write(TAG_PREFERENCES_ENTRY)
    writeVarint(entryBytes.size)
    write(entryBytes)
}

private fun ByteArrayOutputStream.writeVarint(value: Int) {
    var v = value
    while ((v and 0x7F.inv()) != 0) {
        write((v and 0x7F) or 0x80)
        v = v ushr 7
    }
    write(v and 0x7F)
}

private fun resolveCaseInsensitiveSubfolder(
    storage: RomStorageContext,
    canonicalName: String,
): ResolvedFolder {
    val rootDir = File(storage.romsRootPath)
    val existingDirs = rootDir.listFiles()
        .orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
    val matchedName = existingDirs.firstOrNull { it.name == canonicalName }?.name
        ?: existingDirs
            .filter { it.name.equals(canonicalName, ignoreCase = true) }
            .sortedBy { it.name }
            .firstOrNull()
            ?.name
        ?: canonicalName
    return storage.resolver.resolveSubfolder(
        romsRootPath = storage.romsRootPath,
        volumeId = storage.romsVolumeId,
        relativeSubpath = matchedName,
        createIfMissing = true,
    )
}

private fun tomlStringEscape(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

private fun stageTextFile(cacheDir: File, prefix: String, content: String): File {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val tempFile = File.createTempFile(prefix, ".tmp", cacheDir)
    tempFile.writeText(content, Charsets.UTF_8)
    return tempFile
}

private fun stageBinaryFile(cacheDir: File, prefix: String, bytes: ByteArray): File {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val tempFile = File.createTempFile(prefix, ".tmp", cacheDir)
    tempFile.writeBytes(bytes)
    return tempFile
}
