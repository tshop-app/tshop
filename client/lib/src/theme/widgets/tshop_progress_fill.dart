import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/theme/tshop_tokens.dart';

/// Eases between download reports without animating from zero on mount.
class TshopProgressFill extends StatelessWidget {
  /// Fills a bounded track from the left.
  const TshopProgressFill({required this.value, super.key, this.done = false});

  /// Fraction of bytes received.
  final double value;

  /// Whether this download is ready to confirm.
  final bool done;

  @override
  Widget build(BuildContext context) => TweenAnimationBuilder<double>(
    tween: Tween(end: value.clamp(0, 1)),
    duration: MediaQuery.disableAnimationsOf(context) || value <= 0 ? Duration.zero : const Duration(milliseconds: 150),
    curve: Curves.easeOutCubic,
    builder: (context, amount, child) => FractionallySizedBox(
      alignment: Alignment.centerLeft,
      widthFactor: amount,
      child: child,
    ),
    child: DecoratedBox(
      decoration: BoxDecoration(
        color: done ? TshopBrand.good : null,
        gradient: done ? null : const LinearGradient(colors: [TshopBrand.accent, TshopBrand.accentBright]),
      ),
    ),
  );
}

/// Framed bottom-edge progress bar overlaid on a downloading or ready tile.
class TshopTileProgressOverlay extends StatelessWidget {
  /// Creates a tile progress overlay positioned [inset] dp from the left,
  /// right, and bottom edges with [height] dp thickness.
  const TshopTileProgressOverlay({
    required this.value,
    required this.inset,
    required this.height,
    super.key,
    this.done = false,
  });

  /// Fraction of bytes received (`0.0` to `1.0`).
  final double value;

  /// Whether this download is ready to confirm.
  final bool done;

  /// Left, right, and bottom inset inside the tile stack.
  final double inset;

  /// Height of the progress track.
  final double height;

  @override
  Widget build(BuildContext context) {
    final pillRadius = BorderRadius.circular(TshopMetrics.pillRadius);
    return Positioned(
      left: inset,
      right: inset,
      bottom: inset,
      height: height,
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: const Color(0x8C0A0E18),
          borderRadius: pillRadius,
          border: Border.all(
            color: const Color(0xD9FFFFFF),
            width: 1.5,
            strokeAlign: BorderSide.strokeAlignOutside,
          ),
        ),
        child: ClipRRect(
          borderRadius: pillRadius,
          child: TshopProgressFill(value: value, done: done),
        ),
      ),
    );
  }
}
