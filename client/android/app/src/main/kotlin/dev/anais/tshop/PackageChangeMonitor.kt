package dev.anais.tshop

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log

private const val TAG = "PackageChangeMonitor"
internal const val EVENT_TYPE_PACKAGE_CHANGED = "package_changed"

/**
 * Observes Android package addition, removal, and replacement broadcasts so
 * Dart can rescan installed packages as soon as an uninstall or external
 * install finishes.
 */
class PackageChangeMonitor(
    private val context: Context,
) {
    private var listener: ((Map<String, Any?>) -> Unit)? = null
    private var receiverRegistered = false

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                val activeListener = listener ?: return
                val payload =
                    resolvePackageChangeEvent(
                        action = intent.action,
                        packageName = intent.data?.schemeSpecificPart,
                        replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false),
                    ) ?: return
                activeListener(payload)
            }
        }

    /** Starts listening for Android package broadcasts and forwarding them to [onEvent]. */
    fun start(onEvent: (Map<String, Any?>) -> Unit) {
        listener = onEvent
        registerReceiver()
    }

    /** Stops listening for Android package broadcasts and clears the active listener. */
    fun stop() {
        listener = null
        unregisterReceiver()
    }

    private fun registerReceiver() {
        if (receiverRegistered) {
            return
        }
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
                addDataScheme("package")
            }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
            receiverRegistered = true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register package change receiver", t)
        }
    }

    private fun unregisterReceiver() {
        if (!receiverRegistered) {
            return
        }
        receiverRegistered = false
        runCatching {
            context.unregisterReceiver(receiver)
        }
    }
}

internal fun resolvePackageChangeEvent(
    action: String?,
    packageName: String?,
    replacing: Boolean,
): Map<String, Any>? {
    val trimmedPackage = packageName?.trim().orEmpty()
    if (trimmedPackage.isEmpty()) {
        return null
    }
    return when (action) {
        Intent.ACTION_PACKAGE_REMOVED -> {
            if (replacing) null else packageChangedPayload(trimmedPackage)
        }

        Intent.ACTION_PACKAGE_FULLY_REMOVED,
        Intent.ACTION_PACKAGE_ADDED,
        Intent.ACTION_PACKAGE_REPLACED,
        -> {
            packageChangedPayload(trimmedPackage)
        }

        else -> null
    }
}

private fun packageChangedPayload(packageName: String): Map<String, Any> =
    mapOf(
        "type" to EVENT_TYPE_PACKAGE_CHANGED,
        "packageName" to packageName,
        "sessionId" to 0,
    )
