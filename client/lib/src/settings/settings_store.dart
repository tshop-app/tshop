import 'package:flutter/foundation.dart';
import 'package:tshop/src/settings/settings_store_stub.dart'
    if (dart.library.io) 'package:tshop/src/settings/settings_store_io.dart'
    as settings_impl;

/// Persisted user preferences for the tShop client.
@immutable
class UserSettings {
  /// Creates a [UserSettings] snapshot.
  const UserSettings({
    this.privacyMode = false,
    this.seenStartupDialogs = const <String>{},
    this.autoConfigEnabled = true,
    this.romsRootPath,
    this.romsVolumeId,
  });

  /// Parses [UserSettings] from decoded JSON, falling back to safe defaults for
  /// missing or malformed fields.
  factory UserSettings.fromJson(Map<String, dynamic> json) {
    final rawPrivacy = json['privacyMode'];
    final rawSeenDialogs = json['seenStartupDialogs'];
    final seenStartupDialogs = <String>{
      if (rawSeenDialogs is List<Object?>)
        for (final item in rawSeenDialogs)
          if (item is String && item.trim().isNotEmpty) item.trim(),
    };
    final rawAutoConfig = json['autoConfigEnabled'];
    final rawRomsRootPath = json['romsRootPath'];
    final rawRomsVolumeId = json['romsVolumeId'];
    final romsRootPath = rawRomsRootPath is String && rawRomsRootPath.trim().isNotEmpty ? rawRomsRootPath.trim() : null;
    final romsVolumeId = rawRomsVolumeId is String && rawRomsVolumeId.trim().isNotEmpty ? rawRomsVolumeId.trim() : null;
    return UserSettings(
      privacyMode: rawPrivacy is bool && rawPrivacy,
      seenStartupDialogs: Set<String>.unmodifiable(seenStartupDialogs),
      autoConfigEnabled: rawAutoConfig is! bool || rawAutoConfig,
      romsRootPath: romsRootPath,
      romsVolumeId: romsVolumeId,
    );
  }

  /// Whether Privacy Mode is enabled (`false` by default).
  ///
  /// When enabled, APK downloads fetch directly from each variant's upstream
  /// URL instead of tShop's download host and never fall back to tShop on
  /// failure.
  final bool privacyMode;

  /// Identifiers of one-time startup dialogs that have already been shown and
  /// dismissed so they are not displayed again.
  final Set<String> seenStartupDialogs;

  /// Whether post-install emulator auto-configuration is enabled (`true` by
  /// default on rooted devices).
  final bool autoConfigEnabled;

  /// POSIX path of the user-selected ROMs root folder, or `null` if unset.
  final String? romsRootPath;

  /// SAF storage volume identifier (`primary` or microSD UUID) matching
  /// [romsRootPath], or `null` if unset.
  final String? romsVolumeId;

  /// Returns a copy with updated fields.
  ///
  /// Pass [clearRomsFolder] as `true` to reset [romsRootPath] and
  /// [romsVolumeId] to `null`.
  UserSettings copyWith({
    bool? privacyMode,
    Set<String>? seenStartupDialogs,
    bool? autoConfigEnabled,
    String? romsRootPath,
    String? romsVolumeId,
    bool clearRomsFolder = false,
  }) {
    return UserSettings(
      privacyMode: privacyMode ?? this.privacyMode,
      seenStartupDialogs: seenStartupDialogs == null ? this.seenStartupDialogs : Set<String>.unmodifiable(seenStartupDialogs),
      autoConfigEnabled: autoConfigEnabled ?? this.autoConfigEnabled,
      romsRootPath: clearRomsFolder ? null : (romsRootPath ?? this.romsRootPath),
      romsVolumeId: clearRomsFolder ? null : (romsVolumeId ?? this.romsVolumeId),
    );
  }

  /// Serializes this settings snapshot to JSON.
  Map<String, Object> toJson() {
    final sortedSeenDialogs = seenStartupDialogs.toList()..sort();
    return <String, Object>{
      'privacyMode': privacyMode,
      if (sortedSeenDialogs.isNotEmpty) 'seenStartupDialogs': sortedSeenDialogs,
      'autoConfigEnabled': autoConfigEnabled,
      'romsRootPath': ?romsRootPath,
      'romsVolumeId': ?romsVolumeId,
    };
  }

  @override
  bool operator ==(Object other) {
    return identical(this, other) ||
        (other is UserSettings &&
            other.privacyMode == privacyMode &&
            setEquals(other.seenStartupDialogs, seenStartupDialogs) &&
            other.autoConfigEnabled == autoConfigEnabled &&
            other.romsRootPath == romsRootPath &&
            other.romsVolumeId == romsVolumeId);
  }

  @override
  int get hashCode => Object.hash(
    privacyMode,
    Object.hashAllUnordered(seenStartupDialogs),
    autoConfigEnabled,
    romsRootPath,
    romsVolumeId,
  );

  @override
  String toString() =>
      'UserSettings(privacyMode: $privacyMode, seenStartupDialogs: $seenStartupDialogs, '
      'autoConfigEnabled: $autoConfigEnabled, romsRootPath: $romsRootPath, romsVolumeId: $romsVolumeId)';
}

/// Persistence abstraction for [UserSettings].
abstract interface class SettingsStore {
  /// Reads the persisted [UserSettings], returning defaults if none exist.
  Future<UserSettings> read();

  /// Persists [settings], replacing any previously stored copy.
  Future<void> write(UserSettings settings);
}

/// Ephemeral in-memory [SettingsStore] used on web and in tests.
class InMemorySettingsStore implements SettingsStore {
  /// Creates an [InMemorySettingsStore] initialized with [initial].
  InMemorySettingsStore({UserSettings initial = const UserSettings()}) : _settings = initial;

  UserSettings _settings;

  /// Latest persisted snapshot held in memory.
  UserSettings get current => _settings;

  @override
  Future<UserSettings> read() async => _settings;

  @override
  Future<void> write(UserSettings settings) async {
    _settings = settings;
  }
}

/// Creates the platform-appropriate [SettingsStore].
///
/// Uses local app-support storage on native platforms and an in-memory store on
/// web.
SettingsStore createDefaultSettingsStore() => settings_impl.createPlatformSettingsStore();
