import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:talker/talker.dart';
import 'package:tshop/src/community/community_links.dart';
import 'package:tshop/src/community/community_startup_dialog.dart';
import 'package:tshop/src/community/community_widgets.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/platform/app_services.dart';
import 'package:tshop/src/theme/tshop_theme.dart';

const Size _testViewport = Size(837, 471);

void main() {
  testWidgets('renders support copy, Settings note, and both big icon buttons', (tester) async {
    var dismissCount = 0;

    await _pumpCommunityDialog(
      tester,
      onDismiss: () => dismissCount++,
    );

    expect(find.text(communityStartupTitle), findsOneWidget);
    expect(find.text('COMMUNITY & SUPPORT'), findsNothing);
    expect(find.text(communityStartupBody), findsOneWidget);
    expect(find.text(communityStartupSettingsNote), findsOneWidget);
    expect(find.text('Join the Discord'), findsOneWidget);
    expect(find.text('GitHub Issues'), findsOneWidget);
    expect(find.byType(DiscordIcon), findsOneWidget);
    expect(find.byType(GitHubIcon), findsOneWidget);
    expect(find.text(communityStartupDismissLabel), findsWidgets);

    // Default focus is on Got it -> pressing Enter dismisses without launching links.
    await _pressKey(tester, LogicalKeyboardKey.enter);
    expect(dismissCount, 1);
    expect(tester.takeException(), isNull);
  });

  testWidgets('tapping Join the Discord and GitHub Issues launches the expected URLs and dismisses', (tester) async {
    final launchedUris = <Uri>[];
    var dismissCount = 0;

    await _pumpCommunityDialog(
      tester,
      onDismiss: () => dismissCount++,
      urlLauncher: (uri) async {
        launchedUris.add(uri);
        return true;
      },
    );

    await tester.tap(find.text('Join the Discord'));
    await tester.pumpAndSettle();
    expect(launchedUris, <Uri>[Uri.parse('https://tshop.dev/discord')]);
    expect(dismissCount, 1);

    await tester.tap(find.text('GitHub Issues'));
    await tester.pumpAndSettle();
    expect(launchedUris.last, Uri.parse('https://github.com/tshop-app/tshop/issues'));
    expect(dismissCount, 2);
    expect(tester.takeException(), isNull);
  });

  testWidgets('supports gamepad navigation between Discord, GitHub Issues, and Got it, plus B cancel', (tester) async {
    final launchedUris = <Uri>[];
    var dismissCount = 0;

    await _pumpCommunityDialog(
      tester,
      onDismiss: () => dismissCount++,
      urlLauncher: (uri) async {
        launchedUris.add(uri);
        return true;
      },
    );

    // Default focus is Got it -> Up moves to Join the Discord -> Enter opens Discord.
    await _pressKey(tester, LogicalKeyboardKey.arrowUp);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    await tester.pumpAndSettle();
    expect(launchedUris, <Uri>[Uri.parse('https://tshop.dev/discord')]);
    expect(dismissCount, 1);

    // Right moves to GitHub Issues -> Enter opens GitHub Issues.
    await _pressKey(tester, LogicalKeyboardKey.arrowRight);
    await _pressKey(tester, LogicalKeyboardKey.enter);
    await tester.pumpAndSettle();
    expect(launchedUris.last, Uri.parse('https://github.com/tshop-app/tshop/issues'));
    expect(dismissCount, 2);

    // Down returns to Got it -> Escape (B) dismisses.
    await _pressKey(tester, LogicalKeyboardKey.arrowDown);
    await _pressKey(tester, LogicalKeyboardKey.escape);
    expect(dismissCount, 3);
    expect(tester.takeException(), isNull);
  });

  testWidgets('renders cleanly in dark theme and narrow viewports without overflow', (tester) async {
    await _pumpCommunityDialog(
      tester,
      onDismiss: () {},
      brightness: Brightness.dark,
      viewport: const Size(340, 600),
    );

    expect(find.text('Join the Discord'), findsOneWidget);
    expect(find.text('GitHub Issues'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}

Future<void> _pumpCommunityDialog(
  WidgetTester tester, {
  required VoidCallback onDismiss,
  ExternalUrlLauncher? urlLauncher,
  Brightness brightness = Brightness.light,
  Size viewport = _testViewport,
}) async {
  tester.view.physicalSize = viewport;
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);

  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        talkerProvider.overrideWithValue(Talker()),
        appServicesProvider.overrideWithValue(StubAppServices(talker: Talker())),
        if (urlLauncher != null) externalUrlLauncherProvider.overrideWithValue(urlLauncher),
      ],
      child: MaterialApp(
        theme: buildTshopTheme(brightness),
        home: Scaffold(
          body: CommunityStartupDialog(
            onDismiss: onDismiss,
          ),
        ),
      ),
    ),
  );
  await tester.pumpAndSettle();
}

Future<void> _pressKey(WidgetTester tester, LogicalKeyboardKey key) async {
  await tester.sendKeyDownEvent(key);
  await tester.sendKeyUpEvent(key);
  await tester.pump();
}
