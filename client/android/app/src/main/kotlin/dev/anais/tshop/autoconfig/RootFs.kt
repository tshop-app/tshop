package dev.anais.tshop.autoconfig

import android.content.Context
import android.util.Log
import java.io.File

private const val TAG = "RootFs"
private const val OK_MARKER = "OK"
private const val ERR_PREFIX = "ERR:"
private const val FOUND_MARKER = "FOUND"
private const val EMPTY_MARKER = "EMPTY"
private const val MISSING_MARKER = "MISSING"
private const val READ_TEMP_PREFIX = "tshop_rootfs_read_"
private const val READ_TEMP_SUFFIX = ".tmp"
private const val EXTERNAL_DATA_GROUP = "ext_data_rw"
private const val EXTERNAL_DATA_GID_FALLBACK = "1078"
private const val DEFAULT_PRIVATE_DIR_MODE = "0700"
private const val SHARED_PREFS_DIR_MODE = "0771"
private const val DEFAULT_PRIVATE_FILE_MODE = "0644"
private const val EXTERNAL_DATA_DIR_MODE = "2770"
private const val EXTERNAL_DATA_FILE_MODE = "0660"

private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
private val PERMISSION_REGEX = Regex("^[A-Za-z][A-Za-z0-9_.]*$")
private val APPOP_REGEX = Regex("^[A-Za-z0-9_]+$")
private val OCTAL_MODE_REGEX = Regex("^[0-7]{3,4}$")

/**
 * Local file staged in tShop's cache directory waiting to be committed into a
 * target package's data directory or user storage via [RootFs.commitFiles].
 */
data class StagedFile(
    val localFile: File,
    val destPath: String,
    val fileMode: String = DEFAULT_PRIVATE_FILE_MODE,
    val dirMode: String? = null,
    val skipIfExists: Boolean = false,
)

/**
 * Safe, batched root filesystem and package permission primitives for
 * post-install emulator configurators.
 */
interface RootFs {
    fun forceStop(packageName: String): Boolean

    fun commitFiles(
        packageName: String,
        targetUid: Int,
        stagedFiles: List<StagedFile>,
    ): Boolean

    fun installFileIntoPackage(
        packageName: String,
        targetUid: Int,
        sourcePath: String,
        destPath: String,
        fileMode: String = DEFAULT_PRIVATE_FILE_MODE,
        dirMode: String? = null,
    ): Boolean

    fun grantPermission(packageName: String, permission: String): Boolean

    fun allowAppOp(packageName: String, op: String): Boolean

    fun anyPathHasFiles(
        paths: List<String>,
        ignoreNames: Set<String> = emptySet(),
    ): Boolean

    fun readFileIfExists(path: String): String?
}

internal enum class DestPathZone {
    PRIVATE_APP_DATA,
    EXTERNAL_APP_DATA,
    SHARED_STORAGE,
}

internal data class ClassifiedDestPath(
    val zone: DestPathZone,
    val packageRoot: String?,
)

/**
 * [RootFs] implementation backed by batched POSIX shell scripts executed
 * through [RootBridge.runScript].
 */
class ShellRootFs internal constructor(
    private val cacheDirProvider: () -> File,
    private val rootBridge: RootBridge,
) : RootFs {
    constructor(
        context: Context,
        rootBridge: RootBridge = RootBridge.default,
    ) : this(
        cacheDirProvider = { context.cacheDir },
        rootBridge = rootBridge,
    )

    override fun forceStop(packageName: String): Boolean {
        val script = buildForceStopScript(packageName)
        return runOkScript(script, "forceStop($packageName)")
    }

    override fun commitFiles(
        packageName: String,
        targetUid: Int,
        stagedFiles: List<StagedFile>,
    ): Boolean {
        try {
            requireValidPackageName(packageName)
            require(targetUid > 0) { "targetUid must be positive: $targetUid" }
            if (stagedFiles.isEmpty()) {
                return true
            }
            val script = buildCommitFilesScript(
                packageName = packageName,
                targetUid = targetUid,
                stagedFiles = stagedFiles,
            )
            return runOkScript(script, "commitFiles($packageName)")
        } finally {
            for (staged in stagedFiles) {
                runCatching { staged.localFile.delete() }
            }
        }
    }

    override fun installFileIntoPackage(
        packageName: String,
        targetUid: Int,
        sourcePath: String,
        destPath: String,
        fileMode: String,
        dirMode: String?,
    ): Boolean {
        val script = buildInstallFileScript(
            packageName = packageName,
            targetUid = targetUid,
            sourcePath = sourcePath,
            destPath = destPath,
            fileMode = fileMode,
            dirMode = dirMode,
        )
        return runOkScript(script, "installFileIntoPackage($packageName -> $destPath)")
    }

    override fun grantPermission(packageName: String, permission: String): Boolean {
        val script = buildGrantPermissionScript(packageName, permission)
        return runOkScript(script, "grantPermission($packageName, $permission)")
    }

    override fun allowAppOp(packageName: String, op: String): Boolean {
        val script = buildAllowAppOpScript(packageName, op)
        return runOkScript(script, "allowAppOp($packageName, $op)")
    }

    override fun anyPathHasFiles(
        paths: List<String>,
        ignoreNames: Set<String>,
    ): Boolean {
        if (paths.isEmpty()) {
            return false
        }
        val script = buildAnyPathHasFilesScript(paths, ignoreNames)
        // Only a completed probe can authorize redirecting saves or replacing a file.
        // AutoConfigRegistry catches errors here without failing the APK install.
        val reply = rootBridge.runScript(cacheDirProvider(), script).getOrThrow()
        return when (reply.trim()) {
            FOUND_MARKER -> true
            EMPTY_MARKER -> false
            else -> error("Could not verify existing emulator data")
        }
    }

    override fun readFileIfExists(path: String): String? {
        requireValidPath(path)
        var tempOut: File? = null
        return try {
            val outFile = File.createTempFile(
                READ_TEMP_PREFIX,
                READ_TEMP_SUFFIX,
                cacheDirProvider(),
            )
            tempOut = outFile
            val outPath = outFile.absolutePath
            requireValidPath(outPath)
            val script = buildReadFileScript(path, outPath)
            val reply = rootBridge.runScript(cacheDirProvider(), script).getOrElse { err ->
                safeLogWarn("readFileIfExists($path) failed", err)
                return null
            }
            val firstLine = reply.lineSequence().firstOrNull()?.trim().orEmpty()
            when {
                firstLine == OK_MARKER -> outFile.readText(Charsets.UTF_8)
                firstLine == MISSING_MARKER -> null
                else -> {
                    safeLogWarn("readFileIfExists($path) unexpected reply: $firstLine")
                    null
                }
            }
        } catch (t: Throwable) {
            safeLogWarn("readFileIfExists($path) threw", t)
            null
        } finally {
            runCatching { tempOut?.delete() }
        }
    }

    private fun runOkScript(script: String, label: String): Boolean {
        val reply = rootBridge.runScript(cacheDirProvider(), script).getOrElse { err ->
            safeLogWarn("$label failed", err)
            return false
        }
        val firstLine = reply.lineSequence().firstOrNull()?.trim().orEmpty()
        if (firstLine == OK_MARKER) {
            return true
        }
        safeLogWarn("$label returned: ${firstLine.ifEmpty { "<empty>" }}")
        return false
    }
}

/**
 * Validates that [packageName] matches Android's package naming rules.
 */
fun isValidPackageName(packageName: String): Boolean =
    PACKAGE_NAME_REGEX.matches(packageName)

/**
 * Throws [IllegalArgumentException] when [packageName] is not a valid Android
 * package name.
 */
fun requireValidPackageName(packageName: String): String {
    require(isValidPackageName(packageName)) {
        "Invalid Android package name: $packageName"
    }
    return packageName
}

/**
 * Rejects empty paths and paths containing NUL or CR/LF characters.
 */
fun requireValidPath(path: String): String {
    require(path.isNotEmpty()) { "Path must not be empty" }
    require(path.indexOf('\u0000') < 0 && path.indexOf('\n') < 0 && path.indexOf('\r') < 0) {
        "Path contains forbidden control characters"
    }
    return path
}

/**
 * Quotes [value] safely for POSIX `sh` single-quoted interpolation.
 */
fun shellSingleQuote(value: String): String =
    "'" + value.replace("'", "'\\''") + "'"

internal fun requireValidMode(mode: String): String {
    require(OCTAL_MODE_REGEX.matches(mode)) {
        "Invalid octal file mode: $mode"
    }
    return mode
}

internal fun classifyDestPath(destPath: String, packageName: String): ClassifiedDestPath {
    val normalized = destPath.trimEnd('/')
    val privatePrefixes = listOf(
        "/data/data/$packageName",
        "/data/user/0/$packageName",
    )
    for (prefix in privatePrefixes) {
        if (normalized == prefix || normalized.startsWith("$prefix/")) {
            return ClassifiedDestPath(DestPathZone.PRIVATE_APP_DATA, prefix)
        }
    }
    val externalPrefixes = listOf(
        "/sdcard/Android/data/$packageName",
        "/storage/emulated/0/Android/data/$packageName",
    )
    for (prefix in externalPrefixes) {
        if (normalized == prefix || normalized.startsWith("$prefix/")) {
            return ClassifiedDestPath(DestPathZone.EXTERNAL_APP_DATA, prefix)
        }
    }
    return ClassifiedDestPath(DestPathZone.SHARED_STORAGE, null)
}

internal fun buildForceStopScript(packageName: String): String {
    requireValidPackageName(packageName)
    val quotedPkg = shellSingleQuote(packageName)
    return buildString {
        appendLine("#!/system/bin/sh")
        appendLine("am force-stop $quotedPkg >/dev/null 2>&1 || { echo '${ERR_PREFIX}force-stop failed'; exit 0; }")
        appendLine("echo '$OK_MARKER'")
    }
}

internal fun buildGrantPermissionScript(packageName: String, permission: String): String {
    requireValidPackageName(packageName)
    require(PERMISSION_REGEX.matches(permission)) {
        "Invalid Android permission: $permission"
    }
    val quotedPkg = shellSingleQuote(packageName)
    val quotedPerm = shellSingleQuote(permission)
    return buildString {
        appendLine("#!/system/bin/sh")
        appendLine("pm grant $quotedPkg $quotedPerm >/dev/null 2>&1 || { echo '${ERR_PREFIX}pm grant failed'; exit 0; }")
        appendLine("echo '$OK_MARKER'")
    }
}

internal fun buildAllowAppOpScript(packageName: String, op: String): String {
    requireValidPackageName(packageName)
    require(APPOP_REGEX.matches(op)) {
        "Invalid appops name: $op"
    }
    val quotedPkg = shellSingleQuote(packageName)
    val quotedOp = shellSingleQuote(op)
    return buildString {
        appendLine("#!/system/bin/sh")
        appendLine("appops set $quotedPkg $quotedOp allow >/dev/null 2>&1 || { echo '${ERR_PREFIX}appops set failed'; exit 0; }")
        appendLine("echo '$OK_MARKER'")
    }
}

internal fun buildCommitFilesScript(
    packageName: String,
    targetUid: Int,
    stagedFiles: List<StagedFile>,
): String {
    requireValidPackageName(packageName)
    require(targetUid > 0) { "targetUid must be positive: $targetUid" }

    val sb = StringBuilder()
    sb.appendLine("#!/system/bin/sh")
    val restoreconTargets = LinkedHashSet<String>()

    for (staged in stagedFiles) {
        if (staged.skipIfExists) {
            val dest = shellSingleQuote(staged.destPath)
            sb.appendLine("if [ ! -e $dest ] && [ ! -L $dest ]; then")
        }
        appendCopyAndFixupCommands(
            sb = sb,
            packageName = packageName,
            targetUid = targetUid,
            sourcePath = staged.localFile.absolutePath,
            destPath = staged.destPath,
            fileMode = staged.fileMode,
            dirMode = staged.dirMode,
            requireSourceCheck = false,
            restoreconTargets = restoreconTargets,
        )
        if (staged.skipIfExists) sb.appendLine("fi")
    }

    for (target in restoreconTargets) {
        sb.appendLine("restorecon -RD ${shellSingleQuote(target)} 2>/dev/null || true")
    }
    sb.appendLine("echo '$OK_MARKER'")
    return sb.toString()
}

internal fun buildInstallFileScript(
    packageName: String,
    targetUid: Int,
    sourcePath: String,
    destPath: String,
    fileMode: String = DEFAULT_PRIVATE_FILE_MODE,
    dirMode: String? = null,
): String {
    requireValidPackageName(packageName)
    require(targetUid > 0) { "targetUid must be positive: $targetUid" }

    val sb = StringBuilder()
    sb.appendLine("#!/system/bin/sh")
    val restoreconTargets = LinkedHashSet<String>()

    appendCopyAndFixupCommands(
        sb = sb,
        packageName = packageName,
        targetUid = targetUid,
        sourcePath = sourcePath,
        destPath = destPath,
        fileMode = fileMode,
        dirMode = dirMode,
        requireSourceCheck = true,
        restoreconTargets = restoreconTargets,
    )

    for (target in restoreconTargets) {
        sb.appendLine("restorecon -RD ${shellSingleQuote(target)} 2>/dev/null || true")
    }
    sb.appendLine("echo '$OK_MARKER'")
    return sb.toString()
}

internal fun buildAnyPathHasFilesScript(
    paths: List<String>,
    ignoreNames: Set<String> = emptySet(),
): String {
    val validatedPaths = paths.map { requireValidPath(it) }
    val validatedIgnores = ignoreNames.map { name ->
        require(name.isNotEmpty() && name.indexOf('\u0000') < 0 && name.indexOf('\n') < 0 && name.indexOf('\r') < 0) {
            "Invalid ignore filename"
        }
        name.lowercase()
    }.toSet()

    val sb = StringBuilder()
    sb.appendLine("#!/system/bin/sh")
    sb.appendLine("is_ignored() {")
    sb.appendLine("  BASE_LOWER=\$(basename \"\$1\" | tr 'A-Z' 'a-z')")
    if (validatedIgnores.isEmpty()) {
        sb.appendLine("  return 1")
    } else {
        sb.appendLine("  case \"\$BASE_LOWER\" in")
        for (ignored in validatedIgnores.sorted()) {
            sb.appendLine("    ${shellSingleQuote(ignored)}) return 0 ;;")
        }
        sb.appendLine("  esac")
        sb.appendLine("  return 1")
    }
    sb.appendLine("}")

    for (path in validatedPaths) {
        val quotedPath = shellSingleQuote(path)
        sb.appendLine("if [ -f $quotedPath ]; then")
        sb.appendLine("  if ! is_ignored $quotedPath; then echo '$FOUND_MARKER'; exit 0; fi")
        sb.appendLine("elif [ -d $quotedPath ]; then")
        // Android sh reports the loop's status, not find's. An empty line signals a failed walk.
        sb.appendLine("  { find $quotedPath -type f 2>/dev/null || echo; } | while IFS= read -r F; do")
        sb.appendLine("    [ -n \"\$F\" ] || exit 43")
        sb.appendLine("    if ! is_ignored \"\$F\"; then exit 42; fi")
        sb.appendLine("  done")
        sb.appendLine("  case \$? in")
        sb.appendLine("    0) ;;")
        sb.appendLine("    42) echo '$FOUND_MARKER'; exit 0 ;;")
        sb.appendLine("    *) echo '${ERR_PREFIX}save probe failed'; exit 0 ;;")
        sb.appendLine("  esac")
        sb.appendLine("fi")
    }
    sb.appendLine("echo '$EMPTY_MARKER'")
    return sb.toString()
}

internal fun buildReadFileScript(sourcePath: String, outPath: String): String {
    requireValidPath(sourcePath)
    requireValidPath(outPath)
    val quotedSource = shellSingleQuote(sourcePath)
    val quotedOut = shellSingleQuote(outPath)
    return buildString {
        appendLine("#!/system/bin/sh")
        appendLine("if [ ! -f $quotedSource ]; then")
        appendLine("  echo '$MISSING_MARKER'")
        appendLine("  exit 0")
        appendLine("fi")
        appendLine("cat $quotedSource > $quotedOut 2>/dev/null || { echo '${ERR_PREFIX}read failed'; exit 0; }")
        appendLine("echo '$OK_MARKER'")
    }
}

private fun appendCopyAndFixupCommands(
    sb: StringBuilder,
    packageName: String,
    targetUid: Int,
    sourcePath: String,
    destPath: String,
    fileMode: String,
    dirMode: String?,
    requireSourceCheck: Boolean,
    restoreconTargets: MutableSet<String>,
) {
    requireValidPath(sourcePath)
    requireValidPath(destPath)
    requireValidMode(fileMode)
    if (dirMode != null) {
        requireValidMode(dirMode)
    }

    val quotedSource = shellSingleQuote(sourcePath)
    val quotedDest = shellSingleQuote(destPath)
    val parentDir = parentDirectory(destPath)
    val quotedParent = shellSingleQuote(parentDir)
    val classified = classifyDestPath(destPath, packageName)

    if (requireSourceCheck) {
        sb.appendLine("if [ ! -f $quotedSource ]; then echo '${ERR_PREFIX}source file not found'; exit 0; fi")
    }
    sb.appendLine("mkdir -p $quotedParent || { echo '${ERR_PREFIX}mkdir failed'; exit 0; }")
    sb.appendLine("cp -f $quotedSource $quotedDest || { echo '${ERR_PREFIX}cp failed'; exit 0; }")

    when (classified.zone) {
        DestPathZone.PRIVATE_APP_DATA -> {
            val pkgRoot = requireNotNull(classified.packageRoot)
            val dirsToFix = packageScopedDirectories(pkgRoot, parentDir)
            for (dir in dirsToFix) {
                val quotedDir = shellSingleQuote(dir)
                val effectiveDirMode = dirMode ?: defaultPrivateDirMode(pkgRoot, dir)
                sb.appendLine("chown $targetUid:$targetUid $quotedDir || { echo '${ERR_PREFIX}chown dir failed'; exit 0; }")
                sb.appendLine("chmod $effectiveDirMode $quotedDir || { echo '${ERR_PREFIX}chmod dir failed'; exit 0; }")
            }
            sb.appendLine("chown $targetUid:$targetUid $quotedDest || { echo '${ERR_PREFIX}chown file failed'; exit 0; }")
            sb.appendLine("chmod $fileMode $quotedDest || { echo '${ERR_PREFIX}chmod file failed'; exit 0; }")
            val topTouched = dirsToFix.firstOrNull() ?: destPath
            restoreconTargets.add(topTouched)
        }

        DestPathZone.EXTERNAL_APP_DATA -> {
            val pkgRoot = requireNotNull(classified.packageRoot)
            val dirsToFix = externalScopedDirectories(pkgRoot, parentDir)
            val effectiveDirMode = dirMode ?: EXTERNAL_DATA_DIR_MODE
            val effectiveFileMode = if (fileMode == DEFAULT_PRIVATE_FILE_MODE) {
                EXTERNAL_DATA_FILE_MODE
            } else {
                fileMode
            }
            for (dir in dirsToFix) {
                val quotedDir = shellSingleQuote(dir)
                sb.appendLine(
                    "(chown $targetUid:$EXTERNAL_DATA_GROUP $quotedDir 2>/dev/null || chown $targetUid:$EXTERNAL_DATA_GID_FALLBACK $quotedDir) || { echo '${ERR_PREFIX}chown ext dir failed'; exit 0; }",
                )
                sb.appendLine("chmod $effectiveDirMode $quotedDir || { echo '${ERR_PREFIX}chmod ext dir failed'; exit 0; }")
            }
            sb.appendLine(
                "(chown $targetUid:$EXTERNAL_DATA_GROUP $quotedDest 2>/dev/null || chown $targetUid:$EXTERNAL_DATA_GID_FALLBACK $quotedDest) || { echo '${ERR_PREFIX}chown ext file failed'; exit 0; }",
            )
            sb.appendLine("chmod $effectiveFileMode $quotedDest || { echo '${ERR_PREFIX}chmod ext file failed'; exit 0; }")
        }

        DestPathZone.SHARED_STORAGE -> {
            // User storage (FUSE/exFAT) inherits parent ownership and permissions.
        }
    }
}

private fun parentDirectory(path: String): String {
    val normalized = path.trimEnd('/')
    val slash = normalized.lastIndexOf('/')
    return if (slash <= 0) "/" else normalized.substring(0, slash)
}

private fun packageScopedDirectories(pkgRoot: String, parentDir: String): List<String> {
    val normalizedParent = parentDir.trimEnd('/')
    if (normalizedParent == pkgRoot || !normalizedParent.startsWith("$pkgRoot/")) {
        return emptyList()
    }
    val relative = normalizedParent.removePrefix("$pkgRoot/")
    val segments = relative.split('/').filter { it.isNotEmpty() }
    val result = ArrayList<String>(segments.size)
    var current = pkgRoot
    for (segment in segments) {
        current = "$current/$segment"
        result.add(current)
    }
    return result
}

private fun externalScopedDirectories(pkgRoot: String, parentDir: String): List<String> {
    val normalizedParent = parentDir.trimEnd('/')
    if (normalizedParent == pkgRoot) {
        return listOf(pkgRoot)
    }
    if (!normalizedParent.startsWith("$pkgRoot/")) {
        return emptyList()
    }
    val result = ArrayList<String>()
    result.add(pkgRoot)
    val relative = normalizedParent.removePrefix("$pkgRoot/")
    val segments = relative.split('/').filter { it.isNotEmpty() }
    var current = pkgRoot
    for (segment in segments) {
        current = "$current/$segment"
        result.add(current)
    }
    return result
}

private fun defaultPrivateDirMode(pkgRoot: String, dir: String): String {
    return if (dir == "$pkgRoot/shared_prefs") {
        SHARED_PREFS_DIR_MODE
    } else {
        DEFAULT_PRIVATE_DIR_MODE
    }
}

private fun safeLogWarn(message: String, throwable: Throwable? = null) {
    runCatching {
        if (throwable != null) {
            Log.w(TAG, message, throwable)
        } else {
            Log.w(TAG, message)
        }
    }
}
