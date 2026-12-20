package dev.anais.tshop.autoconfig

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.system.Os
import java.lang.reflect.InvocationTargetException

private const val CMD_RELAY = "relay"
private const val CMD_TAKE = "take"
private const val MANAGE_DOCUMENTS_PERMISSION = "android.permission.MANAGE_DOCUMENTS"
private const val DOCUMENTS_UI_AOSP = "com.android.documentsui"
private const val DOCUMENTS_UI_GMS = "com.google.android.documentsui"
private const val USER_SYSTEM = 0
private const val OK_LINE = "OK"
private const val ERR_PREFIX = "ERR:"
private const val RELAY_INTENT_FLAGS =
    Intent.FLAG_GRANT_READ_URI_PERMISSION or
        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
private const val PERSISTABLE_MODE_FLAGS =
    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

internal sealed class SafGrantCommand {
    data class Relay(
        val tshopPackage: String,
        val targetPackage: String,
        val treeUri: String,
        val nonce: String,
    ) : SafGrantCommand()

    data class Take(
        val targetPackage: String,
        val treeUri: String,
    ) : SafGrantCommand()
}

private data class DocumentsUiIdentity(
    val packageName: String,
    val uid: Int,
)

/**
 * Standalone `app_process` root entry point for granting persisted SAF tree
 * URIs without UI or reboot.
 *
 * Usage:
 * - `relay <tshopPkg> <targetPkg> <treeUri> <nonce>`
 * - `take <targetPkg> <treeUri>`
 *
 * Always emits a single `OK` or `ERR:<reason>` line on stdout to satisfy
 * `PServiceBridge`'s single-line stdout contract.
 */
object SafGrantTool {
    @JvmStatic
    fun main(args: Array<String>) {
        val output = try {
            val command = parseSafGrantCommand(args).getOrElse { err ->
                println(formatErrorLine(err.message ?: "invalid arguments"))
                return
            }
            when (command) {
                is SafGrantCommand.Relay -> executeRelay(command)
                is SafGrantCommand.Take -> executeTake(command)
            }
            OK_LINE
        } catch (t: Throwable) {
            val unwrapped = unwrapThrowable(t)
            formatErrorLine(unwrapped.message ?: unwrapped.javaClass.simpleName)
        }
        println(output)
    }

    @SuppressLint("PrivateApi")
    private fun executeRelay(cmd: SafGrantCommand.Relay) {
        val pm = getPackageManagerService()
        val docsUi = resolveDocumentsUiIdentity(pm)

        @Suppress("DEPRECATION")
        Os.setgid(docsUi.uid)
        @Suppress("DEPRECATION")
        Os.setuid(docsUi.uid)

        val intent = Intent().apply {
            component = ComponentName(cmd.tshopPackage, SAF_RELAY_SERVICE_CLASS)
            data = Uri.parse(cmd.treeUri)
            putExtra(EXTRA_TARGET_PACKAGE, cmd.targetPackage)
            putExtra(EXTRA_NONCE, cmd.nonce)
            addFlags(RELAY_INTENT_FLAGS)
        }

        val am = getActivityManagerService()
        val started = invokeStartService(
            activityManager = am,
            intent = intent,
            callingPackage = docsUi.packageName,
        )
        if (started == null) {
            throw IllegalStateException("startService returned null (SafRelayService not found)")
        }
        if (started.packageName == "?" || started.packageName == "!") {
            throw IllegalStateException("startService rejected: ${started.flattenToShortString()}")
        }
    }

    @SuppressLint("PrivateApi")
    private fun executeTake(cmd: SafGrantCommand.Take) {
        val ugm = getUriGrantsManagerService()
        val uri = Uri.parse(cmd.treeUri)
        invokeTakePersistableUriPermission(
            uriGrantsManager = ugm,
            uri = uri,
            modeFlags = PERSISTABLE_MODE_FLAGS,
            toPackage = cmd.targetPackage,
            userId = USER_SYSTEM,
        )
    }
}

internal fun parseSafGrantCommand(args: Array<String>): Result<SafGrantCommand> {
    if (args.isEmpty()) {
        return Result.failure(IllegalArgumentException("missing subcommand (expected relay or take)"))
    }
    return when (args[0]) {
        CMD_RELAY -> {
            if (args.size != 5) {
                return Result.failure(
                    IllegalArgumentException(
                        "relay requires 4 args: <tshopPkg> <targetPkg> <treeUri> <nonce>",
                    ),
                )
            }
            val tshopPkg = args[1]
            val targetPkg = args[2]
            val treeUri = args[3]
            val nonce = args[4]
            if (!isValidPackageName(tshopPkg)) {
                return Result.failure(IllegalArgumentException("invalid tshopPkg: $tshopPkg"))
            }
            if (!isValidPackageName(targetPkg)) {
                return Result.failure(IllegalArgumentException("invalid targetPkg: $targetPkg"))
            }
            if (!isValidExternalStorageTreeUri(treeUri)) {
                return Result.failure(IllegalArgumentException("invalid treeUri: $treeUri"))
            }
            if (nonce.isBlank()) {
                return Result.failure(IllegalArgumentException("blank nonce"))
            }
            Result.success(SafGrantCommand.Relay(tshopPkg, targetPkg, treeUri, nonce))
        }

        CMD_TAKE -> {
            if (args.size != 3) {
                return Result.failure(
                    IllegalArgumentException("take requires 2 args: <targetPkg> <treeUri>"),
                )
            }
            val targetPkg = args[1]
            val treeUri = args[2]
            if (!isValidPackageName(targetPkg)) {
                return Result.failure(IllegalArgumentException("invalid targetPkg: $targetPkg"))
            }
            if (!isValidExternalStorageTreeUri(treeUri)) {
                return Result.failure(IllegalArgumentException("invalid treeUri: $treeUri"))
            }
            Result.success(SafGrantCommand.Take(targetPkg, treeUri))
        }

        else -> Result.failure(IllegalArgumentException("unknown subcommand: ${args[0]}"))
    }
}

internal fun formatErrorLine(reason: String): String {
    val singleLine = reason
        .replace('\r', ' ')
        .replace('\n', ' ')
        .trim()
        .ifEmpty { "unknown error" }
    return "$ERR_PREFIX$singleLine"
}

@SuppressLint("PrivateApi")
private fun getServiceBinder(name: String): IBinder {
    val sm = Class.forName("android.os.ServiceManager")
    val getService = sm.getMethod("getService", String::class.java)
    return getService.invoke(null, name) as? IBinder
        ?: throw IllegalStateException("System service not found: $name")
}

@SuppressLint("PrivateApi")
private fun getPackageManagerService(): Any {
    val binder = getServiceBinder("package")
    val stub = Class.forName("android.content.pm.IPackageManager\$Stub")
    val asInterface = stub.getMethod("asInterface", IBinder::class.java)
    return asInterface.invoke(null, binder)
        ?: throw IllegalStateException("IPackageManager.Stub.asInterface returned null")
}

@SuppressLint("PrivateApi")
private fun getActivityManagerService(): Any {
    runCatching {
        val amClass = Class.forName("android.app.ActivityManager")
        val getService = amClass.getMethod("getService")
        getService.invoke(null)
    }.getOrNull()?.let { return it }

    val binder = getServiceBinder("activity")
    val stub = Class.forName("android.app.IActivityManager\$Stub")
    val asInterface = stub.getMethod("asInterface", IBinder::class.java)
    return asInterface.invoke(null, binder)
        ?: throw IllegalStateException("IActivityManager.Stub.asInterface returned null")
}

@SuppressLint("PrivateApi")
private fun getUriGrantsManagerService(): Any {
    runCatching {
        val ugmClass = Class.forName("android.app.UriGrantsManager")
        val getService = ugmClass.getMethod("getService")
        getService.invoke(null)
    }.getOrNull()?.let { return it }

    val binder = getServiceBinder("uri_grants")
    val stub = Class.forName("android.app.IUriGrantsManager\$Stub")
    val asInterface = stub.getMethod("asInterface", IBinder::class.java)
    return asInterface.invoke(null, binder)
        ?: throw IllegalStateException("IUriGrantsManager.Stub.asInterface returned null")
}

private fun resolveDocumentsUiIdentity(pm: Any): DocumentsUiIdentity {
    val dynamicCandidates = findPackagesHoldingManageDocuments(pm)
    val orderedCandidates = LinkedHashSet<String>()
    for (preferred in listOf(DOCUMENTS_UI_AOSP, DOCUMENTS_UI_GMS)) {
        if (preferred in dynamicCandidates) {
            orderedCandidates.add(preferred)
        }
    }
    orderedCandidates.addAll(dynamicCandidates)
    orderedCandidates.add(DOCUMENTS_UI_AOSP)
    orderedCandidates.add(DOCUMENTS_UI_GMS)

    for (pkg in orderedCandidates) {
        val uid = resolvePackageUid(pm, pkg)
        if (uid > 0) {
            return DocumentsUiIdentity(packageName = pkg, uid = uid)
        }
    }
    throw IllegalStateException("Unable to resolve UID for MANAGE_DOCUMENTS holder")
}

private fun findPackagesHoldingManageDocuments(pm: Any): List<String> {
    val permissions = arrayOf(MANAGE_DOCUMENTS_PERMISSION)
    val pmClass = pm.javaClass
    val slice = runCatching {
        val method = pmClass.getMethod(
            "getPackagesHoldingPermissions",
            Array<String>::class.java,
            Long::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )
        method.invoke(pm, permissions, 0L, USER_SYSTEM)
    }.recoverCatching {
        val method = pmClass.getMethod(
            "getPackagesHoldingPermissions",
            Array<String>::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )
        method.invoke(pm, permissions, 0, USER_SYSTEM)
    }.getOrNull() ?: return emptyList()

    val list = runCatching {
        slice.javaClass.getMethod("getList").invoke(slice) as? List<*>
    }.getOrNull() ?: return emptyList()

    val packages = ArrayList<String>()
    for (entry in list) {
        if (entry == null) continue
        val pkgName = runCatching {
            entry.javaClass.getField("packageName").get(entry) as? String
        }.getOrNull()
        if (!pkgName.isNullOrBlank()) {
            packages.add(pkgName)
        }
    }
    return packages
}

private fun resolvePackageUid(pm: Any, packageName: String): Int {
    val pmClass = pm.javaClass
    val uidLongFlags = runCatching {
        val method = pmClass.getMethod(
            "getPackageUid",
            String::class.java,
            Long::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )
        (method.invoke(pm, packageName, 0L, USER_SYSTEM) as? Int) ?: -1
    }.getOrNull()
    if (uidLongFlags != null && uidLongFlags > 0) {
        return uidLongFlags
    }
    return runCatching {
        val method = pmClass.getMethod(
            "getPackageUid",
            String::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )
        (method.invoke(pm, packageName, 0, USER_SYSTEM) as? Int) ?: -1
    }.getOrDefault(-1)
}

private fun invokeStartService(
    activityManager: Any,
    intent: Intent,
    callingPackage: String,
): ComponentName? {
    val candidates = activityManager.javaClass.methods.filter { it.name == "startService" }

    // Android 11–16 (7 params):
    // (IApplicationThread, Intent, String resolvedType, boolean requireForeground,
    //  String callingPackage, String callingFeatureId, int userId)
    val sevenParam = candidates.firstOrNull { method ->
        val types = method.parameterTypes
        types.size == 7 &&
            types[1] == Intent::class.java &&
            types[2] == String::class.java &&
            types[3] == Boolean::class.javaPrimitiveType &&
            types[4] == String::class.java &&
            types[5] == String::class.java &&
            types[6] == Int::class.javaPrimitiveType
    }
    if (sevenParam != null) {
        return sevenParam.invoke(
            activityManager,
            null,
            intent,
            null,
            false,
            callingPackage,
            null,
            USER_SYSTEM,
        ) as? ComponentName
    }

    // Android 10 fallback (6 params without callingFeatureId):
    val sixParam = candidates.firstOrNull { method ->
        val types = method.parameterTypes
        types.size == 6 &&
            types[1] == Intent::class.java &&
            types[2] == String::class.java &&
            types[3] == Boolean::class.javaPrimitiveType &&
            types[4] == String::class.java &&
            types[5] == Int::class.javaPrimitiveType
    }
    if (sixParam != null) {
        return sixParam.invoke(
            activityManager,
            null,
            intent,
            null,
            false,
            callingPackage,
            USER_SYSTEM,
        ) as? ComponentName
    }

    throw NoSuchMethodException("No compatible IActivityManager.startService overload found")
}

private fun invokeTakePersistableUriPermission(
    uriGrantsManager: Any,
    uri: Uri,
    modeFlags: Int,
    toPackage: String,
    userId: Int,
) {
    val candidates = uriGrantsManager.javaClass.methods.filter {
        it.name == "takePersistableUriPermission"
    }
    val fourParam = candidates.firstOrNull { method ->
        val types = method.parameterTypes
        types.size == 4 &&
            types[0] == Uri::class.java &&
            types[1] == Int::class.javaPrimitiveType &&
            types[2] == String::class.java &&
            types[3] == Int::class.javaPrimitiveType
    }
    if (fourParam != null) {
        fourParam.invoke(uriGrantsManager, uri, modeFlags, toPackage, userId)
        return
    }
    throw NoSuchMethodException(
        "No compatible IUriGrantsManager.takePersistableUriPermission overload found",
    )
}

private fun unwrapThrowable(throwable: Throwable): Throwable {
    var current = throwable
    while (current is InvocationTargetException && current.targetException != null) {
        current = current.targetException
    }
    return current
}
