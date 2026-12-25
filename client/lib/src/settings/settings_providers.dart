import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/settings/settings_store.dart';

/// Immutable snapshot of post-install emulator auto-configuration preferences.
@immutable
final class AutoConfigSettings {
  /// Creates an [AutoConfigSettings] snapshot.
  const AutoConfigSettings({
    this.autoConfigEnabled = true,
    this.romsRootPath,
    this.romsVolumeId,
  });

  /// Creates an [AutoConfigSettings] snapshot from [UserSettings].
  factory AutoConfigSettings.fromUserSettings(UserSettings settings) {
    return AutoConfigSettings(
      autoConfigEnabled: settings.autoConfigEnabled,
      romsRootPath: settings.romsRootPath,
      romsVolumeId: settings.romsVolumeId,
    );
  }

  /// Whether supported emulators are configured after a fresh install.
  final bool autoConfigEnabled;

  /// POSIX path of the user-selected ROMs folder, or `null` if not set.
  final String? romsRootPath;

  /// SAF volume identifier (`primary` or microSD UUID) matching [romsRootPath].
  final String? romsVolumeId;

  /// Returns a copy with updated fields.
  AutoConfigSettings copyWith({
    bool? autoConfigEnabled,
    String? romsRootPath,
    String? romsVolumeId,
    bool clearRomsFolder = false,
  }) {
    return AutoConfigSettings(
      autoConfigEnabled: autoConfigEnabled ?? this.autoConfigEnabled,
      romsRootPath: clearRomsFolder ? null : (romsRootPath ?? this.romsRootPath),
      romsVolumeId: clearRomsFolder ? null : (romsVolumeId ?? this.romsVolumeId),
    );
  }

  @override
  bool operator ==(Object other) {
    return identical(this, other) ||
        (other is AutoConfigSettings &&
            other.autoConfigEnabled == autoConfigEnabled &&
            other.romsRootPath == romsRootPath &&
            other.romsVolumeId == romsVolumeId);
  }

  @override
  int get hashCode => Object.hash(autoConfigEnabled, romsRootPath, romsVolumeId);

  @override
  String toString() =>
      'AutoConfigSettings(autoConfigEnabled: $autoConfigEnabled, '
      'romsRootPath: $romsRootPath, romsVolumeId: $romsVolumeId)';
}

/// Platform-appropriate [SettingsStore] (overridable in tests).
final settingsStoreProvider = Provider<SettingsStore>(
  (ref) => createDefaultSettingsStore(),
);

/// Optional pre-loaded [UserSettings] injected during app startup so
/// synchronous providers reflect persisted preferences on the first frame.
final initialUserSettingsProvider = Provider<UserSettings?>((ref) => null);

/// Manages the Privacy Mode setting controlling whether APK downloads fetch
/// directly from upstream URLs instead of tShop's counted download host.
class PrivacyModeNotifier extends Notifier<bool> {
  Future<void>? _hydrationFuture;
  Future<void> _persistChain = Future<void>.value();
  bool _userUpdated = false;

  @override
  bool build() {
    _userUpdated = false;
    _persistChain = Future<void>.value();

    final initial = ref.watch(initialUserSettingsProvider);
    if (initial != null) {
      _hydrationFuture = null;
      return initial.privacyMode;
    }

    final store = ref.watch(settingsStoreProvider);
    _hydrationFuture = _hydrate(store);
    return false;
  }

  /// Waits for any in-flight startup hydration and returns the effective
  /// Privacy Mode setting.
  Future<bool> readEffective() async {
    final pending = _hydrationFuture;
    if (pending != null) {
      await pending;
    }
    return state;
  }

  /// Waits for any queued persistence writes to finish.
  Future<void> flushPersistence() => _persistChain;

  /// Updates whether Privacy Mode is enabled and persists the change.
  void setEnabled({required bool enabled}) {
    _userUpdated = true;
    if (state == enabled) {
      return;
    }
    state = enabled;
    _enqueuePersist(enabled);
  }

  /// Toggles Privacy Mode and persists the updated value.
  void toggle() => setEnabled(enabled: !state);

  Future<void> _hydrate(SettingsStore store) async {
    try {
      final persisted = await store.read();
      if (!ref.mounted || _userUpdated) {
        return;
      }
      if (state != persisted.privacyMode) {
        state = persisted.privacyMode;
      }
    } on Object catch (error, stackTrace) {
      if (ref.mounted) {
        ref.read(talkerProvider).warning('Failed to read persisted Privacy Mode setting', error, stackTrace);
      }
    }
  }

  void _enqueuePersist(bool enabled) {
    final store = ref.read(settingsStoreProvider);
    _persistChain = _persistChain.then((_) async {
      try {
        final existing = await store.read();
        await store.write(existing.copyWith(privacyMode: enabled));
      } on Object catch (error, stackTrace) {
        if (ref.mounted) {
          ref.read(talkerProvider).warning('Failed to persist Privacy Mode setting', error, stackTrace);
        }
      }
    });
    unawaited(_persistChain);
  }
}

/// Manages emulator auto-configuration preferences and selected ROMs folder.
class AutoConfigSettingsNotifier extends Notifier<AutoConfigSettings> {
  Future<void>? _hydrationFuture;
  Future<void> _persistChain = Future<void>.value();
  bool _userUpdated = false;

  @override
  AutoConfigSettings build() {
    _userUpdated = false;
    _persistChain = Future<void>.value();

    final initial = ref.watch(initialUserSettingsProvider);
    if (initial != null) {
      _hydrationFuture = null;
      return AutoConfigSettings.fromUserSettings(initial);
    }

    final store = ref.watch(settingsStoreProvider);
    _hydrationFuture = _hydrate(store);
    return const AutoConfigSettings();
  }

  /// Waits for any in-flight startup hydration and returns the effective
  /// auto-configuration settings.
  Future<AutoConfigSettings> readEffective() async {
    final pending = _hydrationFuture;
    if (pending != null) {
      await pending;
    }
    return state;
  }

  /// Waits for any queued persistence writes to finish.
  Future<void> flushPersistence() => _persistChain;

  /// Updates whether post-install auto-configuration is enabled and persists
  /// the change.
  Future<void> setAutoConfigEnabled(bool enabled) {
    _userUpdated = true;
    if (state.autoConfigEnabled == enabled) {
      return _persistChain;
    }
    state = state.copyWith(autoConfigEnabled: enabled);
    return _enqueuePersist(
      (existing) => existing.copyWith(autoConfigEnabled: enabled),
      description: 'auto-configuration toggle',
    );
  }

  /// Persists the chosen ROMs root path and SAF volume identifier.
  Future<void> setRomsFolder({
    required String rootPath,
    required String volumeId,
  }) {
    final normalizedRoot = rootPath.trim();
    final normalizedVolume = volumeId.trim();
    if (normalizedRoot.isEmpty || normalizedVolume.isEmpty) {
      return _persistChain;
    }
    _userUpdated = true;
    if (state.romsRootPath == normalizedRoot && state.romsVolumeId == normalizedVolume) {
      return _persistChain;
    }
    state = state.copyWith(
      romsRootPath: normalizedRoot,
      romsVolumeId: normalizedVolume,
    );
    return _enqueuePersist(
      (existing) => existing.copyWith(
        romsRootPath: normalizedRoot,
        romsVolumeId: normalizedVolume,
      ),
      description: 'ROMs folder',
    );
  }

  /// Clears the saved ROMs folder path and SAF volume identifier.
  Future<void> clearRomsFolder() {
    _userUpdated = true;
    if (state.romsRootPath == null && state.romsVolumeId == null) {
      return _persistChain;
    }
    state = state.copyWith(clearRomsFolder: true);
    return _enqueuePersist(
      (existing) => existing.copyWith(clearRomsFolder: true),
      description: 'cleared ROMs folder',
    );
  }

  Future<void> _hydrate(SettingsStore store) async {
    try {
      final persisted = await store.read();
      if (!ref.mounted || _userUpdated) {
        return;
      }
      final hydrated = AutoConfigSettings.fromUserSettings(persisted);
      if (state != hydrated) {
        state = hydrated;
      }
    } on Object catch (error, stackTrace) {
      if (ref.mounted) {
        ref.read(talkerProvider).warning('Failed to read persisted auto-configuration settings', error, stackTrace);
      }
    }
  }

  Future<void> _enqueuePersist(
    UserSettings Function(UserSettings existing) transform, {
    required String description,
  }) {
    final store = ref.read(settingsStoreProvider);
    final next = _persistChain.then((_) async {
      try {
        final existing = await store.read();
        await store.write(transform(existing));
      } on Object catch (error, stackTrace) {
        if (ref.mounted) {
          ref.read(talkerProvider).warning('Failed to persist $description setting', error, stackTrace);
        }
      }
    });
    _persistChain = next;
    unawaited(next);
    return next;
  }
}

/// Whether Privacy Mode is enabled (`false` by default).
final privacyModeProvider = NotifierProvider<PrivacyModeNotifier, bool>(
  PrivacyModeNotifier.new,
);

/// Post-install emulator auto-configuration preferences and selected ROMs
/// folder.
final autoConfigSettingsProvider = NotifierProvider<AutoConfigSettingsNotifier, AutoConfigSettings>(
  AutoConfigSettingsNotifier.new,
);
