import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/theme/tshop_tokens.dart';
import 'package:tshop/src/theme/widgets/focus_breath.dart';

const Color _discordFill = Color(0xFF5865F2);
const Color _discordGlow = Color(0x525865F2);
const Color _githubDayFill = Color(0xFF24292F);
const Color _githubNightFill = Color(0xFF323946);
const Color _githubDayGlow = Color(0x3D24292F);
const Color _githubNightGlow = Color(0x59000000);
const double _buttonHeight = 60;
const double _buttonIconSize = 26;
const double _twoColumnBreakpoint = 360;

/// Visual brand style for a [CommunityActionButton].
enum CommunityButtonStyle {
  /// Discord blurple button with the Clyde icon.
  discord,

  /// GitHub charcoal button with the Octocat icon.
  github,
}

/// Side-by-side responsive pair of big community buttons for Discord and GitHub
/// Issues, shared between the startup dialog and Settings.
class CommunityButtonsRow extends StatelessWidget {
  /// Creates a responsive row of Discord and GitHub Issues action buttons.
  const CommunityButtonsRow({
    required this.onDiscordTap,
    required this.onGithubTap,
    super.key,
    this.discordFocused = false,
    this.githubFocused = false,
    this.discordKey,
    this.githubKey,
  });

  /// Invoked when "Join the Discord" is activated.
  final VoidCallback onDiscordTap;

  /// Invoked when "GitHub Issues" is activated.
  final VoidCallback onGithubTap;

  /// Whether the gamepad cursor is currently on the Discord button.
  final bool discordFocused;

  /// Whether the gamepad cursor is currently on the GitHub Issues button.
  final bool githubFocused;

  /// Optional key attached to the Discord button (e.g. for scroll visibility).
  final Key? discordKey;

  /// Optional key attached to the GitHub Issues button (e.g. for scroll
  /// visibility).
  final Key? githubKey;

  @override
  Widget build(BuildContext context) {
    final discordButton = CommunityActionButton(
      key: discordKey,
      label: 'Join the Discord',
      style: CommunityButtonStyle.discord,
      focused: discordFocused,
      onPressed: onDiscordTap,
    );
    final githubButton = CommunityActionButton(
      key: githubKey,
      label: 'GitHub Issues',
      style: CommunityButtonStyle.github,
      focused: githubFocused,
      onPressed: onGithubTap,
    );

    return LayoutBuilder(
      builder: (context, constraints) {
        if (constraints.maxWidth >= _twoColumnBreakpoint) {
          return Row(
            spacing: 12,
            children: [
              Expanded(child: discordButton),
              Expanded(child: githubButton),
            ],
          );
        }
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 10,
          children: [discordButton, githubButton],
        );
      },
    );
  }
}

/// Large, controller-friendly brand button with a prominent leading icon.
class CommunityActionButton extends StatelessWidget {
  /// Creates a large community action button.
  const CommunityActionButton({
    required this.label,
    required this.style,
    super.key,
    this.focused = false,
    this.onPressed,
  });

  /// Button text label.
  final String label;

  /// Brand palette and icon selection.
  final CommunityButtonStyle style;

  /// Whether the d-pad cursor is on this button.
  final bool focused;

  /// Called when tapped or confirmed.
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    final tokens = context.tshop;
    final isDark = tokens.brightness == Brightness.dark;
    final radius = BorderRadius.circular(TshopMetrics.cardRadius);

    final (Color fill, Color glow, Color? borderColor, Widget icon) = switch (style) {
      CommunityButtonStyle.discord => (
        _discordFill,
        _discordGlow,
        null,
        const DiscordIcon(size: _buttonIconSize),
      ),
      CommunityButtonStyle.github => (
        isDark ? _githubNightFill : _githubDayFill,
        isDark ? _githubNightGlow : _githubDayGlow,
        isDark ? tokens.hairline : null,
        const GitHubIcon(size: _buttonIconSize),
      ),
    };

    return Semantics(
      button: true,
      enabled: onPressed != null,
      selected: focused,
      label: label,
      child: MouseRegion(
        cursor: onPressed != null ? SystemMouseCursors.click : MouseCursor.defer,
        child: TshopLift(
          focused: focused,
          onTap: onPressed,
          radius: radius,
          scale: 1.03,
          shadow: <BoxShadow>[
            BoxShadow(
              color: glow,
              offset: const Offset(0, 5),
              blurRadius: 14,
            ),
          ],
          child: Container(
            height: _buttonHeight,
            padding: const EdgeInsets.symmetric(horizontal: 16),
            decoration: BoxDecoration(
              color: fill,
              borderRadius: radius,
              border: borderColor == null ? null : Border.all(color: borderColor),
            ),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.center,
              spacing: 12,
              children: [
                icon,
                Flexible(
                  child: Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      color: Colors.white,
                      fontSize: 15,
                      fontWeight: FontWeight.w800,
                      letterSpacing: -0.1,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// Vector Discord brand mark (Clyde).
class DiscordIcon extends StatelessWidget {
  /// Creates a Discord icon at [size] dp.
  const DiscordIcon({
    super.key,
    this.size = 24,
    this.color = Colors.white,
  });

  /// Square edge length in logical pixels.
  final double size;

  /// Foreground fill color.
  final Color color;

  @override
  Widget build(BuildContext context) {
    return CustomPaint(
      size: Size.square(size),
      painter: _DiscordIconPainter(color),
    );
  }
}

/// Vector GitHub brand mark (Octocat).
class GitHubIcon extends StatelessWidget {
  /// Creates a GitHub icon at [size] dp.
  const GitHubIcon({
    super.key,
    this.size = 24,
    this.color = Colors.white,
  });

  /// Square edge length in logical pixels.
  final double size;

  /// Foreground fill color.
  final Color color;

  @override
  Widget build(BuildContext context) {
    return CustomPaint(
      size: Size.square(size),
      painter: _GitHubIconPainter(color),
    );
  }
}

class _DiscordIconPainter extends CustomPainter {
  const _DiscordIconPainter(this.color);

  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    // Source viewBox is 33x32 with logo centered around x = 0.5..32.5.
    final scaleX = size.width / 32;
    final scaleY = size.height / 32;
    canvas
      ..save()
      ..scale(scaleX, scaleY)
      ..translate(-0.5, 0);

    final path = Path()
      ..fillType = PathFillType.evenOdd
      ..moveTo(27.5928, 6.20817)
      ..cubicTo(25.5533, 5.27289, 23.3662, 4.58382, 21.0794, 4.18916)
      ..cubicTo(21.0378, 4.18154, 20.9962, 4.20057, 20.9747, 4.23864)
      ..cubicTo(20.6935, 4.73863, 20.3819, 5.3909, 20.1637, 5.90358)
      ..cubicTo(17.7042, 5.53558, 15.2573, 5.53558, 12.8481, 5.90358)
      ..cubicTo(12.6299, 5.37951, 12.307, 4.73863, 12.0245, 4.23864)
      ..cubicTo(12.003, 4.20184, 11.9614, 4.18281, 11.9198, 4.18916)
      ..cubicTo(9.63431, 4.58255, 7.44721, 5.27163, 5.40641, 6.20817)
      ..cubicTo(5.38874, 6.21578, 5.3736, 6.22848, 5.36355, 6.24497)
      ..cubicTo(1.21508, 12.439, 0.078646, 18.4809, 0.636144, 24.4478)
      ..cubicTo(0.638667, 24.477, 0.655064, 24.5049, 0.677768, 24.5227)
      ..cubicTo(3.41481, 26.5315, 6.06609, 27.7511, 8.66815, 28.5594)
      ..cubicTo(8.70979, 28.5721, 8.75392, 28.5569, 8.78042, 28.5226)
      ..cubicTo(9.39594, 27.6826, 9.94461, 26.7968, 10.4151, 25.8653)
      ..cubicTo(10.4428, 25.8107, 10.4163, 25.746, 10.3596, 25.7244)
      ..cubicTo(9.48927, 25.3945, 8.66058, 24.9922, 7.86343, 24.5354)
      ..cubicTo(7.80038, 24.4986, 7.79533, 24.4084, 7.85333, 24.3653)
      ..cubicTo(8.02108, 24.2397, 8.18888, 24.109, 8.34906, 23.977)
      ..cubicTo(8.37804, 23.9529, 8.41842, 23.9478, 8.45249, 23.963)
      ..cubicTo(13.6894, 26.3526, 19.359, 26.3526, 24.5341, 23.963)
      ..cubicTo(24.5682, 23.9465, 24.6086, 23.9516, 24.6388, 23.9757)
      ..cubicTo(24.799, 24.1077, 24.9668, 24.2397, 25.1358, 24.3653)
      ..cubicTo(25.1938, 24.4084, 25.19, 24.4986, 25.127, 24.5354)
      ..cubicTo(24.3298, 25.0011, 23.5011, 25.3945, 22.6296, 25.7232)
      ..cubicTo(22.5728, 25.7447, 22.5476, 25.8107, 22.5754, 25.8653)
      ..cubicTo(23.0559, 26.7955, 23.6046, 27.6812, 24.2087, 28.5213)
      ..cubicTo(24.234, 28.5569, 24.2794, 28.5721, 24.321, 28.5594)
      ..cubicTo(26.9357, 27.7511, 29.5869, 26.5315, 32.324, 24.5227)
      ..cubicTo(32.348, 24.5049, 32.3631, 24.4783, 32.3656, 24.4491)
      ..cubicTo(33.0328, 17.5506, 31.2481, 11.5584, 27.6344, 6.24623)
      ..cubicTo(27.6256, 6.22848, 27.6105, 6.21578, 27.5928, 6.20817)
      ..close()
      // Left eye cutout.
      ..moveTo(11.1971, 20.8146)
      ..cubicTo(9.62043, 20.8146, 8.32129, 19.3679, 8.32129, 17.5913)
      ..cubicTo(8.32129, 15.8146, 9.59523, 14.368, 11.1971, 14.368)
      ..cubicTo(12.8115, 14.368, 14.0981, 15.8273, 14.0729, 17.5913)
      ..cubicTo(14.0729, 19.3679, 12.7989, 20.8146, 11.1971, 20.8146)
      ..close()
      // Right eye cutout.
      ..moveTo(21.8299, 20.8146)
      ..cubicTo(20.2533, 20.8146, 18.9541, 19.3679, 18.9541, 17.5913)
      ..cubicTo(18.9541, 15.8146, 20.228, 14.368, 21.8299, 14.368)
      ..cubicTo(23.4444, 14.368, 24.7309, 15.8273, 24.7057, 17.5913)
      ..cubicTo(24.7057, 19.3679, 23.4444, 20.8146, 21.8299, 20.8146)
      ..close();

    canvas
      ..drawPath(path, Paint()..color = color)
      ..restore();
  }

  @override
  bool shouldRepaint(_DiscordIconPainter oldDelegate) => oldDelegate.color != color;
}

class _GitHubIconPainter extends CustomPainter {
  const _GitHubIconPainter(this.color);

  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final scaleX = size.width / 32;
    final scaleY = size.height / 32;
    canvas
      ..save()
      ..scale(scaleX, scaleY);

    final path = Path()
      ..moveTo(16.0001, 0)
      ..cubicTo(7.16466, 0, 0, 7.17472, 0, 16.0256)
      ..cubicTo(0, 23.1061, 4.58452, 29.1131, 10.9419, 31.2322)
      ..cubicTo(11.7415, 31.3805, 12.0351, 30.8845, 12.0351, 30.4613)
      ..cubicTo(12.0351, 30.0791, 12.0202, 28.8167, 12.0133, 27.4776)
      ..cubicTo(7.56209, 28.447, 6.62283, 25.5868, 6.62283, 25.5868)
      ..cubicTo(5.89499, 23.7345, 4.8463, 23.2419, 4.8463, 23.2419)
      ..cubicTo(3.39461, 22.2473, 4.95573, 22.2678, 4.95573, 22.2678)
      ..cubicTo(6.56242, 22.3808, 7.40842, 23.9192, 7.40842, 23.9192)
      ..cubicTo(8.83547, 26.3691, 11.1514, 25.6609, 12.0645, 25.2514)
      ..cubicTo(12.2081, 24.2156, 12.6227, 23.5087, 13.0803, 23.1085)
      ..cubicTo(9.52648, 22.7032, 5.7906, 21.3291, 5.7906, 15.1886)
      ..cubicTo(5.7906, 13.4389, 6.41563, 12.0094, 7.43916, 10.8871)
      ..cubicTo(7.27303, 10.4834, 6.72537, 8.85349, 7.59415, 6.64609)
      ..cubicTo(7.59415, 6.64609, 8.93774, 6.21539, 11.9953, 8.28877)
      ..cubicTo(13.2716, 7.9337, 14.6404, 7.75563, 16.0001, 7.74953)
      ..cubicTo(17.3599, 7.75563, 18.7297, 7.9337, 20.0084, 8.28877)
      ..cubicTo(23.0623, 6.21539, 24.404, 6.64609, 24.404, 6.64609)
      ..cubicTo(25.2749, 8.85349, 24.727, 10.4834, 24.5608, 10.8871)
      ..cubicTo(25.5868, 12.0094, 26.2075, 13.4389, 26.2075, 15.1886)
      ..cubicTo(26.2075, 21.3437, 22.4645, 22.699, 18.9017, 23.0957)
      ..cubicTo(19.4756, 23.593, 19.9869, 24.5683, 19.9869, 26.0634)
      ..cubicTo(19.9869, 28.2077, 19.9684, 29.9334, 19.9684, 30.4613)
      ..cubicTo(19.9684, 30.8877, 20.2564, 31.3874, 21.0674, 31.2301)
      ..cubicTo(27.4213, 29.1086, 32, 23.1037, 32, 16.0256)
      ..cubicTo(32, 7.17472, 24.8364, 0, 16.0001, 0)
      ..close();

    canvas
      ..drawPath(path, Paint()..color = color)
      ..restore();
  }

  @override
  bool shouldRepaint(_GitHubIconPainter oldDelegate) => oldDelegate.color != color;
}
