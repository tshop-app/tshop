import 'dart:math' as math;
import 'dart:ui' show ImageFilter;

import 'package:flutter_hooks/flutter_hooks.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/input/gamepad_action.dart';
import 'package:tshop/src/input/gamepad_scope.dart';
import 'package:tshop/src/theme/tshop_tokens.dart';
import 'package:tshop/src/theme/widgets/pad_glyph.dart';
import 'package:tshop/src/theme/widgets/tshop_button.dart';
import 'package:tshop/src/theme/widgets/tshop_chrome.dart';

const Color _scrimOverlayColor = Color(0x7A0A0E18);
const double _backdropBlurSigma = 6;
const double _maxDialogWidth = 480;
const double _dialogWidthFraction = 0.9;

const BoxShadow _dialogLiftShadow = BoxShadow(
  color: Color(0x590A0E18),
  offset: Offset(0, 24),
  blurRadius: 60,
);

/// Outcome chosen by the user in [FirstUseRomsPromptDialog].
enum FirstUseRomsPromptChoice {
  /// Open the ROMs folder chooser before installing.
  pickFolder,

  /// Proceed immediately with an unconfigured install.
  skip,

  /// Dismiss the prompt without starting an install.
  cancel,
}

/// Shows [FirstUseRomsPromptDialog] before a fresh install of an
/// auto-configurable emulator when no ROMs folder has been chosen yet.
Future<FirstUseRomsPromptChoice> showFirstUseRomsPromptDialog(
  BuildContext context, {
  required String appName,
}) async {
  final result = await showGeneralDialog<FirstUseRomsPromptChoice>(
    context: context,
    barrierLabel: 'Pick ROMs folder',
    barrierColor: Colors.transparent,
    transitionDuration: Duration.zero,
    pageBuilder: (dialogContext, animation, secondaryAnimation) {
      return FirstUseRomsPromptDialog(appName: appName);
    },
  );
  return result ?? FirstUseRomsPromptChoice.cancel;
}

/// Controller-first prompt inviting the user to choose their ROMs folder so
/// tShop can auto-configure [appName] right after a fresh install.
class FirstUseRomsPromptDialog extends HookConsumerWidget {
  /// Creates the first-use ROMs folder prompt for [appName].
  const FirstUseRomsPromptDialog({
    required this.appName,
    super.key,
    this.onChoice,
  });

  /// Display name of the emulator about to be installed.
  final String appName;

  /// Optional callback invoked with the user's choice; defaults to popping the
  /// active modal route.
  final ValueChanged<FirstUseRomsPromptChoice>? onChoice;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final tokens = context.tshop;
    final textTheme = Theme.of(context).textTheme;
    // Focus starts on "Pick ROMs folder" (true).
    final pickFocused = useState(true);

    void finish(FirstUseRomsPromptChoice choice) {
      if (onChoice != null) {
        onChoice!(choice);
      } else {
        Navigator.of(context).pop(choice);
      }
    }

    void handleAction(GamepadAction action) {
      switch (action) {
        case GamepadAction.left:
          pickFocused.value = false;
        case GamepadAction.right:
          pickFocused.value = true;
        case GamepadAction.confirm:
          finish(
            pickFocused.value ? FirstUseRomsPromptChoice.pickFolder : FirstUseRomsPromptChoice.skip,
          );
        case GamepadAction.back:
          finish(FirstUseRomsPromptChoice.cancel);
        case GamepadAction.up:
        case GamepadAction.down:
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
          label: 'Pick your ROMs folder',
          child: Stack(
            fit: StackFit.expand,
            children: [
              GestureDetector(
                onTap: () => finish(FirstUseRomsPromptChoice.cancel),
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
                      padding: const EdgeInsets.fromLTRB(18, 16, 18, 10),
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
                        spacing: 12,
                        children: [
                          Column(
                            mainAxisSize: MainAxisSize.min,
                            crossAxisAlignment: CrossAxisAlignment.start,
                            spacing: 4,
                            children: [
                              Text(
                                'AUTO-CONFIGURATION',
                                style: textTheme.labelMedium?.copyWith(
                                  color: tokens.ink3,
                                  fontWeight: FontWeight.w800,
                                  letterSpacing: 0.48,
                                ),
                              ),
                              Text(
                                'Set up your ROMs folder?',
                                style: textTheme.headlineSmall?.copyWith(
                                  fontSize: 20,
                                  fontWeight: FontWeight.w900,
                                  color: tokens.ink,
                                ),
                              ),
                            ],
                          ),
                          Text(
                            'Pick your ROMs folder so tShop can auto-configure $appName after installing.',
                            style: textTheme.bodyMedium?.copyWith(
                              color: tokens.ink2,
                              height: 1.35,
                            ),
                          ),
                          Wrap(
                            alignment: WrapAlignment.end,
                            spacing: 10,
                            runSpacing: 8,
                            children: [
                              TshopButton(
                                label: 'Skip for now',
                                pad: !pickFocused.value ? PadButton.a : null,
                                tone: TshopButtonTone.quiet,
                                focused: !pickFocused.value,
                                onPressed: () {
                                  pickFocused.value = false;
                                  finish(FirstUseRomsPromptChoice.skip);
                                },
                              ),
                              TshopButton(
                                label: 'Pick ROMs folder',
                                pad: pickFocused.value ? PadButton.a : null,
                                focused: pickFocused.value,
                                onPressed: () {
                                  pickFocused.value = true;
                                  finish(FirstUseRomsPromptChoice.pickFolder);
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
                                label: 'Cancel',
                                onTap: () => finish(FirstUseRomsPromptChoice.cancel),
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
