import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:tshop/src/catalog/catalog_models.dart';

/// Whether this instance owns the browser address bar.
final standaloneWebProvider = Provider<bool>((ref) => false);

/// Paths for the app router.
abstract final class AppRoutes {
  /// Default Browse destination path.
  static const home = '/';

  /// Keep package routes for native builds, embedded demos and reserved paths.
  static String detail(CatalogEntry entry, {required bool standaloneWeb}) {
    if (standaloneWeb && entry.slug != 'library' && entry.slug != 'settings') {
      return '/${entry.slug}';
    }
    return '/app/${entry.packageName}';
  }
}
