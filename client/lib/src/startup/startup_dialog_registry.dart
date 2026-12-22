import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:tshop/src/community/community_startup_dialog.dart';
import 'package:tshop/src/startup/startup_dialog.dart';

/// Ordered list of one-time startup dialogs registered in tShop (overridable
/// in tests).
///
/// Add future one-time startup dialogs here with a unique [StartupDialogEntry.id].
final startupDialogRegistryProvider = Provider<List<StartupDialogEntry>>(
  (ref) => <StartupDialogEntry>[
    communityStartupDialogEntry,
  ],
);
