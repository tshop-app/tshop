import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/crash/crash_reporter.dart';
import 'package:tshop/src/input/gamepad_scope.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/settings/settings_providers.dart';
import 'package:tshop/src/settings/settings_store.dart';

/// Builds a one-time startup dialog widget, passing [dismiss] to close the
/// dialog and persist that it has been shown.
typedef StartupDialogBuilder = Widget Function(BuildContext context, VoidCallback dismiss);

/// Optional predicate deciding whether a [StartupDialogEntry] is eligible to
/// be shown in the current environment/session.
///
/// Returning `false` skips the dialog without marking it as seen.
typedef StartupDialogPredicate = bool Function(WidgetRef ref);

/// Descriptor for a one-time dialog shown on app startup.
@immutable
final class StartupDialogEntry {
  /// Creates a startup dialog registration.
  ///
  /// [id] must be a stable, unique persistence key. Renaming [id] causes the
  /// dialog to be shown again to existing users.
  const StartupDialogEntry({
    required this.id,
    required this.builder,
    this.shouldShow,
  });

  /// Stable unique identifier persisted in [UserSettings.seenStartupDialogs].
  final String id;

  /// Builds the dialog widget when this entry is active.
  final StartupDialogBuilder builder;

  /// Optional eligibility check evaluated before showing this dialog.
  final StartupDialogPredicate? shouldShow;
}

/// Immutable state tracking which one-time startup dialogs have been seen.
@immutable
final class StartupDialogsState {
  /// Creates a [StartupDialogsState] snapshot.
  const StartupDialogsState({
    this.seenIds = const <String>{},
    this.isHydrated = false,
  });

  /// Dialog IDs already shown and dismissed.
  final Set<String> seenIds;

  /// Whether persisted settings have finished loading.
  ///
  /// [StartupDialogOverlay] waits until this is `true` so already-seen dialogs
  /// never flash on launch before disk hydration completes.
  final bool isHydrated;

  /// Returns `true` if [dialogId] has already been seen.
  bool hasSeen(String dialogId) => seenIds.contains(dialogId);

  /// Returns a copy with updated fields.
  StartupDialogsState copyWith({
    Set<String>? seenIds,
    bool? isHydrated,
  }) {
    return StartupDialogsState(
      seenIds: seenIds == null ? this.seenIds : Set<String>.unmodifiable(seenIds),
      isHydrated: isHydrated ?? this.isHydrated,
    );
  }

  @override
  bool operator ==(Object other) {
    return identical(this, other) || (other is StartupDialogsState && other.isHydrated == isHydrated && setEquals(other.seenIds, seenIds));
  }

  @override
  int get hashCode => Object.hash(
    isHydrated,
    Object.hashAllUnordered(seenIds),
  );

  @override
  String toString() => 'StartupDialogsState(isHydrated: $isHydrated, seenIds: $seenIds)';
}

/// Overlay host that displays the first unseen eligible [StartupDialogEntry]
/// from [entries] above [child], pausing background gamepad and pointer input
/// until dismissed.
///
/// Yields automatically while [crashReportControllerProvider] has an active
/// crash prompt so voluntary crash reporting always takes priority.
class StartupDialogOverlay extends ConsumerWidget {
  /// Creates an overlay host rendering [child] beneath any active startup
  /// dialog from [entries].
  const StartupDialogOverlay({
    required this.entries,
    required this.child,
    super.key,
  });

  /// Ordered startup dialogs to consider on launch.
  final List<StartupDialogEntry> entries;

  /// Main app subtree rendered underneath any active startup dialog.
  final Widget child;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final startupState = ref.watch(startupDialogsProvider);
    final crashVisible = ref.watch(
      crashReportControllerProvider.select((state) => state.isVisible),
    );

    StartupDialogEntry? activeEntry;
    if (startupState.isHydrated && !crashVisible) {
      for (final entry in entries) {
        if (startupState.hasSeen(entry.id)) {
          continue;
        }
        final eligible = entry.shouldShow?.call(ref) ?? true;
        if (eligible) {
          activeEntry = entry;
          break;
        }
      }
    }

    final hasActiveDialog = activeEntry != null;
    final notifier = ref.read(startupDialogsProvider.notifier);

    return Stack(
      fit: StackFit.expand,
      children: [
        TshopGamepadSuppression(
          suppressed: hasActiveDialog,
          child: IgnorePointer(
            ignoring: hasActiveDialog,
            child: ExcludeSemantics(
              excluding: hasActiveDialog,
              child: child,
            ),
          ),
        ),
        if (activeEntry != null)
          KeyedSubtree(
            key: ValueKey<String>('startup-dialog-${activeEntry.id}'),
            child: activeEntry.builder(
              context,
              () => unawaited(notifier.dismiss(activeEntry!.id)),
            ),
          ),
      ],
    );
  }
}

/// Manages one-time startup dialog dismissal state and persists seen IDs to
/// [SettingsStore].
class StartupDialogsNotifier extends Notifier<StartupDialogsState> {
  Future<void>? _hydrationFuture;
  Future<void> _persistChain = Future<void>.value();

  @override
  StartupDialogsState build() {
    _persistChain = Future<void>.value();

    final initial = ref.watch(initialUserSettingsProvider);
    if (initial != null) {
      _hydrationFuture = null;
      return StartupDialogsState(
        seenIds: initial.seenStartupDialogs,
        isHydrated: true,
      );
    }

    final store = ref.watch(settingsStoreProvider);
    _hydrationFuture = _hydrate(store);
    return const StartupDialogsState();
  }

  /// Waits for any in-flight startup hydration and returns the effective state.
  Future<StartupDialogsState> readEffective() async {
    final pending = _hydrationFuture;
    if (pending != null) {
      await pending;
    }
    return state;
  }

  /// Waits for any queued persistence writes to finish.
  Future<void> flushPersistence() => _persistChain;

  /// Marks [dialogId] as seen immediately and persists it to [SettingsStore].
  Future<void> dismiss(String dialogId) {
    final normalized = dialogId.trim();
    if (normalized.isEmpty || state.seenIds.contains(normalized)) {
      return _persistChain;
    }

    final updated = Set<String>.unmodifiable(<String>{
      ...state.seenIds,
      normalized,
    });
    state = state.copyWith(seenIds: updated);
    return _enqueuePersist(normalized);
  }

  Future<void> _hydrate(SettingsStore store) async {
    try {
      final persisted = await store.read();
      if (!ref.mounted) {
        return;
      }
      final merged = Set<String>.unmodifiable(<String>{
        ...persisted.seenStartupDialogs,
        ...state.seenIds,
      });
      state = StartupDialogsState(
        seenIds: merged,
        isHydrated: true,
      );
    } on Object catch (error, stackTrace) {
      if (ref.mounted) {
        ref.read(talkerProvider).warning('Failed to read persisted startup dialog state', error, stackTrace);
        state = state.copyWith(isHydrated: true);
      }
    }
  }

  Future<void> _enqueuePersist(String dialogId) {
    final store = ref.read(settingsStoreProvider);
    final pendingHydration = _hydrationFuture;
    final next = _persistChain.then((_) async {
      try {
        if (pendingHydration != null) {
          await pendingHydration;
        }
        final existing = await store.read();
        final merged = <String>{
          ...existing.seenStartupDialogs,
          if (ref.mounted) ...state.seenIds,
          dialogId,
        };
        await store.write(existing.copyWith(seenStartupDialogs: merged));
      } on Object catch (error, stackTrace) {
        if (ref.mounted) {
          ref.read(talkerProvider).warning('Failed to persist startup dialog dismissal for "$dialogId"', error, stackTrace);
        }
      }
    });
    _persistChain = next;
    unawaited(next);
    return next;
  }
}

/// Tracks which one-time startup dialogs have already been shown.
final startupDialogsProvider = NotifierProvider<StartupDialogsNotifier, StartupDialogsState>(
  StartupDialogsNotifier.new,
);
