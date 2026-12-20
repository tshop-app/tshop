package dev.anais.tshop.autoconfig.emulators

import dev.anais.tshop.autoconfig.RomLayoutResolver
import dev.anais.tshop.autoconfig.StagedFile
import java.io.File

internal object NintendoConstants {
    const val KEYCODE_DPAD_UP = 19
    const val KEYCODE_DPAD_DOWN = 20
    const val KEYCODE_DPAD_LEFT = 21
    const val KEYCODE_DPAD_RIGHT = 22
    const val KEYCODE_BUTTON_THUMBL = 106
    const val KEYCODE_BUTTON_THUMBR = 107

    const val AXIS_X = 0
    const val AXIS_Y = 1
    const val AXIS_Z = 11
    const val AXIS_RZ = 14
    const val AXIS_HAT_X = 15
    const val AXIS_HAT_Y = 16
    const val AXIS_LTRIGGER = 17
    const val AXIS_RTRIGGER = 18
    const val AXIS_GAS = 22
    const val AXIS_BRAKE = 23

    const val APPOP_MANAGE_EXTERNAL_STORAGE = "MANAGE_EXTERNAL_STORAGE"
    const val SHARED_PREFS_FILE_MODE = "0660"
    const val SHARED_PREFS_DIR_MODE = "0771"
    const val PRIVATE_FILE_MODE = "0644"
    const val EXTERNAL_FILE_MODE = "0660"
}

internal val SAVE_CHECK_IGNORE_NAMES: Set<String> = setOf(
    ".nomedia",
    "systeminfo.txt",
    "readme.txt",
)

internal sealed class SharedPrefEntry {
    abstract val name: String

    data class BoolPref(
        override val name: String,
        val value: Boolean,
    ) : SharedPrefEntry()

    data class IntPref(
        override val name: String,
        val value: Int,
    ) : SharedPrefEntry()

    data class LongPref(
        override val name: String,
        val value: Long,
    ) : SharedPrefEntry()

    data class StringPref(
        override val name: String,
        val value: String,
    ) : SharedPrefEntry()

    data class StringSetPref(
        override val name: String,
        val values: List<String>,
    ) : SharedPrefEntry()
}

internal fun renderSharedPrefsXml(entries: List<SharedPrefEntry>): String =
    buildString {
        appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
        appendLine("<map>")
        for (entry in entries) {
            val escapedName = escapeXml(entry.name)
            when (entry) {
                is SharedPrefEntry.BoolPref ->
                    appendLine("    <boolean name=\"$escapedName\" value=\"${entry.value}\" />")

                is SharedPrefEntry.IntPref ->
                    appendLine("    <int name=\"$escapedName\" value=\"${entry.value}\" />")

                is SharedPrefEntry.LongPref ->
                    appendLine("    <long name=\"$escapedName\" value=\"${entry.value}\" />")

                is SharedPrefEntry.StringPref ->
                    appendLine("    <string name=\"$escapedName\">${escapeXml(entry.value)}</string>")

                is SharedPrefEntry.StringSetPref -> {
                    appendLine("    <set name=\"$escapedName\">")
                    for (value in entry.values) {
                        appendLine("        <string>${escapeXml(value)}</string>")
                    }
                    appendLine("    </set>")
                }
            }
        }
        appendLine("</map>")
    }

internal fun stageTextFile(
    cacheDir: File,
    prefix: String,
    content: String,
    destPath: String,
    fileMode: String = NintendoConstants.PRIVATE_FILE_MODE,
    dirMode: String? = null,
): StagedFile {
    if (!cacheDir.exists()) {
        cacheDir.mkdirs()
    }
    val localFile = File.createTempFile(prefix, ".tmp", cacheDir)
    localFile.writeText(content, Charsets.UTF_8)
    return StagedFile(
        localFile = localFile,
        destPath = destPath,
        fileMode = fileMode,
        dirMode = dirMode,
    )
}

internal fun privatePrefsPath(
    packageName: String,
    prefsName: String = "${packageName}_preferences",
): String = "/data/data/$packageName/shared_prefs/$prefsName.xml"

internal fun privateFilesPath(packageName: String, relativePath: String): String =
    "/data/data/$packageName/files/$relativePath"

internal fun externalFilesPath(packageName: String, relativePath: String): String =
    "/sdcard/Android/data/$packageName/files/$relativePath"

internal fun buildSafTreeUriForDirectory(
    resolver: RomLayoutResolver,
    volumeId: String,
    directory: File,
): String {
    val relativePath = resolver.relativePathFromRomsRoot(directory.absolutePath, volumeId)
    return resolver.buildSafTreeUri(volumeId, relativePath)
}

internal fun escapeXml(value: String): String {
    val sb = StringBuilder(value.length + 16)
    for (ch in value) {
        when (ch) {
            '&' -> sb.append("&amp;")
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '"' -> sb.append("&quot;")
            '\'' -> sb.append("&apos;")
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

internal fun escapeJsonString(value: String): String {
    val sb = StringBuilder(value.length + 16)
    for (ch in value) {
        when (ch) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> {
                if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
    }
    return sb.toString()
}

internal fun jsonQuoted(value: String): String = "\"${escapeJsonString(value)}\""
