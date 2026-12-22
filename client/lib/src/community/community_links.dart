import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:url_launcher/url_launcher.dart';

/// Canonical Discord community invite redirect for tShop.
final Uri tshopDiscordUri = Uri.parse('https://tshop.dev/discord');

/// Canonical GitHub repository URL for tShop.
final Uri tshopGithubRepoUri = Uri.parse('https://github.com/tshop-app/tshop');

/// Canonical GitHub Issues tracker URL for tShop.
final Uri tshopGithubIssuesUri = Uri.parse('https://github.com/tshop-app/tshop/issues');

/// Canonical web form URL for suggesting a new app for tShop.
final Uri tshopSuggestAppUri = Uri.parse('https://tshop.dev/suggest');

/// Callback invoked when tShop opens an external URL in the system browser or
/// native handler.
typedef ExternalUrlLauncher = Future<bool> Function(Uri uri);

/// Provides the default external URL launcher (overridable in tests).
final externalUrlLauncherProvider = Provider<ExternalUrlLauncher>(
  (ref) => _defaultLaunchExternalUrl,
);

Future<bool> _defaultLaunchExternalUrl(Uri uri) {
  return launchUrl(uri, mode: LaunchMode.externalApplication);
}
