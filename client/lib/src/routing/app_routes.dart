import 'package:go_router/go_router.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/catalog/catalog_models.dart';
import 'package:tshop/src/theme/widgets/tshop_chrome.dart';

/// Whether this instance owns the browser address bar.
final standaloneWebProvider = Provider<bool>((ref) => false);

/// Paths and top-level navigation helpers for the app router.
abstract final class AppRoutes {
  /// Default Browse destination path.
  static const home = '/';

  /// Library destination path.
  static const library = '/library';

  /// Settings destination path.
  static const settings = '/settings';

  /// Returns the top-level route path for [destination].
  static String forDestination(TshopDestination destination) => switch (destination) {
    TshopDestination.browse => home,
    TshopDestination.library => library,
    TshopDestination.settings => settings,
  };

  /// Navigates [context] to the top-level route for [destination].
  static void goToDestination(BuildContext context, TshopDestination destination) {
    context.go(forDestination(destination));
  }

  /// Package-scoped detail route for [packageName].
  static String detailByPackage(String packageName) => '/app/$packageName';

  /// Keep package routes for native builds, embedded demos and reserved paths.
  static String detail(CatalogEntry entry, {required bool standaloneWeb}) {
    if (standaloneWeb && entry.slug != 'library' && entry.slug != 'settings') {
      return '/${entry.slug}';
    }
    return detailByPackage(entry.packageName);
  }
}
