import 'dart:async';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:talker/talker.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/settings/settings_providers.dart';
import 'package:tshop/src/settings/settings_store.dart';
import 'package:tshop/src/settings/settings_store_io.dart';

void main() {
  group('FileSettingsStore', () {
    test('returns defaults when file does not exist and persists across reads', () async {
      final tempDir = await Directory.systemTemp.createTemp('tshop_settings_test_');
      addTearDown(() async {
        if (tempDir.existsSync()) {
          await tempDir.delete(recursive: true);
        }
      });

      final store = FileSettingsStore(directoryProvider: () async => tempDir);

      expect(await store.read(), const UserSettings());

      await store.write(const UserSettings(privacyMode: true));
      expect(await store.read(), const UserSettings(privacyMode: true));

      // Fresh store pointing at the same directory simulates app restart.
      final restarted = FileSettingsStore(directoryProvider: () async => tempDir);
      expect(await restarted.read(), const UserSettings(privacyMode: true));

      await restarted.write(const UserSettings());
      expect(await store.read(), const UserSettings());
    });

    test('round-trips seenStartupDialogs and preserves defaults for legacy files', () async {
      final tempDir = await Directory.systemTemp.createTemp('tshop_settings_startup_');
      addTearDown(() async {
        if (tempDir.existsSync()) {
          await tempDir.delete(recursive: true);
        }
      });

      final file = File('${tempDir.path}/tshop_settings.json');
      await file.writeAsString('{"privacyMode": true}');
      final store = FileSettingsStore(directoryProvider: () async => tempDir);
      expect(await store.read(), const UserSettings(privacyMode: true));

      const updated = UserSettings(
        privacyMode: true,
        seenStartupDialogs: <String>{'community_support_v1', 'whats_new_v2'},
      );
      await store.write(updated);
      expect(await store.read(), updated);

      // Ignores malformed or empty entries in seenStartupDialogs.
      await file.writeAsString('{"privacyMode": false, "seenStartupDialogs": [" valid_id ", "", 42, null]}');
      expect(
        await store.read(),
        const UserSettings(seenStartupDialogs: <String>{'valid_id'}),
      );
    });

    test('round-trips autoConfigEnabled, romsRootPath, and romsVolumeId and preserves defaults for legacy files', () async {
      final tempDir = await Directory.systemTemp.createTemp('tshop_settings_autoconfig_');
      addTearDown(() async {
        if (tempDir.existsSync()) {
          await tempDir.delete(recursive: true);
        }
      });

      // Legacy file containing only privacyMode preserves autoConfig defaults.
      final file = File('${tempDir.path}/tshop_settings.json');
      await file.writeAsString('{"privacyMode": true}');
      final store = FileSettingsStore(directoryProvider: () async => tempDir);
      expect(
        await store.read(),
        const UserSettings(
          privacyMode: true,
        ),
      );

      const configured = UserSettings(
        privacyMode: true,
        autoConfigEnabled: false,
        romsRootPath: '/storage/6664-3431/ROMs',
        romsVolumeId: '6664-3431',
      );
      await store.write(configured);
      expect(await store.read(), configured);

      // Clearing the ROMs folder resets both path and volumeId while keeping other fields.
      final cleared = configured.copyWith(clearRomsFolder: true);
      expect(cleared.privacyMode, isTrue);
      expect(cleared.autoConfigEnabled, isFalse);
      expect(cleared.romsRootPath, isNull);
      expect(cleared.romsVolumeId, isNull);

      await store.write(cleared);
      expect(await store.read(), cleared);
    });

    test('falls back to defaults on corrupt JSON', () async {
      final tempDir = await Directory.systemTemp.createTemp('tshop_settings_corrupt_');
      addTearDown(() async {
        if (tempDir.existsSync()) {
          await tempDir.delete(recursive: true);
        }
      });

      final file = File('${tempDir.path}/tshop_settings.json');
      await file.writeAsString('{not valid json');

      final store = FileSettingsStore(directoryProvider: () async => tempDir);
      expect(await store.read(), const UserSettings());
    });
  });

  group('PrivacyModeNotifier', () {
    test('defaults to false and persists toggles across container restarts', () async {
      final tempDir = await Directory.systemTemp.createTemp('tshop_privacy_notifier_');
      addTearDown(() async {
        if (tempDir.existsSync()) {
          await tempDir.delete(recursive: true);
        }
      });

      final firstContainer = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(
            FileSettingsStore(directoryProvider: () async => tempDir),
          ),
        ],
      );
      addTearDown(firstContainer.dispose);

      expect(firstContainer.read(privacyModeProvider), isFalse);
      expect(await firstContainer.read(privacyModeProvider.notifier).readEffective(), isFalse);

      firstContainer.read(privacyModeProvider.notifier).toggle();
      expect(firstContainer.read(privacyModeProvider), isTrue);
      await firstContainer.read(privacyModeProvider.notifier).flushPersistence();

      // Simulate restart with a new container and no initial pre-load:
      // readEffective() waits for disk hydration and resolves to true.
      final secondContainer = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(
            FileSettingsStore(directoryProvider: () async => tempDir),
          ),
        ],
      );
      addTearDown(secondContainer.dispose);

      expect(await secondContainer.read(privacyModeProvider.notifier).readEffective(), isTrue);
      expect(secondContainer.read(privacyModeProvider), isTrue);
    });

    test('uses preloaded initialUserSettingsProvider synchronously on first read', () {
      final container = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(InMemorySettingsStore()),
          initialUserSettingsProvider.overrideWithValue(
            const UserSettings(privacyMode: true),
          ),
        ],
      );
      addTearDown(container.dispose);

      expect(container.read(privacyModeProvider), isTrue);
    });

    test('user toggle wins over slow startup hydration and rapid toggles persist final value', () async {
      final readCompleter = Completer<UserSettings>();
      final store = _DelayedSettingsStore(initialRead: readCompleter.future);

      final container = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(store),
        ],
      );
      addTearDown(container.dispose);

      // Start hydration, then toggle rapidly before hydration completes.
      expect(container.read(privacyModeProvider), isFalse);
      container.read(privacyModeProvider.notifier).setEnabled(enabled: true);
      container.read(privacyModeProvider.notifier).setEnabled(enabled: false);
      container.read(privacyModeProvider.notifier).setEnabled(enabled: true);

      // Late hydration reporting false must NOT overwrite user's choice.
      readCompleter.complete(const UserSettings());
      await container.read(privacyModeProvider.notifier).readEffective();
      await container.read(privacyModeProvider.notifier).flushPersistence();

      expect(container.read(privacyModeProvider), isTrue);
      expect(store.lastWritten, const UserSettings(privacyMode: true));
    });
  });

  group('AutoConfigSettingsNotifier', () {
    test('defaults to enabled with null ROMs folder and persists updates across restarts', () async {
      final tempDir = await Directory.systemTemp.createTemp('tshop_autoconfig_notifier_');
      addTearDown(() async {
        if (tempDir.existsSync()) {
          await tempDir.delete(recursive: true);
        }
      });

      final firstContainer = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(
            FileSettingsStore(directoryProvider: () async => tempDir),
          ),
        ],
      );
      addTearDown(firstContainer.dispose);

      expect(firstContainer.read(autoConfigSettingsProvider), const AutoConfigSettings());
      expect(await firstContainer.read(autoConfigSettingsProvider.notifier).readEffective(), const AutoConfigSettings());

      await firstContainer
          .read(autoConfigSettingsProvider.notifier)
          .setRomsFolder(
            rootPath: '/storage/emulated/0/ROMs',
            volumeId: 'primary',
          );
      await firstContainer.read(autoConfigSettingsProvider.notifier).setAutoConfigEnabled(false);

      expect(
        firstContainer.read(autoConfigSettingsProvider),
        const AutoConfigSettings(
          autoConfigEnabled: false,
          romsRootPath: '/storage/emulated/0/ROMs',
          romsVolumeId: 'primary',
        ),
      );

      final secondContainer = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(
            FileSettingsStore(directoryProvider: () async => tempDir),
          ),
        ],
      );
      addTearDown(secondContainer.dispose);

      expect(
        await secondContainer.read(autoConfigSettingsProvider.notifier).readEffective(),
        const AutoConfigSettings(
          autoConfigEnabled: false,
          romsRootPath: '/storage/emulated/0/ROMs',
          romsVolumeId: 'primary',
        ),
      );

      await secondContainer.read(autoConfigSettingsProvider.notifier).clearRomsFolder();
      expect(
        secondContainer.read(autoConfigSettingsProvider),
        const AutoConfigSettings(autoConfigEnabled: false),
      );
    });

    test('uses preloaded initialUserSettingsProvider synchronously on first read', () {
      final container = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(InMemorySettingsStore()),
          initialUserSettingsProvider.overrideWithValue(
            const UserSettings(
              autoConfigEnabled: false,
              romsRootPath: '/storage/9C33-6BBD/ROMs',
              romsVolumeId: '9C33-6BBD',
            ),
          ),
        ],
      );
      addTearDown(container.dispose);

      expect(
        container.read(autoConfigSettingsProvider),
        const AutoConfigSettings(
          autoConfigEnabled: false,
          romsRootPath: '/storage/9C33-6BBD/ROMs',
          romsVolumeId: '9C33-6BBD',
        ),
      );
    });
  });
}

final class _DelayedSettingsStore implements SettingsStore {
  _DelayedSettingsStore({required this.initialRead});

  final Future<UserSettings> initialRead;
  UserSettings lastWritten = const UserSettings();
  bool _firstRead = true;

  @override
  Future<UserSettings> read() {
    if (_firstRead) {
      _firstRead = false;
      return initialRead;
    }
    return Future<UserSettings>.value(lastWritten);
  }

  @override
  Future<void> write(UserSettings settings) async {
    lastWritten = settings;
  }
}
