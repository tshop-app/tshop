package dev.anais.tshop.autoconfig

import java.io.File

/**
 * ROM folder layout and BIOS discovery services bound to the user's chosen
 * ROMs root directory and Android storage volume.
 */
data class RomStorageContext(
    val romsRootPath: String,
    val romsVolumeId: String,
    val resolver: RomLayoutResolver = RomLayoutResolver(),
    val bios: BiosScanner = BiosScanner(romsRootPath),
)

/**
 * Immutable context passed to every [EmulatorConfigurator] during eligibility
 * checks and post-install configuration.
 */
data class PostConfigContext(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val targetUid: Int,
    val device: DeviceProfile,
    val storage: RomStorageContext,
    val root: RootFs,
    val saf: SafGranter,
    val http: AutoConfigHttpClient,
    val cacheDir: File,
    val apkPath: String? = null,
)

/** Structured outcome emitted by [EmulatorConfigurator.applyConfig]. */
data class PostConfigResult(
    val configuratorId: String,
    val applied: Boolean,
    val summary: String,
    val warnings: List<String> = emptyList(),
)

/**
 * Contract implemented by each emulator-family configurator compiled into tShop.
 *
 * One class per emulator family; hardware quirks such as dual-screen AYN Thor
 * layouts are branched internally via [PostConfigContext.device].
 */
interface EmulatorConfigurator {
    /** Stable identifier for logs and unit tests (for example `"azahar"`). */
    val id: String

    /**
     * Returns `true` when this configurator owns [PostConfigContext.packageName]
     * and can safely configure it on [PostConfigContext.device].
     */
    fun postConfigCanApply(context: PostConfigContext): Boolean

    /**
     * Writes baseline configuration, grants required permissions/SAF URIs, and
     * wires any user-supplied BIOS files found on storage.
     */
    fun applyConfig(context: PostConfigContext): PostConfigResult
}
