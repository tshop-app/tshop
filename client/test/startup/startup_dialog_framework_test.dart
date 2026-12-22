import 'dart:async';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:talker/talker.dart';
import 'package:tshop/src/crash/crash_report.dart';
import 'package:tshop/src/crash/crash_reporter.dart';
import 'package:tshop/src/input/gamepad_action.dart';
import 'package:tshop/src/input/gamepad_scope.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/platform/app_services.dart';
import 'package:tshop/src/settings/settings_providers.dart';
import 'package:tshop/src/settings/settings_store.dart';
import 'package:tshop/src/settings/settings_store_io.dart';
import 'package:tshop/src/startup/startup_dialog.dart';
import 'package:tshop/src/theme/tshop_theme.dart';

const Size _testViewport = Size(837, 471);

void main() {
  group('StartupDialogsNotifier', () {
    test('persists dismissed dialog IDs across container restarts without clobbering privacyMode', () async {
      final tempDir = await Directory.systemTemp.createTemp('tshop_startup_dialogs_');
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

      expect(await firstContainer.read(startupDialogsProvider.notifier).readEffective(), const StartupDialogsState(isHydrated: true));

      // Toggle Privacy Mode and dismiss a startup dialog; both must be preserved.
      firstContainer.read(privacyModeProvider.notifier).setEnabled(enabled: true);
      await firstContainer.read(privacyModeProvider.notifier).flushPersistence();
      await firstContainer.read(startupDialogsProvider.notifier).dismiss('welcome_v1');

      expect(firstContainer.read(startupDialogsProvider).hasSeen('welcome_v1'), isTrue);

      // Simulate restart with a brand new container.
      final secondContainer = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(
            FileSettingsStore(directoryProvider: () async => tempDir),
          ),
        ],
      );
      addTearDown(secondContainer.dispose);

      final hydrated = await secondContainer.read(startupDialogsProvider.notifier).readEffective();
      expect(hydrated.isHydrated, isTrue);
      expect(hydrated.seenIds, const <String>{'welcome_v1'});
      expect(await secondContainer.read(privacyModeProvider.notifier).readEffective(), isTrue);
    });

    test('uses preloaded initialUserSettingsProvider synchronously on first read', () {
      final container = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(InMemorySettingsStore()),
          initialUserSettingsProvider.overrideWithValue(
            const UserSettings(seenStartupDialogs: <String>{'promo_v1'}),
          ),
        ],
      );
      addTearDown(container.dispose);

      final state = container.read(startupDialogsProvider);
      expect(state.isHydrated, isTrue);
      expect(state.hasSeen('promo_v1'), isTrue);
      expect(state.hasSeen('promo_v2'), isFalse);
    });

    test('merges early dismissals with slow startup hydration', () async {
      final readCompleter = Completer<UserSettings>();
      final store = _DelayedSettingsStore(initialRead: readCompleter.future);

      final container = ProviderContainer(
        overrides: [
          talkerProvider.overrideWithValue(Talker()),
          settingsStoreProvider.overrideWithValue(store),
        ],
      );
      addTearDown(container.dispose);

      expect(container.read(startupDialogsProvider).isHydrated, isFalse);

      final dismissFuture = container.read(startupDialogsProvider.notifier).dismiss('dialog_b');
      readCompleter.complete(const UserSettings(seenStartupDialogs: <String>{'dialog_a'}));

      final effective = await container.read(startupDialogsProvider.notifier).readEffective();
      await dismissFuture;
      await container.read(startupDialogsProvider.notifier).flushPersistence();

      expect(effective.isHydrated, isTrue);
      expect(effective.seenIds, const <String>{'dialog_a', 'dialog_b'});
      expect(store.lastWritten.seenStartupDialogs, const <String>{'dialog_a', 'dialog_b'});
    });
  });

  group('StartupDialogOverlay', () {
    testWidgets('shows queued unseen dialogs in order, skips ineligible ones, and remembers dismissals', (tester) async {
      final store = InMemorySettingsStore();
      var conditionalAllowed = false;
      final entries = <StartupDialogEntry>[
        StartupDialogEntry(
          id: 'first_v1',
          builder: (context, dismiss) => _TestDialog(label: 'First Dialog', onDismiss: dismiss),
        ),
        StartupDialogEntry(
          id: 'conditional_v1',
          shouldShow: (_) => conditionalAllowed,
          builder: (context, dismiss) => _TestDialog(label: 'Conditional Dialog', onDismiss: dismiss),
        ),
        StartupDialogEntry(
          id: 'second_v1',
          builder: (context, dismiss) => _TestDialog(label: 'Second Dialog', onDismiss: dismiss),
        ),
      ];

      await _pumpOverlay(tester, store: store, entries: entries);

      expect(find.text('First Dialog'), findsOneWidget);
      expect(find.text('Second Dialog'), findsNothing);

      // Dismiss first -> skips conditional (ineligible) and advances to second.
      await tester.tap(find.text('Dismiss First Dialog'));
      await tester.pumpAndSettle();

      expect(find.text('First Dialog'), findsNothing);
      expect(find.text('Conditional Dialog'), findsNothing);
      expect(find.text('Second Dialog'), findsOneWidget);

      // Dismiss second -> no dialog remains.
      await tester.tap(find.text('Dismiss Second Dialog'));
      await tester.pumpAndSettle();

      expect(find.text('Second Dialog'), findsNothing);
      expect(find.text('Background Home'), findsOneWidget);

      final persisted = await store.read();
      expect(persisted.seenStartupDialogs, const <String>{'first_v1', 'second_v1'});
      // Ineligible dialog was NOT marked seen.
      expect(persisted.seenStartupDialogs.contains('conditional_v1'), isFalse);

      // Relaunch with the same persisted store and conditionalAllowed = true:
      // only conditional_v1 appears.
      conditionalAllowed = true;
      await _pumpOverlay(
        tester,
        store: store,
        initialSettings: persisted,
        entries: entries,
      );
      expect(find.text('First Dialog'), findsNothing);
      expect(find.text('Second Dialog'), findsNothing);
      expect(find.text('Conditional Dialog'), findsOneWidget);
      expect(tester.takeException(), isNull);
    });

    testWidgets('waits for async hydration before showing dialogs so already-seen dialogs never flash', (tester) async {
      final readCompleter = Completer<UserSettings>();
      final store = _DelayedSettingsStore(initialRead: readCompleter.future);

      await _pumpOverlay(
        tester,
        store: store,
        preloadInitialSettings: false,
        entries: <StartupDialogEntry>[
          StartupDialogEntry(
            id: 'seen_before',
            builder: (context, dismiss) => _TestDialog(label: 'Already Seen', onDismiss: dismiss),
          ),
        ],
      );

      // While hydration is pending, nothing flashes.
      expect(find.text('Already Seen'), findsNothing);

      readCompleter.complete(const UserSettings(seenStartupDialogs: <String>{'seen_before'}));
      await tester.pumpAndSettle();

      // Still hidden once hydration confirms it was already seen.
      expect(find.text('Already Seen'), findsNothing);
      expect(tester.takeException(), isNull);
    });

    testWidgets('suppresses background TshopGamepadScope while active and restores it after dismissal', (tester) async {
      final backgroundActions = <GamepadAction>[];
      final dialogActions = <GamepadAction>[];

      await _pumpOverlay(
        tester,
        store: InMemorySettingsStore(),
        onBackgroundAction: backgroundActions.add,
        entries: <StartupDialogEntry>[
          StartupDialogEntry(
            id: 'gamepad_modal',
            builder: (context, dismiss) => TshopGamepadScope(
              onAction: (action) {
                dialogActions.add(action);
                if (action == GamepadAction.back) {
                  dismiss();
                }
              },
              child: _TestDialog(label: 'Gamepad Modal', onDismiss: dismiss),
            ),
          ),
        ],
      );

      expect(find.text('Gamepad Modal'), findsOneWidget);

      // D-pad Right goes ONLY to the modal, not the background screen.
      await _pressKey(tester, LogicalKeyboardKey.arrowRight);
      expect(dialogActions, <GamepadAction>[GamepadAction.right]);
      expect(backgroundActions, isEmpty);

      // Escape/B dismisses the modal.
      await _pressKey(tester, LogicalKeyboardKey.escape);
      await tester.pumpAndSettle();
      expect(find.text('Gamepad Modal'), findsNothing);

      // Now D-pad Right reaches the background screen again.
      await _pressKey(tester, LogicalKeyboardKey.arrowRight);
      expect(backgroundActions, <GamepadAction>[GamepadAction.right]);
      expect(tester.takeException(), isNull);
    });

    testWidgets('yields while a crash report dialog is visible', (tester) async {
      final store = InMemorySettingsStore();
      await _pumpOverlay(
        tester,
        store: store,
        entries: <StartupDialogEntry>[
          StartupDialogEntry(
            id: 'welcome_v1',
            builder: (context, dismiss) => _TestDialog(label: 'Welcome Dialog', onDismiss: dismiss),
          ),
        ],
      );

      final container = ProviderScope.containerOf(tester.element(find.byType(StartupDialogOverlay)));
      expect(find.text('Welcome Dialog'), findsOneWidget);

      // Trigger a pending crash report -> startup dialog hides while crash prompt is active.
      container
          .read(crashReportControllerProvider.notifier)
          .reportError(
            StateError('boom'),
            StackTrace.current,
            kind: CrashKind.flutter,
          );
      await tester.pumpAndSettle();

      expect(find.text('Welcome Dialog'), findsNothing);

      // Dismiss crash report -> startup dialog reappears.
      await container.read(crashReportControllerProvider.notifier).dismissPendingCrash();
      await tester.pumpAndSettle();

      expect(find.text('Welcome Dialog'), findsOneWidget);
      expect(tester.takeException(), isNull);
    });
  });
}

class _TestDialog extends StatelessWidget {
  const _TestDialog({
    required this.label,
    required this.onDismiss,
  });

  final String label;
  final VoidCallback onDismiss;

  @override
  Widget build(BuildContext context) {
    return ColoredBox(
      color: const Color(0x88000000),
      child: Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(label),
            ElevatedButton(
              onPressed: onDismiss,
              child: Text('Dismiss $label'),
            ),
          ],
        ),
      ),
    );
  }
}

Future<void> _pumpOverlay(
  WidgetTester tester, {
  required SettingsStore store,
  required List<StartupDialogEntry> entries,
  UserSettings initialSettings = const UserSettings(),
  bool preloadInitialSettings = true,
  ValueChanged<GamepadAction>? onBackgroundAction,
}) async {
  tester.view.physicalSize = _testViewport;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);

  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        talkerProvider.overrideWithValue(Talker()),
        appServicesProvider.overrideWithValue(StubAppServices(talker: Talker())),
        settingsStoreProvider.overrideWithValue(store),
        if (preloadInitialSettings) initialUserSettingsProvider.overrideWithValue(initialSettings),
      ],
      child: MaterialApp(
        theme: buildTshopTheme(Brightness.light),
        home: StartupDialogOverlay(
          entries: entries,
          child: TshopGamepadScope(
            onAction: onBackgroundAction ?? (_) {},
            child: const Scaffold(
              body: Center(child: Text('Background Home')),
            ),
          ),
        ),
      ),
    ),
  );
  await tester.pump();
}

Future<void> _pressKey(WidgetTester tester, LogicalKeyboardKey key) async {
  await tester.sendKeyDownEvent(key);
  await tester.sendKeyUpEvent(key);
  await tester.pump();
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
