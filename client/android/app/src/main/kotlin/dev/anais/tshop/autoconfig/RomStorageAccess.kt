package dev.anais.tshop.autoconfig

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.IOException

private const val MANAGE_EXTERNAL_STORAGE_APP_OP = "MANAGE_EXTERNAL_STORAGE"

/**
 * Obtains tShop's own filesystem access on demand for ROM storage actions.
 * Root execution alone does not give the app process access through Android's
 * scoped-storage mount. No grant is attempted at startup or when access already
 * exists; every action rechecks it so revocations are not hidden by a cache.
 */
class RomStorageAccess internal constructor(
    private val sdkInt: Int,
    private val packageName: String,
    private val root: RootFs,
    private val hasAccess: () -> Boolean,
) {
    constructor(
        context: Context,
        root: RootFs = ShellRootFs(context),
    ) : this(
        sdkInt = Build.VERSION.SDK_INT,
        packageName = context.packageName,
        root = root,
        hasAccess = { hasRomStorageAccess(context) },
    )

    @Synchronized
    fun ensureAccess() {
        if (hasAccess()) {
            return
        }
        val granted = if (sdkInt >= Build.VERSION_CODES.R) {
            root.allowAppOp(packageName, MANAGE_EXTERNAL_STORAGE_APP_OP)
        } else {
            root.grantPermission(packageName, Manifest.permission.READ_EXTERNAL_STORAGE) &&
                root.grantPermission(packageName, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (!granted || !hasAccess()) {
            throw IOException("ROM storage access is unavailable. Root storage permission could not be granted.")
        }
    }
}

private fun hasRomStorageAccess(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        return Environment.isExternalStorageManager()
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !Environment.isExternalStorageLegacy()) {
        return false
    }
    return context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED &&
        context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED
}
