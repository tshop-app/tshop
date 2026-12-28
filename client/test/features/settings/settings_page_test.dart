import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:talker/talker.dart';
import 'package:tshop/src/catalog/catalog_models.dart';
import 'package:tshop/src/catalog/catalog_provider.dart';
import 'package:tshop/src/community/community_widgets.dart';
import 'package:tshop/src/config/tshop_config.dart';
import 'package:tshop/src/features/settings/roms_folder_picker_dialog.dart';
import 'package:tshop/src/features/settings/settings_page.dart';
import 'package:tshop/src/install/install_queue_provider.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/platform/app_services.dart';
import 'package:tshop/src/settings/recommended_emulators_provider.dart';
import 'package:tshop/src/settings/settings_providers.dart';
import 'package:tshop/src/settings/settings_store.dart';
import 'package:tshop/src/theme/tshop_theme.dart';
import 'package:tshop/src/theme/widgets/tshop_button.dart';
import 'package:tshop/src/theme/widgets/tshop_chip.dart';
import 'package:tshop/src/theme/widgets/tshop_chrome.dart';
import 'package:tshop/src/theme/widgets/tshop_settings.dart';

const Size _testViewport = Size(837, 471);
const _recommendedEmulatorsLabel = 'Install recommended emulators for my ROMs';
const _romsRoot = '/storage/6664-3431/ROMs';
const _rootDevice = DeviceInfo(
  supportedAbis: ['arm64-v8a'],
  sdkInt: 33,
  hasPServiceBridge: true,
  hasRootPowers: true,
  rootBackend: 'pservice',
);
const _configuredRoms = UserSettings(romsRootPath: _romsRoot, romsVolumeId: '6664-3431');

void main() {
  testWidgets('renders Privacy Mode default off with slow/rate-limit note, policy card, and no Theme Gallery', (
    tester,
  ) async {
    final store = InMemorySettingsStore();
    await _pumpSettingsPage(tester, store: store);

    expect(find.text('Privacy Mode'), findsOneWidget);
    expect(
      find.textContaining(
        'Skip tShop download counters for newly queued installs and updates, and suppress install-failure reporting.',
      ),
      findsOneWidget,
    );
    expect(find.textContaining('slower'), findsOneWidget);
    expect(find.textContaining('rate limits'), findsOneWidget);
    expect(find.textContaining('never fall back to tShop'), findsWidgets);
    expect(find.text('Open Theme Gallery'), findsNothing);
    expect(find.text('Theme Gallery'), findsNothing);
    expect(find.text('Privacy, catalog updates, and about tShop.'), findsNothing);

    expect(find.text('Button labels'), findsOneWidget);
    expect(find.text('Auto'), findsOneWidget);
    expect(find.text('Check for updates now'), findsOneWidget);
    expect(find.text('Catalog'), findsOneWidget);
    expect(find.text('27 Nov 2026, 08:30 UTC'), findsOneWidget);
    expect(find.text('COMMUNITY'), findsOneWidget);
    expect(find.text('Join the Discord'), findsOneWidget);
    expect(find.text('GitHub Issues'), findsOneWidget);
    expect(find.byType(DiscordIcon), findsOneWidget);
    expect(find.byType(GitHubIcon), findsOneWidget);
    expect(find.text('Suggest a new app for tShop'), findsOneWidget);
    expect(find.text('Public stats'), findsOneWidget);
    expect(find.text('Full privacy policy'), findsOneWidget);
    expect(find.text('Source code'), findsOneWidget);
    expect(find.text('Open-source licenses'), findsOneWidget);

    expect(find.text('WHAT TSHOP KNOWS ABOUT YOU'), findsOneWidget);
    expect(find.textContaining('tShop counts completed APK downloads.'), findsOneWidget);
    expect(find.text('ABOUT TSHOP'), findsOneWidget);
    expect(find.text('https://tshop.dev'), findsOneWidget);
    expect(find.text('1.2.0 (12)'), findsOneWidget);

    // Verify section ordering top-to-bottom:
    // General settings -> Community -> What tShop knows about you -> Privacy Mode -> Explainer -> Public stats -> Full privacy policy -> About tShop.
    final yButtonLabels = tester.getTopLeft(find.text('Button labels')).dy;
    final yCatalog = tester.getTopLeft(find.text('Catalog')).dy;
    final yCommunityHeading = tester.getTopLeft(find.text('COMMUNITY')).dy;
    final yJoinDiscord = tester.getTopLeft(find.text('Join the Discord')).dy;
    final ySuggestApp = tester.getTopLeft(find.text('Suggest a new app for tShop')).dy;
    final yPrivacyHeading = tester.getTopLeft(find.text('WHAT TSHOP KNOWS ABOUT YOU')).dy;
    final yPrivacyMode = tester.getTopLeft(find.text('Privacy Mode')).dy;
    final yPrivacyExplainer = tester.getTopLeft(find.textContaining('tShop counts completed APK downloads.')).dy;
    final yPrivacyClosing = tester.getTopLeft(find.textContaining('Everyone sees the same public stats page.')).dy;
    final yPublicStats = tester.getTopLeft(find.text('Public stats')).dy;
    final yPrivacyPolicy = tester.getTopLeft(find.text('Full privacy policy')).dy;
    final yAboutHeading = tester.getTopLeft(find.text('ABOUT TSHOP')).dy;
    final ySourceCode = tester.getTopLeft(find.text('Source code')).dy;
    final yLicenses = tester.getTopLeft(find.text('Open-source licenses')).dy;
    expect(yButtonLabels, lessThan(yCatalog));
    expect(yCatalog, lessThan(yCommunityHeading));
    expect(yCommunityHeading, lessThan(yJoinDiscord));
    expect(yJoinDiscord, lessThan(ySuggestApp));
    expect(ySuggestApp, lessThan(yPrivacyHeading));
    expect(yPrivacyHeading, lessThan(yPrivacyMode));
    expect(yPrivacyMode, lessThan(yPrivacyExplainer));
    expect(yPrivacyExplainer, lessThan(yPrivacyClosing));
    expect(yPrivacyClosing, lessThan(yPublicStats));
    expect(yPublicStats, lessThan(yPrivacyPolicy));
    expect(yPrivacyPolicy, lessThan(yAboutHeading));
    expect(yAboutHeading, lessThan(ySourceCode));
    expect(ySourceCode, lessThan(yLicenses));

    final toggle = tester.widget<TshopSwitch>(find.byType(TshopSwitch));
    expect(toggle.value, isFalse);
    expect(tester.takeException(), isNull);
  });

  for (final viewport in <Size>[_testViewport, const Size(540, 844)]) {
    testWidgets('privacy summary separates aggregate analytics from logs and voluntary reports at $viewport', (tester) async {
      await _pumpSettingsPage(tester, store: InMemorySettingsStore(), viewport: viewport, embedded: true);

      expect(find.text('Never kept'), findsNothing);
      expect(find.text('Aggregate counters, per day'), findsOneWidget);
      expect(find.text('Not in app analytics'), findsOneWidget);
      expect(find.textContaining('These aggregate counters are separate from optional crash reports.'), findsOneWidget);
      expect(
        find.textContaining('tShop does not explicitly collect or store IP addresses or user-agent headers in its app analytics.'),
        findsOneWidget,
      );
      expect(
        find.textContaining(
          'Infrastructure logs and diagnostic logs you choose to submit can incidentally contain IP addresses or request headers.',
        ),
        findsOneWidget,
      );
      expect(find.textContaining('Crash reports are only sent when you choose Yes.'), findsOneWidget);
      expect(find.textContaining('may contain personal content such as file paths or URLs.'), findsOneWidget);
      expect(find.textContaining('Privacy Mode does not stop these requests or separately approved crash reports.'), findsOneWidget);
      expect(tester.takeException(), isNull);
    });
  }

  for (final catalogBaseUrl in <String>['https://tshop.dev', 'https://preview.example/catalog/']) {
    testWidgets('full privacy policy opens on tap using configured base $catalogBaseUrl', (tester) async {
      final launchedUris = <Uri>[];
      await _pumpSettingsPage(
        tester,
        store: InMemorySettingsStore(),
        catalogBaseUrl: catalogBaseUrl,
        urlLauncher: (uri) async {
          launchedUris.add(uri);
          return true;
        },
      );

      await tester.ensureVisible(find.text('Full privacy policy'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Full privacy policy'));
      await tester.pumpAndSettle();

      expect(launchedUris, <Uri>[Uri.parse(catalogBaseUrl).resolve('/privacy')]);
      expect(tester.widget<TshopSettingsRow>(find.widgetWithText(TshopSettingsRow, 'Full privacy policy')).focused, isTrue);
      expect(tester.takeException(), isNull);
    });
  }

  testWidgets('toggling Privacy Mode via tap updates provider and persists to SettingsStore', (tester) async {
    final store = InMemorySettingsStore();
    final container = await _pumpSettingsPage(tester, store: store);

    expect(container.read(privacyModeProvider), isFalse);

    await tester.ensureVisible(find.byType(TshopSwitch));
    await tester.pumpAndSettle();
    await tester.tap(find.byType(TshopSwitch));
    await tester.pumpAndSettle();
    await container.read(privacyModeProvider.notifier).flushPersistence();

    expect(container.read(privacyModeProvider), isTrue);
    expect(tester.widget<TshopSwitch>(find.byType(TshopSwitch)).value, isTrue);
    expect((await store.read()).privacyMode, isTrue);
    expect(find.text('Privacy Mode enabled · APKs download directly from upstream.'), findsOneWidget);

    // Tapping the row text toggles back off and persists false.
    await tester.ensureVisible(find.text('Privacy Mode').last);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Privacy Mode').last);
    await tester.pumpAndSettle();
    await container.read(privacyModeProvider.notifier).flushPersistence();

    expect(container.read(privacyModeProvider), isFalse);
    expect(tester.widget<TshopSwitch>(find.byType(TshopSwitch)).value, isFalse);
    expect((await store.read()).privacyMode, isFalse);
    expect(tester.takeException(), isNull);
  });

  testWidgets('honors preloaded persisted Privacy Mode setting on launch', (tester) async {
    final store = InMemorySettingsStore(initial: const UserSettings(privacyMode: true));
    final container = await _pumpSettingsPage(
      tester,
      store: store,
      initialSettings: const UserSettings(privacyMode: true),
    );

    expect(container.read(privacyModeProvider), isTrue);
    expect(tester.widget<TshopSwitch>(find.byType(TshopSwitch)).value, isTrue);
    expect(tester.takeException(), isNull);
  });

  testWidgets('supports gamepad navigation for toggling Privacy Mode, refreshing catalog, opening links, and switching tabs', (
    tester,
  ) async {
    final store = InMemorySettingsStore();
    final catalogNotifier = _RecordingCatalogNotifier(_buildCatalogState());
    final launchedUris = <Uri>[];
    final destinations = <TshopDestination>[];

    final container = await _pumpSettingsPage(
      tester,
      store: store,
      catalogNotifier: catalogNotifier,
      urlLauncher: (uri) async {
        launchedUris.add(uri);
        return true;
      },
      onDestination: destinations.add,
    );

    // Focus starts on Button labels -> Enter cycles Auto -> Default (Nintendo).
    await _pressKey(tester, LogicalKeyboardKey.enter);
    expect(find.text('Default (Nintendo)'), findsOneWidget);

    // Down -> Check for updates now -> Enter triggers forceRefresh.
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    expect(catalogNotifier.forceRefreshCalls, <bool>[true]);

    // Down -> Catalog timestamp -> Down -> Join the Discord -> Enter opens Discord.
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    expect(launchedUris, <Uri>[Uri.parse('https://tshop.dev/discord')]);

    // Right -> GitHub Issues -> Enter opens GitHub Issues.
    await _pressKey(tester, LogicalKeyboardKey.arrowRight);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    expect(launchedUris.last, Uri.parse('https://github.com/tshop-app/tshop/issues'));

    // Left returns to Join the Discord; Down moves to GitHub Issues; Down -> Suggest a new app -> Enter opens /suggest.
    await _pressKey(tester, LogicalKeyboardKey.arrowLeft);
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    expect(launchedUris.last, Uri.parse('https://tshop.dev/suggest'));

    // Down -> Privacy Mode -> Enter toggles it on.
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    await tester.pumpAndSettle();
    await container.read(privacyModeProvider.notifier).flushPersistence();
    expect(container.read(privacyModeProvider), isTrue);

    // Down -> Public stats -> Enter opens /stats.
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    expect(launchedUris.last, Uri.parse('https://tshop.dev/stats'));

    // Down -> Full privacy policy -> Enter opens /privacy even with Privacy Mode enabled.
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await tester.pumpAndSettle();
    expect(tester.widget<TshopSettingsRow>(find.widgetWithText(TshopSettingsRow, 'Full privacy policy')).focused, isTrue);
    expect(find.text('Full privacy policy').hitTestable(), findsOneWidget);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    expect(launchedUris.last, Uri.parse('https://tshop.dev/privacy'));

    // Down -> Source code -> Enter opens GitHub repo.
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    expect(launchedUris.last, Uri.parse('https://github.com/tshop-app/tshop'));

    // Shoulder keys switch tabs.
    await _pressKey(tester, LogicalKeyboardKey.bracketLeft);
    await _pressKey(tester, LogicalKeyboardKey.bracketRight);
    expect(destinations, <TshopDestination>[TshopDestination.library, TshopDestination.browse]);

    expect(tester.takeException(), isNull);
  });

  testWidgets('Community section buttons and Suggest a new app row open expected URLs on tap', (tester) async {
    final launchedUris = <Uri>[];
    await _pumpSettingsPage(
      tester,
      store: InMemorySettingsStore(),
      urlLauncher: (uri) async {
        launchedUris.add(uri);
        return true;
      },
    );

    await tester.ensureVisible(find.text('Join the Discord'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Join the Discord'));
    await tester.pumpAndSettle();

    await tester.ensureVisible(find.text('GitHub Issues'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('GitHub Issues'));
    await tester.pumpAndSettle();

    await tester.ensureVisible(find.text('Suggest a new app for tShop'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Suggest a new app for tShop'));
    await tester.pumpAndSettle();

    expect(launchedUris, <Uri>[
      Uri.parse('https://tshop.dev/discord'),
      Uri.parse('https://github.com/tshop-app/tshop/issues'),
      Uri.parse('https://tshop.dev/suggest'),
    ]);
    expect(tester.takeException(), isNull);
  });

  testWidgets('directional navigation scrolls both down and back up as focus moves through settings rows', (
    tester,
  ) async {
    await _pumpSettingsPage(tester, store: InMemorySettingsStore());

    final settingsScrollView = find.ancestor(
      of: find.text('Button labels'),
      matching: find.byType(SingleChildScrollView),
    );
    final scrollableState = tester.state<ScrollableState>(
      find.descendant(of: settingsScrollView, matching: find.byType(Scrollable)),
    );
    final scrollRect = tester.getRect(settingsScrollView);
    expect(scrollableState.position.pixels, 0);
    expect(scrollableState.position.maxScrollExtent, greaterThan(0));

    // Move down to the last row (Open-source licenses) — page should scroll down to the bottom.
    for (var i = 0; i < 10; i++) {
      await _pressKey(tester, LogicalKeyboardKey.arrowDown);
      await tester.pumpAndSettle();
    }
    final bottomOffset = scrollableState.position.pixels;
    expect(bottomOffset, closeTo(scrollableState.position.maxScrollExtent, 1));
    final licensesRect = tester.getRect(
      find.ancestor(of: find.text('Open-source licenses'), matching: find.byType(TshopSettingsRow)),
    );
    expect(licensesRect.top, greaterThanOrEqualTo(scrollRect.top));
    expect(licensesRect.bottom, lessThanOrEqualTo(scrollRect.bottom));

    // Move back up through the items — page should scroll back up as earlier items regain focus.
    const upwardItemLabels = <String>[
      'Source code',
      'Full privacy policy',
      'Public stats',
      'Privacy Mode',
      'Suggest a new app for tShop',
      'GitHub Issues',
      'Join the Discord',
      'Catalog',
      'Check for updates now',
      'Button labels',
    ];
    for (final label in upwardItemLabels) {
      await _pressKey(tester, LogicalKeyboardKey.arrowUp);
      await tester.pumpAndSettle();
      final itemRect = tester.getRect(find.text(label));
      expect(
        itemRect.top,
        greaterThanOrEqualTo(scrollRect.top),
        reason: 'Expected "$label" top to be scrolled into view when navigating up',
      );
      expect(
        itemRect.bottom,
        lessThanOrEqualTo(scrollRect.bottom),
        reason: 'Expected "$label" bottom to be scrolled into view when navigating up',
      );
    }

    expect(scrollableState.position.pixels, closeTo(0, 1));
    expect(tester.takeException(), isNull);
  });

  testWidgets('hides channel chip in release channel and shows it for non-release channels', (tester) async {
    await _pumpSettingsPage(
      tester,
      store: InMemorySettingsStore(),
      channel: TshopChannel.release,
    );
    expect(find.widgetWithText(TshopChip, 'Release'), findsNothing);

    await _pumpSettingsPage(
      tester,
      store: InMemorySettingsStore(),
      channel: TshopChannel.staging,
    );
    expect(find.widgetWithText(TshopChip, 'Staging'), findsOneWidget);
  });

  for (final hasSavedFolder in [false, true]) {
    testWidgets('hides ROM features without root, saved folder=$hasSavedFolder', (tester) async {
      final services = _RecommendedAppServices();
      final settings = hasSavedFolder ? _configuredRoms : const UserSettings();
      await _pumpSettingsPage(
        tester,
        store: InMemorySettingsStore(initial: settings),
        initialSettings: settings,
        deviceInfo: const DeviceInfo(
          supportedAbis: ['arm64-v8a'],
          sdkInt: 35,
          hasPServiceBridge: false,
        ),
        services: services,
      );

      expect(find.text('AUTO-CONFIGURATION'), findsNothing);
      expect(find.text('Configure apps after installing'), findsNothing);
      expect(find.text('ROMs folder'), findsNothing);
      expect(find.text(_recommendedEmulatorsLabel), findsNothing);
      expect(services.scannedRoots, isEmpty);
      expect(services.volumeReadCount, 0);
      expect(tester.takeException(), isNull);
    });
  }

  testWidgets('shows auto-configuration rows when hasRootPowers is true, persists toggle, and displays ROMs folder', (tester) async {
    final store = InMemorySettingsStore();
    final container = await _pumpSettingsPage(
      tester,
      store: store,
      deviceInfo: const DeviceInfo(
        supportedAbis: <String>['arm64-v8a'],
        sdkInt: 33,
        hasPServiceBridge: true,
        hasRootPowers: true,
        rootBackend: 'pservice',
      ),
    );

    expect(find.text('AUTO-CONFIGURATION'), findsOneWidget);
    expect(find.text('Configure apps after installing'), findsOneWidget);
    expect(
      find.textContaining('Automatically set up ROM folders, controllers, and BIOS paths'),
      findsOneWidget,
    );
    expect(find.text('ROMs folder'), findsOneWidget);
    expect(find.text('Not set'), findsOneWidget);
    expect(find.text(_recommendedEmulatorsLabel), findsOneWidget);
    expect(find.textContaining('Existing apps are left unchanged.'), findsOneWidget);

    final autoConfigRow = find.ancestor(
      of: find.text('Configure apps after installing'),
      matching: find.byType(TshopSettingsRow),
    );
    final autoConfigSwitch = find.descendant(
      of: autoConfigRow,
      matching: find.byType(TshopSwitch),
    );
    expect(tester.widget<TshopSwitch>(autoConfigSwitch).value, isTrue);

    await tester.ensureVisible(autoConfigSwitch);
    await tester.pumpAndSettle();
    await tester.tap(autoConfigSwitch);
    await tester.pumpAndSettle();
    await container.read(autoConfigSettingsProvider.notifier).flushPersistence();

    expect(container.read(autoConfigSettingsProvider).autoConfigEnabled, isFalse);
    expect(tester.widget<TshopSwitch>(autoConfigSwitch).value, isFalse);
    expect((await store.read()).autoConfigEnabled, isFalse);

    await container
        .read(autoConfigSettingsProvider.notifier)
        .setRomsFolder(
          rootPath: '/storage/6664-3431/ROMs',
          volumeId: '6664-3431',
        );
    await tester.pumpAndSettle();

    expect(find.text('/storage/6664-3431/ROMs'), findsOneWidget);
    expect(find.text('Not set'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  group('recommended emulators', () {
    for (final consent in [false, true]) {
      testWidgets('normal ROMs folder selection persists and ${consent ? 'scans after consent' : 'does not scan after Not now'}', (
        tester,
      ) async {
        final store = InMemorySettingsStore();
        final pendingScan = Completer<Set<String>>();
        UserSettings? settingsAtScan;
        final services = _RecommendedAppServices()
          ..pendingScan = pendingScan
          ..onScan = () => settingsAtScan = store.current;
        final container = await _pumpSettingsPage(
          tester,
          store: store,
          deviceInfo: _rootDevice,
          services: services,
        );

        await tester.ensureVisible(find.text('ROMs folder'));
        await tester.pumpAndSettle();
        await tester.tap(find.text('ROMs folder'));
        await tester.pumpAndSettle();

        expect(tester.widget<RomsFolderPickerDialog>(find.byType(RomsFolderPickerDialog)).offerRecommendedEmulators, isTrue);
        await tester.tap(find.text(_romsRoot));
        await tester.pumpAndSettle();

        expect(find.text('Install recommended emulators?'), findsOneWidget);
        expect(
          find.text('This folder is not empty. Should tShop scan your ROMs and install recommended emulators?'),
          findsOneWidget,
        );
        expect(services.scannedRoots, isEmpty);
        expect(store.current.romsRootPath, isNull);

        await tester.tap(find.widgetWithText(TshopButton, consent ? 'Install emulators' : 'Not now'));
        await tester.pumpAndSettle();

        expect(find.byType(RomsFolderPickerDialog), findsNothing);
        expect(store.current, _configuredRoms);
        expect(container.read(autoConfigSettingsProvider).romsRootPath, _romsRoot);
        expect(container.read(autoConfigSettingsProvider).romsVolumeId, '6664-3431');
        expect(find.text(_romsRoot), findsOneWidget);
        if (consent) {
          expect(services.scannedRoots, [_romsRoot]);
          expect(settingsAtScan, _configuredRoms, reason: 'Save the folder before starting recommendations.');
          expect(container.read(recommendedEmulatorsProvider).isLoading, isTrue);
          pendingScan.complete({});
          await tester.pumpAndSettle();
          expect(find.textContaining('No supported ROMs found.'), findsOneWidget);
        } else {
          expect(services.scannedRoots, isEmpty);
          expect(settingsAtScan, isNull);
          expect(container.read(recommendedEmulatorsProvider).value, isNull);
          pendingScan.complete({});
        }
        expect(tester.takeException(), isNull);
      });
    }

    testWidgets('tap scans the configured root, shows loading, and ignores reactivation until complete', (tester) async {
      final pendingScan = Completer<Set<String>>();
      final services = _RecommendedAppServices()..pendingScan = pendingScan;
      final container = await _pumpSettingsPage(
        tester,
        store: InMemorySettingsStore(initial: _configuredRoms),
        initialSettings: _configuredRoms,
        deviceInfo: _rootDevice,
        services: services,
      );

      await _tapRecommendedEmulators(tester);

      expect(services.scannedRoots, [_romsRoot]);
      expect(container.read(recommendedEmulatorsProvider).isLoading, isTrue);
      expect(find.text('Scanning ROMs and preparing installs…'), findsOneWidget);
      expect(find.text('Working…'), findsOneWidget);
      final row = find.widgetWithText(TshopSettingsRow, _recommendedEmulatorsLabel);
      expect(tester.widget<TshopSettingsRow>(row).onTap, isNull);

      await tester.tap(find.text(_recommendedEmulatorsLabel));
      await _pressKey(tester, LogicalKeyboardKey.enter);
      await _pressKey(tester, LogicalKeyboardKey.gameButtonA);
      expect(services.scannedRoots, [_romsRoot]);

      pendingScan.complete({});
      await tester.pumpAndSettle();

      expect(find.textContaining('No supported ROMs found.'), findsOneWidget);
      expect(find.text('Working…'), findsNothing);
      expect(tester.widget<TshopSettingsRow>(row).onTap, isNotNull);
      expect(services.volumeReadCount, 0);
      expect(tester.takeException(), isNull);
    });

    for (final gamepad in [false, true]) {
      testWidgets('${gamepad ? 'gamepad' : 'keyboard'} reaches and activates recommendations after five downs', (tester) async {
        final services = _RecommendedAppServices();
        await _pumpSettingsPage(
          tester,
          store: InMemorySettingsStore(initial: _configuredRoms),
          initialSettings: _configuredRoms,
          deviceInfo: _rootDevice,
          services: services,
        );

        expect(tester.widget<TshopSettingsRow>(find.widgetWithText(TshopSettingsRow, 'Button labels')).focused, isTrue);
        for (var i = 0; i < 5; i++) {
          if (gamepad) {
            services.hatEvents.add(const GamepadHatEvent(x: 0, y: 1));
            await tester.pump();
            services.hatEvents.add(const GamepadHatEvent(x: 0, y: 0));
            await tester.pump();
          } else {
            await _pressKey(tester, LogicalKeyboardKey.arrowDown);
          }
          await tester.pumpAndSettle();
        }

        expect(
          tester.widget<TshopSettingsRow>(find.widgetWithText(TshopSettingsRow, _recommendedEmulatorsLabel)).focused,
          isTrue,
        );
        expect(find.text(_recommendedEmulatorsLabel).hitTestable(), findsOneWidget);

        await _pressKey(tester, gamepad ? LogicalKeyboardKey.gameButtonA : LogicalKeyboardKey.enter);
        await tester.pumpAndSettle();

        expect(services.scannedRoots, [_romsRoot]);
        expect(find.textContaining('No supported ROMs found.'), findsOneWidget);
        expect(tester.takeException(), isNull);
      });
    }

    testWidgets('scan error shows retry guidance and a subsequent tap can succeed', (tester) async {
      final services = _RecommendedAppServices()..scanError = StateError('Storage unavailable');
      final container = await _pumpSettingsPage(
        tester,
        store: InMemorySettingsStore(initial: _configuredRoms),
        initialSettings: _configuredRoms,
        deviceInfo: _rootDevice,
        services: services,
      );

      await _tapRecommendedEmulators(tester);

      expect(container.read(recommendedEmulatorsProvider).hasError, isTrue);
      expect(find.textContaining('Could not scan ROMs or load recommendations.'), findsOneWidget);
      expect(find.text('Working…'), findsNothing);

      services.scanError = null;
      await _tapRecommendedEmulators(tester);

      expect(services.scannedRoots, [_romsRoot, _romsRoot]);
      expect(find.textContaining('Could not scan ROMs or load recommendations.'), findsNothing);
      expect(find.textContaining('No supported ROMs found.'), findsOneWidget);
      expect(tester.takeException(), isNull);
    });

    testWidgets('without a configured root opens the existing picker and cancel never scans', (tester) async {
      final services = _RecommendedAppServices();
      final store = InMemorySettingsStore();
      final container = await _pumpSettingsPage(
        tester,
        store: store,
        deviceInfo: _rootDevice,
        services: services,
      );

      await _tapRecommendedEmulators(tester);

      expect(find.byType(RomsFolderPickerDialog), findsOneWidget);
      expect(find.text('Choose your ROMs folder'), findsOneWidget);
      expect(services.volumeReadCount, 1);
      expect(services.scannedRoots, isEmpty);

      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();

      expect(find.byType(RomsFolderPickerDialog), findsNothing);
      expect(services.scannedRoots, isEmpty);
      expect(container.read(recommendedEmulatorsProvider).value, isNull);
      expect((await store.read()).romsRootPath, isNull);
      expect(find.text('Working…'), findsNothing);
      expect(tester.widget<TshopSettingsRow>(find.widgetWithText(TshopSettingsRow, _recommendedEmulatorsLabel)).onTap, isNotNull);
      expect(tester.takeException(), isNull);
    });

    testWidgets('dedicated recommendation action persists and scans a selected root without asking for consent again', (tester) async {
      final services = _RecommendedAppServices();
      final store = InMemorySettingsStore();
      await _pumpSettingsPage(tester, store: store, deviceInfo: _rootDevice, services: services);

      await _tapRecommendedEmulators(tester);
      expect(tester.widget<RomsFolderPickerDialog>(find.byType(RomsFolderPickerDialog)).offerRecommendedEmulators, isFalse);
      await tester.tap(find.text(_romsRoot));
      await tester.pumpAndSettle();

      expect(find.byType(RomsFolderPickerDialog), findsNothing);
      expect(find.text('Install recommended emulators?'), findsNothing);
      expect(services.scannedRoots, [_romsRoot]);
      final persisted = await store.read();
      expect(persisted.romsRootPath, _romsRoot);
      expect(persisted.romsVolumeId, '6664-3431');
      expect(find.textContaining('No supported ROMs found.'), findsOneWidget);
      expect(tester.takeException(), isNull);
    });

    testWidgets('a scan finishes after leaving Settings and its result survives returning', (tester) async {
      final pendingScan = Completer<Set<String>>();
      final services = _RecommendedAppServices()..pendingScan = pendingScan;
      final container = await _pumpSettingsPage(
        tester,
        store: InMemorySettingsStore(initial: _configuredRoms),
        initialSettings: _configuredRoms,
        deviceInfo: _rootDevice,
        services: services,
      );
      await _tapRecommendedEmulators(tester);
      final navigator = Navigator.of(tester.element(find.byType(SettingsPage)))
        ..pushReplacement<void, void>(MaterialPageRoute(builder: (_) => const Scaffold(body: Text('Library route'))));
      await tester.pumpAndSettle();
      expect(find.byType(SettingsPage), findsNothing);
      expect(container.read(recommendedEmulatorsProvider).isLoading, isTrue);

      pendingScan.complete({});
      await tester.pumpAndSettle();
      expect(container.read(recommendedEmulatorsProvider).requireValue, contains('No supported ROMs found.'));

      navigator.pushReplacement<void, void>(MaterialPageRoute(builder: (_) => const SettingsPage()));
      await tester.pumpAndSettle();

      expect(find.textContaining('No supported ROMs found.'), findsOneWidget);
      expect(find.text('Working…'), findsNothing);
      expect(services.scannedRoots, [_romsRoot]);
      expect(tester.takeException(), isNull);
    });
  });
}

final class _RecommendedAppServices implements AppServices {
  final scannedRoots = <String>[];
  final hatEvents = StreamController<GamepadHatEvent>.broadcast();
  Completer<Set<String>>? pendingScan;
  VoidCallback? onScan;
  StateError? scanError;
  int volumeReadCount = 0;

  @override
  Future<Set<String>> scanRomSystems({required String romsRootPath}) async {
    scannedRoots.add(romsRootPath);
    onScan?.call();
    if (scanError case final error?) throw error;
    return pendingScan?.future ?? <String>{};
  }

  @override
  Future<List<StorageVolumeInfo>> detectStorageVolumes() async {
    volumeReadCount++;
    return const [
      StorageVolumeInfo(
        volumeId: '6664-3431',
        label: 'SD card',
        rootPath: '/storage/6664-3431',
        isRemovable: true,
        suggestedRomPaths: [_romsRoot],
      ),
    ];
  }

  @override
  Future<List<DirectoryEntry>> listDirectory({required String path}) async => const [
    DirectoryEntry(name: 'n3ds', path: '$_romsRoot/n3ds', hasRecognizedRomSubfolders: false),
  ];

  @override
  Future<bool> isDirectoryEmpty({required String path}) async => false;

  @override
  Future<ControllerLayoutInfo> controllerLayout() async => ControllerLayoutInfo.defaultDirect;

  @override
  Stream<ControllerLayoutInfo> get controllerLayoutEvents => const Stream.empty();

  @override
  Stream<InstallEvent> get installEvents => const Stream.empty();

  @override
  Stream<GamepadHatEvent> get gamepadHatEvents => hatEvents.stream;

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

final class _RecordingCatalogNotifier extends CatalogNotifier {
  _RecordingCatalogNotifier(this._state);

  final CatalogState _state;
  final List<bool> forceRefreshCalls = <bool>[];

  @override
  Future<CatalogState> build() async => _state;

  @override
  Future<void> refresh({bool forceRefresh = false, bool silent = false}) async {
    forceRefreshCalls.add(forceRefresh);
  }
}

final class _FixedInstalledPackagesNotifier extends InstalledPackagesNotifier {
  @override
  Future<Map<String, InstalledPackage>> build() async => const <String, InstalledPackage>{};
}

Future<ProviderContainer> _pumpSettingsPage(
  WidgetTester tester, {
  required InMemorySettingsStore store,
  UserSettings initialSettings = const UserSettings(),
  TshopChannel channel = TshopChannel.dev,
  String catalogBaseUrl = 'https://tshop.dev',
  Size viewport = _testViewport,
  bool embedded = false,
  DeviceInfo deviceInfo = const DeviceInfo(
    supportedAbis: <String>['arm64-v8a'],
    sdkInt: 34,
    hasPServiceBridge: false,
    appPackageName: 'dev.tshop.app',
    appVersionName: '1.2.0',
    appVersionCode: 12,
  ),
  _RecordingCatalogNotifier? catalogNotifier,
  SettingsUrlLauncher? urlLauncher,
  ValueChanged<TshopDestination>? onDestination,
  _RecommendedAppServices? services,
}) async {
  tester.view.physicalSize = viewport;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  if (services != null) addTearDown(services.hatEvents.close);

  final notifier = catalogNotifier ?? _RecordingCatalogNotifier(_buildCatalogState());
  final page = SettingsPage(embedded: embedded, urlLauncher: urlLauncher, onDestination: onDestination);
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        tshopConfigProvider.overrideWithValue(
          TshopConfig(
            catalogBaseUrl: Uri.parse(catalogBaseUrl),
            channel: channel,
          ),
        ),
        settingsStoreProvider.overrideWithValue(store),
        initialUserSettingsProvider.overrideWithValue(initialSettings),
        catalogProvider.overrideWith(() => notifier),
        installedPackagesProvider.overrideWith(_FixedInstalledPackagesNotifier.new),
        deviceInfoProvider.overrideWith((ref) async => deviceInfo),
        if (services != null) appServicesProvider.overrideWithValue(services),
        talkerProvider.overrideWithValue(Talker(settings: TalkerSettings(useConsoleLogs: false))),
      ],
      child: MaterialApp(
        theme: buildTshopTheme(Brightness.light),
        home: embedded ? Scaffold(body: page) : page,
      ),
    ),
  );
  await tester.pumpAndSettle();
  return ProviderScope.containerOf(tester.element(find.byType(SettingsPage)));
}

Future<void> _tapRecommendedEmulators(WidgetTester tester) async {
  await tester.ensureVisible(find.text(_recommendedEmulatorsLabel));
  await tester.pumpAndSettle();
  await tester.tap(find.text(_recommendedEmulatorsLabel));
  await tester.pumpAndSettle();
}

Future<void> _pressKey(WidgetTester tester, LogicalKeyboardKey key) async {
  await tester.sendKeyDownEvent(key);
  await tester.sendKeyUpEvent(key);
  await tester.pump();
}

CatalogState _buildCatalogState() {
  final publishedAt = DateTime.utc(2026, 11, 27, 8, 30);
  return CatalogState(
    catalog: CatalogDocument(
      schemaVersion: 1,
      generatedAt: publishedAt,
      apkBaseUrl: '/apk',
      capabilityTags: const <CatalogCapabilityTag>[],
      categories: const <CatalogCategoryFrame>[],
      entries: const <CatalogEntry>[],
    ),
    pointer: CatalogPointer(
      schemaVersion: 1,
      minClientVersionCode: 1,
      generatedAt: publishedAt,
      generatedAtRaw: '2026-11-27T08:30:00Z',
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
