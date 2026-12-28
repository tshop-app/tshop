import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/catalog/catalog_models.dart';
import 'package:tshop/src/features/detail/detail_art.dart';
import 'package:tshop/src/features/detail/detail_page.dart';
import 'package:tshop/src/features/detail/screenshot_viewer_page.dart';
import 'package:tshop/src/features/detail/variant_choice_dialog.dart';
import 'package:tshop/src/features/settings/first_use_roms_prompt_dialog.dart';
import 'package:tshop/src/features/settings/roms_folder_picker_dialog.dart';
import 'package:tshop/src/install/app_install_state.dart';
import 'package:tshop/src/install/install_queue_provider.dart';
import 'package:tshop/src/platform/app_services.dart';
import 'package:tshop/src/settings/recommended_emulators_provider.dart';
import 'package:tshop/src/settings/settings_providers.dart';
import 'package:tshop/src/settings/settings_store.dart';
import 'package:tshop/src/theme/tshop_tokens.dart';
import 'package:tshop/src/theme/widgets/pad_glyph.dart';
import 'package:tshop/src/theme/widgets/tshop_button.dart';
import 'package:tshop/src/theme/widgets/tshop_chrome.dart';
import 'package:tshop/src/theme/widgets/tshop_tile.dart';

import 'test_helpers.dart';

void main() {
  group('DetailPage', () {
    testWidgets(
      'renders Wayfinder hero, title, metadata, screenshots, and info cards',
      (tester) async {
        final entry = buildWayfinderEntry();
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
        );

        expect(find.byType(DetailHeroBanner), findsOneWidget);
        expect(find.text('Wayfinder'), findsOneWidget);
        expect(find.text('Northstar Labs'), findsOneWidget);
        expect(find.text('Games'), findsOneWidget);
        expect(find.text('v3.2.0'), findsOneWidget);

        // Primary Install button with size.
        expect(find.text('Install'), findsOneWidget);
        expect(find.text('24.0 MB'), findsAtLeastNWidgets(1));

        // 4 screenshot thumbnails.
        expect(find.bySemanticsLabel('Screenshot 1'), findsOneWidget);
        expect(find.bySemanticsLabel('Screenshot 4'), findsOneWidget);

        // About, New in, Details cards.
        expect(find.text('ABOUT'), findsOneWidget);
        expect(
          find.text('Chart procedural handheld ruins on every expedition.'),
          findsOneWidget,
        );
        expect(find.text('NEW IN 3.2.0'), findsOneWidget);
        expect(
          find.text('New boss behaviour on depth 20'),
          findsOneWidget,
        );
        expect(find.text('DETAILS'), findsOneWidget);
        expect(find.text('24 Sep 2026'), findsOneWidget);
        expect(find.text('✓ Nothing special'), findsOneWidget);

        // Footer legend.
        expect(find.text('Select'), findsOneWidget);
        expect(find.text('Screenshots'), findsOneWidget);
        expect(find.text('Upstream page'), findsOneWidget);
        expect(find.text('Back'), findsOneWidget);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'displays localized category name from catalog categories instead of raw slug',
      (tester) async {
        final entry = buildWayfinderEntry(category: 'pc-emulation');
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          categories: <CatalogCategoryFrame>[
            CatalogCategoryFrame(
              id: 'pc-emulation',
              name: LocalizedText(const <String, String>{'en': 'PC Emulation'}),
              entries: <String>[entry.packageName],
            ),
          ],
          initialLocation: '/app/${entry.packageName}',
        );

        expect(find.text('PC Emulation'), findsOneWidget);
        expect(find.text('pc-emulation'), findsNothing);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'pressing [A] on Install enqueues download',
      (tester) async {
        final downloadCompleter = Completer<String>();
        final downloader = FakeApkDownloader(
          onDownload: (request) => downloadCompleter.future,
        );
        final entry = buildWayfinderEntry();
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          downloader: downloader,
        );

        await tester.sendKeyDownEvent(LogicalKeyboardKey.enter);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.enter);
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(downloader.requests, hasLength(1));
        expect(
          downloader.requests.single.expectedSha256,
          entry.release!.variants.single.sha256,
        );
        expect(find.text('Downloading 0%'), findsOneWidget);

        downloadCompleter.complete('/tmp/wayfinder.apk');
        await tester.pump();
      },
    );

    testWidgets('demo Install offers the tShop URL, then copies it without queueing the app', (tester) async {
      final entry = buildWayfinderEntry();
      final harness = await pumpDetailApp(
        tester,
        entries: [entry],
        initialLocation: '/app/${entry.packageName}',
        services: FakeAppServices(canInstall: false),
        surfaceSize: const Size(640, 516),
      );
      final copies = <String>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
        if (call.method == 'Clipboard.setData') {
          final data = call.arguments as Map<Object?, Object?>;
          copies.add(data['text']! as String);
        }
        return null;
      });

      await tester.tap(find.text('Install'));
      await tester.pump();
      expect(find.text('Click to copy the download URL'), findsOneWidget);
      expect(copies, isEmpty);

      await tester.tap(find.text('Get tShop to install this app!'));
      await tester.pump();
      expect(copies, ['http://127.0.0.1:8787/tshop.apk']);
      expect(find.text('Download URL copied!'), findsOneWidget);
      expect(harness.downloader.requests, isEmpty);
    });

    testWidgets('demo Install on mobile Android web downloads the tShop APK without copying or queueing', (tester) async {
      final entry = buildWayfinderEntry();
      final harness = await pumpDetailApp(
        tester,
        entries: [entry],
        initialLocation: '/app/${entry.packageName}',
        services: FakeAppServices(canInstall: false),
        isMobileAndroidWeb: true,
        surfaceSize: const Size(640, 516),
      );
      final copies = <String>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
        if (call.method == 'Clipboard.setData') {
          final data = call.arguments as Map<Object?, Object?>;
          copies.add(data['text']! as String);
        }
        return null;
      });

      await tester.tap(find.text('Install'));
      await tester.pump();
      expect(find.text('Tap to download the tShop APK'), findsOneWidget);
      expect(harness.launchedUrls, isEmpty);
      expect(copies, isEmpty);

      await tester.tap(find.text('Get tShop to install this app!'));
      await tester.pump();
      expect(harness.launchedUrls, [Uri.parse('http://127.0.0.1:8787/tshop.apk')]);
      expect(find.text('Downloading tShop…'), findsOneWidget);
      expect(copies, isEmpty);
      expect(harness.downloader.requests, isEmpty);
    });

    test('isMobileAndroidWeb is true only on Android web', () {
      expect(isMobileAndroidWeb(isWeb: true, targetPlatform: TargetPlatform.android), isTrue);
      expect(isMobileAndroidWeb(isWeb: true, targetPlatform: TargetPlatform.iOS), isFalse);
      expect(isMobileAndroidWeb(isWeb: true, targetPlatform: TargetPlatform.macOS), isFalse);
      expect(isMobileAndroidWeb(isWeb: true, targetPlatform: TargetPlatform.windows), isFalse);
      expect(isMobileAndroidWeb(isWeb: true, targetPlatform: TargetPlatform.linux), isFalse);
      expect(isMobileAndroidWeb(isWeb: false, targetPlatform: TargetPlatform.android), isFalse);
    });

    testWidgets(
      'tapping Install enqueues download',
      (tester) async {
        final downloadCompleter = Completer<String>();
        final downloader = FakeApkDownloader(
          onDownload: (request) => downloadCompleter.future,
        );
        final entry = buildWayfinderEntry();
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          downloader: downloader,
        );

        await tester.tap(find.text('Install'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(downloader.requests, hasLength(1));
        downloadCompleter.complete('/tmp/wayfinder.apk');
        await tester.pump();
      },
    );

    testWidgets(
      'shows Downloading <pct>% progress button',
      (tester) async {
        final entry = buildWayfinderEntry(
          featureUrl: null,
          screenshots: const <CatalogScreenshot>[],
        );
        final variant = entry.release!.variants.single;
        final queueState = InstallQueueState(
          tasks: <String, InstallTask>{
            entry.packageName: InstallTask(
              packageName: entry.packageName,
              appName: 'Wayfinder',
              variant: variant,
              intent: installIntentInstall,
              stage: InstallTaskStage.downloading,
              progress: 0.62,
              bytesReceived: (variant.sizeBytes * 0.62).round(),
              totalBytes: variant.sizeBytes,
            ),
          },
          order: <String>[entry.packageName],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          initialQueueState: queueState,
        );

        expect(find.text('Downloading 62%'), findsOneWidget);
        expect(find.byType(DetailBackdropWash), findsOneWidget);
        expect(find.text('Screenshot'), findsNWidgets(4));
      },
    );

    testWidgets(
      'shows Ready · confirm in Library and tapping navigates to /library',
      (tester) async {
        final entry = buildWayfinderEntry();
        final variant = entry.release!.variants.single;
        final queueState = InstallQueueState(
          tasks: <String, InstallTask>{
            entry.packageName: InstallTask(
              packageName: entry.packageName,
              appName: 'Wayfinder',
              variant: variant,
              intent: installIntentInstall,
              stage: InstallTaskStage.awaitingConfirm,
              progress: 1,
              totalBytes: variant.sizeBytes,
              sessionId: 42,
            ),
          },
          order: <String>[entry.packageName],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          initialQueueState: queueState,
        );

        expect(find.text('Ready · confirm in Library'), findsOneWidget);

        await tester.tap(find.text('Ready · confirm in Library'));
        await tester.pumpAndSettle();

        expect(find.text('Library Route'), findsOneWidget);
      },
    );

    testWidgets('Open is immediately tappable during the install celebration', (tester) async {
      final entry = buildWayfinderEntry();
      final harness = await pumpDetailApp(
        tester,
        entries: [entry],
        initialLocation: '/app/${entry.packageName}',
        initialQueueState: InstallQueueState(
          tasks: {
            entry.packageName: InstallTask(
              packageName: entry.packageName,
              appName: 'Wayfinder',
              variant: entry.release!.variants.single,
              intent: installIntentInstall,
              stage: InstallTaskStage.installing,
              progress: 1,
            ),
          },
          order: [entry.packageName],
        ),
      );
      expect(find.text('Installing…'), findsOneWidget);
      harness.services
        ..installedPackages = [
          InstalledPackage(packageName: entry.packageName, versionCode: 320, signingSha256: 'aabbccdd'),
        ]
        ..emitInstallEvent(InstallSucceeded(packageName: entry.packageName, sessionId: 42));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));
      await tester.tap(find.text('Open'));
      await tester.pumpAndSettle();
      expect(harness.services.openedPackages, [entry.packageName]);
    });

    testWidgets(
      'shows Open when installed and launches or uninstalls app',
      (tester) async {
        final entry = buildWayfinderEntry();
        final services = FakeAppServices(
          installedPackages: <InstalledPackage>[
            InstalledPackage(
              packageName: entry.packageName,
              versionCode: 320,
              signingSha256: 'aabbccdd',
            ),
          ],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: services,
        );

        expect(find.text('Open'), findsOneWidget);
        expect(find.text('Uninstall'), findsOneWidget);
        final uninstallHint = tester.widget<TshopLegendHint>(
          find.ancestor(
            of: find.text('Uninstall'),
            matching: find.byType(TshopLegendHint),
          ),
        );
        expect(uninstallHint.item.button, PadButton.y);

        await tester.tap(find.text('Open'));
        await tester.pump();
        expect(services.openedPackages, <String>[entry.packageName]);

        await tester.sendKeyDownEvent(LogicalKeyboardKey.gameButtonY);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.gameButtonY);
        await tester.pump();
        expect(services.uninstalledPackages, <String>[entry.packageName]);

        // Android finishes uninstalling asynchronously and emits PackageChanged.
        services
          ..installedPackages = const <InstalledPackage>[]
          ..emitInstallEvent(PackageChanged(packageName: entry.packageName));
        await tester.pumpAndSettle();

        expect(find.text('Install'), findsOneWidget);
        expect(find.text('Open'), findsNothing);
        expect(find.text('Uninstall'), findsNothing);
      },
    );

    testWidgets(
      'shows Open Settings when needsInstallPermission is true',
      (tester) async {
        final entry = buildWayfinderEntry();
        final variant = entry.release!.variants.single;
        final services = FakeAppServices(canRequestInstalls: false);
        final queueState = InstallQueueState(
          tasks: <String, InstallTask>{
            entry.packageName: InstallTask(
              packageName: entry.packageName,
              appName: 'Wayfinder',
              variant: variant,
              intent: installIntentInstall,
              stage: InstallTaskStage.failed,
              errorMessage: 'Permission needed',
              needsInstallPermission: true,
            ),
          },
          order: <String>[entry.packageName],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: services,
          initialQueueState: queueState,
        );

        expect(find.text('Open Settings'), findsOneWidget);
        expect(
          find.text('Allow tShop to install unknown apps, then retry.'),
          findsOneWidget,
        );

        await tester.tap(find.text('Open Settings'));
        await tester.pump();

        expect(services.openInstallPermissionSettingsCount, 1);
        // Failed task is dismissed so Install is ready upon return.
        expect(find.text('Install'), findsOneWidget);
      },
    );

    testWidgets(
      'shows Retry on failure and re-enqueues download when activated',
      (tester) async {
        final downloadCompleter = Completer<String>();
        final downloader = FakeApkDownloader(
          onDownload: (request) => downloadCompleter.future,
        );
        final entry = buildWayfinderEntry();
        final variant = entry.release!.variants.single;
        final queueState = InstallQueueState(
          tasks: <String, InstallTask>{
            entry.packageName: InstallTask(
              packageName: entry.packageName,
              appName: 'Wayfinder',
              variant: variant,
              intent: installIntentInstall,
              stage: InstallTaskStage.failed,
              errorMessage: 'Publisher host unreachable.',
            ),
          },
          order: <String>[entry.packageName],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          downloader: downloader,
          initialQueueState: queueState,
        );

        expect(find.text('Retry'), findsOneWidget);
        expect(find.text('Publisher host unreachable.'), findsOneWidget);

        await tester.tap(find.text('Retry'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(downloader.requests, hasLength(1));
        downloadCompleter.complete('/tmp/wayfinder.apk');
        await tester.pump();
      },
    );

    testWidgets(
      'shows Uninstall existing app and Play Store explainer on otherSource failure',
      (tester) async {
        final entry = buildWayfinderEntry();
        final variant = entry.release!.variants.single;
        final services = FakeAppServices();
        final queueState = InstallQueueState(
          tasks: <String, InstallTask>{
            entry.packageName: InstallTask(
              packageName: entry.packageName,
              appName: 'Wayfinder',
              variant: variant,
              intent: installIntentInstall,
              stage: InstallTaskStage.failed,
              failureReason: InstallFailureReason.otherSource,
              errorMessage: otherSourceFailureMessage,
            ),
          },
          order: <String>[entry.packageName],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: services,
          initialQueueState: queueState,
        );

        expect(find.text('Uninstall existing app'), findsOneWidget);
        expect(find.text(otherSourceFailureMessage), findsOneWidget);

        await tester.tap(find.text('Uninstall existing app'));
        await tester.pump();

        expect(services.uninstalledPackages, <String>[entry.packageName]);
      },
    );

    testWidgets(
      'opens VariantChoiceDialog when variantsAreUserChoice is true and '
      'enqueues chosen variant',
      (tester) async {
        final downloadCompleter = Completer<String>();
        final downloader = FakeApkDownloader(
          onDownload: (request) => downloadCompleter.future,
        );
        final vulkanVariant = CatalogVariant(
          sha256: '1' * 64,
          sizeBytes: 16 * 1024 * 1024,
          abis: const <String>['arm64-v8a'],
          minSdk: 24,
          targetSdk: 35,
          label: LocalizedText(const <String, String>{'en': 'Vulkan renderer'}),
          note: LocalizedText(const <String, String>{
            'en': 'Faster on most current handhelds',
          }),
          upstreamUrl: 'https://wayfinder.example.com/vulkan.apk',
        );
        final glesVariant = CatalogVariant(
          sha256: '2' * 64,
          sizeBytes: 15 * 1024 * 1024,
          abis: const <String>['arm64-v8a'],
          minSdk: 24,
          targetSdk: 35,
          label: LocalizedText(const <String, String>{
            'en': 'OpenGL ES renderer',
          }),
          note: LocalizedText(const <String, String>{
            'en': 'For older or unusual GPU drivers',
          }),
          upstreamUrl: 'https://wayfinder.example.com/gles.apk',
        );
        final entry = buildWayfinderEntry(
          name: 'Flycast',
          variantsAreUserChoice: true,
          variants: <CatalogVariant>[vulkanVariant, glesVariant],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          downloader: downloader,
        );

        // Press [A] on Install -> opens VariantChoiceDialog without queueing.
        await tester.sendKeyDownEvent(LogicalKeyboardKey.enter);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.enter);
        await tester.pump();

        expect(find.byType(VariantChoiceDialog), findsOneWidget);
        expect(find.text('INSTALL FLYCAST'), findsOneWidget);
        expect(find.text('Which build?'), findsOneWidget);
        expect(find.text('Vulkan renderer'), findsOneWidget);
        expect(find.text('OpenGL ES renderer'), findsOneWidget);
        expect(downloader.requests, isEmpty);

        // Move Down to OpenGL ES renderer and press [A] to install it.
        await tester.sendKeyDownEvent(LogicalKeyboardKey.arrowDown);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.arrowDown);
        await tester.pump();
        await tester.sendKeyDownEvent(LogicalKeyboardKey.enter);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.enter);
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(find.byType(VariantChoiceDialog), findsNothing);
        expect(downloader.requests, hasLength(1));
        expect(downloader.requests.single.expectedSha256, glesVariant.sha256);

        downloadCompleter.complete('/tmp/flycast-gles.apk');
        await tester.pump();
      },
    );

    testWidgets(
      'Down focuses screenshot strip and [A] opens ScreenshotViewerPage',
      (tester) async {
        final entry = buildWayfinderEntry();
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
        );

        expect(find.text('Select'), findsOneWidget);

        // Down -> focuses screenshot 0, legend changes to View.
        await tester.sendKeyDownEvent(LogicalKeyboardKey.arrowDown);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.arrowDown);
        await tester.pump();
        expect(find.text('View'), findsOneWidget);

        // Right -> focuses screenshot 1.
        await tester.sendKeyDownEvent(LogicalKeyboardKey.arrowRight);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.arrowRight);
        await tester.pump();

        // [A] -> pushes ScreenshotViewerPage at index 1 (2 / 4).
        await tester.sendKeyDownEvent(LogicalKeyboardKey.enter);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.enter);
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 400));

        expect(find.byType(ScreenshotViewerPage), findsOneWidget);
        expect(find.text('2 / 4'), findsOneWidget);
      },
    );

    testWidgets(
      'shows unmet capability warning and [X] opens upstream URL',
      (tester) async {
        final entry = buildWayfinderEntry(
          capabilities: const <String>['vulkan-1.1'],
        );
        final harness = await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          capabilityTags: <CatalogCapabilityTag>[
            CatalogCapabilityTag(
              tag: 'vulkan-1.1',
              label: LocalizedText(const <String, String>{
                'en': 'Vulkan 1.1 GPU driver',
              }),
            ),
          ],
        );

        expect(
          find.text(
            "Needs Vulkan 1.1 GPU driver. This device doesn't report it.",
          ),
          findsOneWidget,
        );
        expect(find.text('✕ Vulkan 1.1 GPU driver'), findsOneWidget);
        expect(find.text('✓ Nothing special'), findsNothing);

        // Press [X] -> launches homepageUrl.
        await tester.sendKeyDownEvent(LogicalKeyboardKey.keyX);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.keyX);
        await tester.pump();

        expect(
          harness.launchedUrls,
          <Uri>[Uri.parse('https://wayfinder.example.com')],
        );
      },
    );

    testWidgets(
      'lists all capability tags with checkmarks even when device meets all requirements',
      (tester) async {
        final entry = buildWayfinderEntry(
          capabilities: const <String>['dual-screen', 'touchscreen'],
        );
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: FakeAppServices(
            capabilities: const <String>{'dual-screen', 'touchscreen'},
          ),
          capabilityTags: <CatalogCapabilityTag>[
            CatalogCapabilityTag(
              tag: 'dual-screen',
              label: LocalizedText(const <String, String>{'en': 'Dual screen'}),
            ),
            CatalogCapabilityTag(
              tag: 'touchscreen',
              label: LocalizedText(const <String, String>{'en': 'Touchscreen'}),
            ),
          ],
        );

        expect(find.text('✓ Nothing special'), findsNothing);
        expect(find.text('✓ Dual screen'), findsOneWidget);
        expect(find.text('✓ Touchscreen'), findsOneWidget);
        expect(
          find.textContaining("This device doesn't report it."),
          findsNothing,
        );

        final dualScreenText = tester.widget<Text>(find.text('✓ Dual screen'));
        expect(dualScreenText.style?.color, TshopTokens.day.goodInk);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'shows both met and unmet capability tags with distinct marks and colors',
      (tester) async {
        final entry = buildWayfinderEntry(
          capabilities: const <String>['dual-screen', 'camera', 'custom-cap'],
        );
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: FakeAppServices(
            capabilities: const <String>{'dual-screen', 'custom-cap'},
          ),
          capabilityTags: <CatalogCapabilityTag>[
            CatalogCapabilityTag(
              tag: 'dual-screen',
              label: LocalizedText(const <String, String>{'en': 'Dual screen'}),
            ),
            CatalogCapabilityTag(
              tag: 'camera',
              label: LocalizedText(const <String, String>{'en': 'Camera'}),
            ),
          ],
          brightness: Brightness.dark,
        );

        expect(find.text('✓ Nothing special'), findsNothing);
        expect(find.text('✓ Dual screen'), findsOneWidget);
        expect(find.text('✕ Camera'), findsOneWidget);
        expect(find.text('✓ custom-cap'), findsOneWidget);
        expect(
          find.text("Needs Camera. This device doesn't report it."),
          findsOneWidget,
        );

        final metText = tester.widget<Text>(find.text('✓ Dual screen'));
        final unmetText = tester.widget<Text>(find.text('✕ Camera'));
        expect(metText.style?.color, TshopTokens.night.goodInk);
        expect(unmetText.style?.color, TshopTokens.night.badInk);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'shows deprecated warning and Status fact while keeping Install enabled',
      (tester) async {
        final entry = buildWayfinderEntry(
          capabilities: const <String>[deprecatedCapabilityTag],
        );
        final harness = await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          capabilityTags: <CatalogCapabilityTag>[
            CatalogCapabilityTag(
              tag: deprecatedCapabilityTag,
              label: LocalizedText(const <String, String>{'en': 'Deprecated'}),
            ),
          ],
        );

        expect(find.text('Install'), findsOneWidget);
        expect(
          find.text('This app is deprecated. Check the description for a replacement.'),
          findsOneWidget,
        );
        expect(find.textContaining('Needs Deprecated'), findsNothing);
        expect(find.text('Status'), findsOneWidget);
        expect(find.text('✕ Deprecated'), findsOneWidget);
        expect(find.text('✓ Nothing special'), findsNothing);

        final statusText = tester.widget<Text>(find.text('✕ Deprecated'));
        expect(statusText.style?.color, TshopTokens.day.badInk);

        // Users can still install a deprecated app.
        await tester.tap(find.text('Install'));
        await tester.pump();
        expect(harness.downloader.requests, hasLength(1));
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'shows deprecated warning when installed alongside hardware requirements',
      (tester) async {
        final entry = buildWayfinderEntry(
          capabilities: const <String>[deprecatedCapabilityTag, 'dual-screen'],
        );
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: FakeAppServices(
            capabilities: const <String>{'dual-screen'},
            installedPackages: <InstalledPackage>[
              InstalledPackage(
                packageName: entry.packageName,
                versionCode: 320,
                signingSha256: 'aabbccdd',
              ),
            ],
          ),
          capabilityTags: <CatalogCapabilityTag>[
            CatalogCapabilityTag(
              tag: deprecatedCapabilityTag,
              label: LocalizedText(const <String, String>{'en': 'Deprecated'}),
            ),
            CatalogCapabilityTag(
              tag: 'dual-screen',
              label: LocalizedText(const <String, String>{'en': 'Dual screen'}),
            ),
          ],
        );

        expect(find.text('Open'), findsOneWidget);
        expect(
          find.text('This app is deprecated. Check the description for a replacement.'),
          findsOneWidget,
        );
        expect(find.text('Status'), findsOneWidget);
        expect(find.text('✕ Deprecated'), findsOneWidget);
        expect(find.text('Needs'), findsOneWidget);
        expect(find.text('✓ Dual screen'), findsOneWidget);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'shows offline state and landing publisher CTA cleanly',
      (tester) async {
        final entry = buildWayfinderEntry();
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          isOffline: true,
        );

        expect(find.text('Install when online'), findsOneWidget);
        expect(
          find.text(
            "You're offline. Browsing still works from the saved catalog.",
          ),
          findsOneWidget,
        );
      },
    );

    testWidgets(
      'landing entry hides version tag and opens publisher URL',
      (tester) async {
        final entry = buildWayfinderEntry(
          rehostMode: RehostMode.landing,
          landing: CatalogLanding(
            reason: LocalizedText(const <String, String>{
              'en': 'Distributed directly by the publisher.',
            }),
            url: 'https://publisher.example.com/download',
          ),
        );
        final harness = await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
        );

        expect(find.byType(DetailPage), findsOneWidget);
        expect(find.text('v3.2.0'), findsNothing);
        expect(find.text('Go to Publisher'), findsOneWidget);
        expect(
          find.text('Distributed directly by the publisher.'),
          findsOneWidget,
        );
        expect(find.text('From the publisher'), findsOneWidget);

        await tester.tap(find.text('Go to Publisher'));
        await tester.pump();

        expect(
          harness.launchedUrls,
          <Uri>[Uri.parse('https://publisher.example.com/download')],
        );
      },
    );

    testWidgets(
      'shows Update to <ver> with installed version and otherSource CTA',
      (tester) async {
        final entry = buildWayfinderEntry();
        final services = FakeAppServices(
          installedPackages: <InstalledPackage>[
            InstalledPackage(
              packageName: entry.packageName,
              versionCode: 310,
              signingSha256: 'aabbccdd',
            ),
          ],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: services,
        );

        expect(find.text('Update'), findsOneWidget);
        expect(find.text('to 3.2.0'), findsOneWidget);
        expect(find.text('Installed 3.1.0'), findsOneWidget);

        // Other-source signing cert shows uninstall guidance.
        final foreignServices = FakeAppServices(
          installedPackages: <InstalledPackage>[
            InstalledPackage(
              packageName: entry.packageName,
              versionCode: 320,
              signingSha256: 'deadbeef',
            ),
          ],
        );
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: foreignServices,
        );

        expect(find.text('Installed from another source'), findsOneWidget);
        await tester.tap(find.text('Installed from another source'));
        await tester.pump();
        expect(foreignServices.uninstalledPackages, <String>[
          entry.packageName,
        ]);
      },
    );

    testWidgets(
      'renders compact square viewport in Night mode without overflow',
      (tester) async {
        final entry = buildWayfinderEntry();
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          brightness: Brightness.dark,
          surfaceSize: const Size(640, 516),
        );

        expect(find.text('Wayfinder'), findsOneWidget);
        expect(find.text('ABOUT'), findsOneWidget);
        expect(find.text('DETAILS'), findsOneWidget);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'tapping actionable footer legend items launches upstream URL, triggers '
      'primary/view/uninstall actions, and pops back while Screenshots stays '
      'non-interactive',
      (tester) async {
        final entry = buildWayfinderEntry();
        final services = FakeAppServices(
          installedPackages: <InstalledPackage>[
            InstalledPackage(
              packageName: entry.packageName,
              versionCode: 320,
              signingSha256: 'aabbccdd',
            ),
          ],
        );
        final harness = await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/',
          services: services,
        );

        // Push DetailPage from Browse so [B] Back can pop cleanly.
        unawaited(harness.router.push('/app/${entry.packageName}'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 400));

        final legendFinder = find.byType(TshopLegend);
        final screenshotsHint = tester.widget<TshopLegendHint>(
          find.ancestor(
            of: find.text('Screenshots'),
            matching: find.byType(TshopLegendHint),
          ),
        );
        expect(screenshotsHint.item.onTap, isNull);

        // Tap [X] Upstream page -> launches homepageUrl.
        await tester.tap(
          find.descendant(
            of: legendFinder,
            matching: find.text('Upstream page'),
          ),
        );
        await tester.pump();
        expect(
          harness.launchedUrls,
          <Uri>[Uri.parse('https://wayfinder.example.com')],
        );

        // Tap [A] Select -> activates primary Open action.
        await tester.tap(
          find.descendant(of: legendFinder, matching: find.text('Select')),
        );
        await tester.pump();
        expect(services.openedPackages, <String>[entry.packageName]);

        // Tap [Y] Uninstall -> triggers uninstall.
        await tester.tap(
          find.descendant(of: legendFinder, matching: find.text('Uninstall')),
        );
        await tester.pump();
        expect(services.uninstalledPackages, <String>[entry.packageName]);

        // Focus first screenshot, then tap [A] View -> opens ScreenshotViewer.
        await tester.sendKeyDownEvent(LogicalKeyboardKey.arrowDown);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.arrowDown);
        await tester.pump();
        await tester.tap(
          find.descendant(of: legendFinder, matching: find.text('View')),
        );
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 400));
        expect(find.byType(ScreenshotViewerPage), findsOneWidget);

        // Pop back to DetailPage, then tap [B] Back -> pops back to Browse.
        harness.router.pop();
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 500));
        await tester.pump();
        await tester.tap(
          find.descendant(of: legendFinder, matching: find.text('Back')),
        );
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 500));
        await tester.pump();
        expect(find.text('Browse Route'), findsOneWidget);
      },
    );

    testWidgets(
      'VariantChoiceDialog footer legend [A] Install and [B] Cancel are '
      'tappable',
      (tester) async {
        final downloadCompleter = Completer<String>();
        final downloader = FakeApkDownloader(
          onDownload: (request) => downloadCompleter.future,
        );
        final vulkanVariant = CatalogVariant(
          sha256: '1' * 64,
          sizeBytes: 16 * 1024 * 1024,
          abis: const <String>['arm64-v8a'],
          minSdk: 24,
          targetSdk: 35,
          label: LocalizedText(const <String, String>{'en': 'Vulkan renderer'}),
          upstreamUrl: 'https://wayfinder.example.com/vulkan.apk',
        );
        final glesVariant = CatalogVariant(
          sha256: '2' * 64,
          sizeBytes: 15 * 1024 * 1024,
          abis: const <String>['arm64-v8a'],
          minSdk: 24,
          targetSdk: 35,
          label: LocalizedText(const <String, String>{
            'en': 'OpenGL ES renderer',
          }),
          upstreamUrl: 'https://wayfinder.example.com/gles.apk',
        );
        final entry = buildWayfinderEntry(
          name: 'Flycast',
          variantsAreUserChoice: true,
          variants: <CatalogVariant>[vulkanVariant, glesVariant],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          downloader: downloader,
        );

        // Open dialog, then tap [B] Cancel in its legend.
        await tester.tap(find.text('Install'));
        await tester.pump();
        expect(find.byType(VariantChoiceDialog), findsOneWidget);

        final dialogLegend = find.descendant(
          of: find.byType(VariantChoiceDialog),
          matching: find.byType(TshopLegend),
        );
        await tester.tap(
          find.descendant(of: dialogLegend, matching: find.text('Cancel')),
        );
        await tester.pump();
        expect(find.byType(VariantChoiceDialog), findsNothing);
        expect(downloader.requests, isEmpty);

        // Re-open dialog, move down to second variant, tap [A] Install legend.
        await tester.tap(find.text('Install'));
        await tester.pump();
        await tester.sendKeyDownEvent(LogicalKeyboardKey.arrowDown);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.arrowDown);
        await tester.pump();
        await tester.tap(
          find.descendant(of: dialogLegend, matching: find.text('Install')),
        );
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(find.byType(VariantChoiceDialog), findsNothing);
        expect(downloader.requests, hasLength(1));
        expect(downloader.requests.single.expectedSha256, glesVariant.sha256);

        downloadCompleter.complete('/tmp/flycast-gles.apk');
        await tester.pump();
      },
    );

    testWidgets(
      'scrolling on Thor collapses header to sticky bar and reveals full '
      'card text while keeping primary CTA interactive',
      (tester) async {
        final downloadCompleter = Completer<String>();
        final downloader = FakeApkDownloader(
          onDownload: (request) => downloadCompleter.future,
        );
        const modifiersParagraph =
            'Customize every expedition with modifiers, relics, and custom '
            'map templates built for quick handheld sessions.';
        const backupParagraph =
            'Supports instant sleep-resume and automatic cloud-free backup '
            'exports to your microSD card.';
        final entry = buildWayfinderEntry(
          descriptionParagraphs: const <String>[
            'Wayfinder is built from the ground up for dual-stick handhelds.',
            'Explore handcrafted biomes, unlock gear, and share seeds offline.',
            modifiersParagraph,
            backupParagraph,
            'Final depth 50 chronicle.',
          ],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          downloader: downloader,
        );

        final initialTileHeight = tester.getSize(find.byType(TshopTile)).height;
        final initialAboutTop = tester.getTopLeft(find.text('ABOUT')).dy;
        final legendTop = tester.getTopLeft(find.byType(TshopLegend)).dy;

        expect(initialTileHeight, 104);
        expect(initialAboutTop, greaterThan(300));

        // Scroll down through the unified CustomScrollView to the bottom.
        await tester.drag(
          find.byType(CustomScrollView),
          const Offset(0, -360),
        );
        await tester.pumpAndSettle();
        await tester.drag(
          find.byType(CustomScrollView),
          const Offset(0, -240),
        );
        await tester.pumpAndSettle();

        final collapsedTileHeight = tester.getSize(find.byType(TshopTile)).height;
        final scrolledAboutTop = tester.getTopLeft(find.text('ABOUT')).dy;
        final finalLineBottom = tester.getBottomLeft(find.text('Final depth 50 chronicle.')).dy;

        expect(collapsedTileHeight, 40);
        expect(scrolledAboutTop, lessThan(initialAboutTop - 150));
        expect(finalLineBottom, lessThanOrEqualTo(legendTop));

        // Primary Install button remains pinned and tappable in sticky bar.
        await tester.tap(find.text('Install'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));
        expect(downloader.requests, hasLength(1));

        downloadCompleter.complete('/tmp/wayfinder.apk');
        await tester.pump();
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'gamepad Down collapses header and returns focus to sticky primary '
      'action once screenshots scroll away, and Up re-expands header',
      (tester) async {
        final entry = buildWayfinderEntry(
          descriptionParagraphs: const <String>[
            'Paragraph one describing handheld controls and pacing.',
            'Paragraph two detailing offline dungeon generation.',
            'Paragraph three covering save states and controller profiles.',
            'Paragraph four covering shader presets and display scaling.',
            'Paragraph five at the bottom of the description.',
          ],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
        );

        expect(tester.getSize(find.byType(TshopTile)).height, 104);
        expect(find.text('Select'), findsOneWidget);

        // Down #1 focuses screenshot 0.
        await tester.sendKeyDownEvent(LogicalKeyboardKey.arrowDown);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.arrowDown);
        await tester.pump();
        expect(find.text('View'), findsOneWidget);

        // Subsequent Down presses collapse header and tuck screenshots away.
        for (var i = 0; i < 3; i++) {
          await tester.sendKeyDownEvent(LogicalKeyboardKey.arrowDown);
          await tester.sendKeyUpEvent(LogicalKeyboardKey.arrowDown);
          await tester.pump();
          await tester.pump(const Duration(milliseconds: 220));
        }

        expect(tester.getSize(find.byType(TshopTile)).height, 40);
        expect(find.text('Select'), findsOneWidget);

        // Pressing Up repeatedly scrolls back to top and re-expands header.
        for (var i = 0; i < 4; i++) {
          await tester.sendKeyDownEvent(LogicalKeyboardKey.arrowUp);
          await tester.sendKeyUpEvent(LogicalKeyboardKey.arrowUp);
          await tester.pump();
          await tester.pump(const Duration(milliseconds: 220));
        }

        expect(tester.getSize(find.byType(TshopTile)).height, 104);
        expect(find.text('Select'), findsOneWidget);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'compact square viewport collapses two-row header into single sticky '
      'bar mid-scroll and full-scroll without overflow',
      (tester) async {
        final entry = buildWayfinderEntry(
          capabilities: const <String>['vulkan-1.1'],
          descriptionParagraphs: const <String>[
            'Paragraph one for compact viewport testing.',
            'Paragraph two for compact viewport testing.',
            'Paragraph three for compact viewport testing.',
            'Paragraph four for compact viewport testing.',
            'Bottom compact line.',
          ],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          capabilityTags: <CatalogCapabilityTag>[
            CatalogCapabilityTag(
              tag: 'vulkan-1.1',
              label: LocalizedText(const <String, String>{
                'en': 'Vulkan 1.1 GPU driver',
              }),
            ),
          ],
          brightness: Brightness.dark,
          surfaceSize: const Size(640, 516),
        );

        expect(tester.getSize(find.byType(TshopTile)).height, 88);

        // Mid-transition check (partially collapsed).
        await tester.drag(
          find.byType(CustomScrollView),
          const Offset(0, -80),
        );
        await tester.pumpAndSettle();
        final midTileHeight = tester.getSize(find.byType(TshopTile)).height;
        expect(midTileHeight, greaterThan(38));
        expect(midTileHeight, lessThan(88));
        expect(tester.takeException(), isNull);

        // Full collapse check: tile and Install button share one sticky row.
        await tester.drag(
          find.byType(CustomScrollView),
          const Offset(0, -320),
        );
        await tester.pumpAndSettle();

        expect(tester.getSize(find.byType(TshopTile)).height, 38);
        final tileCenterY = tester.getCenter(find.byType(TshopTile)).dy;
        final buttonCenterY = tester.getCenter(find.text('Install')).dy;
        expect((tileCenterY - buttonCenterY).abs(), lessThan(6));
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'compact failed state keeps Retry button and error message below tile and metadata without shifting button',
      (tester) async {
        final entry = buildWayfinderEntry();
        const errorMessage = 'Installing apps is only supported on Android devices.';

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          brightness: Brightness.dark,
          surfaceSize: const Size(640, 516),
        );

        final baselineButtonRect = tester.getRect(find.byType(TshopButton));
        final baselineTileRect = tester.getRect(find.byType(TshopTile));
        expect(baselineButtonRect.top, greaterThanOrEqualTo(baselineTileRect.bottom + 8));

        final variant = entry.release!.variants.single;
        final queueState = InstallQueueState(
          tasks: <String, InstallTask>{
            entry.packageName: InstallTask(
              packageName: entry.packageName,
              appName: 'Wayfinder',
              variant: variant,
              intent: installIntentInstall,
              stage: InstallTaskStage.failed,
              errorMessage: errorMessage,
            ),
          },
          order: <String>[entry.packageName],
        );

        await tester.pumpWidget(const SizedBox.shrink());
        await tester.pump();

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          initialQueueState: queueState,
          brightness: Brightness.dark,
          surfaceSize: const Size(640, 516),
        );

        final tileRect = tester.getRect(find.byType(TshopTile));
        final publisherRect = tester.getRect(find.text('Northstar Labs'));
        final retryButtonRect = tester.getRect(find.byType(TshopButton));
        final errorRect = tester.getRect(find.text(errorMessage));

        // Retry button stays in the same vertical & left slot as Install.
        expect(retryButtonRect.left, closeTo(baselineButtonRect.left, 0.5));
        expect(retryButtonRect.top, closeTo(baselineButtonRect.top, 1.0));
        expect(retryButtonRect.bottom, closeTo(baselineButtonRect.bottom, 1.0));

        // Neither the Retry button nor the error text overlaps the tile or metadata.
        expect(retryButtonRect.top, greaterThanOrEqualTo(tileRect.bottom + 8));
        expect(errorRect.top, greaterThanOrEqualTo(tileRect.bottom));
        expect(errorRect.top, greaterThanOrEqualTo(publisherRect.bottom));
        expect(errorRect.left, greaterThanOrEqualTo(retryButtonRect.right));
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'respects safe area insets for top bar and footer while bleeding hero banner behind status bar',
      (tester) async {
        tester.view.padding = const FakeViewPadding(
          left: 24,
          top: 28,
          right: 16,
          bottom: 20,
        );
        addTearDown(tester.view.resetPadding);

        final entry = buildWayfinderEntry();
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
        );

        final bannerRect = tester.getRect(find.byType(DetailHeroBanner));
        expect(bannerRect.top, 0);
        expect(bannerRect.height, 250 + 28);

        final topBarRect = tester.getRect(find.byType(TshopTopBar));
        expect(topBarRect.top, 28 + 10);
        expect(topBarRect.left, 24 + 14);
        expect(topBarRect.right, 837 - 16 - 14);

        final legendRect = tester.getRect(find.byType(TshopLegend));
        expect(legendRect.bottom, 471 - 20 - 8);
        expect(legendRect.left, 24 + 14);
        expect(legendRect.right, 837 - 16 - 14);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'missing-entry status scaffold respects safe area insets',
      (tester) async {
        tester.view.padding = const FakeViewPadding(
          left: 20,
          top: 32,
          right: 12,
          bottom: 18,
        );
        addTearDown(tester.view.resetPadding);

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[buildWayfinderEntry()],
          initialLocation: '/app/com.example.missing',
        );

        expect(find.text('App not found in the catalog.'), findsOneWidget);
        final topBarRect = tester.getRect(find.byType(TshopTopBar));
        expect(topBarRect.top, 32 + 10);
        expect(topBarRect.left, 20 + 14);
        expect(topBarRect.right, 837 - 12 - 14);

        final legendRect = tester.getRect(find.byType(TshopLegend));
        expect(legendRect.bottom, 471 - 18 - 8);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'greys out Install button and explains non-APK upstream URL in Privacy Mode',
      (tester) async {
        final downloader = FakeApkDownloader();
        final entry = buildWayfinderEntry(
          variants: <CatalogVariant>[
            CatalogVariant(
              sha256: 'c' * 64,
              sizeBytes: 121 * 1024 * 1024,
              abis: const <String>['arm64-v8a'],
              minSdk: 26,
              targetSdk: 34,
              upstreamUrl: 'https://github.com/HighDrexler/RACiT/releases/download/v1.2/RACiT_Android_0.2.zip',
            ),
          ],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          downloader: downloader,
          privacyMode: true,
        );

        final button = tester.widget<TshopButton>(find.byType(TshopButton));
        expect(button.label, 'Install');
        expect(button.tone, TshopButtonTone.disabled);
        expect(button.onPressed, isNull);
        expect(
          find.text("Can't install in Privacy Mode: upstream download is not an APK."),
          findsOneWidget,
        );
        expect(
          find.descendant(of: find.byType(TshopLegend), matching: find.text('Select')),
          findsNothing,
        );

        // Neither tapping nor pressing [A] enqueues a download.
        await tester.tap(find.byType(TshopButton));
        await tester.sendKeyDownEvent(LogicalKeyboardKey.enter);
        await tester.sendKeyUpEvent(LogicalKeyboardKey.enter);
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(downloader.requests, isEmpty);
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets(
      'allows installing a non-APK upstream entry when Privacy Mode is off',
      (tester) async {
        final downloadCompleter = Completer<String>();
        final downloader = FakeApkDownloader(
          onDownload: (request) => downloadCompleter.future,
        );
        final entry = buildWayfinderEntry(
          variants: <CatalogVariant>[
            CatalogVariant(
              sha256: 'c' * 64,
              sizeBytes: 121 * 1024 * 1024,
              abis: const <String>['arm64-v8a'],
              minSdk: 26,
              targetSdk: 34,
              upstreamUrl: 'https://github.com/HighDrexler/RACiT/releases/download/v1.2/RACiT_Android_0.2.zip',
            ),
          ],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          downloader: downloader,
        );

        final button = tester.widget<TshopButton>(find.byType(TshopButton));
        expect(button.label, 'Install');
        expect(button.tone, TshopButtonTone.primary);
        expect(button.onPressed, isNotNull);

        await tester.tap(find.byType(TshopButton));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(downloader.requests, hasLength(1));
        expect(downloader.requests.single.uri.host, '127.0.0.1');

        downloadCompleter.complete('/tmp/app.apk');
        await tester.pump();
      },
    );

    testWidgets(
      'VariantChoiceDialog disables non-APK variants in Privacy Mode while keeping APK variants selectable',
      (tester) async {
        final downloadCompleter = Completer<String>();
        final downloader = FakeApkDownloader(
          onDownload: (request) => downloadCompleter.future,
        );
        final zipVariant = CatalogVariant(
          sha256: '1' * 64,
          sizeBytes: 12 * 1024 * 1024,
          abis: const <String>['arm64-v8a'],
          minSdk: 26,
          targetSdk: 34,
          label: LocalizedText(const <String, String>{'en': 'Zip Bundle'}),
          upstreamUrl: 'https://github.com/org/repo/releases/download/v1/bundle.zip',
        );
        final apkVariant = CatalogVariant(
          sha256: '2' * 64,
          sizeBytes: 10 * 1024 * 1024,
          abis: const <String>['arm64-v8a'],
          minSdk: 26,
          targetSdk: 34,
          label: LocalizedText(const <String, String>{'en': 'Direct APK'}),
          upstreamUrl: 'https://github.com/org/repo/releases/download/v1/direct.apk',
        );
        final entry = buildWayfinderEntry(
          variantsAreUserChoice: true,
          variants: <CatalogVariant>[zipVariant, apkVariant],
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          downloader: downloader,
          privacyMode: true,
        );

        // Button stays enabled because one compatible variant is a direct APK.
        await tester.tap(find.byType(TshopButton));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 250));

        expect(find.byType(VariantChoiceDialog), findsOneWidget);
        expect(
          find.text("Can't install in Privacy Mode: upstream download is not an APK."),
          findsOneWidget,
        );

        // Tapping the disabled .zip row does nothing.
        await tester.tap(find.text('Zip Bundle'));
        await tester.pump();
        expect(find.byType(VariantChoiceDialog), findsOneWidget);
        expect(downloader.requests, isEmpty);

        // Tapping the .apk row enqueues directly from upstream.
        await tester.tap(find.text('Direct APK'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(find.byType(VariantChoiceDialog), findsNothing);
        expect(downloader.requests, hasLength(1));
        expect(downloader.requests.single.uri.toString(), apkVariant.upstreamUrl);

        downloadCompleter.complete('/tmp/direct.apk');
        await tester.pump();
      },
    );

    testWidgets(
      'wide primary CTA reserves two explainer lines so Open aligns vertically with landing CTAs',
      (tester) async {
        final installedEntry = buildWayfinderEntry();
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[installedEntry],
          initialLocation: '/app/${installedEntry.packageName}',
          services: FakeAppServices(
            installedPackages: <InstalledPackage>[
              InstalledPackage(
                packageName: installedEntry.packageName,
                versionCode: 320,
                signingSha256: 'aabbccdd',
              ),
            ],
          ),
        );
        expect(find.text('Open'), findsOneWidget);
        final openRect = tester.getRect(find.byType(TshopButton));
        final tileRect = tester.getRect(find.byType(TshopTile));
        expect(tileRect.bottom - openRect.bottom, greaterThan(25));

        final landingEntry = buildWayfinderEntry(
          rehostMode: RehostMode.landing,
          landing: CatalogLanding(
            reason: LocalizedText(const <String, String>{
              'en': 'Distributed directly by the publisher on their own storefront.',
            }),
            url: 'https://publisher.example.com/download',
          ),
        );
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[landingEntry],
          initialLocation: '/app/${landingEntry.packageName}',
        );
        final landingRect = tester.getRect(find.byType(TshopButton));
        expect(openRect.top, closeTo(landingRect.top, 2));
      },
    );

    testWidgets(
      'shows FirstUseRomsPromptDialog on fresh install for auto-configurable app when ROMs folder is unset, '
      'and Skip for now proceeds with enqueueInstall',
      (tester) async {
        final downloadCompleter = Completer<String>();
        final downloader = FakeApkDownloader(
          onDownload: (request) => downloadCompleter.future,
        );
        final entry = buildWayfinderEntry(
          packageName: 'org.azahar_emu.azahar',
          name: 'Azahar',
        );
        final services = FakeAppServices(
          device: const DeviceInfo(
            supportedAbis: <String>['arm64-v8a'],
            sdkInt: 33,
            hasPServiceBridge: true,
            hasRootPowers: true,
            rootBackend: 'pservice',
          ),
          autoConfigurablePackages: const <String>{'org.azahar_emu.azahar'},
        );

        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: services,
          downloader: downloader,
        );

        await tester.tap(find.text('Install'));
        await tester.pumpAndSettle();

        expect(find.byType(FirstUseRomsPromptDialog), findsOneWidget);
        expect(
          find.text('Pick your ROMs folder so tShop can auto-configure Azahar after installing.'),
          findsOneWidget,
        );
        expect(downloader.requests, isEmpty);

        await tester.tap(find.text('Skip for now'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(find.byType(FirstUseRomsPromptDialog), findsNothing);
        expect(downloader.requests, hasLength(1));

        downloadCompleter.complete('/tmp/azahar.apk');
        await tester.pump();
        expect(tester.takeException(), isNull);
      },
    );

    for (final hasSavedFolder in [false, true]) {
      testWidgets('stock Android installs only the selected app without ROM prompts, saved folder=$hasSavedFolder', (tester) async {
        final entry = buildWayfinderEntry(packageName: 'org.azahar_emu.azahar', name: 'Azahar');
        final services = FakeAppServices(
          autoConfigurablePackages: {entry.packageName},
        );
        final download = Completer<String>();
        final downloader = FakeApkDownloader(onDownload: (_) => download.future);
        await pumpDetailApp(
          tester,
          entries: [entry],
          initialLocation: '/app/${entry.packageName}',
          services: services,
          downloader: downloader,
          initialSettings: hasSavedFolder
              ? const UserSettings(romsRootPath: '/storage/6664-3431/ROMs', romsVolumeId: '6664-3431')
              : const UserSettings(),
        );

        await tester.tap(find.text('Install'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));

        expect(find.byType(FirstUseRomsPromptDialog), findsNothing);
        expect(find.byType(RomsFolderPickerDialog), findsNothing);
        expect(find.text('Install recommended emulators?'), findsNothing);
        expect(services.scannedRomsRoots, isEmpty);
        expect(downloader.requests, hasLength(1));
        final container = ProviderScope.containerOf(tester.element(find.byType(DetailPage)));
        expect(container.read(installQueueProvider).order, [entry.packageName]);
        expect(container.read(recommendedEmulatorsProvider).value, isNull);

        download.complete('/tmp/azahar.apk');
        await tester.pump();
        expect(tester.takeException(), isNull);
      });
    }

    for (final consent in [false, true]) {
      testWidgets(
        'first-use folder ${consent ? 'consent queues original before recommendations without another edition' : 'Not now installs only the original app'} '
        'and preserves its chosen variant',
        (tester) async {
          const romsRoot = '/storage/6664-3431/ROMs';
          final defaultVariant = CatalogVariant(
            sha256: '1' * 64,
            sizeBytes: 16 * 1024 * 1024,
            abis: const ['arm64-v8a'],
            minSdk: 24,
            targetSdk: 35,
            label: LocalizedText(const {'en': 'Vulkan renderer'}),
            upstreamUrl: 'https://azahar.example/vulkan.apk',
          );
          final selectedVariant = CatalogVariant(
            sha256: '2' * 64,
            sizeBytes: 15 * 1024 * 1024,
            abis: const ['arm64-v8a'],
            minSdk: 24,
            targetSdk: 35,
            label: LocalizedText(const {'en': 'OpenGL ES renderer'}),
            upstreamUrl: 'https://azahar.example/gles.apk',
          );
          final entry = buildWayfinderEntry(
            packageName: 'io.github.rfandango.azahar',
            name: 'Azahar alternate',
            variantsAreUserChoice: true,
            variants: [defaultVariant, selectedVariant],
          );
          final preferredEdition = buildWayfinderEntry(packageName: 'org.azahar_emu.azahar', name: 'Azahar');
          final psp = buildWayfinderEntry(packageName: 'org.ppsspp.ppsspp', name: 'PPSSPP');
          final services = FakeAppServices(
            device: const DeviceInfo(
              supportedAbis: ['arm64-v8a'],
              sdkInt: 33,
              hasPServiceBridge: true,
              hasRootPowers: true,
              rootBackend: 'pservice',
            ),
            autoConfigurablePackages: {entry.packageName},
            storageVolumes: const [
              StorageVolumeInfo(
                volumeId: '6664-3431',
                label: 'SD card',
                rootPath: '/storage/6664-3431',
                isRemovable: true,
                suggestedRomPaths: [romsRoot],
              ),
            ],
            directories: const {
              romsRoot: [
                DirectoryEntry(name: 'n3ds', path: '$romsRoot/n3ds', hasRecognizedRomSubfolders: false),
                DirectoryEntry(name: 'psp', path: '$romsRoot/psp', hasRecognizedRomSubfolders: false),
              ],
            },
          );
          final downloadCompleter = Completer<String>();
          final downloader = FakeApkDownloader(onDownload: (_) => downloadCompleter.future);
          await pumpDetailApp(
            tester,
            entries: [preferredEdition, entry, psp],
            initialLocation: '/app/${entry.packageName}',
            services: services,
            downloader: downloader,
          );
          final container = ProviderScope.containerOf(tester.element(find.byType(DetailPage)));
          final store = container.read(settingsStoreProvider) as InMemorySettingsStore;
          final pendingScan = Completer<Set<String>>();
          InstallQueueState? queueAtScan;
          UserSettings? settingsAtScan;
          services.onScanRomSystems = (_) {
            queueAtScan = container.read(installQueueProvider);
            settingsAtScan = store.current;
            return pendingScan.future;
          };

          await tester.tap(find.text('Install'));
          await tester.pumpAndSettle();
          expect(find.byType(VariantChoiceDialog), findsOneWidget);
          await tester.tap(find.text('OpenGL ES renderer'));
          await tester.pumpAndSettle();
          expect(find.byType(FirstUseRomsPromptDialog), findsOneWidget);
          await tester.tap(find.text('Pick ROMs folder'));
          await tester.pumpAndSettle();
          expect(find.byType(RomsFolderPickerDialog), findsOneWidget);
          await tester.tap(find.text(romsRoot));
          await tester.pumpAndSettle();

          expect(find.text('Install recommended emulators?'), findsOneWidget);
          expect(downloader.requests, isEmpty);
          expect(services.scannedRomsRoots, isEmpty);
          expect(store.current.romsRootPath, isNull);

          await tester.tap(find.widgetWithText(TshopButton, consent ? 'Install emulators' : 'Not now'));
          await tester.pump();
          await tester.pump(const Duration(milliseconds: 50));

          expect(find.byType(RomsFolderPickerDialog), findsNothing);
          expect(find.byType(FirstUseRomsPromptDialog), findsNothing);
          expect(store.current.romsRootPath, romsRoot);
          expect(store.current.romsVolumeId, '6664-3431');
          final originalTask = container.read(installQueueProvider).taskFor(entry.packageName);
          expect(originalTask, isNotNull);
          expect(originalTask!.variant.sha256, selectedVariant.sha256);
          expect(originalTask.stage, InstallTaskStage.downloading);
          expect(downloader.requests.single.expectedSha256, selectedVariant.sha256);

          if (consent) {
            expect(services.scannedRomsRoots, [romsRoot]);
            expect(settingsAtScan?.romsRootPath, romsRoot);
            expect(settingsAtScan?.romsVolumeId, '6664-3431');
            expect(queueAtScan?.order, [entry.packageName], reason: 'Queue the requested app before scanning recommendations.');
            expect(queueAtScan?.taskFor(entry.packageName)?.variant.sha256, selectedVariant.sha256);
            expect(container.read(recommendedEmulatorsProvider).isLoading, isTrue);

            pendingScan.complete({'n3ds', 'psp'});
            await tester.pump();
            await tester.pump(const Duration(milliseconds: 50));

            final queue = container.read(installQueueProvider);
            expect(queue.order, [entry.packageName, psp.packageName]);
            expect(queue.tasks.keys, unorderedEquals([entry.packageName, psp.packageName]));
            expect(queue.taskFor(preferredEdition.packageName), isNull);
            expect(queue.taskFor(entry.packageName)!.variant.sha256, selectedVariant.sha256);
            expect(container.read(recommendedEmulatorsProvider).requireValue, contains('Sent 1 emulator to Library.'));
          } else {
            expect(services.scannedRomsRoots, isEmpty);
            expect(queueAtScan, isNull);
            expect(container.read(installQueueProvider).order, [entry.packageName]);
            expect(container.read(recommendedEmulatorsProvider).value, isNull);
            pendingScan.complete({});
          }

          downloadCompleter.complete('/tmp/emulator.apk');
          await tester.pump();
          expect(tester.takeException(), isNull);
        },
      );
    }

    testWidgets(
      'skips FirstUseRomsPromptDialog when romsRootPath is set, autoConfigEnabled is false, '
      'canAutoConfigure is false, or app is being updated',
      (tester) async {
        const rootedDevice = DeviceInfo(
          supportedAbis: <String>['arm64-v8a'],
          sdkInt: 33,
          hasPServiceBridge: true,
          hasRootPowers: true,
          rootBackend: 'pservice',
        );
        final entry = buildWayfinderEntry(
          packageName: 'org.azahar_emu.azahar',
          name: 'Azahar',
        );

        // Case 1: romsRootPath is already set.
        final d1 = Completer<String>();
        final dl1 = FakeApkDownloader(onDownload: (_) => d1.future);
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: FakeAppServices(
            device: rootedDevice,
            autoConfigurablePackages: const <String>{'org.azahar_emu.azahar'},
          ),
          downloader: dl1,
          initialSettings: const UserSettings(
            romsRootPath: '/storage/6664-3431/ROMs',
            romsVolumeId: '6664-3431',
          ),
        );
        await tester.tap(find.text('Install'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));
        expect(find.byType(FirstUseRomsPromptDialog), findsNothing);
        expect(dl1.requests, hasLength(1));
        d1.complete('/tmp/1.apk');
        await tester.pump();

        // Case 2: canAutoConfigure is false.
        final d2 = Completer<String>();
        final dl2 = FakeApkDownloader(onDownload: (_) => d2.future);
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: FakeAppServices(device: rootedDevice),
          downloader: dl2,
        );
        await tester.tap(find.text('Install'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));
        expect(find.byType(FirstUseRomsPromptDialog), findsNothing);
        expect(dl2.requests, hasLength(1));
        d2.complete('/tmp/2.apk');
        await tester.pump();

        // Case 3: autoConfigEnabled is false.
        final d3 = Completer<String>();
        final dl3 = FakeApkDownloader(onDownload: (_) => d3.future);
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: FakeAppServices(
            device: rootedDevice,
            autoConfigurablePackages: const <String>{'org.azahar_emu.azahar'},
          ),
          downloader: dl3,
          initialSettings: const UserSettings(autoConfigEnabled: false),
        );
        await tester.tap(find.text('Install'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));
        expect(find.byType(FirstUseRomsPromptDialog), findsNothing);
        expect(dl3.requests, hasLength(1));
        d3.complete('/tmp/3.apk');
        await tester.pump();

        // Case 4: Updating an already-installed app never shows the prompt.
        final d4 = Completer<String>();
        final dl4 = FakeApkDownloader(onDownload: (_) => d4.future);
        await pumpDetailApp(
          tester,
          entries: <CatalogEntry>[entry],
          initialLocation: '/app/${entry.packageName}',
          services: FakeAppServices(
            device: rootedDevice,
            autoConfigurablePackages: const <String>{'org.azahar_emu.azahar'},
            installedPackages: const <InstalledPackage>[
              InstalledPackage(
                packageName: 'org.azahar_emu.azahar',
                versionCode: 310,
                signingSha256: 'aabbccdd',
              ),
            ],
          ),
          downloader: dl4,
        );
        await tester.tap(find.text('Update'));
        await tester.pump();
        await tester.pump(const Duration(milliseconds: 50));
        expect(find.byType(FirstUseRomsPromptDialog), findsNothing);
        expect(dl4.requests, hasLength(1));
        d4.complete('/tmp/4.apk');
        await tester.pump();
        expect(tester.takeException(), isNull);
      },
    );
  });
}
