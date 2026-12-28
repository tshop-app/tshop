import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:talker/talker.dart';
import 'package:tshop/src/platform/android_app_services.dart';
import 'package:tshop/src/platform/app_services.dart';

const _methodChannel = MethodChannel(appServicesMethodChannelName);
const _installEventsMethodChannel = MethodChannel(installEventsChannelName);
const _gamepadHatMethodChannel = MethodChannel(gamepadHatChannelName);
const _controllerLayoutMethodChannel = MethodChannel(
  controllerLayoutChannelName,
);
const _codec = StandardMethodCodec();

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  late AndroidAppServices services;
  late List<MethodCall> recordedCalls;

  setUp(() {
    recordedCalls = <MethodCall>[];
    services = AndroidAppServices(talker: Talker());
  });

  tearDown(() {
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
      ..setMockMethodCallHandler(_methodChannel, null)
      ..setMockMethodCallHandler(_installEventsMethodChannel, null)
      ..setMockMethodCallHandler(_gamepadHatMethodChannel, null)
      ..setMockMethodCallHandler(_controllerLayoutMethodChannel, null);
    // Reference kept explicit for readability; handlers cleared above.
    expect(messenger, isNotNull);
  });

  test('canInstall is true', () {
    expect(services.canInstall, isTrue);
  });

  test('metCapabilities parses capability tags and ignores invalid entries', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      if (call.method == 'metCapabilities') {
        return <Object?>[
          'ayn-thor',
          'dual-screen',
          ' high-ram ',
          'touchscreen',
          '',
          '   ',
          42,
          null,
          'ayn-thor',
        ];
      }
      return null;
    });

    final capabilities = await services.metCapabilities();
    expect(capabilities, const <String>{
      'ayn-thor',
      'dual-screen',
      'high-ram',
      'touchscreen',
    });
    expect(recordedCalls.map((c) => c.method), ['metCapabilities']);
  });

  test('metCapabilities returns empty set when platform returns null', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      return null;
    });

    expect(await services.metCapabilities(), isEmpty);
    expect(recordedCalls.map((c) => c.method), ['metCapabilities']);
  });

  test(
    'deviceInfo parses ABIs, sdkInt, root backend fields, and running app metadata',
    () async {
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
        call,
      ) async {
        recordedCalls.add(call);
        if (call.method == 'deviceInfo') {
          return <String, Object?>{
            'supportedAbis': <String>['arm64-v8a', 'armeabi-v7a'],
            'sdkInt': 35,
            'androidRelease': '15',
            'buildInfo': 'AYN Thor (Thor_V1.0.3)',
            'hasPServiceBridge': true,
            'hasRootPowers': true,
            'rootBackend': 'pservice',
            'appPackageName': 'dev.anais.tshop.staging',
            'appVersionCode': 128,
            'appVersionName': '0.1.0-staging',
            'deviceManufacturer': 'AYN',
            'deviceModel': 'AYN Thor',
            'deviceBoard': 'thor',
          };
        }
        return null;
      });

      final info = await services.deviceInfo();
      expect(
        info,
        const DeviceInfo(
          supportedAbis: ['arm64-v8a', 'armeabi-v7a'],
          sdkInt: 35,
          androidRelease: '15',
          buildInfo: 'AYN Thor (Thor_V1.0.3)',
          hasPServiceBridge: true,
          hasRootPowers: true,
          rootBackend: 'pservice',
          appPackageName: 'dev.anais.tshop.staging',
          appVersionCode: 128,
          appVersionName: '0.1.0-staging',
          deviceManufacturer: 'AYN',
          deviceModel: 'AYN Thor',
          deviceBoard: 'thor',
        ),
      );
      expect(recordedCalls.map((c) => c.method), ['deviceInfo']);
    },
  );

  test(
    'deviceInfo supports su root backend and falls back from legacy hasPServiceBridge',
    () async {
      var payload = <String, Object?>{
        'supportedAbis': <String>['arm64-v8a'],
        'sdkInt': 34,
        'hasPServiceBridge': false,
        'hasRootPowers': true,
        'rootBackend': 'su',
      };
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
        call,
      ) async {
        recordedCalls.add(call);
        return call.method == 'deviceInfo' ? payload : null;
      });

      final suInfo = await services.deviceInfo();
      expect(suInfo.hasPServiceBridge, isFalse);
      expect(suInfo.hasRootPowers, isTrue);
      expect(suInfo.rootBackend, 'su');

      payload = <String, Object?>{
        'supportedAbis': <String>['arm64-v8a'],
        'sdkInt': 33,
        'hasPServiceBridge': true,
      };
      final legacyPService = await services.deviceInfo();
      expect(legacyPService.hasPServiceBridge, isTrue);
      expect(legacyPService.hasRootPowers, isTrue);
      expect(legacyPService.rootBackend, 'pservice');

      payload = <String, Object?>{
        'supportedAbis': <String>['arm64-v8a'],
        'sdkInt': 33,
        'hasPServiceBridge': false,
      };
      final legacyNone = await services.deviceInfo();
      expect(legacyNone.hasPServiceBridge, isFalse);
      expect(legacyNone.hasRootPowers, isFalse);
      expect(legacyNone.rootBackend, 'none');
    },
  );

  test('scanInstalled parses packages and skips malformed entries', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      if (call.method == 'scanInstalled') {
        return <Object?>[
          <String, Object?>{
            'packageName': 'org.dolphinemu.dolphinemu',
            'versionCode': 24090,
            'signingSha256': 'aaa111',
            'signingSha256s': <String>['aaa111', 'bbb222'],
          },
          <String, Object?>{
            'packageName': 'com.retroarch',
            'versionCode': 1234,
            'signingSha256': 'ccc333',
          },
          'not-a-map',
          <String, Object?>{'packageName': '', 'versionCode': 1},
        ];
      }
      return null;
    });

    final packages = await services.scanInstalled();
    expect(packages, const [
      InstalledPackage(
        packageName: 'org.dolphinemu.dolphinemu',
        versionCode: 24090,
        signingSha256: 'aaa111',
        signingSha256s: ['aaa111', 'bbb222'],
      ),
      InstalledPackage(
        packageName: 'com.retroarch',
        versionCode: 1234,
        signingSha256: 'ccc333',
      ),
    ]);
  });

  test('canRequestPackageInstalls and openInstallPermissionSettings', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      if (call.method == 'canRequestPackageInstalls') {
        return true;
      }
      return null;
    });

    expect(await services.canRequestPackageInstalls(), isTrue);
    await services.openInstallPermissionSettings();

    expect(
      recordedCalls.map((c) => c.method),
      ['canRequestPackageInstalls', 'openInstallPermissionSettings'],
    );
  });

  test('availableStorageBytes returns free bytes, ignores negative values, and falls back to null on error', () async {
    Object? response = 2 * 1024 * 1024 * 1024;
    var shouldThrow = false;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      if (call.method == 'availableStorageBytes') {
        if (shouldThrow) {
          throw PlatformException(code: 'STORAGE_CHECK_FAILED', message: 'statfs failed');
        }
        return response;
      }
      return null;
    });

    expect(await services.availableStorageBytes(), 2 * 1024 * 1024 * 1024);

    response = -1;
    expect(await services.availableStorageBytes(), isNull);

    response = null;
    expect(await services.availableStorageBytes(), isNull);

    shouldThrow = true;
    expect(await services.availableStorageBytes(), isNull);

    expect(
      recordedCalls.map((c) => c.method),
      List<String>.filled(4, 'availableStorageBytes'),
    );
  });

  test('installApkFile, confirmation controls, open, and uninstall', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      switch (call.method) {
        case 'launchPendingConfirmation':
          return true;
        case 'openInstalled':
          return true;
        default:
          return null;
      }
    });

    await services.installApkFile(
      packageName: 'org.ppsspp.ppsspp',
      filePath: '/data/user/0/dev.anais.tshop/cache/ppsspp.apk',
    );
    final launched = await services.launchPendingConfirmation(
      packageName: 'org.ppsspp.ppsspp',
    );
    await services.cancelPendingConfirmation(
      packageName: 'org.ppsspp.ppsspp',
    );
    await services.openInstalled(packageName: 'org.ppsspp.ppsspp');
    await services.enqueueUninstall(packageName: 'org.ppsspp.ppsspp');

    expect(launched, isTrue);
    expect(recordedCalls.map((c) => c.method), [
      'installApkFile',
      'launchPendingConfirmation',
      'cancelPendingConfirmation',
      'openInstalled',
      'uninstallPackage',
    ]);
    expect(recordedCalls[0].arguments, {
      'packageName': 'org.ppsspp.ppsspp',
      'filePath': '/data/user/0/dev.anais.tshop/cache/ppsspp.apk',
    });
    expect(recordedCalls[1].arguments, {'packageName': 'org.ppsspp.ppsspp'});
    expect(recordedCalls[2].arguments, {'packageName': 'org.ppsspp.ppsspp'});
    expect(recordedCalls[3].arguments, {'packageName': 'org.ppsspp.ppsspp'});
    expect(recordedCalls[4].arguments, {'packageName': 'org.ppsspp.ppsspp'});
  });

  test('enqueueInstall accepts file URIs and rejects remote URIs', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      return null;
    });

    await services.enqueueInstall(
      packageName: 'org.example.app',
      apk: Uri.file('/tmp/example.apk'),
    );
    expect(recordedCalls.single.method, 'installApkFile');
    expect(recordedCalls.single.arguments, {
      'packageName': 'org.example.app',
      'filePath': '/tmp/example.apk',
    });

    await expectLater(
      services.enqueueInstall(
        packageName: 'org.example.app',
        apk: Uri.parse('https://example.com/example.apk'),
      ),
      throwsA(isA<AppServiceUnsupported>()),
    );
  });

  test(
    'installEvents parses awaiting_confirmation, succeeded, failed, and package_changed',
    () async {
      _registerPassthroughEventChannel(_installEventsMethodChannel);

      final received = <InstallEvent>[];
      final subscription = services.installEvents.listen(received.add);
      addTearDown(subscription.cancel);

      await _emitPlatformEvent(installEventsChannelName, <String, Object?>{
        'type': 'awaiting_confirmation',
        'packageName': 'org.dolphinemu.dolphinemu',
        'sessionId': 42,
      });
      await _emitPlatformEvent(installEventsChannelName, <String, Object?>{
        'type': 'succeeded',
        'packageName': 'org.dolphinemu.dolphinemu',
        'sessionId': 42,
      });
      await _emitPlatformEvent(installEventsChannelName, <String, Object?>{
        'type': 'failed',
        'packageName': 'com.retroarch',
        'sessionId': 43,
        'reason': 'user_cancelled',
        'message': 'Install aborted by user',
        'aborted': true,
      });
      await _emitPlatformEvent(installEventsChannelName, <String, Object?>{
        'type': 'package_changed',
        'packageName': 'org.dolphinemu.dolphinemu',
        'sessionId': 0,
      });
      await _emitPlatformEvent(installEventsChannelName, <String, Object?>{
        'type': 'package_changed',
        'packageName': '',
      });
      await _emitPlatformEvent(installEventsChannelName, <String, Object?>{
        'type': 'unknown_type',
        'packageName': 'ignored',
        'sessionId': 1,
      });
      await _emitPlatformEvent(installEventsChannelName, 'malformed');

      expect(received, const <InstallEvent>[
        InstallAwaitingConfirmation(
          packageName: 'org.dolphinemu.dolphinemu',
          sessionId: 42,
        ),
        InstallSucceeded(
          packageName: 'org.dolphinemu.dolphinemu',
          sessionId: 42,
        ),
        InstallFailed(
          packageName: 'com.retroarch',
          sessionId: 43,
          reason: 'user_cancelled',
          message: 'Install aborted by user',
          aborted: true,
        ),
        PackageChanged(
          packageName: 'org.dolphinemu.dolphinemu',
        ),
      ]);
    },
  );

  test('gamepadHatEvents parses quantized events and clamps values', () async {
    _registerPassthroughEventChannel(_gamepadHatMethodChannel);

    final received = <GamepadHatEvent>[];
    final subscription = services.gamepadHatEvents.listen(received.add);
    addTearDown(subscription.cancel);

    await _emitPlatformEvent(gamepadHatChannelName, <String, Object?>{
      'x': -1,
      'y': 0,
    });
    await _emitPlatformEvent(gamepadHatChannelName, <String, Object?>{
      'x': 5,
      'y': -9,
    });
    await _emitPlatformEvent(gamepadHatChannelName, <String, Object?>{
      'x': 0,
      'y': 0,
    });
    await _emitPlatformEvent(gamepadHatChannelName, <String, Object?>{
      'x': 'bad',
    });

    expect(received, const <GamepadHatEvent>[
      GamepadHatEvent(x: -1, y: 0),
      GamepadHatEvent(x: 1, y: -1),
      GamepadHatEvent(x: 0, y: 0),
    ]);
  });

  test('controllerLayout parses swapped, direct, and null fallback', () async {
    Object? response = <String, Object?>{
      'glyphMode': 'swapped',
      'source': 'moorechip-xbox',
      'builtInDisconnected': false,
    };
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      if (call.method == 'controllerLayout') {
        return response;
      }
      return null;
    });

    expect(
      await services.controllerLayout(),
      const ControllerLayoutInfo(
        glyphMode: PadFaceGlyphMode.swapped,
        source: 'moorechip-xbox',
      ),
    );

    response = null;
    expect(
      await services.controllerLayout(),
      ControllerLayoutInfo.defaultDirect,
    );
    expect(recordedCalls.map((c) => c.method), [
      'controllerLayout',
      'controllerLayout',
    ]);
  });

  test('controllerLayoutEvents parses updates and ignores malformed payloads', () async {
    _registerPassthroughEventChannel(_controllerLayoutMethodChannel);

    final received = <ControllerLayoutInfo>[];
    final subscription = services.controllerLayoutEvents.listen(received.add);
    addTearDown(subscription.cancel);

    await _emitPlatformEvent(controllerLayoutChannelName, <String, Object?>{
      'glyphMode': 'swapped',
      'source': 'moorechip-xbox',
      'builtInDisconnected': false,
    });
    await _emitPlatformEvent(controllerLayoutChannelName, <String, Object?>{
      'glyphMode': 'direct',
      'source': 'moorechip-nintendo',
      'builtInDisconnected': false,
    });
    await _emitPlatformEvent(controllerLayoutChannelName, <String, Object?>{
      'glyphMode': 'direct',
      'source': 'default',
      'builtInDisconnected': true,
      'hasAttachedController': false,
      'requiresController': true,
    });
    await _emitPlatformEvent(controllerLayoutChannelName, <String, Object?>{
      'glyphMode': 'unknown',
      'source': 'bad',
    });
    await _emitPlatformEvent(controllerLayoutChannelName, 'not-a-map');

    expect(received, const <ControllerLayoutInfo>[
      ControllerLayoutInfo(
        glyphMode: PadFaceGlyphMode.swapped,
        source: 'moorechip-xbox',
      ),
      ControllerLayoutInfo(
        glyphMode: PadFaceGlyphMode.direct,
        source: 'moorechip-nintendo',
      ),
      ControllerLayoutInfo(
        glyphMode: PadFaceGlyphMode.direct,
        source: 'default',
        builtInDisconnected: true,
        hasAttachedController: false,
        requiresController: true,
      ),
    ]);
  });

  test('exitApp invokes native exitApp method', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      return null;
    });

    await services.exitApp();
    expect(recordedCalls.map((c) => c.method), ['exitApp']);
  });

  test('crash reporter channel methods configure, capture root logcat, read, and clear pending crash', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      switch (call.method) {
        case 'captureLogcat':
          return <String, Object?>{
            'output': '=== app logcat ===\nE/tShop: boom',
            'source': 'pservice_root',
          };
        case 'readPendingCrashReport':
          return <String, Object?>{
            'crashKind': 'android',
            'errorMessage': 'java.lang.RuntimeException: boom',
            'logcatSource': 'pservice_root',
          };
        default:
          return null;
      }
    });

    await services.configureCrashReporter(
      serverBaseUrl: Uri.parse('https://tshop.dev'),
      channel: 'release',
      userAgent: 'tShop/1.0.0 (Android)',
    );
    final logcat = await services.captureLogcat();
    final pending = await services.readPendingCrashReport();
    await services.clearPendingCrashReport();

    expect(
      logcat,
      const LogcatCapture(
        output: '=== app logcat ===\nE/tShop: boom',
        source: 'pservice_root',
      ),
    );
    expect(pending?['errorMessage'], 'java.lang.RuntimeException: boom');
    expect(recordedCalls.map((c) => c.method), [
      'configureCrashReporter',
      'captureLogcat',
      'readPendingCrashReport',
      'clearPendingCrashReport',
    ]);
    expect(recordedCalls[0].arguments, {
      'serverBaseUrl': 'https://tshop.dev',
      'channel': 'release',
      'userAgent': 'tShop/1.0.0 (Android)',
    });
  });

  test('installApkFile forwards optional autoConfig payload', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      return null;
    });

    const request = AutoConfigRequest(
      enabled: true,
      isFreshInstall: true,
      romsRootPath: '/storage/6664-3431/ROMs',
      romsVolumeId: '6664-3431',
    );
    await services.installApkFile(
      packageName: 'org.azahar_emu.azahar',
      filePath: '/data/user/0/dev.anais.tshop/cache/azahar.apk',
      autoConfig: request,
    );

    expect(recordedCalls.single.method, 'installApkFile');
    expect(recordedCalls.single.arguments, {
      'packageName': 'org.azahar_emu.azahar',
      'filePath': '/data/user/0/dev.anais.tshop/cache/azahar.apk',
      'autoConfig': {
        'enabled': true,
        'isFreshInstall': true,
        'romsRootPath': '/storage/6664-3431/ROMs',
        'romsVolumeId': '6664-3431',
      },
    });
    expect(AutoConfigRequest.fromMap(request.toChannelMap()), request);
  });

  test('autoConfig and storage channel methods parse volumes, directories, create, and scaffold', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      recordedCalls.add(call);
      switch (call.method) {
        case 'canAutoConfigure':
          return true;
        case 'detectStorageVolumes':
          return <Object?>[
            <String, Object?>{
              'volumeId': 'primary',
              'label': 'Internal storage',
              'rootPath': '/storage/emulated/0',
              'isRemovable': false,
              'suggestedRomPaths': <String>['/storage/emulated/0/ROMs'],
            },
            <String, Object?>{
              'volumeId': '6664-3431',
              'label': 'SD card',
              'rootPath': '/storage/6664-3431',
              'isRemovable': true,
              'suggestedRomPaths': <String>['/storage/6664-3431/ROMs'],
            },
            'malformed',
          ];
        case 'listDirectory':
          return <Object?>[
            <String, Object?>{
              'name': 'ROMs',
              'path': '/storage/6664-3431/ROMs',
              'hasRecognizedRomSubfolders': true,
            },
            <String, Object?>{'name': '', 'path': '/bad'},
          ];
        case 'createDirectory':
          return '/storage/6664-3431/NewROMs';
        case 'scaffoldRomsFolder':
          return 38;
        default:
          return null;
      }
    });

    expect(
      await services.canAutoConfigure(packageName: 'org.azahar_emu.azahar'),
      isTrue,
    );
    final volumes = await services.detectStorageVolumes();
    expect(volumes, const <StorageVolumeInfo>[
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
        suggestedRomPaths: <String>['/storage/6664-3431/ROMs'],
      ),
    ]);
    expect(StorageVolumeInfo.fromMap(volumes.first.toChannelMap()), volumes.first);

    final entries = await services.listDirectory(path: '/storage/6664-3431');
    expect(entries, const <DirectoryEntry>[
      DirectoryEntry(
        name: 'ROMs',
        path: '/storage/6664-3431/ROMs',
        hasRecognizedRomSubfolders: true,
      ),
    ]);
    expect(DirectoryEntry.fromMap(entries.first.toChannelMap()), entries.first);

    expect(
      await services.createDirectory(
        parentPath: '/storage/6664-3431',
        name: 'NewROMs',
      ),
      '/storage/6664-3431/NewROMs',
    );
    expect(
      await services.scaffoldRomsFolder(romsRootPath: '/storage/6664-3431/NewROMs'),
      38,
    );

    expect(recordedCalls.map((c) => c.method), [
      'canAutoConfigure',
      'detectStorageVolumes',
      'listDirectory',
      'createDirectory',
      'scaffoldRomsFolder',
    ]);
    expect(recordedCalls[0].arguments, {'packageName': 'org.azahar_emu.azahar'});
    expect(recordedCalls[2].arguments, {'path': '/storage/6664-3431'});
    expect(recordedCalls[3].arguments, {
      'parentPath': '/storage/6664-3431',
      'name': 'NewROMs',
    });
    expect(recordedCalls[4].arguments, {
      'romsRootPath': '/storage/6664-3431/NewROMs',
    });
  });

  test('isDirectoryEmpty forwards the path and preserves true and false results', () async {
    var empty = true;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (call) async {
      recordedCalls.add(call);
      return empty;
    });

    expect(await services.isDirectoryEmpty(path: '/storage/6664-3431/My ROMs'), isTrue);
    empty = false;
    expect(await services.isDirectoryEmpty(path: '/storage/6664-3431/My ROMs'), isFalse);
    expect(recordedCalls.map((call) => call.method), ['isDirectoryEmpty', 'isDirectoryEmpty']);
    for (final call in recordedCalls) {
      expect(call.arguments, {'path': '/storage/6664-3431/My ROMs'});
    }
  });

  test('isDirectoryEmpty propagates errors for missing or unreadable directories', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (call) async {
      throw PlatformException(code: 'DIRECTORY_EMPTY_CHECK_FAILED', message: 'Folder is unreadable');
    });

    await expectLater(
      services.isDirectoryEmpty(path: '/storage/missing/ROMs'),
      throwsA(isA<PlatformException>().having((error) => error.code, 'code', 'DIRECTORY_EMPTY_CHECK_FAILED')),
    );
  });

  test('isDirectoryEmpty rejects a missing channel result', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (call) async => null);

    await expectLater(services.isDirectoryEmpty(path: '/roms'), throwsFormatException);
  });

  test('scanRomSystems passes the selected root and deduplicates detected systems', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (call) async {
      recordedCalls.add(call);
      return ['gba', 'psp', 'gba'];
    });

    expect(await services.scanRomSystems(romsRootPath: '/storage/6664-3431/My ROMs'), {'gba', 'psp'});
    expect(recordedCalls.single.method, 'scanRomSystems');
    expect(recordedCalls.single.arguments, {'romsRootPath': '/storage/6664-3431/My ROMs'});
  });

  test('scanRomSystems propagates storage errors rather than reporting an empty scan', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (call) async {
      throw PlatformException(code: 'ROM_SCAN_FAILED', message: 'Folder is unreadable');
    });

    await expectLater(
      services.scanRomSystems(romsRootPath: '/storage/missing/ROMs'),
      throwsA(isA<PlatformException>()),
    );
  });

  test('scanRomSystems accepts an empty scan but rejects a missing channel result', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (call) async => []);
    expect(await services.scanRomSystems(romsRootPath: '/roms'), isEmpty);
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (call) async => null);
    await expectLater(services.scanRomSystems(romsRootPath: '/roms'), throwsFormatException);
  });

  test('canAutoConfigure falls back to false on PlatformException', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(_methodChannel, (
      call,
    ) async {
      throw PlatformException(code: 'ERR', message: 'boom');
    });

    expect(
      await services.canAutoConfigure(packageName: 'org.azahar_emu.azahar'),
      isFalse,
    );
  });
}

void _registerPassthroughEventChannel(MethodChannel channel) {
  TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(channel, (call) async {
    if (call.method == 'listen' || call.method == 'cancel') {
      return null;
    }
    return null;
  });
}

Future<void> _emitPlatformEvent(String channelName, Object? payload) async {
  await TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.handlePlatformMessage(
    channelName,
    _codec.encodeSuccessEnvelope(payload),
    (_) {},
  );
}
