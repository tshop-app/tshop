import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:talker/talker.dart';
import 'package:tshop/src/features/settings/roms_folder_picker_dialog.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/platform/app_services.dart';
import 'package:tshop/src/theme/tshop_theme.dart';
import 'package:tshop/src/theme/widgets/tshop_chrome.dart';

const Size _testViewport = Size(837, 471);
const _romsPath = '/storage/emulated/0/ROMs';
const _volume = StorageVolumeInfo(
  volumeId: 'primary',
  label: 'Internal storage',
  rootPath: '/storage/emulated/0',
  isRemovable: false,
  suggestedRomPaths: [_romsPath],
);

void main() {
  group('RomsFolderPickerDialog', () {
    testWidgets(
      'lists smart suggestions and volumes; selecting empty folder shows Empty ROMs folder dialog and Set up folders scaffolds',
      (tester) async {
        final services = _FakeStorageAppServices(
          volumes: const <StorageVolumeInfo>[
            StorageVolumeInfo(
              volumeId: 'primary',
              label: 'Internal storage',
              rootPath: '/storage/emulated/0',
              isRemovable: false,
              suggestedRomPaths: <String>['/storage/emulated/0/ROMs'],
            ),
            StorageVolumeInfo(
              volumeId: '6664-3431',
              label: 'SD card',
              rootPath: '/storage/6664-3431',
              isRemovable: true,
            ),
          ],
          directories: const <String, List<DirectoryEntry>>{
            '/storage/emulated/0/ROMs': <DirectoryEntry>[],
          },
        );

        SelectedRomsFolder? selected;
        await _pumpPicker(
          tester,
          services: services,
          onSelected: (folder) => selected = folder,
        );

        expect(find.text('/storage/emulated/0/ROMs'), findsOneWidget);
        expect(find.text('Internal storage'), findsOneWidget);
        expect(find.text('SD card'), findsAtLeastNWidgets(1));

        // Select the empty suggested folder -> shows Empty ROMs folder dialog.
        await tester.tap(find.text('/storage/emulated/0/ROMs'));
        await tester.pumpAndSettle();

        expect(find.text('Empty ROMs folder'), findsOneWidget);
        expect(
          find.text('You picked an empty ROMs folder — should tShop set up standard ROM folders for you?'),
          findsOneWidget,
        );

        await tester.tap(find.text('Set up folders'));
        await tester.pumpAndSettle();

        expect(services.scaffoldedPaths, <String>['/storage/emulated/0/ROMs']);
        expect(
          selected,
          const SelectedRomsFolder(
            rootPath: '/storage/emulated/0/ROMs',
            volumeId: 'primary',
          ),
        );
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets('Leave empty returns selected folder without scaffolding', (tester) async {
      final services = _FakeStorageAppServices(
        volumes: const <StorageVolumeInfo>[
          StorageVolumeInfo(
            volumeId: 'primary',
            label: 'Internal storage',
            rootPath: '/storage/emulated/0',
            isRemovable: false,
            suggestedRomPaths: <String>['/storage/emulated/0/EmptyRoms'],
          ),
        ],
        directories: const <String, List<DirectoryEntry>>{
          '/storage/emulated/0/EmptyRoms': <DirectoryEntry>[],
        },
      );

      SelectedRomsFolder? selected;
      await _pumpPicker(
        tester,
        services: services,
        onSelected: (folder) => selected = folder,
      );

      await tester.tap(find.text('/storage/emulated/0/EmptyRoms'));
      await tester.pumpAndSettle();

      expect(find.text('Empty ROMs folder'), findsOneWidget);
      await tester.tap(find.text('Leave empty'));
      await tester.pumpAndSettle();

      expect(services.scaffoldedPaths, isEmpty);
      expect(
        selected,
        const SelectedRomsFolder(
          rootPath: '/storage/emulated/0/EmptyRoms',
          volumeId: 'primary',
        ),
      );
    });

    testWidgets('offers recommended emulators for an ES-DE folder and returns explicit consent', (tester) async {
      final services = _FakeStorageAppServices(
        volumes: const <StorageVolumeInfo>[
          StorageVolumeInfo(
            volumeId: '6664-3431',
            label: 'MicroSD',
            rootPath: '/storage/6664-3431',
            isRemovable: true,
            suggestedRomPaths: <String>['/storage/6664-3431/ROMs'],
          ),
        ],
        directories: const <String, List<DirectoryEntry>>{
          '/storage/6664-3431/ROMs': <DirectoryEntry>[
            DirectoryEntry(
              name: 'n3ds',
              path: '/storage/6664-3431/ROMs/n3ds',
              hasRecognizedRomSubfolders: false,
            ),
          ],
        },
      );

      SelectedRomsFolder? selected;
      await _pumpPicker(
        tester,
        services: services,
        onSelected: (folder) => selected = folder,
      );

      await tester.tap(find.text('/storage/6664-3431/ROMs'));
      await tester.pumpAndSettle();

      expect(find.text('Empty ROMs folder'), findsNothing);
      expect(services.scaffoldedPaths, isEmpty);
      expect(find.text('Install recommended emulators?'), findsOneWidget);
      expect(selected, isNull);
      await tester.tap(find.text('Install emulators'));
      await tester.pumpAndSettle();
      expect(
        selected,
        const SelectedRomsFolder(
          rootPath: '/storage/6664-3431/ROMs',
          volumeId: '6664-3431',
          installRecommendedEmulators: true,
        ),
      );
    });

    testWidgets('loose files are non-empty even without system subfolders; controller can decline', (tester) async {
      final services = _FakeStorageAppServices(
        volumes: const [_volume],
        directories: const {},
        onIsDirectoryEmpty: (_) async => false,
      );
      SelectedRomsFolder? selected;
      await _pumpPicker(tester, services: services, onSelected: (folder) => selected = folder);

      await _pressKey(tester, LogicalKeyboardKey.enter);
      await tester.pumpAndSettle();
      expect(find.text('Install recommended emulators?'), findsOneWidget);
      expect(find.text('Empty ROMs folder'), findsNothing);
      expect(selected, isNull);

      await _pressKey(tester, LogicalKeyboardKey.arrowLeft);
      await _pressKey(tester, LogicalKeyboardKey.enter);
      await tester.pumpAndSettle();
      expect(selected, const SelectedRomsFolder(rootPath: _romsPath, volumeId: 'primary'));
      expect(services.scaffoldedPaths, isEmpty);
      expect(tester.takeException(), isNull);
    });

    testWidgets('controller can accept the offer', (tester) async {
      SelectedRomsFolder? selected;
      await _pumpPicker(
        tester,
        services: _FakeStorageAppServices(
          volumes: const [_volume],
          directories: const {},
          onIsDirectoryEmpty: (_) async => false,
        ),
        onSelected: (folder) => selected = folder,
      );
      await _pressKey(tester, LogicalKeyboardKey.enter);
      await tester.pumpAndSettle();
      await _pressKey(tester, LogicalKeyboardKey.enter);
      await tester.pumpAndSettle();
      expect(
        selected,
        const SelectedRomsFolder(rootPath: _romsPath, volumeId: 'primary', installRecommendedEmulators: true),
      );
    });

    for (final dismissal in ['back', 'backdrop']) {
      testWidgets('$dismissal declines the offer without discarding the chosen folder', (tester) async {
        SelectedRomsFolder? selected;
        var cancelled = false;
        await _pumpPicker(
          tester,
          services: _FakeStorageAppServices(
            volumes: const [_volume],
            directories: const {},
            onIsDirectoryEmpty: (_) async => false,
          ),
          onSelected: (folder) => selected = folder,
          onCancel: () => cancelled = true,
        );
        await tester.tap(find.text(_romsPath));
        await tester.pumpAndSettle();
        if (dismissal == 'back') {
          await _pressKey(tester, LogicalKeyboardKey.escape);
        } else {
          await tester.tapAt(const Offset(5, 5));
        }
        await tester.pumpAndSettle();
        expect(selected, const SelectedRomsFolder(rootPath: _romsPath, volumeId: 'primary'));
        expect(cancelled, isFalse);
      });
    }

    testWidgets('dedicated recommendation action can suppress the offer', (tester) async {
      SelectedRomsFolder? selected;
      await _pumpPicker(
        tester,
        services: _FakeStorageAppServices(
          volumes: const [_volume],
          directories: const {},
          onIsDirectoryEmpty: (_) async => false,
        ),
        offerRecommendedEmulators: false,
        onSelected: (folder) => selected = folder,
      );
      await tester.tap(find.text(_romsPath));
      await tester.pumpAndSettle();
      expect(selected, const SelectedRomsFolder(rootPath: _romsPath, volumeId: 'primary'));
      expect(find.text('Install recommended emulators?'), findsNothing);
      expect(find.text('Empty ROMs folder'), findsNothing);
    });

    testWidgets('failed folder inspection stays retryable and never calls it empty', (tester) async {
      var checks = 0;
      SelectedRomsFolder? selected;
      await _pumpPicker(
        tester,
        services: _FakeStorageAppServices(
          volumes: const [_volume],
          directories: const {},
          onIsDirectoryEmpty: (_) async {
            if (checks++ == 0) throw StateError('Storage unavailable');
            return false;
          },
        ),
        onSelected: (folder) => selected = folder,
      );
      await tester.tap(find.text(_romsPath));
      await tester.pumpAndSettle();
      expect(find.textContaining('Could not read'), findsOneWidget);
      expect(find.text('Empty ROMs folder'), findsNothing);
      expect(find.text('Install recommended emulators?'), findsNothing);
      expect(selected, isNull);

      await tester.tap(find.text(_romsPath));
      await tester.pumpAndSettle();
      expect(checks, 2);
      expect(find.text('Install recommended emulators?'), findsOneWidget);
      expect(find.textContaining('Could not read'), findsNothing);
    });

    testWidgets('drills down into volume and creates a new folder via createDirectory', (tester) async {
      final services = _FakeStorageAppServices(
        volumes: const <StorageVolumeInfo>[
          StorageVolumeInfo(
            volumeId: '6664-3431',
            label: 'MicroSD',
            rootPath: '/storage/6664-3431',
            isRemovable: true,
          ),
        ],
        directories: <String, List<DirectoryEntry>>{
          '/storage/6664-3431': const <DirectoryEntry>[
            DirectoryEntry(
              name: 'Games',
              path: '/storage/6664-3431/Games',
              hasRecognizedRomSubfolders: false,
            ),
          ],
          '/storage/6664-3431/Games': const <DirectoryEntry>[],
          '/storage/6664-3431/Games/ROMs': const <DirectoryEntry>[],
        },
      );

      SelectedRomsFolder? selected;
      await _pumpPicker(
        tester,
        services: services,
        onSelected: (folder) => selected = folder,
      );

      // Browse into MicroSD -> Games.
      await tester.tap(find.text('MicroSD'));
      await tester.pumpAndSettle();
      expect(find.text('Use this folder'), findsOneWidget);
      expect(find.text('New folder'), findsOneWidget);
      expect(find.text('Up'), findsAtLeastNWidgets(1));
      expect(find.text('Back to storage volumes'), findsOneWidget);

      await tester.tap(find.text('Games'));
      await tester.pumpAndSettle();
      expect(find.text('/storage/6664-3431/Games'), findsAtLeastNWidgets(1));

      // Create a new folder (defaults to "ROMs").
      await tester.tap(find.text('New folder'));
      await tester.pumpAndSettle();
      expect(find.text('Create folder'), findsOneWidget);

      await tester.tap(find.text('Create'));
      await tester.pumpAndSettle();

      expect(services.createdDirectories, <(String, String)>[('/storage/6664-3431/Games', 'ROMs')]);
      expect(find.text('/storage/6664-3431/Games/ROMs'), findsAtLeastNWidgets(1));

      // Confirm the newly created empty folder and scaffold it.
      await tester.tap(find.text('Use this folder'));
      await tester.pumpAndSettle();
      expect(find.text('Empty ROMs folder'), findsOneWidget);

      await tester.tap(find.text('Set up folders'));
      await tester.pumpAndSettle();

      expect(services.scaffoldedPaths, <String>['/storage/6664-3431/Games/ROMs']);
      expect(
        selected,
        const SelectedRomsFolder(
          rootPath: '/storage/6664-3431/Games/ROMs',
          volumeId: '6664-3431',
        ),
      );
      expect(tester.takeException(), isNull);
    });

    testWidgets('clips overflowing folder list above button hints and scrolls with controller navigation', (tester) async {
      final folderEntries = List<DirectoryEntry>.generate(
        15,
        (index) {
          final label = 'Folder ${index.toString().padLeft(2, '0')}';
          return DirectoryEntry(
            name: label,
            path: '/storage/6664-3431/$label',
            hasRecognizedRomSubfolders: false,
          );
        },
      );
      final services = _FakeStorageAppServices(
        volumes: const <StorageVolumeInfo>[
          StorageVolumeInfo(
            volumeId: '6664-3431',
            label: 'MicroSD',
            rootPath: '/storage/6664-3431',
            isRemovable: true,
          ),
        ],
        directories: <String, List<DirectoryEntry>>{
          '/storage/6664-3431': folderEntries,
        },
      );

      await _pumpPicker(
        tester,
        services: services,
        onSelected: (_) {},
      );

      // Enter the MicroSD volume via controller confirm.
      await _pressKey(tester, LogicalKeyboardKey.enter);
      await tester.pumpAndSettle();

      final scrollViewFinder = find.byType(SingleChildScrollView);
      final scrollView = tester.widget<SingleChildScrollView>(scrollViewFinder);
      expect(scrollView.clipBehavior, isNot(Clip.none));

      final scrollRect = tester.getRect(scrollViewFinder);
      final legendRect = tester.getRect(find.byType(TshopLegend));
      expect(scrollRect.bottom, lessThanOrEqualTo(legendRect.top));

      final scrollableState = tester.state<ScrollableState>(
        find.descendant(of: scrollViewFinder, matching: find.byType(Scrollable)),
      );
      expect(scrollableState.position.pixels, 0);
      expect(scrollableState.position.maxScrollExtent, greaterThan(0));

      // Items are: Use this folder, New folder, Up, Folder 00 .. Folder 14 (18 total).
      final itemLabels = <String>[
        'Use this folder',
        'New folder',
        'Up',
        for (final entry in folderEntries) entry.name,
      ];

      // Navigate down through all items; the list must scroll so each focused item is inside the viewport.
      for (var i = 1; i < itemLabels.length; i++) {
        await _pressKey(tester, LogicalKeyboardKey.arrowDown);
        await tester.pumpAndSettle();
        final labelFinder = i == 2 ? find.descendant(of: scrollViewFinder, matching: find.text('Up')) : find.text(itemLabels[i]);
        final itemRect = tester.getRect(labelFinder);
        expect(
          itemRect.top,
          greaterThanOrEqualTo(scrollRect.top),
          reason: 'Expected "${itemLabels[i]}" top to be scrolled into view when navigating down',
        );
        expect(
          itemRect.bottom,
          lessThanOrEqualTo(scrollRect.bottom),
          reason: 'Expected "${itemLabels[i]}" bottom to be scrolled into view above button hints',
        );
      }

      expect(scrollableState.position.pixels, closeTo(scrollableState.position.maxScrollExtent, 1));

      // Navigate back up through all items; the list must scroll back up to the top.
      for (var i = itemLabels.length - 2; i >= 0; i--) {
        await _pressKey(tester, LogicalKeyboardKey.arrowUp);
        await tester.pumpAndSettle();
        final labelFinder = i == 2 ? find.descendant(of: scrollViewFinder, matching: find.text('Up')) : find.text(itemLabels[i]);
        final itemRect = tester.getRect(labelFinder);
        expect(
          itemRect.top,
          greaterThanOrEqualTo(scrollRect.top),
          reason: 'Expected "${itemLabels[i]}" top to be scrolled into view when navigating up',
        );
        expect(
          itemRect.bottom,
          lessThanOrEqualTo(scrollRect.bottom),
          reason: 'Expected "${itemLabels[i]}" bottom to be scrolled into view when navigating up',
        );
      }

      expect(scrollableState.position.pixels, closeTo(0, 1));
      expect(tester.takeException(), isNull);
    });
  });
}

Future<void> _pressKey(WidgetTester tester, LogicalKeyboardKey key) async {
  await tester.sendKeyDownEvent(key);
  await tester.sendKeyUpEvent(key);
  await tester.pump();
}

Future<void> _pumpPicker(
  WidgetTester tester, {
  required _FakeStorageAppServices services,
  required ValueChanged<SelectedRomsFolder> onSelected,
  VoidCallback? onCancel,
  bool offerRecommendedEmulators = true,
}) async {
  tester.view.physicalSize = _testViewport;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);

  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        talkerProvider.overrideWithValue(Talker()),
        appServicesProvider.overrideWithValue(services),
      ],
      child: MaterialApp(
        theme: buildTshopTheme(Brightness.light),
        home: Scaffold(
          body: RomsFolderPickerDialog(
            appServices: services,
            onSelected: onSelected,
            onCancel: onCancel ?? () {},
            offerRecommendedEmulators: offerRecommendedEmulators,
          ),
        ),
      ),
    ),
  );
  await tester.pumpAndSettle();
}

final class _FakeStorageAppServices implements AppServices {
  _FakeStorageAppServices({
    required this.volumes,
    required this.directories,
    this.onIsDirectoryEmpty,
  });

  final List<StorageVolumeInfo> volumes;
  final Map<String, List<DirectoryEntry>> directories;
  final Future<bool> Function(String path)? onIsDirectoryEmpty;
  final List<(String, String)> createdDirectories = <(String, String)>[];
  final List<String> scaffoldedPaths = <String>[];

  @override
  bool get canInstall => true;

  @override
  Future<DeviceInfo> deviceInfo() async => const DeviceInfo(
    supportedAbis: <String>['arm64-v8a'],
    sdkInt: 33,
    hasPServiceBridge: true,
    hasRootPowers: true,
    rootBackend: 'pservice',
  );

  @override
  Future<List<InstalledPackage>> scanInstalled() async => const <InstalledPackage>[];

  @override
  Future<Set<String>> metCapabilities() async => const <String>{};

  @override
  Future<ControllerLayoutInfo> controllerLayout() async => ControllerLayoutInfo.defaultDirect;

  @override
  Future<bool> canRequestPackageInstalls() async => true;

  @override
  Future<int?> availableStorageBytes() async => null;

  @override
  Future<void> installApkFile({
    required String packageName,
    required String filePath,
    AutoConfigRequest? autoConfig,
  }) async {}

  @override
  Future<bool> canAutoConfigure({required String packageName}) async => false;

  @override
  Future<List<StorageVolumeInfo>> detectStorageVolumes() async => volumes;

  @override
  Future<List<DirectoryEntry>> listDirectory({required String path}) async => directories[path] ?? const <DirectoryEntry>[];

  @override
  Future<bool> isDirectoryEmpty({required String path}) async =>
      onIsDirectoryEmpty == null ? directories[path]?.isEmpty ?? true : onIsDirectoryEmpty!(path);

  @override
  Future<String> createDirectory({
    required String parentPath,
    required String name,
  }) async {
    createdDirectories.add((parentPath, name));
    return '$parentPath/$name';
  }

  @override
  Future<Set<String>> scanRomSystems({required String romsRootPath}) async => const <String>{};

  @override
  Future<int> scaffoldRomsFolder({required String romsRootPath}) async {
    scaffoldedPaths.add(romsRootPath);
    return 37;
  }

  @override
  Future<bool> launchPendingConfirmation({required String packageName}) async => false;

  @override
  Future<void> cancelPendingConfirmation({required String packageName}) async {}

  @override
  Stream<InstallEvent> get installEvents => const Stream<InstallEvent>.empty();

  @override
  Stream<GamepadHatEvent> get gamepadHatEvents => const Stream<GamepadHatEvent>.empty();

  @override
  Stream<ControllerLayoutInfo> get controllerLayoutEvents => const Stream<ControllerLayoutInfo>.empty();

  @override
  Future<void> enqueueInstall({required String packageName, required Uri apk}) async {}

  @override
  Future<void> enqueueUninstall({required String packageName}) async {}

  @override
  Future<void> openInstalled({required String packageName}) async {}

  @override
  Future<void> notifyUpdates({required int count}) async {}

  @override
  Future<void> openInstallPermissionSettings() async {}

  @override
  Future<void> requestNotificationPermission() async {}

  @override
  Future<void> configureCrashReporter({
    required Uri serverBaseUrl,
    required String channel,
    required String userAgent,
  }) async {}

  @override
  Future<LogcatCapture> captureLogcat() async => LogcatCapture.empty;

  @override
  Future<Map<String, Object?>?> readPendingCrashReport() async => null;

  @override
  Future<void> clearPendingCrashReport() async {}

  @override
  Future<void> exitApp() async {}
}
