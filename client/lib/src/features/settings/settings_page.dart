import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_hooks/flutter_hooks.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/catalog/catalog_presentation.dart';
import 'package:tshop/src/catalog/catalog_provider.dart';
import 'package:tshop/src/community/community_links.dart';
import 'package:tshop/src/community/community_widgets.dart';
import 'package:tshop/src/config/tshop_config.dart';
import 'package:tshop/src/features/settings/roms_folder_picker_dialog.dart';
import 'package:tshop/src/input/gamepad_action.dart';
import 'package:tshop/src/input/gamepad_scope.dart';
import 'package:tshop/src/input/input_providers.dart';
import 'package:tshop/src/install/install_queue_provider.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/routing/app_routes.dart';
import 'package:tshop/src/settings/recommended_emulators_provider.dart';
import 'package:tshop/src/settings/settings_providers.dart';
import 'package:tshop/src/theme/tshop_tokens.dart';
import 'package:tshop/src/theme/widgets/pad_glyph.dart';
import 'package:tshop/src/theme/widgets/tshop_chip.dart';
import 'package:tshop/src/theme/widgets/tshop_chrome.dart';
import 'package:tshop/src/theme/widgets/tshop_settings.dart';
import 'package:tshop/src/theme/widgets/tshop_surfaces.dart';
import 'package:tshop/src/theme/widgets/tshop_wallpaper.dart';

const double _settingsMaxWidth = 760;
const double _policyColumnsBreakpoint = 520;
const double _focusScrollRevealPadding = 16;

/// Callback invoked when [SettingsPage] opens an external URL.
typedef SettingsUrlLauncher = ExternalUrlLauncher;

enum _SettingsRowId {
  buttonLabels,
  checkUpdates,
  catalogTimestamp,
  autoConfigEnabled,
  romsFolder,
  installRecommendedEmulators,
  joinDiscord,
  githubIssues,
  suggestApp,
  privacyMode,
  publicStats,
  privacyPolicy,
  sourceCode,
  licenses,
}

/// Settings and About screen for tShop.
class SettingsPage extends HookConsumerWidget {
  /// Creates the Settings page.
  const SettingsPage({
    super.key,
    this.embedded = false,
    this.isActive = true,
    this.onDestination,
    this.urlLauncher,
  });

  /// Whether this page is hosted inside the shared top-level tab shell.
  final bool embedded;

  /// Whether this tab is currently active inside the top-level pager.
  final bool isActive;

  /// Optional callback for top-level tab navigation.
  final ValueChanged<TshopDestination>? onDestination;

  /// Optional external URL launcher override for tests.
  final SettingsUrlLauncher? urlLauncher;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final config = ref.watch(tshopConfigProvider);
    final deviceInfo = ref.watch(deviceInfoProvider).value;
    final catalogAsync = ref.watch(catalogProvider);
    final libraryCount = ref.watch(libraryBadgeCountProvider);
    final privacyMode = ref.watch(privacyModeProvider);
    final autoConfig = ref.watch(autoConfigSettingsProvider);
    final recommendedEmulators = ref.watch(recommendedEmulatorsProvider);
    final choosingRomsFolder = useState(false);
    final installingRecommended = choosingRomsFolder.value || recommendedEmulators.isLoading;
    final controllerLayout = ref.watch(controllerLayoutInfoProvider);
    final glyphOverride = ref.watch(padGlyphOverrideProvider);
    final talker = ref.watch(talkerProvider);

    final catalogState = catalogAsync.value;
    final catalog = catalogState?.catalog;
    final isOnline = catalogState != null ? !catalogState.isOffline : !catalogAsync.hasError;
    final isRefreshing = catalogState?.isRefreshing ?? false;
    final statsUri = config.statsUri;
    final privacyPolicyUri = config.resolveUrl('/privacy');
    final hasRootPowers = deviceInfo?.hasRootPowers ?? false;

    final rowIds = <_SettingsRowId>[
      _SettingsRowId.buttonLabels,
      _SettingsRowId.checkUpdates,
      _SettingsRowId.catalogTimestamp,
      if (hasRootPowers) ...const <_SettingsRowId>[
        _SettingsRowId.autoConfigEnabled,
        _SettingsRowId.romsFolder,
        _SettingsRowId.installRecommendedEmulators,
      ],
      _SettingsRowId.joinDiscord,
      _SettingsRowId.githubIssues,
      _SettingsRowId.suggestApp,
      _SettingsRowId.privacyMode,
      _SettingsRowId.publicStats,
      _SettingsRowId.privacyPolicy,
      _SettingsRowId.sourceCode,
      _SettingsRowId.licenses,
    ];

    final focusedRow = useState<_SettingsRowId>(rowIds.first);
    final effectiveFocus = rowIds.contains(focusedRow.value) ? focusedRow.value : rowIds.first;
    final rowKeys = useMemoized(
      () => <_SettingsRowId, GlobalKey>{
        for (final id in _SettingsRowId.values) id: GlobalKey(),
      },
    );

    void focusRow(_SettingsRowId id) {
      focusedRow.value = id;
      final rowContext = rowKeys[id]?.currentContext;
      final rowObject = rowContext?.findRenderObject();
      final scrollable = rowContext == null ? null : Scrollable.maybeOf(rowContext);
      if (rowContext == null || rowObject is! RenderBox || !rowObject.attached || scrollable == null) {
        return;
      }
      final viewportBox = scrollable.context.findRenderObject();
      if (viewportBox is! RenderBox || !viewportBox.attached) {
        return;
      }

      final position = scrollable.position;
      final duration = MediaQuery.disableAnimationsOf(rowContext) ? Duration.zero : const Duration(milliseconds: 140);

      void scrollTo(double target) {
        final clamped = target.clamp(position.minScrollExtent, position.maxScrollExtent);
        if ((clamped - position.pixels).abs() < 0.5 && !position.isScrollingNotifier.value) {
          return;
        }
        if (duration == Duration.zero) {
          position.jumpTo(clamped);
        } else {
          unawaited(position.animateTo(clamped, duration: duration, curve: Curves.easeOut));
        }
      }

      if (id == rowIds.first) {
        scrollTo(position.minScrollExtent);
        return;
      }
      if (id == rowIds.last) {
        scrollTo(position.maxScrollExtent);
        return;
      }

      final topLeft = rowObject.localToGlobal(Offset.zero, ancestor: viewportBox);
      final topEdge = topLeft.dy;
      final bottomEdge = topEdge + rowObject.size.height;
      final viewportHeight = viewportBox.size.height;

      if (topEdge < _focusScrollRevealPadding) {
        position.ensureVisible(
          rowObject,
          alignment: 0.12,
          duration: duration,
          curve: Curves.easeOut,
        );
      } else if (bottomEdge > viewportHeight - _focusScrollRevealPadding) {
        position.ensureVisible(
          rowObject,
          alignment: 0.88,
          duration: duration,
          curve: Curves.easeOut,
        );
      } else if (position.isScrollingNotifier.value) {
        position.jumpTo(position.pixels);
      }
    }

    void goToDestination(TshopDestination destination) {
      if (onDestination != null) {
        onDestination!(destination);
        return;
      }
      AppRoutes.goToDestination(context, destination);
    }

    void setPrivacyMode(bool enabled) {
      focusedRow.value = _SettingsRowId.privacyMode;
      unawaited(HapticFeedback.lightImpact());
      ref.read(privacyModeProvider.notifier).setEnabled(enabled: enabled);
    }

    void togglePrivacyMode() {
      setPrivacyMode(!privacyMode);
    }

    void setAutoConfigEnabled(bool enabled) {
      focusedRow.value = _SettingsRowId.autoConfigEnabled;
      unawaited(HapticFeedback.lightImpact());
      unawaited(ref.read(autoConfigSettingsProvider.notifier).setAutoConfigEnabled(enabled));
    }

    void toggleAutoConfigEnabled() {
      setAutoConfigEnabled(!autoConfig.autoConfigEnabled);
    }

    Future<void> pickRomsFolder() async {
      focusedRow.value = _SettingsRowId.romsFolder;
      final selected = await showRomsFolderPickerDialog(context, ref);
      if (selected == null || !context.mounted) {
        return;
      }
      await ref
          .read(autoConfigSettingsProvider.notifier)
          .setRomsFolder(
            rootPath: selected.rootPath,
            volumeId: selected.volumeId,
          );
      if (context.mounted && selected.installRecommendedEmulators) {
        await ref.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: selected.rootPath);
      }
    }

    Future<void> installRecommendedEmulators() async {
      focusedRow.value = _SettingsRowId.installRecommendedEmulators;
      if (choosingRomsFolder.value || ref.read(recommendedEmulatorsProvider).isLoading) {
        return;
      }
      choosingRomsFolder.value = true;
      try {
        final settings = await ref.read(autoConfigSettingsProvider.notifier).readEffective();
        if (!context.mounted) return;
        var rootPath = settings.romsRootPath;
        if (rootPath == null) {
          final selected = await showRomsFolderPickerDialog(context, ref, offerRecommendedEmulators: false);
          if (selected == null || !context.mounted) return;
          await ref
              .read(autoConfigSettingsProvider.notifier)
              .setRomsFolder(
                rootPath: selected.rootPath,
                volumeId: selected.volumeId,
              );
          rootPath = selected.rootPath;
        }
        if (!context.mounted) return;
        await ref.read(recommendedEmulatorsProvider.notifier).install(romsRootPath: rootPath);
      } finally {
        if (context.mounted) choosingRomsFolder.value = false;
      }
    }

    void cycleButtonLabels() {
      focusedRow.value = _SettingsRowId.buttonLabels;
      unawaited(HapticFeedback.lightImpact());
      ref.read(padGlyphOverrideProvider.notifier).cycle();
    }

    void checkForUpdatesNow() {
      focusedRow.value = _SettingsRowId.checkUpdates;
      if (isRefreshing) {
        return;
      }
      unawaited(ref.read(catalogProvider.notifier).refresh(forceRefresh: true));
    }

    Future<void> openExternal(Uri uri, _SettingsRowId rowId) async {
      focusedRow.value = rowId;
      final launcher = urlLauncher ?? ref.read<ExternalUrlLauncher>(externalUrlLauncherProvider);
      try {
        await launcher(uri);
      } on Object catch (error, stackTrace) {
        talker.error('Failed to launch $uri', error, stackTrace);
      }
    }

    final versionLabel = _formatVersion(
      versionName: deviceInfo?.appVersionName ?? '',
      versionCode: deviceInfo?.appVersionCode ?? 0,
    );

    void openLicenses() {
      focusedRow.value = _SettingsRowId.licenses;
      showLicensePage(
        context: context,
        applicationName: 'tShop',
        applicationVersion: versionLabel,
      );
    }

    void activateRow(_SettingsRowId rowId) {
      switch (rowId) {
        case _SettingsRowId.privacyMode:
          togglePrivacyMode();
        case _SettingsRowId.autoConfigEnabled:
          toggleAutoConfigEnabled();
        case _SettingsRowId.romsFolder:
          unawaited(pickRomsFolder());
        case _SettingsRowId.installRecommendedEmulators:
          unawaited(installRecommendedEmulators());
        case _SettingsRowId.buttonLabels:
          cycleButtonLabels();
        case _SettingsRowId.checkUpdates:
          checkForUpdatesNow();
        case _SettingsRowId.catalogTimestamp:
          focusRow(_SettingsRowId.catalogTimestamp);
        case _SettingsRowId.joinDiscord:
          unawaited(openExternal(tshopDiscordUri, _SettingsRowId.joinDiscord));
        case _SettingsRowId.githubIssues:
          unawaited(openExternal(tshopGithubIssuesUri, _SettingsRowId.githubIssues));
        case _SettingsRowId.suggestApp:
          unawaited(openExternal(tshopSuggestAppUri, _SettingsRowId.suggestApp));
        case _SettingsRowId.publicStats:
          unawaited(openExternal(statsUri, _SettingsRowId.publicStats));
        case _SettingsRowId.privacyPolicy:
          unawaited(openExternal(privacyPolicyUri, _SettingsRowId.privacyPolicy));
        case _SettingsRowId.sourceCode:
          unawaited(openExternal(tshopGithubRepoUri, _SettingsRowId.sourceCode));
        case _SettingsRowId.licenses:
          openLicenses();
      }
    }

    void moveFocus(int delta) {
      final currentIndex = rowIds.indexOf(effectiveFocus);
      final nextIndex = (currentIndex + delta).clamp(0, rowIds.length - 1);
      if (nextIndex != currentIndex) {
        focusRow(rowIds[nextIndex]);
        unawaited(HapticFeedback.selectionClick());
      } else {
        unawaited(HapticFeedback.lightImpact());
      }
    }

    void handleAction(GamepadAction action) {
      switch (action) {
        case GamepadAction.tabPrev:
          goToDestination(TshopDestination.library);
        case GamepadAction.tabNext:
          goToDestination(TshopDestination.browse);
        case GamepadAction.up:
          moveFocus(-1);
        case GamepadAction.down:
          moveFocus(1);
        case GamepadAction.left:
          if (effectiveFocus == _SettingsRowId.githubIssues) {
            focusRow(_SettingsRowId.joinDiscord);
            unawaited(HapticFeedback.selectionClick());
          }
        case GamepadAction.right:
          if (effectiveFocus == _SettingsRowId.joinDiscord) {
            focusRow(_SettingsRowId.githubIssues);
            unawaited(HapticFeedback.selectionClick());
          }
        case GamepadAction.confirm:
          activateRow(effectiveFocus);
        case GamepadAction.back:
        case GamepadAction.secondary:
        case GamepadAction.searchOrRetry:
        case GamepadAction.menu:
          break;
      }
    }

    final confirmActionLabel = switch (effectiveFocus) {
      _SettingsRowId.privacyMode || _SettingsRowId.autoConfigEnabled => 'Toggle',
      _SettingsRowId.romsFolder => 'Choose',
      _SettingsRowId.installRecommendedEmulators => installingRecommended ? null : 'Install',
      _SettingsRowId.buttonLabels => 'Change',
      _SettingsRowId.checkUpdates => 'Check',
      _SettingsRowId.catalogTimestamp => null,
      _SettingsRowId.joinDiscord ||
      _SettingsRowId.githubIssues ||
      _SettingsRowId.suggestApp ||
      _SettingsRowId.publicStats ||
      _SettingsRowId.privacyPolicy ||
      _SettingsRowId.sourceCode ||
      _SettingsRowId.licenses => 'Open',
    };

    final generalRows = <TshopSettingsRow>[
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.buttonLabels],
        title: 'Button labels',
        description: 'Override face-button glyphs. Detected: ${describeControllerLayout(controllerLayout)}.',
        focused: effectiveFocus == _SettingsRowId.buttonLabels,
        onTap: cycleButtonLabels,
        trailing: TshopRowValue(describePadGlyphOverride(glyphOverride)),
      ),
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.checkUpdates],
        title: 'Check for updates now',
        description: 'Refresh the signed catalog and check installed apps for updates.',
        focused: effectiveFocus == _SettingsRowId.checkUpdates,
        onTap: checkForUpdatesNow,
        trailing: TshopRowValue(
          isRefreshing ? 'Checking…' : _formatLastChecked(catalogState?.lastCheckedAt),
        ),
      ),
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.catalogTimestamp],
        title: 'Catalog',
        description: 'Last published catalog snapshot.',
        focused: effectiveFocus == _SettingsRowId.catalogTimestamp,
        onTap: () => focusRow(_SettingsRowId.catalogTimestamp),
        trailing: TshopRowValue(_formatCatalogTimestamp(catalog?.generatedAt)),
      ),
    ];

    final autoConfigRows = <TshopSettingsRow>[
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.autoConfigEnabled],
        title: 'Configure apps after installing',
        description:
            'Automatically set up ROM folders, controllers, and BIOS paths for supported emulators '
            'after a fresh install. Updates never change your settings.',
        focused: effectiveFocus == _SettingsRowId.autoConfigEnabled,
        onTap: toggleAutoConfigEnabled,
        trailing: TshopSwitch(
          value: autoConfig.autoConfigEnabled,
          onChanged: setAutoConfigEnabled,
        ),
      ),
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.romsFolder],
        title: 'ROMs folder',
        focused: effectiveFocus == _SettingsRowId.romsFolder,
        onTap: () => unawaited(pickRomsFolder()),
        trailing: TshopRowValue(autoConfig.romsRootPath ?? 'Not set'),
      ),
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.installRecommendedEmulators],
        title: 'Install recommended emulators for my ROMs',
        description: installingRecommended
            ? 'Scanning ROMs and preparing installs…'
            : recommendedEmulators.hasError
            ? 'Could not scan ROMs or load recommendations. Check the ROMs folder and your connection, then try again.'
            : recommendedEmulators.value ?? 'Scan your ROMs folder and install compatible emulators. Existing apps are left unchanged.',
        focused: effectiveFocus == _SettingsRowId.installRecommendedEmulators,
        onTap: installingRecommended ? null : () => unawaited(installRecommendedEmulators()),
        trailing: TshopRowValue(installingRecommended ? 'Working…' : 'Install'),
      ),
    ];

    final communityRows = <TshopSettingsRow>[
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.suggestApp],
        title: 'Suggest a new app for tShop',
        description: 'Request an emulator, frontend, game, or utility for the catalog.',
        focused: effectiveFocus == _SettingsRowId.suggestApp,
        onTap: () => unawaited(openExternal(tshopSuggestAppUri, _SettingsRowId.suggestApp)),
        trailing: const TshopRowValue('tshop.dev/suggest ↗'),
      ),
    ];

    final privacyRows = <TshopSettingsRow>[
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.privacyMode],
        title: 'Privacy Mode',
        description:
            'Skip tShop download counters for newly queued installs and updates, and suppress install-failure reporting. '
            'APKs download directly from the publisher '
            '(such as GitHub) and never fall back to tShop on failure. Downloads will likely be slower '
            'and could hit rate limits.',
        focused: effectiveFocus == _SettingsRowId.privacyMode,
        onTap: togglePrivacyMode,
        trailing: TshopSwitch(
          value: privacyMode,
          onChanged: setPrivacyMode,
        ),
      ),
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.publicStats],
        title: 'Public stats',
        description: 'Every download number tShop has - opens in your browser.',
        focused: effectiveFocus == _SettingsRowId.publicStats,
        onTap: () => unawaited(openExternal(statsUri, _SettingsRowId.publicStats)),
        trailing: const TshopRowValue('Open ↗'),
      ),
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.privacyPolicy],
        title: 'Full privacy policy',
        description: 'Read about data handling, retention, and your privacy rights in your browser.',
        focused: effectiveFocus == _SettingsRowId.privacyPolicy,
        onTap: () => unawaited(openExternal(privacyPolicyUri, _SettingsRowId.privacyPolicy)),
        trailing: const TshopRowValue('Open ↗'),
      ),
    ];

    final aboutRows = <TshopSettingsRow>[
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.sourceCode],
        title: 'Source code',
        description: 'Browse the source repository and report issues on GitHub.',
        focused: effectiveFocus == _SettingsRowId.sourceCode,
        onTap: () => unawaited(openExternal(tshopGithubRepoUri, _SettingsRowId.sourceCode)),
        trailing: const TshopRowValue('github.com/tshop-app/tshop ↗'),
      ),
      TshopSettingsRow(
        key: rowKeys[_SettingsRowId.licenses],
        title: 'Open-source licenses',
        focused: effectiveFocus == _SettingsRowId.licenses,
        onTap: openLicenses,
        trailing: const TshopRowValue('›'),
      ),
    ];

    final pageContent = Padding(
      padding: const EdgeInsets.symmetric(horizontal: 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: 8,
        children: [
          TshopInfoStrip(
            title: 'Settings',
            summary: privacyMode ? 'Privacy Mode enabled · APKs download directly from upstream.' : null,
            chips: <TshopChip>[
              if (privacyMode) const TshopChip('Privacy Mode', tone: TshopChipTone.accent),
              if (config.channel != TshopChannel.release) TshopChip(config.channel.displayName),
            ],
          ),
          Expanded(
            child: SingleChildScrollView(
              padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 4),
              child: Align(
                alignment: Alignment.topLeft,
                child: ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: _settingsMaxWidth),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    spacing: 12,
                    children: [
                      TshopSettingsPanel(rows: generalRows),
                      if (hasRootPowers)
                        _SettingsSectionCard(
                          heading: 'Auto-configuration',
                          rows: autoConfigRows,
                        ),
                      _CommunitySectionCard(
                        discordKey: rowKeys[_SettingsRowId.joinDiscord],
                        githubKey: rowKeys[_SettingsRowId.githubIssues],
                        discordFocused: effectiveFocus == _SettingsRowId.joinDiscord,
                        githubFocused: effectiveFocus == _SettingsRowId.githubIssues,
                        onDiscordTap: () => unawaited(openExternal(tshopDiscordUri, _SettingsRowId.joinDiscord)),
                        onGithubTap: () => unawaited(openExternal(tshopGithubIssuesUri, _SettingsRowId.githubIssues)),
                        rows: communityRows,
                      ),
                      _PrivacyPolicyCard(rows: privacyRows),
                      _SettingsSectionCard(
                        heading: 'About tShop',
                        rows: aboutRows,
                        child: TshopFacts(<(String, String)>[
                          ('Channel', config.channel.displayName),
                          ('Catalog URL', config.catalogBaseUrl.toString()),
                          if (deviceInfo != null && deviceInfo.appPackageName.isNotEmpty) ('Package', deviceInfo.appPackageName),
                          if (versionLabel != null) ('Version', versionLabel),
                        ]),
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
          TshopLegend(
            left: <LegendItem>[
              const LegendItem(button: PadButton.dpad, label: 'Move'),
              if (confirmActionLabel != null)
                LegendItem(
                  button: PadButton.a,
                  label: confirmActionLabel,
                  onTap: () => activateRow(effectiveFocus),
                ),
            ],
          ),
        ],
      ),
    );

    if (embedded) {
      return TshopGamepadScope(
        enabled: isActive,
        onAction: handleAction,
        child: pageContent,
      );
    }

    return TshopGamepadScope(
      enabled: isActive,
      onAction: handleAction,
      child: Scaffold(
        body: TshopWallpaper(
          child: SafeArea(
            child: Padding(
              padding: const EdgeInsets.only(top: 10, bottom: 8),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                spacing: 8,
                children: [
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 14),
                    child: TshopTopBar(
                      destination: TshopDestination.settings,
                      libraryCount: libraryCount,
                      online: isOnline,
                      onDestination: goToDestination,
                    ),
                  ),
                  Expanded(child: pageContent),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _SettingsSectionCard extends StatelessWidget {
  const _SettingsSectionCard({
    required this.heading,
    required this.rows,
    this.child,
  });

  final String heading;
  final Widget? child;
  final List<TshopSettingsRow> rows;

  @override
  Widget build(BuildContext context) {
    final tokens = context.tshop;
    final text = Theme.of(context).textTheme;
    return Container(
      decoration: BoxDecoration(
        color: tokens.card,
        borderRadius: BorderRadius.circular(TshopMetrics.shelfRadius),
        boxShadow: tokens.cardShadow,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        mainAxisSize: MainAxisSize.min,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 14, 20, 12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              spacing: 6,
              children: [
                Text(
                  heading.toUpperCase(),
                  style: text.labelMedium?.copyWith(
                    color: tokens.ink3,
                    fontWeight: FontWeight.w800,
                    letterSpacing: 0.48,
                  ),
                ),
                if (child != null) DefaultTextStyle.merge(style: text.bodyMedium, child: child!),
              ],
            ),
          ),
          if (rows.isNotEmpty) ...[
            Divider(
              height: 1,
              indent: 20,
              endIndent: 20,
              color: rows.first.focused ? Colors.transparent : tokens.hairline,
            ),
            Padding(
              padding: const EdgeInsets.all(6),
              child: TshopSettingsRowList(rows: rows),
            ),
          ],
        ],
      ),
    );
  }
}

class _CommunitySectionCard extends StatelessWidget {
  const _CommunitySectionCard({
    required this.discordFocused,
    required this.githubFocused,
    required this.onDiscordTap,
    required this.onGithubTap,
    required this.rows,
    this.discordKey,
    this.githubKey,
  });

  final bool discordFocused;
  final bool githubFocused;
  final VoidCallback onDiscordTap;
  final VoidCallback onGithubTap;
  final List<TshopSettingsRow> rows;
  final Key? discordKey;
  final Key? githubKey;

  @override
  Widget build(BuildContext context) {
    final tokens = context.tshop;
    final text = Theme.of(context).textTheme;
    return _SettingsSectionCard(
      heading: 'Community',
      rows: rows,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 12,
        children: [
          Text(
            'Get help, talk about tShop, report issues, or suggest improvements.',
            style: text.bodyMedium?.copyWith(color: tokens.ink2, height: 1.35),
          ),
          CommunityButtonsRow(
            discordKey: discordKey,
            githubKey: githubKey,
            discordFocused: discordFocused,
            githubFocused: githubFocused,
            onDiscordTap: onDiscordTap,
            onGithubTap: onGithubTap,
          ),
        ],
      ),
    );
  }
}

class _PrivacyPolicyCard extends StatelessWidget {
  const _PrivacyPolicyCard({required this.rows});

  final List<TshopSettingsRow> rows;

  @override
  Widget build(BuildContext context) {
    final tokens = context.tshop;
    final text = Theme.of(context).textTheme;
    final headingStyle = text.labelMedium?.copyWith(
      color: tokens.ink,
      fontWeight: FontWeight.w800,
    );
    final bulletStyle = text.bodySmall?.copyWith(
      color: tokens.ink2,
      height: 1.35,
    );

    final countersColumn = _PolicyBulletList(
      heading: 'Aggregate counters, per day',
      headingStyle: headingStyle,
      bulletStyle: bulletStyle,
      items: const <String>[
        'App, version, and APK variant fetched',
        'Whether it was an install or an update',
        'On failed installs: failure reason, Android OS version, and coarse build info',
        'UTC day and a count',
      ],
    );
    final excludedFromAnalyticsColumn = _PolicyBulletList(
      heading: 'Not in app analytics',
      headingStyle: headingStyle,
      bulletStyle: bulletStyle,
      items: const <String>[
        'IP address or user-agent',
        'Device or advertising IDs',
        'Your other apps, searches, or browsing',
        'Successful install confirmations',
      ],
    );

    final leadingRow = rows.isNotEmpty ? rows.first : null;
    final trailingRows = rows.length > 1 ? rows.sublist(1) : const <TshopSettingsRow>[];

    return Container(
      decoration: BoxDecoration(
        color: tokens.card,
        borderRadius: BorderRadius.circular(TshopMetrics.shelfRadius),
        boxShadow: tokens.cardShadow,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        mainAxisSize: MainAxisSize.min,
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 14, 20, 12),
            child: Text(
              'WHAT TSHOP KNOWS ABOUT YOU',
              style: text.labelMedium?.copyWith(
                color: tokens.ink3,
                fontWeight: FontWeight.w800,
                letterSpacing: 0.48,
              ),
            ),
          ),
          if (leadingRow != null) ...[
            Divider(
              height: 1,
              indent: 20,
              endIndent: 20,
              color: leadingRow.focused ? Colors.transparent : tokens.hairline,
            ),
            Padding(
              padding: const EdgeInsets.all(6),
              child: leadingRow,
            ),
            Divider(
              height: 1,
              indent: 20,
              endIndent: 20,
              color: leadingRow.focused ? Colors.transparent : tokens.hairline,
            ),
          ],
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 12, 20, 12),
            child: DefaultTextStyle.merge(
              style: text.bodyMedium,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: 10,
                children: [
                  Text(
                    'tShop counts completed APK downloads. Failed-install counters also include '
                    'the failure reason, Android OS version, and coarse build info. '
                    'These aggregate counters are separate from optional crash reports.',
                    style: text.bodyMedium?.copyWith(color: tokens.ink, height: 1.35),
                  ),
                  LayoutBuilder(
                    builder: (context, constraints) {
                      if (constraints.maxWidth >= _policyColumnsBreakpoint) {
                        return Row(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          spacing: 20,
                          children: [
                            Expanded(child: countersColumn),
                            Expanded(child: excludedFromAnalyticsColumn),
                          ],
                        );
                      }
                      return Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        spacing: 10,
                        children: [countersColumn, excludedFromAnalyticsColumn],
                      );
                    },
                  ),
                  Text(
                    'tShop does not explicitly collect or store IP addresses or user-agent headers in its app analytics. '
                    'Infrastructure logs and diagnostic logs you choose to submit can incidentally contain IP addresses '
                    'or request headers.',
                    style: bulletStyle,
                  ),
                  Text(
                    'Crash reports are only sent when you choose Yes. They include error details, logs, and device/app '
                    'information, which may contain personal content such as file paths or URLs.',
                    style: bulletStyle,
                  ),
                  Text(
                    'Everyone sees the same public stats page. Privacy Mode fetches new APK downloads directly from '
                    'the publisher instead, so those downloads are not counted by tShop and never fall back to tShop. '
                    'Catalog and artwork fetches stay on tShop static hosting and are not analytics events. '
                    'Privacy Mode does not stop these requests or separately approved crash reports.',
                    style: bulletStyle,
                  ),
                ],
              ),
            ),
          ),
          if (trailingRows.isNotEmpty) ...[
            Divider(
              height: 1,
              indent: 20,
              endIndent: 20,
              color: trailingRows.first.focused ? Colors.transparent : tokens.hairline,
            ),
            Padding(
              padding: const EdgeInsets.all(6),
              child: TshopSettingsRowList(rows: trailingRows),
            ),
          ],
        ],
      ),
    );
  }
}

class _PolicyBulletList extends StatelessWidget {
  const _PolicyBulletList({
    required this.heading,
    required this.items,
    this.headingStyle,
    this.bulletStyle,
  });

  final String heading;
  final List<String> items;
  final TextStyle? headingStyle;
  final TextStyle? bulletStyle;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: 3,
      children: [
        Text(heading, style: headingStyle),
        for (final item in items) Text('• $item', style: bulletStyle),
      ],
    );
  }
}

String? _formatVersion({required String versionName, required int versionCode}) {
  if (versionCode <= 0) {
    return versionName.isNotEmpty ? versionName : null;
  }
  if (versionName.isNotEmpty) {
    return '$versionName ($versionCode)';
  }
  return '$versionCode';
}

String _formatLastChecked(DateTime? checkedAt) {
  if (checkedAt == null) {
    return 'Not checked yet';
  }
  final local = checkedAt.toLocal();
  final hour = local.hour.toString().padLeft(2, '0');
  final minute = local.minute.toString().padLeft(2, '0');
  return 'Last checked $hour:$minute';
}

String _formatCatalogTimestamp(DateTime? generatedAt) {
  if (generatedAt == null) {
    return 'Not loaded';
  }
  final utc = generatedAt.toUtc();
  final month = shortMonthNames[utc.month - 1];
  final hour = utc.hour.toString().padLeft(2, '0');
  final minute = utc.minute.toString().padLeft(2, '0');
  return '${utc.day} $month ${utc.year}, $hour:$minute UTC';
}
