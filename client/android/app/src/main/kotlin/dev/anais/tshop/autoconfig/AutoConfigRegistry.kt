package dev.anais.tshop.autoconfig

import android.util.Log
import dev.anais.tshop.autoconfig.emulators.Armsx2Configurator
import dev.anais.tshop.autoconfig.emulators.Armsx3Configurator
import dev.anais.tshop.autoconfig.emulators.AzaharConfigurator
import dev.anais.tshop.autoconfig.emulators.CemuConfigurator
import dev.anais.tshop.autoconfig.emulators.CitraMmjConfigurator
import dev.anais.tshop.autoconfig.emulators.DolphinConfigurator
import dev.anais.tshop.autoconfig.emulators.EdenConfigurator
import dev.anais.tshop.autoconfig.emulators.FlycastConfigurator
import dev.anais.tshop.autoconfig.emulators.GbaDsConfigurator
import dev.anais.tshop.autoconfig.emulators.GbaDuoConfigurator
import dev.anais.tshop.autoconfig.emulators.HakuXConfigurator
import dev.anais.tshop.autoconfig.emulators.MelonDsConfigurator
import dev.anais.tshop.autoconfig.emulators.Pico8Configurator
import dev.anais.tshop.autoconfig.emulators.PokeDaisyConfigurator
import dev.anais.tshop.autoconfig.emulators.PpssppConfigurator
import dev.anais.tshop.autoconfig.emulators.RetroArchConfigurator
import dev.anais.tshop.autoconfig.emulators.Vita3kConfigurator
import dev.anais.tshop.autoconfig.emulators.XenDroidConfigurator
import java.io.File

private const val TAG = "AutoConfigRegistry"

/**
 * Ordered registry and fault-isolated runner for [EmulatorConfigurator]
 * implementations.
 */
class AutoConfigRegistry(
    val configurators: List<EmulatorConfigurator>,
) {
    /** Returns all registered configurators whose `postConfigCanApply` matches [context]. */
    fun findMatchingConfigurators(context: PostConfigContext): List<EmulatorConfigurator> =
        configurators.filter { configurator ->
            try {
                configurator.postConfigCanApply(context)
            } catch (t: Throwable) {
                safeLogWarn("postConfigCanApply failed for ${configurator.id}", t)
                false
            }
        }

    /** Returns the first registered configurator matching [context], or `null` if none match. */
    fun findConfigurator(context: PostConfigContext): EmulatorConfigurator? =
        findMatchingConfigurators(context).firstOrNull()

    /**
     * Probes whether any registered configurator supports [packageName] on
     * [device], using lightweight no-op doubles so this can run before install
     * and before the user has picked a ROMs folder.
     */
    fun canConfigurePackage(
        packageName: String,
        device: DeviceProfile,
    ): Boolean {
        if (packageName.isBlank()) {
            return false
        }
        val probeContext =
            PostConfigContext(
                packageName = packageName,
                versionCode = 0L,
                versionName = "",
                targetUid = 0,
                device = device,
                storage = RomStorageContext(
                    romsRootPath = "",
                    romsVolumeId = PRIMARY_VOLUME_ID,
                ),
                root = NoOpRootFs,
                saf = NoOpSafGranter,
                http = NoOpAutoConfigHttpClient,
                cacheDir = File(System.getProperty("java.io.tmpdir") ?: "/tmp"),
            )
        return findConfigurator(probeContext) != null
    }

    /**
     * Executes the matching configurator for [context], catching all
     * [Throwable]s so a configuration error can never fail or roll back an APK
     * install. Returns `null` when no configurator matches.
     */
    fun runPostInstall(context: PostConfigContext): PostConfigResult? {
        val matches = findMatchingConfigurators(context)
        val configurator = matches.firstOrNull() ?: return null
        if (matches.size > 1) {
            val ids = matches.joinToString(", ") { it.id }
            safeLogWarn(
                "Multiple configurators matched ${context.packageName} ($ids); using ${configurator.id}",
            )
        }
        return try {
            configurator.applyConfig(context)
        } catch (t: Throwable) {
            val detail = t.message ?: t::class.java.simpleName
            safeLogWarn("Auto-configuration '${configurator.id}' failed for ${context.packageName}", t)
            PostConfigResult(
                configuratorId = configurator.id,
                applied = false,
                summary = "Auto-configuration failed: $detail",
                warnings = listOf(detail),
            )
        }
    }

    companion object {
        val default: AutoConfigRegistry =
            AutoConfigRegistry(
                listOf(
                    AzaharConfigurator(),
                    DolphinConfigurator(),
                    MelonDsConfigurator(),
                    EdenConfigurator(),
                    CemuConfigurator(),
                    RetroArchConfigurator(),
                    PpssppConfigurator(),
                    Armsx2Configurator(),
                    FlycastConfigurator(),
                    CitraMmjConfigurator(),
                    Vita3kConfigurator(),
                    GbaDsConfigurator(),
                    GbaDuoConfigurator(),
                    Pico8Configurator(),
                    Armsx3Configurator(),
                    HakuXConfigurator(),
                    XenDroidConfigurator(),
                    PokeDaisyConfigurator(),
                ),
            )
    }
}

private object NoOpRootFs : RootFs {
    override fun forceStop(packageName: String): Boolean = false

    override fun commitFiles(
        packageName: String,
        targetUid: Int,
        stagedFiles: List<StagedFile>,
    ): Boolean = false

    override fun installFileIntoPackage(
        packageName: String,
        targetUid: Int,
        sourcePath: String,
        destPath: String,
        fileMode: String,
        dirMode: String?,
    ): Boolean = false

    override fun grantPermission(packageName: String, permission: String): Boolean = false

    override fun allowAppOp(packageName: String, op: String): Boolean = false

    override fun anyPathHasFiles(
        paths: List<String>,
        ignoreNames: Set<String>,
    ): Boolean = false

    override fun readFileIfExists(path: String): String? = null
}

private object NoOpSafGranter : SafGranter {
    override fun grantPersistableTreeUri(targetPackage: String, treeUri: String): Boolean = false
}

private object NoOpAutoConfigHttpClient : AutoConfigHttpClient {
    override fun downloadToFile(url: String, destFile: File, timeoutMs: Int): Boolean = false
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
