import 'dart:math' as math;

import 'package:flutter/painting.dart';
import 'package:tshop/src/catalog/catalog_models.dart';
import 'package:tshop/src/install/app_install_state.dart';
import 'package:tshop/src/theme/widgets/tshop_tile.dart';

/// Three-letter English month abbreviations indexed `0..11` for `DateTime.month - 1`.
const List<String> shortMonthNames = <String>[
  'Jan',
  'Feb',
  'Mar',
  'Apr',
  'May',
  'Jun',
  'Jul',
  'Aug',
  'Sep',
  'Oct',
  'Nov',
  'Dec',
];

const List<Color> _defaultTileBackdropColors = <Color>[
  Color(0xFF3A4152),
  Color(0xFF232733),
];

/// Maps [AppCatalogStatus] to the visual [TileStatus] rendered on `TshopTile`
/// and `TshopDetailTile`.
TileStatus tileStatusForCatalogStatus(AppCatalogStatus status) {
  return switch (status) {
    AppCatalogStatus.available || AppCatalogStatus.landing => TileStatus.available,
    AppCatalogStatus.installed => TileStatus.installed,
    AppCatalogStatus.updateAvailable => TileStatus.update,
    AppCatalogStatus.otherSource => TileStatus.otherSource,
    AppCatalogStatus.queued ||
    AppCatalogStatus.downloading ||
    AppCatalogStatus.verifying ||
    AppCatalogStatus.installing => TileStatus.downloading,
    AppCatalogStatus.awaitingConfirm => TileStatus.confirm,
    AppCatalogStatus.failed => TileStatus.failed,
  };
}

/// Computes the normalized `0.0..1.0` progress fill rendered on a busy tile.
double tileProgressForState(ResolvedAppState state) {
  return switch (state.status) {
    AppCatalogStatus.downloading => (state.activeTask?.progress ?? 0).clamp(
      0.0,
      1.0,
    ),
    AppCatalogStatus.verifying || AppCatalogStatus.installing || AppCatalogStatus.awaitingConfirm => 1.0,
    AppCatalogStatus.available ||
    AppCatalogStatus.landing ||
    AppCatalogStatus.installed ||
    AppCatalogStatus.updateAvailable ||
    AppCatalogStatus.otherSource ||
    AppCatalogStatus.queued ||
    AppCatalogStatus.failed => 0.0,
  };
}

/// Parses catalog [hexColors] and CSS [angleDegrees] into a [LinearGradient],
/// falling back to [fallbackColors] when no valid hex stop is present.
LinearGradient parseBackdropGradient(
  List<String> hexColors,
  double angleDegrees, {
  List<Color> fallbackColors = _defaultTileBackdropColors,
}) {
  final parsed = <Color>[
    for (final raw in hexColors) ?parseHexColor(raw),
  ];
  final colors = switch (parsed.length) {
    0 => fallbackColors,
    1 => <Color>[parsed.first, parsed.first],
    _ => parsed,
  };

  final radians = angleDegrees * math.pi / 180;
  final direction = Alignment(math.sin(radians), -math.cos(radians));
  return LinearGradient(begin: -direction, end: direction, colors: colors);
}

/// Converts [CatalogTile] backdrop hex colors and CSS angle into a
/// [LinearGradient] for `TshopTile`.
LinearGradient parseTileBackdrop(
  CatalogTile tile, {
  List<Color> fallbackColors = _defaultTileBackdropColors,
}) {
  return parseBackdropGradient(
    tile.backdropColors,
    tile.backdropAngle,
    fallbackColors: fallbackColors,
  );
}

/// Returns the lead backdrop color from [tile] for subtle ambient wallpaper
/// tinting, or `null` when no valid hex color is specified.
Color? parseTileAmbientTint(CatalogTile tile) {
  for (final raw in tile.backdropColors) {
    final color = parseHexColor(raw);
    if (color != null) {
      return color;
    }
  }
  return null;
}

/// Resolves machine-readable capability [tags] against catalog [definitions].
List<String> resolveCapabilityLabels(
  List<String> tags,
  List<CatalogCapabilityTag> definitions, {
  String locale = defaultCatalogLocale,
}) {
  if (tags.isEmpty) {
    return const <String>[];
  }
  if (definitions.isEmpty) {
    return List<String>.unmodifiable(tags);
  }
  final byTag = <String, String>{
    for (final def in definitions) def.tag: def.label.resolve(locale),
  };
  return List<String>.unmodifiable(<String>[
    for (final tag in tags) byTag[tag] ?? tag,
  ]);
}

/// Resolves the localized display label for [deprecatedCapabilityTag] against
/// catalog [definitions], falling back to `'Deprecated'`.
String resolveDeprecatedLabel(
  List<CatalogCapabilityTag> definitions, {
  String locale = defaultCatalogLocale,
}) {
  for (final def in definitions) {
    if (def.tag == deprecatedCapabilityTag) {
      final resolved = def.label.resolve(locale).trim();
      if (resolved.isNotEmpty) {
        return resolved;
      }
    }
  }
  return 'Deprecated';
}

/// Safely parses a CSS or Dart hex color string (`#RGB`, `#RRGGBB`,
/// `#AARRGGBB`, or `0x...`) into a [Color], returning `null` when malformed.
Color? parseHexColor(String value) {
  var hex = value.trim();
  if (hex.startsWith('#')) {
    hex = hex.substring(1);
  } else if (hex.startsWith('0x') || hex.startsWith('0X')) {
    hex = hex.substring(2);
  }
  if (hex.length == 3) {
    hex = '${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}';
  }
  if (hex.length == 6) {
    hex = 'FF$hex';
  }
  if (hex.length != 8) {
    return null;
  }
  final parsed = int.tryParse(hex, radix: 16);
  return parsed == null ? null : Color(parsed);
}
