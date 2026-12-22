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
    return UserSettings(
      privacyMode: rawPrivacy is bool && rawPrivacy,
      seenStartupDialogs: Set<String>.unmodifiable(seenStartupDialogs),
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

  /// Returns a copy with updated fields.
  UserSettings copyWith({
    bool? privacyMode,
    Set<String>? seenStartupDialogs,
  }) {
    return UserSettings(
      privacyMode: privacyMode ?? this.privacyMode,
      seenStartupDialogs: seenStartupDialogs == null ? this.seenStartupDialogs : Set<String>.unmodifiable(seenStartupDialogs),
    );
  }

  /// Serializes this settings snapshot to JSON.
  Map<String, Object> toJson() {
    final sortedSeenDialogs = seenStartupDialogs.toList()..sort();
    return <String, Object>{
      'privacyMode': privacyMode,
      if (sortedSeenDialogs.isNotEmpty) 'seenStartupDialogs': sortedSeenDialogs,
    };
  }

  @override
  bool operator ==(Object other) {
    return identical(this, other) ||
        (other is UserSettings && other.privacyMode == privacyMode && setEquals(other.seenStartupDialogs, seenStartupDialogs));
  }

  @override
  int get hashCode => Object.hash(
    privacyMode,
    Object.hashAllUnordered(seenStartupDialogs),
  );

  @override
  String toString() => 'UserSettings(privacyMode: $privacyMode, seenStartupDialogs: $seenStartupDialogs)';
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
