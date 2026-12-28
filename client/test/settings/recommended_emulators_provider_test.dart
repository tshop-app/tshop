import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:talker/talker.dart';
import 'package:tshop/src/catalog/catalog_models.dart';
import 'package:tshop/src/catalog/catalog_provider.dart';
import 'package:tshop/src/install/app_install_state.dart';
import 'package:tshop/src/install/install_queue_provider.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/platform/app_services.dart';
import 'package:tshop/src/settings/recommended_emulators_provider.dart';

const _romsRoot = '/storage/6664-3431/ROMs';
const _retroArch = 'com.retroarch.aarch64';
const _dolphin = 'org.dolphinemu.dolphinemu';
const _device = DeviceInfo(
  supportedAbis: ['arm64-v8a'],
  sdkInt: 33,
  hasPServiceBridge: true,
  hasRootPowers: true,
);
const _standardPackages = <String, String>{
  'n3ds': 'org.azahar_emu.azahar',
  'nds': 'me.magnum.melonds',
  'gc': _dolphin,
  'wii': _dolphin,
  'wiiu': 'info.cemu.cemu.watermelonu',
  'psx': 'com.github.stenzek.duckstation',
  'ps2': 'com.armsx2',
  'ps3': 'com.armsx3',
  'psp': 'org.ppsspp.ppsspp',
  'psvita': 'org.vita3kplus.emulator',
  'dreamcast': _retroArch,
  'n64': 'org.mupen64plusae.v3.fzurita.pro',
  'switch': 'dev.eden.eden_emulator',
  'gba': _retroArch,
  'pico8': 'io.wip.pico8',
  'xbox': 'com.rfandango.haku_x',
  'xbox360': 'xendroid.compose',
};
const _dualScreenPackages = <String, String>{
  'nds': 'me.magnum.melondualds',
  'psp': 'org.ppsspp.ppssppduo',
  'dreamcast': 'com.flycast.emulator.dualscreen',
  'switch': 'dev.igawa6.edenduo',
  'gba': 'io.github.kyannon.gbads',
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

void main() {
  group('recommendEmulators', () {
    for (final dualScreen in [false, true]) {
      test('selects curated ${dualScreen ? 'dual' : 'single'}-screen editions by capabilities', () {
        final entries = [
          for (final package in _standardPackages.values.toSet()) _entry(package),
          for (final package in _dualScreenPackages.values) _entry(package, capabilities: ['dual-screen']),
        ];
        final result = _recommend(
          _standardPackages.keys.toSet(),
          entries,
          capabilities: dualScreen ? {'dual-screen'} : {},
        );

        expect(
          result.map((system, entry) => MapEntry(system, entry?.packageName)),
          {..._standardPackages, if (dualScreen) ..._dualScreenPackages},
        );
      });
    }

    test('prefers WatermelonU when both Wii U emulators are available', () {
      final watermelonU = _entry('info.cemu.cemu.watermelonu');
      final cemuPlus = _entry('info.cemu.cemuplus');

      expect(_recommend({'wiiu'}, [cemuPlus, watermelonU])['wiiu'], same(watermelonU));
    });

    test('falls back to Cemu+ when WatermelonU is missing or incompatible', () {
      final cemuPlus = _entry('info.cemu.cemuplus');
      final watermelonU = _entry('info.cemu.cemu.watermelonu', minSdk: 34);

      expect(_recommend({'wiiu'}, [cemuPlus])['wiiu'], same(cemuPlus));
      expect(_recommend({'wiiu'}, [watermelonU, cemuPlus])['wiiu'], same(cemuPlus));
    });

    test('retains an installed Cemu+ instead of replacing it with WatermelonU', () {
      final watermelonU = _entry('info.cemu.cemu.watermelonu');
      final cemuPlus = _entry('info.cemu.cemuplus');

      expect(
        _recommend({'wiiu'}, [watermelonU, cemuPlus], installed: {cemuPlus.packageName})['wiiu'],
        same(cemuPlus),
      );
    });

    test('requires every capability, not just dual-screen', () {
      final result = _recommend(
        {'psp'},
        [
          _entry('org.ppsspp.ppssppduo', capabilities: ['dual-screen', 'high-ram']),
          _entry('org.ppsspp.ppsspp'),
        ],
        capabilities: {'dual-screen'},
      );

      expect(result['psp']?.packageName, 'org.ppsspp.ppsspp');
    });

    test('skips incompatible ABI and minSdk candidates and accepts the SDK boundary', () {
      final result = _recommend(
        {'n3ds', 'ps2'},
        [
          _entry('org.azahar_emu.azahar', abis: ['x86_64']),
          _entry('io.github.rfandango.azahar', minSdk: 34),
          _entry('org.citra.emu', minSdk: 33),
          _entry('com.armsx2', minSdk: 34),
        ],
      );

      expect(result['n3ds']?.packageName, 'org.citra.emu');
      expect(result['ps2'], isNull);
    });

    test('does not invent missing packages or select unrelated catalog entries', () {
      final result = _recommend({'ps2', 'unsupported-system'}, [_entry('org.example.emulator')]);

      expect(result, {'ps2': null, 'unsupported-system': null});
    });

    test('skips landing, deprecated, and missing-release entries', () {
      final result = _recommend(
        {'n3ds', 'psx', 'ps2'},
        [
          _entry('org.azahar_emu.azahar', rehostMode: RehostMode.landing),
          _entry('io.github.rfandango.azahar', capabilities: [deprecatedCapabilityTag]),
          _entry('org.citra.emu', hasRelease: false),
          _entry('com.github.stenzek.duckstation', rehostMode: RehostMode.landing),
          _entry(_retroArch),
          _entry('com.armsx2', capabilities: [deprecatedCapabilityTag]),
        ],
        capabilities: {deprecatedCapabilityTag},
      );

      expect(result['n3ds'], isNull);
      expect(result['psx']?.packageName, _retroArch);
      expect(result['ps2'], isNull);
    });

    test('retains an installed supported edition instead of replacing it with a preferred one', () {
      final result = _recommend(
        {'psp', 'psx'},
        [
          _entry('org.ppsspp.ppssppduo', capabilities: ['dual-screen']),
          _entry('org.ppsspp.ppsspp'),
          _entry('com.github.stenzek.duckstation'),
          _entry(_retroArch),
        ],
        capabilities: {'dual-screen'},
        installed: {'org.ppsspp.ppsspp', _retroArch},
      );

      expect(result['psp']?.packageName, 'org.ppsspp.ppsspp');
      expect(result['psx']?.packageName, _retroArch);
    });

    test('keeps installed publisher-only apps without requiring a new compatible APK', () {
      final installed = _entry(
        'com.armsx2',
        rehostMode: RehostMode.landing,
        hasRelease: false,
        capabilities: ['unavailable-capability'],
      );

      expect(
        _recommend({'ps2'}, [installed], installed: {installed.packageName})['ps2'],
        same(installed),
      );
    });

    test('uses RetroArch for every supported classic system and available fallbacks', () {
      final retroArch = _entry(_retroArch);
      final systems = {..._retroArchSystems, 'gba', 'psx', 'n64', 'dreamcast'};

      expect(_recommend(systems, [retroArch]), {for (final system in systems) system: retroArch});
    });
  });

  group('RecommendedEmulatorsNotifier', () {
    for (final hasBridge in [false, true]) {
      test('does no scanning or installation without root, bridge=$hasBridge', () async {
        final services = _ScanServices(systems: {'gc'});
        final queue = _RecordingQueue();
        final catalog = _FixedCatalog(_catalog([_entry(_dolphin)]));
        final container = _container(
          services,
          queue,
          [],
          catalog: catalog,
          loadDevice: () async => DeviceInfo(
            supportedAbis: const ['arm64-v8a'],
            sdkInt: 35,
            hasPServiceBridge: hasBridge,
          ),
        );

        await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

        expect(services.scannedRoots, isEmpty);
        expect(services.installedScanCount, 0);
        expect(catalog._buildCount, 0);
        expect(queue.requested, isEmpty);
        expect(container.read(recommendedEmulatorsProvider).requireValue, contains('requires root access'));
      });
    }

    test('supports su root without a PService bridge', () async {
      final services = _ScanServices(systems: {'gc'});
      final queue = _RecordingQueue();
      final container = _container(
        services,
        queue,
        [_entry(_dolphin)],
        loadDevice: () async => const DeviceInfo(
          supportedAbis: ['arm64-v8a'],
          sdkInt: 35,
          hasPServiceBridge: false,
          hasRootPowers: true,
          rootBackend: 'su',
        ),
      );

      await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

      expect(services.scannedRoots, [_romsRoot]);
      expect(queue.requested, [_dolphin]);
    });

    test('waits for root detection and ignores reentry before scanning', () async {
      final device = Completer<DeviceInfo>();
      final services = _ScanServices(systems: {'gc'});
      final queue = _RecordingQueue();
      final container = _container(services, queue, [_entry(_dolphin)], loadDevice: () => device.future);
      final notifier = container.read(recommendedEmulatorsProvider.notifier);

      final install = notifier.install(romsRootPath: _romsRoot);
      await notifier.install(romsRootPath: '/another/root');
      expect(container.read(recommendedEmulatorsProvider).isLoading, isTrue);
      expect(services.scannedRoots, isEmpty);
      expect(queue.requested, isEmpty);

      device.complete(_device);
      await install;
      expect(services.scannedRoots, [_romsRoot]);
      expect(queue.requested, [_dolphin]);
    });

    test('failed root detection never starts a ROM scan or install', () async {
      final services = _ScanServices(systems: {'gc'});
      final queue = _RecordingQueue();
      final container = _container(
        services,
        queue,
        [_entry(_dolphin)],
        loadDevice: () async => throw StateError('Device info unavailable'),
      );

      await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

      expect(services.scannedRoots, isEmpty);
      expect(services.installedScanCount, 0);
      expect(queue.requested, isEmpty);
      expect(container.read(recommendedEmulatorsProvider).hasError, isTrue);
    });

    test('deduplicates GC/Wii and many RetroArch systems before queueing', () async {
      final services = _ScanServices(systems: {'gc', 'wii', ..._retroArchSystems, 'gba', 'psx'});
      final queue = _RecordingQueue();
      final container = _container(services, queue, [_entry(_dolphin), _entry(_retroArch)]);

      expect(container.read(recommendedEmulatorsProvider).value, isNull);
      await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

      expect(services.scannedRoots, [_romsRoot]);
      expect(queue.requested, [_dolphin, _retroArch]);
      expect(container.read(recommendedEmulatorsProvider).requireValue, contains('Sent 2 emulators to Library'));
    });

    test('does not reinstall, update, or replace already installed emulators', () async {
      final services = _ScanServices(
        systems: {'psp', 'ps2', 'gc'},
        installed: const [
          InstalledPackage(packageName: 'org.ppsspp.ppsspp', versionCode: 1, signingSha256: 'other-source'),
          InstalledPackage(packageName: 'com.armsx2', versionCode: 1, signingSha256: 'other-source'),
          InstalledPackage(packageName: _dolphin, versionCode: 1, signingSha256: 'other-source'),
        ],
      );
      final queue = _RecordingQueue();
      final container = _container(
        services,
        queue,
        [
          _entry('org.ppsspp.ppssppduo'),
          _entry('org.ppsspp.ppsspp'),
          _entry('com.armsx2', rehostMode: RehostMode.landing, hasRelease: false),
          _entry(_dolphin),
        ],
      );

      await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

      expect(services.installedScanCount, 1);
      expect(queue.requested, isEmpty);
      expect(container.read(recommendedEmulatorsProvider).requireValue, contains('already installed or queued'));
    });

    for (final stage in InstallTaskStage.values.where((stage) => stage != InstallTaskStage.failed)) {
      test('skips an existing ${stage.name} queue task', () async {
        final dolphin = _entry(_dolphin);
        final existing = _task(dolphin, stage);
        final queue = _RecordingQueue(initialTasks: [existing]);
        final container = _container(_ScanServices(systems: {'gc', 'wii'}), queue, [dolphin]);

        await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

        expect(queue.requested, isEmpty);
        expect(container.read(installQueueProvider).taskFor(_dolphin), same(existing));
        expect(container.read(recommendedEmulatorsProvider).requireValue, contains('already installed or queued'));
      });
    }

    test('retains a manually queued alternate edition instead of installing another edition', () async {
      final chosenEdition = _entry('io.github.rfandango.azahar');
      final chosenTask = _task(chosenEdition, InstallTaskStage.downloading);
      final queue = _RecordingQueue(initialTasks: [chosenTask]);
      final container = _container(
        _ScanServices(systems: {'n3ds', 'psp'}),
        queue,
        [_entry('org.azahar_emu.azahar'), chosenEdition, _entry('org.ppsspp.ppsspp')],
      );

      await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

      expect(queue.requested, ['org.ppsspp.ppsspp']);
      expect(container.read(installQueueProvider).taskFor(chosenEdition.packageName), same(chosenTask));
    });

    test('a failed alternate edition does not suppress a compatible recommendation', () async {
      final chosenEdition = _entry('io.github.rfandango.azahar');
      final queue = _RecordingQueue(initialTasks: [_task(chosenEdition, InstallTaskStage.failed)]);
      final container = _container(
        _ScanServices(systems: {'n3ds'}),
        queue,
        [_entry('org.azahar_emu.azahar'), chosenEdition],
      );

      await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

      expect(queue.requested, ['org.azahar_emu.azahar']);
    });

    test('retries failed queue tasks once and skips the retried active task on the next scan', () async {
      final dolphin = _entry(_dolphin);
      final queue = _RecordingQueue(initialTasks: [_task(dolphin, InstallTaskStage.failed)]);
      final services = _ScanServices(systems: {'gc', 'wii'});
      final container = _container(services, queue, [dolphin]);
      final notifier = container.read(recommendedEmulatorsProvider.notifier);

      await notifier.install(romsRootPath: _romsRoot);
      expect(queue.requested, [_dolphin]);
      expect(container.read(installQueueProvider).taskFor(_dolphin)?.stage, InstallTaskStage.queued);
      expect(container.read(recommendedEmulatorsProvider).requireValue, contains('Sent 1 emulator to Library'));

      await notifier.install(romsRootPath: _romsRoot);
      expect(services.scannedRoots, [_romsRoot, _romsRoot]);
      expect(queue.requested, [_dolphin]);
      expect(container.read(recommendedEmulatorsProvider).requireValue, contains('already installed or queued'));
    });

    test('empty scan never loads the catalog, scans installed packages, or queues installs', () async {
      final services = _ScanServices();
      final queue = _RecordingQueue();
      final catalog = _FixedCatalog(_catalog([]));
      final container = _container(services, queue, [], catalog: catalog);

      await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

      expect(queue.requested, isEmpty);
      expect(catalog._buildCount, 0);
      expect(services.installedScanCount, 0);
      expect(container.read(recommendedEmulatorsProvider).requireValue, contains('No supported ROMs found'));
    });

    test('unsupported or unavailable systems produce a sorted status without installs', () async {
      final queue = _RecordingQueue();
      final container = _container(
        _ScanServices(systems: {'unknown', 'ps2', 'ps3'}),
        queue,
        [_entry('com.armsx2', minSdk: 34), _entry('com.armsx3', hasRelease: false)],
      );

      await container.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: _romsRoot);

      expect(queue.requested, isEmpty);
      expect(
        container.read(recommendedEmulatorsProvider).requireValue,
        'No compatible automatic install for: ps2, ps3, unknown.',
      );
    });

    test('scan errors leave a retryable error state', () async {
      final error = StateError('Storage unavailable');
      final services = _ScanServices(systems: {'gc'})..scanError = error;
      final queue = _RecordingQueue();
      final container = _container(services, queue, [_entry(_dolphin)]);
      final notifier = container.read(recommendedEmulatorsProvider.notifier);

      await notifier.install(romsRootPath: _romsRoot);
      expect(container.read(recommendedEmulatorsProvider).error, same(error));
      expect(queue.requested, isEmpty);

      services.scanError = null;
      await notifier.install(romsRootPath: _romsRoot);

      expect(services.scannedRoots, [_romsRoot, _romsRoot]);
      expect(queue.requested, [_dolphin]);
      expect(container.read(recommendedEmulatorsProvider).hasError, isFalse);
    });

    test('ignores duplicate calls while a scan is busy', () async {
      final pendingScan = Completer<Set<String>>();
      final services = _ScanServices()..pendingScan = pendingScan;
      final queue = _RecordingQueue();
      final container = _container(services, queue, [_entry(_dolphin)]);
      final notifier = container.read(recommendedEmulatorsProvider.notifier);

      final first = notifier.install(romsRootPath: _romsRoot);
      expect(container.read(recommendedEmulatorsProvider).isLoading, isTrue);
      await notifier.install(romsRootPath: '/another/root');
      await container.pump();
      expect(services.scannedRoots, [_romsRoot]);
      expect(queue.requested, isEmpty);

      pendingScan.complete({'gc'});
      await first;

      expect(queue.requested, [_dolphin]);
      expect(container.read(recommendedEmulatorsProvider).isLoading, isFalse);
    });

    test('scan survives losing all page listeners and a new listener cannot restart it', () async {
      final pendingScan = Completer<Set<String>>();
      final services = _ScanServices()..pendingScan = pendingScan;
      final queue = _RecordingQueue();
      final container = _container(services, queue, [_entry(_dolphin)]);
      final subscription = container.listen(recommendedEmulatorsProvider, (_, _) {});
      final notifier = container.read(recommendedEmulatorsProvider.notifier);
      final scan = notifier.install(romsRootPath: _romsRoot);

      subscription.close();
      await container.pump();
      final returnedPage = container.listen(recommendedEmulatorsProvider, (_, _) {});
      addTearDown(returnedPage.close);
      expect(container.read(recommendedEmulatorsProvider.notifier), same(notifier));
      expect(returnedPage.read().isLoading, isTrue);
      await notifier.install(romsRootPath: _romsRoot);

      pendingScan.complete({'gc'});
      await scan;

      expect(services.scannedRoots, [_romsRoot]);
      expect(queue.requested, [_dolphin]);
      expect(returnedPage.read().requireValue, contains('Sent 1 emulator to Library'));
    });

    test('a queue exception preserves partial success and retries only the failed entry', () async {
      final services = _ScanServices(systems: {'gc', 'ps2', 'gb', 'unknown'});
      final queue = _RecordingQueue()..throwFor.add('com.armsx2');
      final container = _container(services, queue, [_entry(_dolphin), _entry('com.armsx2'), _entry(_retroArch)]);
      final notifier = container.read(recommendedEmulatorsProvider.notifier);

      await notifier.install(romsRootPath: _romsRoot);

      expect(queue.requested, [_dolphin, 'com.armsx2', _retroArch]);
      final result = container.read(recommendedEmulatorsProvider);
      expect(result.hasError, isFalse);
      expect(result.requireValue, contains('Sent 2 emulators to Library'));
      expect(result.requireValue, contains('Could not queue 1 emulator. Try again.'));
      expect(result.requireValue, contains('No compatible automatic install for: unknown.'));

      queue.throwFor.clear();
      await notifier.install(romsRootPath: _romsRoot);

      expect(queue.requested, [_dolphin, 'com.armsx2', _retroArch, 'com.armsx2']);
      expect(container.read(recommendedEmulatorsProvider).requireValue, contains('Sent 1 emulator to Library'));
      expect(container.read(recommendedEmulatorsProvider).requireValue, isNot(contains('Could not queue')));
    });
  });
}

final class _ScanServices implements AppServices {
  _ScanServices({this.systems = const {}, this.installed = const []});

  final Set<String> systems;
  final List<InstalledPackage> installed;
  final scannedRoots = <String>[];
  int installedScanCount = 0;
  StateError? scanError;
  Completer<Set<String>>? pendingScan;

  @override
  Future<Set<String>> scanRomSystems({required String romsRootPath}) async {
    scannedRoots.add(romsRootPath);
    if (scanError case final error?) throw error;
    return pendingScan?.future ?? systems;
  }

  @override
  Future<List<InstalledPackage>> scanInstalled() async {
    installedScanCount++;
    return installed;
  }

  @override
  Future<bool> isDirectoryEmpty({required String path}) async => true;

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

final class _RecordingQueue extends InstallQueueNotifier {
  _RecordingQueue({this.initialTasks = const []});

  final List<InstallTask> initialTasks;
  final requested = <String>[];
  final throwFor = <String>{};

  @override
  InstallQueueState build() => InstallQueueState(
    tasks: {for (final task in initialTasks) task.packageName: task},
    order: [for (final task in initialTasks) task.packageName],
  );

  @override
  Future<void> enqueueInstall(CatalogEntry entry, {CatalogVariant? variantOverride, bool? privacyMode}) async {
    requested.add(entry.packageName);
    if (throwFor.contains(entry.packageName)) throw StateError('Queue unavailable');
    state = InstallQueueState(
      tasks: {...state.tasks, entry.packageName: _task(entry, InstallTaskStage.queued)},
      order: [...state.order.where((package) => package != entry.packageName), entry.packageName],
    );
  }
}

final class _FixedCatalog extends CatalogNotifier {
  _FixedCatalog(this.catalog);

  final CatalogState catalog;
  int _buildCount = 0;

  @override
  Future<CatalogState> build() async {
    _buildCount++;
    return catalog;
  }
}

ProviderContainer _container(
  _ScanServices services,
  _RecordingQueue queue,
  List<CatalogEntry> entries, {
  _FixedCatalog? catalog,
  Future<DeviceInfo> Function()? loadDevice,
}) {
  final container = ProviderContainer(
    overrides: [
      appServicesProvider.overrideWithValue(services),
      catalogProvider.overrideWith(() => catalog ?? _FixedCatalog(_catalog(entries))),
      deviceInfoProvider.overrideWith((ref) async => loadDevice == null ? _device : loadDevice()),
      metCapabilitiesProvider.overrideWith((ref) async => {}),
      installQueueProvider.overrideWith(() => queue),
      talkerProvider.overrideWithValue(Talker(settings: TalkerSettings(useConsoleLogs: false))),
    ],
  );
  addTearDown(container.dispose);
  return container;
}

Map<String, CatalogEntry?> _recommend(
  Set<String> systems,
  List<CatalogEntry> entries, {
  Set<String> capabilities = const {},
  Set<String> installed = const {},
}) => recommendEmulators(
  systems: systems,
  catalog: _catalog(entries).catalog,
  device: _device,
  metCapabilities: capabilities,
  installedPackages: installed,
);

InstallTask _task(CatalogEntry entry, InstallTaskStage stage) => InstallTask(
  packageName: entry.packageName,
  appName: entry.name.resolve(),
  variant: entry.release!.variants.first,
  intent: installIntentInstall,
  stage: stage,
);

CatalogEntry _entry(
  String packageName, {
  List<String> capabilities = const [],
  List<String> abis = const ['arm64-v8a'],
  int minSdk = 26,
  RehostMode rehostMode = RehostMode.rehost,
  bool hasRelease = true,
}) => CatalogEntry(
  packageName: packageName,
  slug: packageName,
  rank: 1,
  name: LocalizedText({'en': packageName}),
  publisher: 'Test publisher',
  category: 'emulators',
  searchTags: const [],
  summary: LocalizedText(const {'en': 'Test emulator'}),
  description: LocalizedStringList(const {
    'en': ['Test emulator'],
  }),
  homepageUrl: 'https://example.com',
  rehostMode: rehostMode,
  allowedSigningCerts: const ['catalog-signer'],
  capabilities: capabilities,
  tile: CatalogTile(
    iconUrl: '/art/icon.webp',
    backdropColors: const ['#123456'],
    backdropAngle: 145,
    iconScale: 0.9,
  ),
  screenshots: const [],
  changelogs: const [],
  release: hasRelease
      ? CatalogRelease(
          versionCode: 200,
          versionName: '2.0',
          releasedAt: DateTime.utc(2026, 12),
          variantsAreUserChoice: false,
          variants: [
            CatalogVariant(
              sha256: 'a' * 64,
              sizeBytes: 1024,
              abis: abis,
              minSdk: minSdk,
              targetSdk: 35,
              upstreamUrl: 'https://example.com/app.apk',
            ),
          ],
        )
      : null,
);

CatalogState _catalog(List<CatalogEntry> entries) {
  final publishedAt = DateTime.utc(2026, 12);
  return CatalogState(
    catalog: CatalogDocument(
      schemaVersion: 1,
      generatedAt: publishedAt,
      apkBaseUrl: '/apk',
      capabilityTags: const [],
      categories: const [],
      entries: entries,
    ),
    pointer: CatalogPointer(
      schemaVersion: 1,
      minClientVersionCode: 1,
      generatedAt: publishedAt,
      generatedAtRaw: '2026-12-01T00:00:00Z',
      keyId: 'test-key',
      catalogUrl: '/catalog/test.json',
      catalogSha256: 'a' * 64,
      catalogSize: 512,
      statsUrl: 'https://stats.tshop.dev',
      signature: 'sig',
    ),
    isOffline: false,
    isRefreshing: false,
    lastCheckedAt: publishedAt,
  );
}
