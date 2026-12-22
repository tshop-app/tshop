import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show ImageFilter;

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_hooks/flutter_hooks.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/community/community_links.dart';
import 'package:tshop/src/community/community_widgets.dart';
import 'package:tshop/src/input/gamepad_action.dart';
import 'package:tshop/src/input/gamepad_scope.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/startup/startup_dialog.dart';
import 'package:tshop/src/theme/tshop_tokens.dart';
import 'package:tshop/src/theme/widgets/pad_glyph.dart';
import 'package:tshop/src/theme/widgets/tshop_button.dart';
import 'package:tshop/src/theme/widgets/tshop_chrome.dart';

/// Persistence key remembered in `UserSettings.seenStartupDialogs` once this
/// dialog has been shown and dismissed.
const String communityStartupDialogId = 'community_support_v1';

/// Headline for the community startup dialog.
const String communityStartupTitle = 'Need Help or Have Ideas for tShop?';

/// Primary body copy for the community startup dialog.
const String communityStartupBody =
    "If you're having trouble, want to talk more about tShop, or want to suggest "
    'improvements or new apps for the store, here are our community spaces:';

/// Reminder note pointing users to Settings if they dismiss the dialog.
const String communityStartupSettingsNote = "Don't need this right now? You can always find these links later in Settings.";

/// Dismiss button label for the community startup dialog.
const String communityStartupDismissLabel = 'Got it';

const Color _scrimOverlayColor = Color(0x7A0A0E18);
const double _backdropBlurSigma = 6;
const double _maxDialogWidth = 540;
const double _dialogWidthFraction = 0.92;
const double _maxDialogHeight = 420;

const BoxShadow _dialogLiftShadow = BoxShadow(
  color: Color(0x590A0E18),
  offset: Offset(0, 24),
  blurRadius: 60,
);

/// Registered one-time startup dialog advertising the tShop Discord and GitHub
/// Issues tracker.
///
/// Skipped on web builds, where settings are ephemeral in-memory and the
/// landing page already hosts links around the embedded demo.
final StartupDialogEntry communityStartupDialogEntry = StartupDialogEntry(
  id: communityStartupDialogId,
  shouldShow: (_) => !kIsWeb,
  builder: (context, dismiss) => CommunityStartupDialog(onDismiss: dismiss),
);

enum _CommunityDialogFocus {
  discord,
  github,
  dismiss,
}

/// First-launch support and community dialog advertising Discord and GitHub
/// Issues with large brand buttons and a pointer to Settings.
class CommunityStartupDialog extends HookConsumerWidget {
  /// Creates the community startup dialog.
  const CommunityStartupDialog({
    required this.onDismiss,
    super.key,
    this.urlLauncher,
  });

  /// Invoked when the user closes the dialog (or after opening a link).
  final VoidCallback onDismiss;

  /// Optional URL launcher override for tests; defaults to
  /// [externalUrlLauncherProvider].
  final ExternalUrlLauncher? urlLauncher;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final tokens = context.tshop;
    final textTheme = Theme.of(context).textTheme;
    final talker = ref.watch(talkerProvider);
    final focused = useState<_CommunityDialogFocus>(_CommunityDialogFocus.dismiss);
    final lastLinkFocus = useRef<_CommunityDialogFocus>(_CommunityDialogFocus.discord);

    Future<void> openLink(Uri uri, _CommunityDialogFocus target) async {
      focused.value = target;
      lastLinkFocus.value = target;
      unawaited(HapticFeedback.lightImpact());
      final launcher = urlLauncher ?? ref.read<ExternalUrlLauncher>(externalUrlLauncherProvider);
      try {
        await launcher(uri);
      } on Object catch (error, stackTrace) {
        talker.error('Failed to launch $uri', error, stackTrace);
      }
      onDismiss();
    }

    void moveFocus(_CommunityDialogFocus next) {
      if (focused.value == next) {
        unawaited(HapticFeedback.lightImpact());
        return;
      }
      focused.value = next;
      if (next == _CommunityDialogFocus.discord || next == _CommunityDialogFocus.github) {
        lastLinkFocus.value = next;
      }
      unawaited(HapticFeedback.selectionClick());
    }

    void activateFocused() {
      switch (focused.value) {
        case _CommunityDialogFocus.discord:
          unawaited(openLink(tshopDiscordUri, _CommunityDialogFocus.discord));
        case _CommunityDialogFocus.github:
          unawaited(openLink(tshopGithubIssuesUri, _CommunityDialogFocus.github));
        case _CommunityDialogFocus.dismiss:
          unawaited(HapticFeedback.lightImpact());
          onDismiss();
      }
    }

    void handleAction(GamepadAction action) {
      switch (action) {
        case GamepadAction.left:
          switch (focused.value) {
            case _CommunityDialogFocus.discord:
              moveFocus(_CommunityDialogFocus.discord);
            case _CommunityDialogFocus.github:
              moveFocus(_CommunityDialogFocus.discord);
            case _CommunityDialogFocus.dismiss:
              moveFocus(_CommunityDialogFocus.github);
          }
        case GamepadAction.right:
          switch (focused.value) {
            case _CommunityDialogFocus.discord:
              moveFocus(_CommunityDialogFocus.github);
            case _CommunityDialogFocus.github:
              moveFocus(_CommunityDialogFocus.dismiss);
            case _CommunityDialogFocus.dismiss:
              moveFocus(_CommunityDialogFocus.dismiss);
          }
        case GamepadAction.up:
          if (focused.value == _CommunityDialogFocus.dismiss) {
            moveFocus(lastLinkFocus.value);
          } else {
            unawaited(HapticFeedback.lightImpact());
          }
        case GamepadAction.down:
          if (focused.value != _CommunityDialogFocus.dismiss) {
            moveFocus(_CommunityDialogFocus.dismiss);
          } else {
            unawaited(HapticFeedback.lightImpact());
          }
        case GamepadAction.confirm:
          activateFocused();
        case GamepadAction.back:
          unawaited(HapticFeedback.lightImpact());
          onDismiss();
        case GamepadAction.secondary:
        case GamepadAction.searchOrRetry:
        case GamepadAction.tabPrev:
        case GamepadAction.tabNext:
        case GamepadAction.menu:
          break;
      }
    }

    final viewportWidth = MediaQuery.sizeOf(context).width;
    final cardWidth = math.min(_maxDialogWidth, viewportWidth * _dialogWidthFraction);

    return TshopGamepadScope(
      onAction: handleAction,
      child: Material(
        type: MaterialType.transparency,
        child: Semantics(
          scopesRoute: true,
          explicitChildNodes: true,
          namesRoute: true,
          label: communityStartupTitle,
          child: Stack(
            fit: StackFit.expand,
            children: [
              GestureDetector(
                onTap: onDismiss,
                behavior: HitTestBehavior.opaque,
                child: BackdropFilter(
                  filter: ImageFilter.blur(
                    sigmaX: _backdropBlurSigma,
                    sigmaY: _backdropBlurSigma,
                  ),
                  child: const ColoredBox(color: _scrimOverlayColor),
                ),
              ),
              SafeArea(
                child: Center(
                  child: GestureDetector(
                    onTap: () {},
                    child: Container(
                      width: cardWidth,
                      constraints: const BoxConstraints(maxHeight: _maxDialogHeight),
                      padding: const EdgeInsets.fromLTRB(20, 18, 20, 10),
                      decoration: BoxDecoration(
                        color: tokens.card,
                        borderRadius: BorderRadius.circular(TshopMetrics.shelfRadius),
                        boxShadow: <BoxShadow>[
                          ...tokens.cardShadow,
                          _dialogLiftShadow,
                        ],
                      ),
                      child: Column(
                        mainAxisSize: MainAxisSize.min,
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        spacing: 14,
                        children: [
                          Text(
                            communityStartupTitle,
                            style: textTheme.headlineSmall?.copyWith(
                              fontSize: 20,
                              fontWeight: FontWeight.w900,
                              color: tokens.ink,
                            ),
                          ),
                          Flexible(
                            child: SingleChildScrollView(
                              clipBehavior: Clip.none,
                              child: Column(
                                mainAxisSize: MainAxisSize.min,
                                crossAxisAlignment: CrossAxisAlignment.stretch,
                                spacing: 14,
                                children: [
                                  Text(
                                    communityStartupBody,
                                    style: textTheme.bodyMedium?.copyWith(
                                      color: tokens.ink2,
                                      height: 1.4,
                                    ),
                                  ),
                                  CommunityButtonsRow(
                                    discordFocused: focused.value == _CommunityDialogFocus.discord,
                                    githubFocused: focused.value == _CommunityDialogFocus.github,
                                    onDiscordTap: () => unawaited(
                                      openLink(tshopDiscordUri, _CommunityDialogFocus.discord),
                                    ),
                                    onGithubTap: () => unawaited(
                                      openLink(tshopGithubIssuesUri, _CommunityDialogFocus.github),
                                    ),
                                  ),
                                  Text(
                                    communityStartupSettingsNote,
                                    style: textTheme.bodySmall?.copyWith(
                                      color: tokens.ink3,
                                      height: 1.35,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ),
                          Row(
                            mainAxisAlignment: MainAxisAlignment.end,
                            children: [
                              TshopButton(
                                label: communityStartupDismissLabel,
                                pad: focused.value == _CommunityDialogFocus.dismiss ? PadButton.a : null,
                                tone: TshopButtonTone.quiet,
                                focused: focused.value == _CommunityDialogFocus.dismiss,
                                onPressed: () {
                                  focused.value = _CommunityDialogFocus.dismiss;
                                  onDismiss();
                                },
                              ),
                            ],
                          ),
                          TshopLegend(
                            left: const <LegendItem>[
                              LegendItem(button: PadButton.dpad, label: 'Choose'),
                            ],
                            right: <LegendItem>[
                              LegendItem(
                                button: PadButton.b,
                                label: 'Close',
                                onTap: onDismiss,
                              ),
                            ],
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
