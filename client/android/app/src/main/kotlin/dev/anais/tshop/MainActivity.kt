package dev.anais.tshop

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import dev.anais.tshop.autoconfig.AutoConfigRegistry
import dev.anais.tshop.autoconfig.BiosScanner
import dev.anais.tshop.autoconfig.DeviceProfile
import dev.anais.tshop.autoconfig.PostConfigContext
import dev.anais.tshop.autoconfig.RomLayoutResolver
import dev.anais.tshop.autoconfig.RomScanner
import dev.anais.tshop.autoconfig.RomStorageAccess
import dev.anais.tshop.autoconfig.RomStorageContext
import dev.anais.tshop.autoconfig.RootBackend
import dev.anais.tshop.autoconfig.RootBridge
import dev.anais.tshop.autoconfig.RootSafGranter
import dev.anais.tshop.autoconfig.ShellRootFs
import dev.anais.tshop.autoconfig.UrlConnectionAutoConfigHttpClient
import dev.anais.tshop.autoconfig.inferVolumeIdFromPath
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

private const val TAG = "MainActivity"
private const val APP_SERVICES_CHANNEL = "dev.anais.tshop/app_services"
private const val INSTALL_EVENTS_CHANNEL = "dev.anais.tshop/install_events"
private const val GAMEPAD_HAT_CHANNEL = "dev.anais.tshop/gamepad_hat"
private const val CONTROLLER_LAYOUT_CHANNEL = "dev.anais.tshop/controller_layout"
private const val HAT_AXIS_THRESHOLD = 0.5f
private const val IO_THREAD_COUNT = 2

/** Optional post-install emulator auto-configuration request parsed from Dart. */
private data class PendingAutoConfig(
    val enabled: Boolean,
    val isFreshInstall: Boolean,
    val romsRootPath: String?,
    val romsVolumeId: String?,
) {
    val isEligible: Boolean
        get() = enabled && isFreshInstall && !romsRootPath.isNullOrBlank()
}

/**
 * Flutter host activity wiring Android package services, install lifecycle events,
 * controller layout detection, and gamepad `AXIS_HAT_X/Y` d-pad input into Dart.
 */
class MainActivity : FlutterActivity() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor: ExecutorService = Executors.newFixedThreadPool(IO_THREAD_COUNT)
    private val romLayoutResolver = RomLayoutResolver()
    private val romStorageAccess by lazy { RomStorageAccess(applicationContext) }
    private val pendingAutoConfigs = ConcurrentHashMap<String, PendingAutoConfig>()
    private lateinit var controllerLayoutMonitor: ControllerLayoutMonitor
    private lateinit var packageChangeMonitor: PackageChangeMonitor

    @Volatile
    private var installEventSink: EventChannel.EventSink? = null

    @Volatile
    private var gamepadHatSink: EventChannel.EventSink? = null

    @Volatile
    private var controllerLayoutSink: EventChannel.EventSink? = null

    private var lastHatX: Int = 0
    private var lastHatY: Int = 0
    private var lastAnalogActive: Boolean = false

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        controllerLayoutMonitor = ControllerLayoutMonitor(applicationContext, mainHandler)
        packageChangeMonitor = PackageChangeMonitor(applicationContext)
        val messenger = flutterEngine.dartExecutor.binaryMessenger

        MethodChannel(messenger, APP_SERVICES_CHANNEL)
            .setMethodCallHandler(::handleMethodCall)

        EventChannel(messenger, INSTALL_EVENTS_CHANNEL)
            .setStreamHandler(
                object : EventChannel.StreamHandler {
                    override fun onListen(
                        arguments: Any?,
                        events: EventChannel.EventSink,
                    ) {
                        installEventSink = events
                        packageChangeMonitor.start(::emitInstallEvent)
                    }

                    override fun onCancel(arguments: Any?) {
                        packageChangeMonitor.stop()
                        installEventSink = null
                    }
                },
            )

        EventChannel(messenger, GAMEPAD_HAT_CHANNEL)
            .setStreamHandler(
                object : EventChannel.StreamHandler {
                    override fun onListen(
                        arguments: Any?,
                        events: EventChannel.EventSink,
                    ) {
                        lastHatX = 0
                        lastHatY = 0
                        lastAnalogActive = false
                        gamepadHatSink = events
                    }

                    override fun onCancel(arguments: Any?) {
                        gamepadHatSink = null
                    }
                },
            )

        EventChannel(messenger, CONTROLLER_LAYOUT_CHANNEL)
            .setStreamHandler(
                object : EventChannel.StreamHandler {
                    override fun onListen(
                        arguments: Any?,
                        events: EventChannel.EventSink,
                    ) {
                        controllerLayoutSink = events
                        controllerLayoutMonitor.start(::emitControllerLayout)
                    }

                    override fun onCancel(arguments: Any?) {
                        controllerLayoutMonitor.stop()
                        controllerLayoutSink = null
                    }
                },
            )

        PackageInstallerBridge.setEventListener(::handlePackageInstallerEvent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureFlutterViewFocused()
    }

    override fun onResume() {
        super.onResume()
        ensureFlutterViewFocused()
        if (::controllerLayoutMonitor.isInitialized) {
            controllerLayoutMonitor.refresh()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            ensureFlutterViewFocused()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        ensureFlutterViewFocused()
        if (::controllerLayoutMonitor.isInitialized && isGamepadKeySource(event)) {
            controllerLayoutMonitor.recordActiveGamepad(event.deviceId)
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (isGamepadMotionSource(event)) {
            if (::controllerLayoutMonitor.isInitialized) {
                controllerLayoutMonitor.recordActiveGamepad(event.deviceId)
            }
            val hatX = quantizeHatAxis(event.getAxisValue(MotionEvent.AXIS_HAT_X))
            val hatY = quantizeHatAxis(event.getAxisValue(MotionEvent.AXIS_HAT_Y))
            val hatChanged = hatX != lastHatX || hatY != lastHatY
            if (hatChanged) {
                lastHatX = hatX
                lastHatY = hatY
                emitGamepadHatEvent(hatX, hatY)
            }
            val hatActive = hatX != 0 || hatY != 0
            val analogActive = hasAnalogStickInput(event)
            val analogChanged = analogActive != lastAnalogActive
            lastAnalogActive = analogActive
            if (gamepadHatSink != null && (hatChanged || hatActive) && !analogActive && !analogChanged) {
                return true
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onDestroy() {
        PackageInstallerBridge.setEventListener(null)
        pendingAutoConfigs.clear()
        if (::controllerLayoutMonitor.isInitialized) {
            controllerLayoutMonitor.stop()
        }
        if (::packageChangeMonitor.isInitialized) {
            packageChangeMonitor.stop()
        }
        installEventSink = null
        gamepadHatSink = null
        controllerLayoutSink = null
        ioExecutor.shutdown()
        super.onDestroy()
    }

    private fun ensureFlutterViewFocused() {
        val flutterView = findViewById<View>(FLUTTER_VIEW_ID) ?: return
        if (!flutterView.hasFocus()) {
            flutterView.isFocusable = true
            flutterView.isFocusableInTouchMode = true
            flutterView.requestFocus()
        }
    }

    private fun handleMethodCall(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        when (call.method) {
            "deviceInfo" -> {
                handleDeviceInfo(result)
            }

            "scanInstalled" -> {
                handleScanInstalled(result)
            }

            "metCapabilities" -> {
                handleMetCapabilities(result)
            }

            "controllerLayout" -> {
                handleControllerLayout(result)
            }

            "canRequestPackageInstalls" -> {
                handleCanRequestPackageInstalls(result)
            }

            "availableStorageBytes" -> {
                handleAvailableStorageBytes(result)
            }

            "openInstallPermissionSettings" -> {
                handleOpenInstallPermissionSettings(result)
            }

            "installApkFile" -> {
                handleInstallApkFile(call, result)
            }

            "canAutoConfigure" -> {
                handleCanAutoConfigure(call, result)
            }

            "detectStorageVolumes" -> {
                handleDetectStorageVolumes(result)
            }

            "listDirectory" -> {
                handleListDirectory(call, result)
            }

            "isDirectoryEmpty" -> {
                handleIsDirectoryEmpty(call, result)
            }

            "createDirectory" -> {
                handleCreateDirectory(call, result)
            }

            "scaffoldRomsFolder" -> {
                handleScaffoldRomsFolder(call, result)
            }

            "scanRomSystems" -> {
                handleScanRomSystems(call, result)
            }

            "launchPendingConfirmation" -> {
                handleLaunchPendingConfirmation(call, result)
            }

            "cancelPendingConfirmation" -> {
                handleCancelPendingConfirmation(call, result)
            }

            "openInstalled" -> {
                handleOpenInstalled(call, result)
            }

            "uninstallPackage" -> {
                handleUninstallPackage(call, result)
            }

            "configureCrashReporter" -> {
                handleConfigureCrashReporter(call, result)
            }

            "captureLogcat" -> {
                handleCaptureLogcat(result)
            }

            "readPendingCrashReport" -> {
                handleReadPendingCrashReport(result)
            }

            "clearPendingCrashReport" -> {
                handleClearPendingCrashReport(result)
            }

            "exitApp" -> {
                handleExitApp(result)
            }

            else -> {
                result.notImplemented()
            }
        }
    }

    private fun handleDeviceInfo(result: MethodChannel.Result) {
        ioExecutor.execute {
            try {
                val rootBackend = RootBridge.default.detectBackend()
                val hasPService = rootBackend == RootBackend.PSERVICE || RootBridge.default.isPServiceAvailable()
                val hasRootPowers = rootBackend != RootBackend.NONE
                val info = PackageScanner.deviceInfo(
                    context = applicationContext,
                    hasPService = hasPService,
                    hasRootPowers = hasRootPowers,
                    rootBackend = rootBackend.wireName,
                )
                postSuccess(result, info)
            } catch (t: Throwable) {
                postError(result, "DEVICE_INFO_FAILED", t.message ?: "Failed to read device info")
            }
        }
    }

    private fun handleScanInstalled(result: MethodChannel.Result) {
        ioExecutor.execute {
            try {
                val packages = PackageScanner.scanInstalled(applicationContext)
                postSuccess(result, packages)
            } catch (t: Throwable) {
                postError(result, "SCAN_FAILED", t.message ?: "Failed to scan installed packages")
            }
        }
    }

    private fun handleMetCapabilities(result: MethodChannel.Result) {
        ioExecutor.execute {
            try {
                val capabilities = DeviceCapabilities.detect(applicationContext)
                postSuccess(result, capabilities)
            } catch (t: Throwable) {
                postError(
                    result,
                    "CAPABILITIES_FAILED",
                    t.message ?: "Failed to detect device capabilities",
                )
            }
        }
    }

    private fun handleControllerLayout(result: MethodChannel.Result) {
        try {
            result.success(controllerLayoutMonitor.currentSnapshot().toChannelMap())
        } catch (t: Throwable) {
            result.error(
                "CONTROLLER_LAYOUT_FAILED",
                t.message ?: "Failed to read controller layout",
                null,
            )
        }
    }

    private fun handleCanRequestPackageInstalls(result: MethodChannel.Result) {
        if (PackageScanner.canRequestPackageInstalls(applicationContext)) {
            result.success(true)
            return
        }
        ioExecutor.execute {
            try {
                postSuccess(result, SuBridge.isAvailable())
            } catch (t: Throwable) {
                Log.w(TAG, "SuBridge availability check failed", t)
                postSuccess(result, false)
            }
        }
    }

    private fun handleOpenInstallPermissionSettings(result: MethodChannel.Result) {
        try {
            PackageScanner.openInstallPermissionSettings(this)
            result.success(null)
        } catch (t: Throwable) {
            result.error(
                "OPEN_SETTINGS_FAILED",
                t.message ?: "Could not open install unknown apps settings",
                null,
            )
        }
    }

    private fun handleAvailableStorageBytes(result: MethodChannel.Result) {
        ioExecutor.execute {
            try {
                val bytes = PackageScanner.availableStorageBytes(applicationContext)
                postSuccess(result, bytes)
            } catch (t: Throwable) {
                postError(
                    result,
                    "STORAGE_CHECK_FAILED",
                    t.message ?: "Failed to read available storage",
                )
            }
        }
    }

    private fun handleInstallApkFile(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val packageName = call.argument<String>("packageName")?.trim().orEmpty()
        val filePath = call.argument<String>("filePath")?.trim().orEmpty()
        val autoConfig = parsePendingAutoConfig(call.argument<Map<String, Any?>>("autoConfig"))
        if (packageName.isEmpty() || filePath.isEmpty()) {
            result.error(
                "INVALID_ARGS",
                "installApkFile requires non-empty packageName and filePath",
                null,
            )
            return
        }

        ioExecutor.execute {
            val apkFile = File(filePath)
            if (!apkFile.exists() || !apkFile.isFile) {
                postError(result, "FILE_NOT_FOUND", "APK file not found: $filePath")
                return@execute
            }

            val rootBackend = RootBridge.default.detectBackend()
            if (rootBackend != RootBackend.NONE &&
                tryRootInstall(
                    bridgeName = "RootBridge (${rootBackend.wireName})",
                    packageName = packageName,
                    installResult = RootBridge.default.installApk(applicationContext, apkFile),
                    result = result,
                    autoConfig = autoConfig,
                )
            ) {
                return@execute
            }

            if (SuBridge.isAvailable() &&
                tryRootInstall(
                    bridgeName = "SuBridge",
                    packageName = packageName,
                    installResult = SuBridge.installApk(apkFile),
                    result = result,
                )
            ) {
                return@execute
            }

            if (autoConfig != null && autoConfig.isEligible) {
                pendingAutoConfigs[packageName] = autoConfig
            } else {
                pendingAutoConfigs.remove(packageName)
            }

            try {
                PackageInstallerBridge.startInstall(applicationContext, packageName, apkFile)
                postSuccess(result, null)
            } catch (t: Throwable) {
                pendingAutoConfigs.remove(packageName)
                postError(
                    result,
                    "INSTALL_FAILED",
                    t.message ?: "Failed to start PackageInstaller session",
                )
            }
        }
    }

    private fun tryRootInstall(
        bridgeName: String,
        packageName: String,
        installResult: Result<Unit>,
        result: MethodChannel.Result,
        autoConfig: PendingAutoConfig? = null,
    ): Boolean {
        if (installResult.isSuccess) {
            pendingAutoConfigs.remove(packageName)
            if (autoConfig != null && autoConfig.isEligible) {
                runPostInstallAutoConfig(packageName, autoConfig)
            }
            emitInstallEvent(
                mapOf(
                    "type" to "succeeded",
                    "packageName" to packageName,
                    "sessionId" to 0,
                ),
            )
            postSuccess(result, null)
            return true
        }
        val failureDetail = installResult.exceptionOrNull()?.message
        if (InstallFailureClassifier.isDefinitivePmInstallFailure(failureDetail)) {
            val classified = InstallFailureClassifier.classifyPmInstallFailure(
                detail = failureDetail,
                packageName = packageName,
            )
            Log.w(
                TAG,
                "$bridgeName pm install rejected $packageName (${classified.reason}): $failureDetail",
            )
            emitInstallEvent(
                mapOf(
                    "type" to "failed",
                    "packageName" to packageName,
                    "sessionId" to 0,
                    "reason" to classified.reason,
                    "message" to classified.userMessage,
                    "aborted" to classified.aborted,
                ),
            )
            postSuccess(result, null)
            return true
        }
        Log.w(
            TAG,
            "$bridgeName install failed for $packageName; falling back",
            installResult.exceptionOrNull(),
        )
        return false
    }

    private fun handleCanAutoConfigure(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val packageName = call.argument<String>("packageName")?.trim().orEmpty()
        if (packageName.isEmpty()) {
            result.error("INVALID_ARGS", "canAutoConfigure requires packageName", null)
            return
        }
        ioExecutor.execute {
            try {
                val device = captureDeviceProfile()
                val supported = AutoConfigRegistry.default.canConfigurePackage(packageName, device)
                postSuccess(result, supported)
            } catch (t: Throwable) {
                Log.w(TAG, "canAutoConfigure failed for $packageName", t)
                postSuccess(result, false)
            }
        }
    }

    private fun handleDetectStorageVolumes(result: MethodChannel.Result) {
        ioExecutor.execute {
            try {
                romStorageAccess.ensureAccess()
                val volumes = romLayoutResolver.detectStorageVolumes(applicationContext)
                    .map { it.toChannelMap() }
                postSuccess(result, volumes)
            } catch (t: Throwable) {
                postError(
                    result,
                    "STORAGE_VOLUMES_FAILED",
                    t.message ?: "Failed to detect storage volumes",
                )
            }
        }
    }

    private fun handleListDirectory(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val path = call.argument<String>("path")?.trim().orEmpty()
        if (path.isEmpty()) {
            result.error("INVALID_ARGS", "listDirectory requires path", null)
            return
        }
        ioExecutor.execute {
            try {
                romStorageAccess.ensureAccess()
                val entries = romLayoutResolver.listDirectory(path).map { it.toChannelMap() }
                postSuccess(result, entries)
            } catch (t: Throwable) {
                postError(
                    result,
                    "LIST_DIRECTORY_FAILED",
                    t.message ?: "Failed to list directory",
                )
            }
        }
    }

    private fun handleIsDirectoryEmpty(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val path = call.argument<String>("path")?.trim().orEmpty()
        if (path.isEmpty()) {
            result.error("INVALID_ARGS", "isDirectoryEmpty requires path", null)
            return
        }
        ioExecutor.execute {
            try {
                romStorageAccess.ensureAccess()
                postSuccess(result, romLayoutResolver.isDirectoryEmpty(path))
            } catch (t: Throwable) {
                postError(
                    result,
                    "DIRECTORY_EMPTY_CHECK_FAILED",
                    t.message ?: "Failed to check whether directory is empty",
                )
            }
        }
    }

    private fun handleCreateDirectory(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val parentPath = call.argument<String>("parentPath")?.trim().orEmpty()
        val name = call.argument<String>("name")?.trim().orEmpty()
        if (parentPath.isEmpty() || name.isEmpty()) {
            result.error("INVALID_ARGS", "createDirectory requires parentPath and name", null)
            return
        }
        ioExecutor.execute {
            try {
                romStorageAccess.ensureAccess()
                val createdPath = romLayoutResolver.createDirectory(parentPath, name)
                postSuccess(result, createdPath)
            } catch (t: Throwable) {
                postError(
                    result,
                    "CREATE_DIRECTORY_FAILED",
                    t.message ?: "Failed to create directory",
                )
            }
        }
    }

    private fun handleScaffoldRomsFolder(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val romsRootPath = call.argument<String>("romsRootPath")?.trim().orEmpty()
        if (romsRootPath.isEmpty()) {
            result.error("INVALID_ARGS", "scaffoldRomsFolder requires romsRootPath", null)
            return
        }
        ioExecutor.execute {
            try {
                romStorageAccess.ensureAccess()
                val count = romLayoutResolver.scaffoldRomsFolder(romsRootPath)
                postSuccess(result, count)
            } catch (t: Throwable) {
                postError(
                    result,
                    "SCAFFOLD_ROMS_FAILED",
                    t.message ?: "Failed to scaffold ROMs folder",
                )
            }
        }
    }

    private fun handleScanRomSystems(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val romsRootPath = call.argument<String>("romsRootPath")?.trim().orEmpty()
        if (romsRootPath.isEmpty()) {
            result.error("INVALID_ARGS", "scanRomSystems requires romsRootPath", null)
            return
        }
        ioExecutor.execute {
            try {
                romStorageAccess.ensureAccess()
                postSuccess(result, RomScanner().scanRomSystems(romsRootPath))
            } catch (t: Throwable) {
                postError(
                    result,
                    "ROM_SCAN_FAILED",
                    t.message ?: "Failed to scan ROM systems",
                )
            }
        }
    }

    private fun handlePackageInstallerEvent(event: Map<String, Any?>) {
        val type = event["type"] as? String
        val packageName = (event["packageName"] as? String).orEmpty()

        when (type) {
            "succeeded" -> {
                val pending =
                    if (packageName.isNotEmpty()) {
                        pendingAutoConfigs.remove(packageName)
                    } else {
                        null
                    }
                if (pending != null && pending.isEligible) {
                    try {
                        ioExecutor.execute {
                            runPostInstallAutoConfig(packageName, pending)
                            emitInstallEvent(event)
                        }
                        return
                    } catch (e: RejectedExecutionException) {
                        Log.w(TAG, "Executor shut down before post-install autoconfig for $packageName", e)
                    }
                }
                emitInstallEvent(event)
            }

            "failed", "cancelled" -> {
                if (packageName.isNotEmpty()) {
                    pendingAutoConfigs.remove(packageName)
                }
                emitInstallEvent(event)
            }

            else -> emitInstallEvent(event)
        }
    }

    private fun runPostInstallAutoConfig(
        packageName: String,
        request: PendingAutoConfig,
    ) {
        try {
            if (!request.isEligible) {
                return
            }
            if (!RootBridge.default.hasRootPowers()) {
                return
            }
            val romsRootPath = request.romsRootPath?.trim()?.takeIf { it.isNotEmpty() } ?: return
            val romsVolumeId =
                request.romsVolumeId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: inferVolumeIdFromPath(romsRootPath)

            val packageInfo = loadPackageInfo(packageName) ?: return
            val targetUid = packageInfo.applicationInfo?.uid ?: return
            if (targetUid <= 0) {
                return
            }
            val versionCode =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    packageInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    packageInfo.versionCode.toLong()
                }
            val versionName = packageInfo.versionName.orEmpty()

            val context = PostConfigContext(
                packageName = packageName,
                versionCode = versionCode,
                versionName = versionName,
                targetUid = targetUid,
                device = captureDeviceProfile(),
                storage = RomStorageContext(
                    romsRootPath = romsRootPath,
                    romsVolumeId = romsVolumeId,
                    resolver = romLayoutResolver,
                    bios = BiosScanner(romsRootPath),
                ),
                root = ShellRootFs(applicationContext, RootBridge.default),
                saf = RootSafGranter(applicationContext, RootBridge.default),
                http = UrlConnectionAutoConfigHttpClient(),
                cacheDir = applicationContext.cacheDir,
                apkPath = packageInfo.applicationInfo?.sourceDir,
            )

            val outcome = AutoConfigRegistry.default.runPostInstall(context)
            if (outcome != null) {
                if (outcome.applied) {
                    Log.i(TAG, "Auto-configured $packageName (${outcome.configuratorId}): ${outcome.summary}")
                } else {
                    Log.w(TAG, "Auto-config skipped/failed for $packageName (${outcome.configuratorId}): ${outcome.summary}")
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Post-install auto-configuration failed for $packageName", t)
        }
    }

    private fun captureDeviceProfile(): DeviceProfile =
        DeviceProfile.capture(
            context = applicationContext,
            controllerLayout = controllerLayoutMonitor.currentSnapshot(),
            preferredGamepadDeviceId = controllerLayoutMonitor.lastActiveGamepadId(),
        )

    private fun loadPackageInfo(packageName: String): PackageInfo? =
        runCatching {
            val pm = applicationContext.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
        }.getOrNull()

    private fun handleLaunchPendingConfirmation(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val packageName = call.argument<String>("packageName")?.trim().orEmpty()
        if (packageName.isEmpty()) {
            result.error("INVALID_ARGS", "launchPendingConfirmation requires packageName", null)
            return
        }
        result.success(PackageInstallerBridge.launchPendingConfirmation(this, packageName))
    }

    private fun handleCancelPendingConfirmation(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val packageName = call.argument<String>("packageName")?.trim().orEmpty()
        if (packageName.isEmpty()) {
            result.error("INVALID_ARGS", "cancelPendingConfirmation requires packageName", null)
            return
        }
        pendingAutoConfigs.remove(packageName)
        PackageInstallerBridge.cancelPendingConfirmation(applicationContext, packageName)
        result.success(null)
    }

    private fun handleOpenInstalled(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val packageName = call.argument<String>("packageName")?.trim().orEmpty()
        if (packageName.isEmpty()) {
            result.error("INVALID_ARGS", "openInstalled requires packageName", null)
            return
        }
        try {
            result.success(PackageScanner.openInstalled(this, packageName))
        } catch (t: Throwable) {
            result.error("OPEN_FAILED", t.message ?: "Failed to open $packageName", null)
        }
    }

    private fun handleUninstallPackage(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val packageName = call.argument<String>("packageName")?.trim().orEmpty()
        if (packageName.isEmpty()) {
            result.error("INVALID_ARGS", "uninstallPackage requires packageName", null)
            return
        }
        try {
            PackageScanner.requestUninstall(this, packageName)
            result.success(null)
        } catch (t: Throwable) {
            result.error("UNINSTALL_FAILED", t.message ?: "Failed to uninstall $packageName", null)
        }
    }

    private fun handleConfigureCrashReporter(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        val serverBaseUrl = call.argument<String>("serverBaseUrl")?.trim().orEmpty()
        val channel = call.argument<String>("channel")?.trim().orEmpty()
        val userAgent = call.argument<String>("userAgent")?.trim().orEmpty()
        if (serverBaseUrl.isEmpty()) {
            result.error("INVALID_ARGS", "configureCrashReporter requires serverBaseUrl", null)
            return
        }
        try {
            CrashReporterBridge.configure(
                context = applicationContext,
                serverBaseUrl = serverBaseUrl,
                channel = channel,
                userAgent = userAgent,
            )
            result.success(null)
        } catch (t: Throwable) {
            result.error(
                "CRASH_CONFIG_FAILED",
                t.message ?: "Failed to configure crash reporter",
                null,
            )
        }
    }

    private fun handleCaptureLogcat(result: MethodChannel.Result) {
        ioExecutor.execute {
            try {
                val capture = CrashReporterBridge.captureLogcat(applicationContext)
                postSuccess(
                    result,
                    mapOf(
                        "output" to capture.output,
                        "source" to capture.source,
                    ),
                )
            } catch (t: Throwable) {
                postError(
                    result,
                    "LOGCAT_CAPTURE_FAILED",
                    t.message ?: "Failed to capture logcat",
                )
            }
        }
    }

    private fun handleReadPendingCrashReport(result: MethodChannel.Result) {
        ioExecutor.execute {
            try {
                val pending = CrashReporterBridge.readPendingCrashReport(applicationContext)
                postSuccess(result, pending)
            } catch (t: Throwable) {
                postError(
                    result,
                    "READ_PENDING_CRASH_FAILED",
                    t.message ?: "Failed to read pending crash report",
                )
            }
        }
    }

    private fun handleClearPendingCrashReport(result: MethodChannel.Result) {
        ioExecutor.execute {
            try {
                CrashReporterBridge.clearPendingCrashReport(applicationContext)
                postSuccess(result, null)
            } catch (t: Throwable) {
                postError(
                    result,
                    "CLEAR_PENDING_CRASH_FAILED",
                    t.message ?: "Failed to clear pending crash report",
                )
            }
        }
    }

    private fun handleExitApp(result: MethodChannel.Result) {
        result.success(null)
        finishAndRemoveTask()
    }

    private fun emitInstallEvent(event: Map<String, Any?>) {
        mainHandler.post {
            installEventSink?.success(event)
        }
    }

    private fun emitGamepadHatEvent(
        x: Int,
        y: Int,
    ) {
        val payload = mapOf("x" to x, "y" to y)
        if (Looper.myLooper() == Looper.getMainLooper()) {
            gamepadHatSink?.success(payload)
        } else {
            mainHandler.post {
                gamepadHatSink?.success(payload)
            }
        }
    }

    private fun emitControllerLayout(snapshot: ControllerLayoutSnapshot) {
        val payload = snapshot.toChannelMap()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            controllerLayoutSink?.success(payload)
        } else {
            mainHandler.post {
                controllerLayoutSink?.success(payload)
            }
        }
    }

    private fun postSuccess(
        result: MethodChannel.Result,
        value: Any?,
    ) {
        mainHandler.post {
            result.success(value)
        }
    }

    private fun postError(
        result: MethodChannel.Result,
        code: String,
        message: String,
    ) {
        mainHandler.post {
            result.error(code, message, null)
        }
    }
}

private fun parsePendingAutoConfig(raw: Map<String, Any?>?): PendingAutoConfig? {
    if (raw == null) {
        return null
    }
    return PendingAutoConfig(
        enabled = raw["enabled"] == true,
        isFreshInstall = raw["isFreshInstall"] == true,
        romsRootPath = (raw["romsRootPath"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
        romsVolumeId = (raw["romsVolumeId"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
    )
}

private fun isGamepadKeySource(event: KeyEvent): Boolean =
    event.isFromSource(InputDevice.SOURCE_GAMEPAD) ||
        event.isFromSource(InputDevice.SOURCE_JOYSTICK)

private fun isGamepadMotionSource(event: MotionEvent): Boolean =
    event.isFromSource(InputDevice.SOURCE_JOYSTICK) ||
        event.isFromSource(InputDevice.SOURCE_DPAD)

private fun hasAnalogStickInput(event: MotionEvent): Boolean =
    quantizeHatAxis(event.getAxisValue(MotionEvent.AXIS_X)) != 0 ||
        quantizeHatAxis(event.getAxisValue(MotionEvent.AXIS_Y)) != 0

private fun quantizeHatAxis(value: Float): Int =
    when {
        value <= -HAT_AXIS_THRESHOLD -> -1
        value >= HAT_AXIS_THRESHOLD -> 1
        else -> 0
    }
