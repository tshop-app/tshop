import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:tshop/src/catalog/catalog_models.dart';
import 'package:tshop/src/catalog/catalog_provider.dart';
import 'package:tshop/src/install/app_install_state.dart';
import 'package:tshop/src/install/install_queue_provider.dart';
import 'package:tshop/src/install/variant_selector.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/platform/app_services.dart';

const _retroArch = 'com.retroarch.aarch64';

// Preference order, with device-specific editions gated by catalog capabilities.
// Only entries in the current verified catalog can be selected.
const _recommendedPackages = <String, List<String>>{
  'n3ds': ['org.azahar_emu.azahar', 'io.github.rfandango.azahar', 'org.citra.emu'],
  'nds': ['me.magnum.melondualds', 'me.magnum.melonds'],
  'gc': ['org.dolphinemu.dolphinemu'],
  'wii': ['org.dolphinemu.dolphinemu'],
  'wiiu': ['info.cemu.cemuplus', 'info.cemu.cemu.watermelonu'],
  'psx': ['com.github.stenzek.duckstation', _retroArch],
  'ps2': ['com.armsx2'],
  'ps3': ['com.armsx3'],
  'psp': ['org.ppsspp.ppssppduo', 'org.ppsspp.ppsspp'],
  'psvita': ['org.vita3kplus.emulator'],
  'dreamcast': ['com.flycast.emulator.dualscreen', _retroArch],
  'n64': ['org.mupen64plusae.v3.fzurita.pro', _retroArch],
  'switch': ['dev.igawa6.edenduo', 'dev.eden.eden_emulator'],
  'gba': ['io.github.kyannon.gbads', _retroArch],
  'pico8': ['io.wip.pico8'],
  'xbox': ['com.rfandango.haku_x'],
  'xbox360': ['xendroid.compose'],
};
const _retroArchSystems = <String>{
  'gb',
  'gbc',
  'nes',
  'snes',
  'genesis',
  'saturn',
  'arcade',
  'fbneo',
  'mame',
  'neogeo',
  'dos',
  'amiga',
  'scummvm',
  'pcengine',
  'pcenginecd',
  'virtualboy',
  'mastersystem',
  'gamegear',
  'sega32x',
  'segacd',
  'atari2600',
  '3do',
};

/// Scans ROMs and hands compatible recommendations to the normal install queue.
class RecommendedEmulatorsNotifier extends Notifier<AsyncValue<String?>> {
  @override
  AsyncValue<String?> build() => const AsyncData(null);

  /// Requires root and starts one scan at a time; retries skip existing apps.
  Future<void> install({required String romsRootPath}) async {
    if (state.isLoading) {
      return;
    }
    state = const AsyncLoading();
    final talker = ref.read(talkerProvider);
    try {
      final device = await ref.read(deviceInfoProvider.future);
      if (!ref.mounted) return;
      if (!device.hasRootPowers) {
        state = const AsyncData('Recommended emulator installation requires root access.');
        return;
      }
      final services = ref.read(appServicesProvider);
      final systems = await services.scanRomSystems(romsRootPath: romsRootPath);
      if (!ref.mounted) return;
      if (systems.isEmpty) {
        state = const AsyncData(
          'No supported ROMs found. Shared formats such as ISO, CHD, and ZIP need a system folder (for example psp or psx).',
        );
        return;
      }

      final catalog = await ref.read(catalogProvider.future);
      if (!ref.mounted) return;
      final capabilities = await ref.read(metCapabilitiesProvider.future);
      final installed = await services.scanInstalled();
      if (!ref.mounted) return;
      final installedNames = installed.map((package) => package.packageName).toSet();
      final recommendations = recommendEmulators(
        systems: systems,
        catalog: catalog.catalog,
        device: device,
        metCapabilities: capabilities,
        installedPackages: {
          ...installedNames,
          // A manually queued edition already covers its system too.
          for (final task in ref.read(installQueueProvider).tasks.values)
            if (task.stage != InstallTaskStage.failed) task.packageName,
        },
      );
      final entries = <String, CatalogEntry>{
        for (final entry in recommendations.values.whereType<CatalogEntry>()) entry.packageName: entry,
      };
      final unavailable = recommendations.entries.where((entry) => entry.value == null).map((entry) => entry.key).toList()..sort();
      var requested = 0;
      var failed = 0;
      for (final entry in entries.values) {
        if (!ref.mounted) return;
        if (installedNames.contains(entry.packageName)) continue;
        final task = ref.read(installQueueProvider).taskFor(entry.packageName);
        if (task != null && task.stage != InstallTaskStage.failed) continue;
        try {
          await ref.read(installQueueProvider.notifier).enqueueInstall(entry);
          requested++;
        } on Object catch (error, stackTrace) {
          failed++;
          talker.error('Failed to queue recommended emulator ${entry.packageName}', error, stackTrace);
        }
      }
      if (!ref.mounted) return;
      final summary = <String>[
        if (requested > 0)
          'Sent $requested ${requested == 1 ? 'emulator' : 'emulators'} to Library. Follow installation progress there.'
        else if (entries.isNotEmpty && failed == 0)
          'Recommended emulators are already installed or queued.',
        if (failed > 0) 'Could not queue $failed ${failed == 1 ? 'emulator' : 'emulators'}. Try again.',
        if (unavailable.isNotEmpty) 'No compatible automatic install for: ${unavailable.join(', ')}.',
      ];
      state = AsyncData(summary.join(' '));
    } on Object catch (error, stackTrace) {
      talker.error('Failed to install recommended emulators', error, stackTrace);
      if (ref.mounted) state = AsyncError(error, stackTrace);
    }
  }
}

/// Kept alive so navigating away cannot interrupt a scan or start a duplicate.
final recommendedEmulatorsProvider = NotifierProvider<RecommendedEmulatorsNotifier, AsyncValue<String?>>(
  RecommendedEmulatorsNotifier.new,
);

/// Picks one emulator per detected system, retaining an existing supported app.
///
/// Publisher-only, deprecated, missing-release, and incompatible entries are
/// never selected for installation. A null value means no automatic install.
Map<String, CatalogEntry?> recommendEmulators({
  required Set<String> systems,
  required CatalogDocument catalog,
  required DeviceInfo device,
  required Set<String> metCapabilities,
  required Set<String> installedPackages,
}) {
  final byPackage = {for (final entry in catalog.entries) entry.packageName: entry};
  return {
    for (final system in systems)
      system: _recommendForSystem(
        _recommendedPackages[system] ?? (_retroArchSystems.contains(system) ? const [_retroArch] : const []),
        byPackage,
        device,
        metCapabilities,
        installedPackages,
      ),
  };
}

CatalogEntry? _recommendForSystem(
  List<String> packages,
  Map<String, CatalogEntry> catalog,
  DeviceInfo device,
  Set<String> metCapabilities,
  Set<String> installedPackages,
) {
  final candidates = packages
      .map((package) => catalog[package])
      .whereType<CatalogEntry>()
      .where(
        (entry) => !entry.capabilities.contains(deprecatedCapabilityTag),
      );
  for (final entry in candidates) {
    if (installedPackages.contains(entry.packageName)) return entry;
  }
  for (final entry in candidates) {
    final release = entry.release;
    if (entry.rehostMode == RehostMode.rehost &&
        entry.capabilities.every(metCapabilities.contains) &&
        release != null &&
        pickBestVariant(release, device) != null) {
      return entry;
    }
  }
  return null;
}
