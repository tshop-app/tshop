package dev.anais.tshop.autoconfig

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val TAG = "SafRelayService"
internal const val EXTRA_TARGET_PACKAGE = "target_pkg"
internal const val EXTRA_NONCE = "nonce"
internal const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
internal const val SAF_GRANT_TOOL_CLASS = "dev.anais.tshop.autoconfig.SafGrantTool"
internal const val SAF_RELAY_SERVICE_CLASS = "dev.anais.tshop.autoconfig.SafRelayService"
private const val RELAY_GRANT_FLAGS =
    Intent.FLAG_GRANT_READ_URI_PERMISSION or
        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
private const val DEFAULT_RELAY_TIMEOUT_MS = 5_000L
private const val NONCE_BYTE_LENGTH = 24
private const val TEMP_WHITELIST_DURATION_MS = 30_000
private const val OK_MARKER = "OK"

/**
 * Grants a live, persisted Storage Access Framework tree URI permission to a
 * target package without launching UI or rebooting.
 */
interface SafGranter {
    fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean
}

/**
 * In-memory nonce coordinator pairing [RootSafGranter] with [SafRelayService].
 *
 * Ensures exported [SafRelayService] rejects any external intent that does not
 * carry a single-use nonce minted immediately beforehand by this process.
 */
object SafRelayCoordinator {
    private val pending = ConcurrentHashMap<String, CompletableFuture<Boolean>>()
    private val secureRandom = SecureRandom()

    fun generateNonce(): String {
        val bytes = ByteArray(NONCE_BYTE_LENGTH)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun register(nonce: String): CompletableFuture<Boolean> {
        require(nonce.isNotBlank()) { "SAF relay nonce must not be blank" }
        val future = CompletableFuture<Boolean>()
        val existing = pending.putIfAbsent(nonce, future)
        require(existing == null) { "SAF relay nonce already registered" }
        return future
    }

    fun consume(nonce: String): CompletableFuture<Boolean>? {
        if (nonce.isBlank()) {
            return null
        }
        return pending.remove(nonce)
    }

    fun isPending(nonce: String): Boolean = pending.containsKey(nonce)

    fun cancel(nonce: String) {
        val removed = pending.remove(nonce)
        if (removed != null && !removed.isDone) {
            removed.complete(false)
        }
    }

    internal fun clearForTesting() {
        for ((_, future) in pending) {
            if (!future.isDone) {
                future.complete(false)
            }
        }
        pending.clear()
    }
}

/**
 * Exported relay [Service] receiving a temporary `STRENGTH_PERSISTABLE` tree
 * URI grant from `com.android.documentsui` (via [SafGrantTool]) and re-granting
 * it to the target emulator package from tShop's real `IApplicationThread`.
 */
class SafRelayService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val treeUri = intent?.data
            val targetPackage = intent?.getStringExtra(EXTRA_TARGET_PACKAGE)
            val nonce = intent?.getStringExtra(EXTRA_NONCE)
            processRelayRequest(
                authority = treeUri?.authority,
                targetPackage = targetPackage,
                nonce = nonce,
                coordinator = SafRelayCoordinator,
                performGrant = { validTarget ->
                    grantUriPermission(validTarget, treeUri!!, RELAY_GRANT_FLAGS)
                },
            )
        } finally {
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }
}

/**
 * Production [SafGranter] orchestrating the 3-stage `documentsui` UID relay:
 * 1. `SafGrantTool relay` starts [SafRelayService] as `documentsui`.
 * 2. [SafRelayService] re-grants the tree URI to `targetPackage`.
 * 3. `SafGrantTool take` persists the grant via `IUriGrantsManager`.
 */
class RootSafGranter internal constructor(
    private val selfPackageName: String,
    private val apkPathProvider: () -> String,
    private val cacheDirProvider: () -> File,
    private val rootBridge: RootBridge,
    private val coordinator: SafRelayCoordinator = SafRelayCoordinator,
    private val relayTimeoutMs: Long = DEFAULT_RELAY_TIMEOUT_MS,
) : SafGranter {
    constructor(
        context: Context,
        rootBridge: RootBridge = RootBridge.default,
    ) : this(
        selfPackageName = context.packageName,
        apkPathProvider = { context.applicationInfo.sourceDir },
        cacheDirProvider = { context.cacheDir },
        rootBridge = rootBridge,
    )

    override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean {
        if (!isValidPackageName(targetPackage)) {
            safeLogWarn("Rejected SAF grant for invalid package: $targetPackage")
            return false
        }
        if (!isValidExternalStorageTreeUri(treeUri)) {
            safeLogWarn("Rejected SAF grant for invalid tree URI: $treeUri")
            return false
        }
        val apkPath = apkPathProvider()
        if (!isSafeClasspathPath(apkPath)) {
            safeLogWarn("Rejected SAF grant due to unsafe APK classpath: $apkPath")
            return false
        }

        val nonce = coordinator.generateNonce()
        val relayFuture = coordinator.register(nonce)
        return try {
            val relayScript = buildSafRelayScript(
                apkPath = apkPath,
                selfPackageName = selfPackageName,
                targetPackage = targetPackage,
                treeUri = treeUri,
                nonce = nonce,
            )
            val relayReply = rootBridge.runScript(cacheDirProvider(), relayScript).getOrElse { err ->
                safeLogWarn("SafGrantTool relay failed for $targetPackage", err)
                return false
            }
            if (!isOkReply(relayReply)) {
                safeLogWarn("SafGrantTool relay returned: ${firstLine(relayReply)}")
                return false
            }

            val relayed = try {
                relayFuture.get(relayTimeoutMs, TimeUnit.MILLISECONDS)
            } catch (t: Throwable) {
                safeLogWarn("Timed out waiting for SafRelayService for $targetPackage", t)
                false
            }
            if (!relayed) {
                return false
            }

            val takeScript = buildSafTakeScript(
                apkPath = apkPath,
                targetPackage = targetPackage,
                treeUri = treeUri,
            )
            val takeReply = rootBridge.runScript(cacheDirProvider(), takeScript).getOrElse { err ->
                safeLogWarn("SafGrantTool take failed for $targetPackage", err)
                return false
            }
            if (!isOkReply(takeReply)) {
                safeLogWarn("SafGrantTool take returned: ${firstLine(takeReply)}")
                return false
            }
            true
        } finally {
            coordinator.cancel(nonce)
        }
    }
}

internal fun processRelayRequest(
    authority: String?,
    targetPackage: String?,
    nonce: String?,
    coordinator: SafRelayCoordinator,
    performGrant: (String) -> Unit,
): Boolean {
    if (nonce.isNullOrBlank()) {
        safeLogWarn("Rejected SAF relay intent without nonce")
        return false
    }
    if (authority != EXTERNAL_STORAGE_AUTHORITY) {
        safeLogWarn("Rejected SAF relay intent with unexpected authority: $authority")
        coordinator.cancel(nonce)
        return false
    }
    if (targetPackage.isNullOrBlank() || !isValidPackageName(targetPackage)) {
        safeLogWarn("Rejected SAF relay intent with invalid target package: $targetPackage")
        coordinator.cancel(nonce)
        return false
    }
    val future = coordinator.consume(nonce)
    if (future == null) {
        safeLogWarn("Rejected SAF relay intent with unknown or expired nonce")
        return false
    }
    return try {
        performGrant(targetPackage)
        future.complete(true)
        true
    } catch (t: Throwable) {
        safeLogWarn("SAF grantUriPermission failed for $targetPackage", t)
        future.complete(false)
        false
    }
}

internal fun isValidExternalStorageTreeUri(treeUri: String): Boolean {
    if (treeUri.indexOf('\u0000') >= 0 || treeUri.indexOf('\n') >= 0 || treeUri.indexOf('\r') >= 0) {
        return false
    }
    return treeUri.startsWith("content://$EXTERNAL_STORAGE_AUTHORITY/tree/") &&
        treeUri.length > "content://$EXTERNAL_STORAGE_AUTHORITY/tree/".length
}

internal fun buildSafRelayScript(
    apkPath: String,
    selfPackageName: String,
    targetPackage: String,
    treeUri: String,
    nonce: String,
): String {
    require(isSafeClasspathPath(apkPath)) { "Unsafe APK classpath: $apkPath" }
    requireValidPackageName(selfPackageName)
    requireValidPackageName(targetPackage)
    require(isValidExternalStorageTreeUri(treeUri)) { "Invalid SAF tree URI: $treeUri" }
    require(nonce.isNotBlank() && nonce.none { it.isWhitespace() || it == '\u0000' }) {
        "Invalid SAF relay nonce"
    }
    val quotedSelf = shellSingleQuote(selfPackageName)
    val quotedTarget = shellSingleQuote(targetPackage)
    val quotedUri = shellSingleQuote(treeUri)
    val quotedNonce = shellSingleQuote(nonce)
    return buildString {
        appendLine("#!/system/bin/sh")
        appendLine("cmd deviceidle tempwhitelist -d $TEMP_WHITELIST_DURATION_MS $quotedSelf >/dev/null 2>&1 || true")
        appendLine(
            "OUT=\$(CLASSPATH=$apkPath app_process /system/bin $SAF_GRANT_TOOL_CLASS relay $quotedSelf $quotedTarget $quotedUri $quotedNonce 2>&1)",
        )
        appendLine("LINE=\$(echo \"\$OUT\" | tr '\\r' '\\n' | grep -m1 -E '^(OK|ERR:)')")
        appendLine("if [ -n \"\$LINE\" ]; then")
        appendLine("  echo \"\$LINE\"")
        appendLine("else")
        appendLine("  LAST=\$(echo \"\$OUT\" | tr '\\r' '\\n' | grep -v '^[ ]*\$' | tail -n 1)")
        appendLine("  echo \"ERR:\${LAST:-empty app_process output}\"")
        appendLine("fi")
    }
}

internal fun buildSafTakeScript(
    apkPath: String,
    targetPackage: String,
    treeUri: String,
): String {
    require(isSafeClasspathPath(apkPath)) { "Unsafe APK classpath: $apkPath" }
    requireValidPackageName(targetPackage)
    require(isValidExternalStorageTreeUri(treeUri)) { "Invalid SAF tree URI: $treeUri" }
    val quotedTarget = shellSingleQuote(targetPackage)
    val quotedUri = shellSingleQuote(treeUri)
    return buildString {
        appendLine("#!/system/bin/sh")
        appendLine(
            "OUT=\$(CLASSPATH=$apkPath app_process /system/bin $SAF_GRANT_TOOL_CLASS take $quotedTarget $quotedUri 2>&1)",
        )
        appendLine("LINE=\$(echo \"\$OUT\" | tr '\\r' '\\n' | grep -m1 -E '^(OK|ERR:)')")
        appendLine("if [ -n \"\$LINE\" ]; then")
        appendLine("  echo \"\$LINE\"")
        appendLine("else")
        appendLine("  LAST=\$(echo \"\$OUT\" | tr '\\r' '\\n' | grep -v '^[ ]*\$' | tail -n 1)")
        appendLine("  echo \"ERR:\${LAST:-empty app_process output}\"")
        appendLine("fi")
    }
}

private fun isSafeClasspathPath(path: String): Boolean =
    path.isNotEmpty() && path.none { it.isWhitespace() || it == '\u0000' || it == '\'' || it == '"' }

private fun isOkReply(reply: String): Boolean = firstLine(reply) == OK_MARKER

private fun firstLine(reply: String): String =
    reply.lineSequence().firstOrNull()?.trim().orEmpty()

private fun safeLogWarn(message: String, throwable: Throwable? = null) {
    runCatching {
        if (throwable != null) {
            Log.w(TAG, message, throwable)
        } else {
            Log.w(TAG, message)
        }
    }
}
