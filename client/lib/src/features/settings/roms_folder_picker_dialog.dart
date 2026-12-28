import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show ImageFilter;

import 'package:flutter/services.dart';
import 'package:flutter_hooks/flutter_hooks.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/input/gamepad_action.dart';
import 'package:tshop/src/input/gamepad_scope.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/platform/app_services.dart';
import 'package:tshop/src/theme/tshop_tokens.dart';
import 'package:tshop/src/theme/widgets/focus_breath.dart';
import 'package:tshop/src/theme/widgets/pad_glyph.dart';
import 'package:tshop/src/theme/widgets/tshop_button.dart';
import 'package:tshop/src/theme/widgets/tshop_chip.dart';
import 'package:tshop/src/theme/widgets/tshop_chrome.dart';

const Color _scrimOverlayColor = Color(0x7A0A0E18);
const double _backdropBlurSigma = 6;
const double _maxDialogWidth = 540;
const double _dialogWidthFraction = 0.92;
const double _dialogMaxHeight = 420;
const double _focusScrollRevealPadding = 16;
const String _defaultNewFolderName = 'ROMs';

const BoxShadow _dialogLiftShadow = BoxShadow(
  color: Color(0x590A0E18),
  offset: Offset(0, 24),
  blurRadius: 60,
);

/// Recognized ES-DE system folder names and aliases (lowercase), matching
/// Android's `RomLayoutResolver` (`bios/` alone does not count as populated).
const Set<String> _recognizedRomFolderNames = <String>{
  'n3ds',
  '3ds',
  'nintendo 3ds',
  'nds',
  'ds',
  'nintendo ds',
  'gc',
  'gamecube',
  'ngc',
  'wii',
  'nintendo wii',
  'wiiu',
  'wii u',
  'nintendo wii u',
  'psx',
  'ps1',
  'playstation',
  'playstation 1',
  'ps2',
  'playstation 2',
  'ps3',
  'playstation 3',
  'psp',
  'playstation portable',
  'psvita',
  'vita',
  'ps vita',
  'dreamcast',
  'dc',
  'saturn',
  'sega saturn',
  'n64',
  'nintendo 64',
  'switch',
  'nswitch',
  'nintendo switch',
  'gba',
  'game boy advance',
  'gb',
  'game boy',
  'gbc',
  'game boy color',
  'nes',
  'fc',
  'famicom',
  'nintendo entertainment system',
  'snes',
  'sfc',
  'super famicom',
  'super nintendo',
  'genesis',
  'megadrive',
  'md',
  'sega genesis',
  'pico8',
  'pico-8',
  'arcade',
  'fbneo',
  'fba',
  'mame',
  'neogeo',
  'neo geo',
  'dos',
  'msdos',
  'pc',
  'amiga',
  'commodore amiga',
  'scummvm',
  'pcengine',
  'pce',
  'tg16',
  'turbografx-16',
  'pcenginecd',
  'pcecd',
  'tgcd',
  'turbografx-cd',
  'virtualboy',
  'vb',
  'virtual boy',
  'mastersystem',
  'sms',
  'master system',
  'gamegear',
  'gg',
  'game gear',
  'sega32x',
  '32x',
  'sega 32x',
  'segacd',
  'megacd',
  'sega cd',
  'atari2600',
  '2600',
  'atari 2600',
  '3do',
};

/// Result returned when the user confirms a ROMs folder in
/// [RomsFolderPickerDialog].
@immutable
final class SelectedRomsFolder {
  /// Creates a selected ROMs folder descriptor.
  const SelectedRomsFolder({
    required this.rootPath,
    required this.volumeId,
  });

  /// Absolute POSIX path to the chosen ROMs root directory.
  final String rootPath;

  /// SAF storage volume identifier (`primary` or microSD UUID).
  final String volumeId;

  @override
  bool operator ==(Object other) {
    return identical(this, other) || (other is SelectedRomsFolder && other.rootPath == rootPath && other.volumeId == volumeId);
  }

  @override
  int get hashCode => Object.hash(rootPath, volumeId);

  @override
  String toString() => 'SelectedRomsFolder(rootPath: $rootPath, volumeId: $volumeId)';
}

enum _PickerAction {
  useThisFolder,
  newFolder,
  up,
}

sealed class _PickerItem {
  const _PickerItem();
}

final class _SuggestedFolderItem extends _PickerItem {
  const _SuggestedFolderItem({
    required this.path,
    required this.volume,
  });

  final String path;
  final StorageVolumeInfo volume;
}

final class _VolumeItem extends _PickerItem {
  const _VolumeItem({required this.volume});

  final StorageVolumeInfo volume;
}

final class _ActionItem extends _PickerItem {
  const _ActionItem({
    required this.action,
    required this.title,
    this.subtitle,
  });

  final _PickerAction action;
  final String title;
  final String? subtitle;
}

final class _DirectoryItem extends _PickerItem {
  const _DirectoryItem({required this.entry});

  final DirectoryEntry entry;
}

final class _PendingEmptyFolder {
  const _PendingEmptyFolder({
    required this.rootPath,
    required this.volumeId,
  });

  final String rootPath;
  final String volumeId;
}

/// Opens the controller-native ROMs folder chooser modal and returns the
/// selected folder, or `null` if cancelled.
Future<SelectedRomsFolder?> showRomsFolderPickerDialog(
  BuildContext context,
  WidgetRef ref,
) {
  final services = ref.read(appServicesProvider);
  return showGeneralDialog<SelectedRomsFolder>(
    context: context,
    barrierLabel: 'Choose ROMs folder',
    barrierColor: Colors.transparent,
    transitionDuration: Duration.zero,
    pageBuilder: (dialogContext, animation, secondaryAnimation) {
      return RomsFolderPickerDialog(appServices: services);
    },
  );
}

/// Controller-first ROMs folder chooser supporting smart suggestions,
/// multi-volume directory browsing, folder creation, and empty-folder ES-DE
/// scaffolding.
class RomsFolderPickerDialog extends HookConsumerWidget {
  /// Creates a ROMs folder chooser dialog.
  const RomsFolderPickerDialog({
    super.key,
    this.appServices,
    this.onSelected,
    this.onCancel,
  });

  /// Optional [AppServices] override; defaults to [appServicesProvider].
  final AppServices? appServices;

  /// Optional selection callback; defaults to popping the active route with the
  /// [SelectedRomsFolder].
  final ValueChanged<SelectedRomsFolder>? onSelected;

  /// Optional cancel callback; defaults to popping the active route with
  /// `null`.
  final VoidCallback? onCancel;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final services = appServices ?? ref.watch<AppServices>(appServicesProvider);
    final talker = ref.watch(talkerProvider);
    final tokens = context.tshop;
    final textTheme = Theme.of(context).textTheme;

    final volumes = useState<List<StorageVolumeInfo>>(const <StorageVolumeInfo>[]);
    final isLoading = useState(true);
    final loadError = useState<String?>(null);
    final currentVolume = useState<StorageVolumeInfo?>(null);
    final currentPath = useState<String>('');
    final directories = useState<List<DirectoryEntry>>(const <DirectoryEntry>[]);
    final focusedIndex = useState(0);
    final isBusy = useState(false);

    final creatingFolder = useState(false);
    final pendingEmptyFolder = useState<_PendingEmptyFolder?>(null);
    final loadToken = useRef(0);
    final scrollController = useScrollController(keepScrollOffset: false);
    final rowKeys = useRef<List<GlobalKey>>(<GlobalKey>[]);

    void resetScroll() {
      if (scrollController.hasClients) {
        scrollController.jumpTo(0);
      }
    }

    void closeCancel() {
      if (onCancel != null) {
        onCancel!();
      } else {
        Navigator.of(context).pop();
      }
    }

    void completeSelection(SelectedRomsFolder folder) {
      if (onSelected != null) {
        onSelected!(folder);
      } else {
        Navigator.of(context).pop(folder);
      }
    }

    Future<void> loadVolumes() async {
      final token = ++loadToken.value;
      isLoading.value = true;
      loadError.value = null;
      try {
        final detected = await services.detectStorageVolumes();
        if (!context.mounted || loadToken.value != token) {
          return;
        }
        volumes.value = detected;
        focusedIndex.value = 0;
        resetScroll();
        isLoading.value = false;
      } on Object catch (error, stackTrace) {
        talker.warning('Failed to detect storage volumes', error, stackTrace);
        if (!context.mounted || loadToken.value != token) {
          return;
        }
        loadError.value = 'Could not read storage volumes.';
        isLoading.value = false;
      }
    }

    Future<void> loadDirectory(StorageVolumeInfo volume, String path) async {
      final token = ++loadToken.value;
      final normalized = _normalizePath(path);
      currentVolume.value = volume;
      currentPath.value = normalized;
      isLoading.value = true;
      loadError.value = null;
      try {
        final entries = await services.listDirectory(path: normalized);
        if (!context.mounted || loadToken.value != token) {
          return;
        }
        final sorted = List<DirectoryEntry>.of(entries)
          ..sort((a, b) {
            final lowerCompare = a.name.toLowerCase().compareTo(b.name.toLowerCase());
            return lowerCompare != 0 ? lowerCompare : a.name.compareTo(b.name);
          });
        directories.value = sorted;
        focusedIndex.value = 0;
        resetScroll();
        isLoading.value = false;
      } on Object catch (error, stackTrace) {
        talker.warning('Failed to list directory $normalized', error, stackTrace);
        if (!context.mounted || loadToken.value != token) {
          return;
        }
        directories.value = const <DirectoryEntry>[];
        loadError.value = 'Could not open $normalized.';
        focusedIndex.value = 0;
        resetScroll();
        isLoading.value = false;
      }
    }

    useEffect(() {
      unawaited(loadVolumes());
      return null;
    }, <Object>[services]);

    Future<void> confirmFolder({
      required String path,
      required String volumeId,
    }) async {
      if (isBusy.value) {
        return;
      }
      final normalizedPath = _normalizePath(path);
      isBusy.value = true;
      try {
        var children = const <DirectoryEntry>[];
        try {
          children = await services.listDirectory(path: normalizedPath);
        } on Object catch (error, stackTrace) {
          talker.warning('Failed to inspect selected ROMs folder $normalizedPath', error, stackTrace);
        }
        if (!context.mounted) {
          return;
        }
        final hasRecognized = children.any((entry) => _isRecognizedRomFolderName(entry.name));
        if (hasRecognized) {
          completeSelection(
            SelectedRomsFolder(rootPath: normalizedPath, volumeId: volumeId),
          );
          return;
        }
        pendingEmptyFolder.value = _PendingEmptyFolder(
          rootPath: normalizedPath,
          volumeId: volumeId,
        );
      } finally {
        if (context.mounted) {
          isBusy.value = false;
        }
      }
    }

    void navigateUp() {
      final volume = currentVolume.value;
      if (volume == null) {
        closeCancel();
        return;
      }
      final volumeRoot = _normalizePath(volume.rootPath);
      final activePath = _normalizePath(currentPath.value);
      if (activePath == volumeRoot) {
        currentVolume.value = null;
        currentPath.value = '';
        directories.value = const <DirectoryEntry>[];
        loadError.value = null;
        focusedIndex.value = 0;
        resetScroll();
        return;
      }
      final parent = _parentPathOf(activePath);
      if (parent == null || !parent.startsWith(volumeRoot)) {
        currentVolume.value = null;
        currentPath.value = '';
        directories.value = const <DirectoryEntry>[];
        loadError.value = null;
        focusedIndex.value = 0;
        resetScroll();
        return;
      }
      unawaited(loadDirectory(volume, parent));
    }

    Future<String?> createSubfolder(String name) async {
      final volume = currentVolume.value;
      if (volume == null) {
        return 'No storage volume selected.';
      }
      final trimmed = name.trim();
      final validationError = _validateNewFolderName(trimmed);
      if (validationError != null) {
        return validationError;
      }
      try {
        final createdPath = await services.createDirectory(
          parentPath: currentPath.value,
          name: trimmed,
        );
        if (!context.mounted) {
          return null;
        }
        creatingFolder.value = false;
        final nextPath = createdPath.trim().isNotEmpty ? createdPath.trim() : currentPath.value;
        unawaited(loadDirectory(volume, nextPath));
        return null;
      } on Object catch (error, stackTrace) {
        talker.warning('Failed to create folder $trimmed inside ${currentPath.value}', error, stackTrace);
        return 'Could not create folder "$trimmed".';
      }
    }

    final activeVolume = currentVolume.value;
    final items = <_PickerItem>[
      if (activeVolume == null) ...[
        for (final volume in volumes.value)
          for (final suggestedPath in volume.suggestedRomPaths) _SuggestedFolderItem(path: suggestedPath, volume: volume),
        for (final volume in volumes.value) _VolumeItem(volume: volume),
      ] else ...[
        _ActionItem(
          action: _PickerAction.useThisFolder,
          title: 'Use this folder',
          subtitle: currentPath.value,
        ),
        const _ActionItem(
          action: _PickerAction.newFolder,
          title: 'New folder',
          subtitle: 'Create a subfolder here',
        ),
        _ActionItem(
          action: _PickerAction.up,
          title: 'Up',
          subtitle: _normalizePath(currentPath.value) == _normalizePath(activeVolume.rootPath)
              ? 'Back to storage volumes'
              : (_parentPathOf(currentPath.value) ?? 'Back to storage volumes'),
        ),
        for (final entry in directories.value) _DirectoryItem(entry: entry),
      ],
    ];

    final effectiveFocus = items.isEmpty ? 0 : focusedIndex.value.clamp(0, items.length - 1);
    while (rowKeys.value.length < items.length) {
      rowKeys.value.add(GlobalKey());
    }

    void scrollItemIntoView(int index, {required int itemCount}) {
      if (index < 0 || index >= itemCount || index >= rowKeys.value.length) {
        return;
      }
      final rowContext = rowKeys.value[index].currentContext;
      final rowObject = rowContext?.findRenderObject();
      final scrollable = rowContext == null ? null : Scrollable.maybeOf(rowContext);
      if (rowContext == null || rowObject is! RenderBox || !rowObject.attached || scrollable == null) {
        return;
      }
      final viewportBox = scrollable.context.findRenderObject();
      if (viewportBox is! RenderBox || !viewportBox.attached) {
        return;
      }

      final position = scrollable.position;
      final duration = MediaQuery.disableAnimationsOf(rowContext) ? Duration.zero : const Duration(milliseconds: 140);

      void scrollTo(double target) {
        final clamped = target.clamp(position.minScrollExtent, position.maxScrollExtent);
        if ((clamped - position.pixels).abs() < 0.5 && !position.isScrollingNotifier.value) {
          return;
        }
        if (duration == Duration.zero) {
          position.jumpTo(clamped);
        } else {
          unawaited(position.animateTo(clamped, duration: duration, curve: Curves.easeOut));
        }
      }

      if (index == 0) {
        scrollTo(position.minScrollExtent);
        return;
      }
      if (index == itemCount - 1) {
        scrollTo(position.maxScrollExtent);
        return;
      }

      final topLeft = rowObject.localToGlobal(Offset.zero, ancestor: viewportBox);
      final topEdge = topLeft.dy;
      final bottomEdge = topEdge + rowObject.size.height;
      final viewportHeight = viewportBox.size.height;

      if (topEdge < _focusScrollRevealPadding) {
        position.ensureVisible(
          rowObject,
          alignment: 0.12,
          duration: duration,
          curve: Curves.easeOut,
        );
      } else if (bottomEdge > viewportHeight - _focusScrollRevealPadding) {
        position.ensureVisible(
          rowObject,
          alignment: 0.88,
          duration: duration,
          curve: Curves.easeOut,
        );
      } else if (position.isScrollingNotifier.value) {
        position.jumpTo(position.pixels);
      }
    }

    final showingSubDialog = pendingEmptyFolder.value != null || (creatingFolder.value && activeVolume != null);
    useEffect(() {
      if (!showingSubDialog && !isLoading.value && items.isNotEmpty) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (context.mounted) {
            scrollItemIntoView(effectiveFocus, itemCount: items.length);
          }
        });
      }
      return null;
    }, <Object>[showingSubDialog]);

    void activateItem(_PickerItem item) {
      switch (item) {
        case _SuggestedFolderItem(:final path, :final volume):
          unawaited(confirmFolder(path: path, volumeId: volume.volumeId));
        case _VolumeItem(:final volume):
          unawaited(loadDirectory(volume, volume.rootPath));
        case _ActionItem(:final action):
          switch (action) {
            case _PickerAction.useThisFolder:
              if (activeVolume != null) {
                unawaited(confirmFolder(path: currentPath.value, volumeId: activeVolume.volumeId));
              }
            case _PickerAction.newFolder:
              creatingFolder.value = true;
            case _PickerAction.up:
              navigateUp();
          }
        case _DirectoryItem(:final entry):
          if (activeVolume != null) {
            unawaited(loadDirectory(activeVolume, entry.path));
          }
      }
    }

    final pendingEmpty = pendingEmptyFolder.value;
    if (pendingEmpty != null) {
      return _EmptyRomsFolderDialog(
        folderPath: pendingEmpty.rootPath,
        isBusy: isBusy.value,
        onSetupFolders: () async {
          if (isBusy.value) {
            return;
          }
          isBusy.value = true;
          try {
            await services.scaffoldRomsFolder(romsRootPath: pendingEmpty.rootPath);
          } on Object catch (error, stackTrace) {
            talker.warning('Failed to scaffold ROMs folder ${pendingEmpty.rootPath}', error, stackTrace);
          } finally {
            if (context.mounted) {
              isBusy.value = false;
            }
          }
          if (context.mounted) {
            completeSelection(
              SelectedRomsFolder(
                rootPath: pendingEmpty.rootPath,
                volumeId: pendingEmpty.volumeId,
              ),
            );
          }
        },
        onLeaveEmpty: () {
          if (isBusy.value) {
            return;
          }
          completeSelection(
            SelectedRomsFolder(
              rootPath: pendingEmpty.rootPath,
              volumeId: pendingEmpty.volumeId,
            ),
          );
        },
        onCancel: () {
          if (!isBusy.value) {
            pendingEmptyFolder.value = null;
          }
        },
      );
    }

    if (creatingFolder.value && activeVolume != null) {
      return _CreateFolderDialog(
        parentPath: currentPath.value,
        onCreate: createSubfolder,
        onCancel: () => creatingFolder.value = false,
      );
    }

    void handleAction(GamepadAction action) {
      if (isBusy.value) {
        return;
      }
      switch (action) {
        case GamepadAction.up:
          if (items.isNotEmpty) {
            final next = math.max(0, effectiveFocus - 1);
            if (next != effectiveFocus) {
              focusedIndex.value = next;
              unawaited(HapticFeedback.selectionClick());
            } else {
              unawaited(HapticFeedback.lightImpact());
            }
            scrollItemIntoView(next, itemCount: items.length);
          }
        case GamepadAction.down:
          if (items.isNotEmpty) {
            final next = math.min(items.length - 1, effectiveFocus + 1);
            if (next != effectiveFocus) {
              focusedIndex.value = next;
              unawaited(HapticFeedback.selectionClick());
            } else {
              unawaited(HapticFeedback.lightImpact());
            }
            scrollItemIntoView(next, itemCount: items.length);
          }
        case GamepadAction.confirm:
          if (items.isNotEmpty) {
            unawaited(HapticFeedback.lightImpact());
            activateItem(items[effectiveFocus]);
          } else if (loadError.value != null) {
            if (activeVolume == null) {
              unawaited(loadVolumes());
            } else {
              unawaited(loadDirectory(activeVolume, currentPath.value));
            }
          } else {
            closeCancel();
          }
        case GamepadAction.back:
          if (activeVolume != null) {
            navigateUp();
          } else {
            closeCancel();
          }
        case GamepadAction.left:
        case GamepadAction.right:
        case GamepadAction.secondary:
        case GamepadAction.searchOrRetry:
        case GamepadAction.tabPrev:
        case GamepadAction.tabNext:
        case GamepadAction.menu:
          break;
      }
    }

    final confirmLabel = items.isEmpty
        ? null
        : switch (items[effectiveFocus]) {
            _SuggestedFolderItem() => 'Select',
            _VolumeItem() => 'Browse',
            _ActionItem(:final action) => switch (action) {
              _PickerAction.useThisFolder => 'Use folder',
              _PickerAction.newFolder => 'Create',
              _PickerAction.up => 'Up',
            },
            _DirectoryItem() => 'Open',
          };

    final backLabel = activeVolume != null ? 'Up' : 'Cancel';

    return TshopGamepadScope(
      onAction: handleAction,
      child: _DialogShell(
        semanticLabel: 'Choose ROMs folder',
        onBackdropTap: closeCancel,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 10,
          children: [
            Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 4,
              children: [
                Text(
                  activeVolume == null ? 'ROMS FOLDER' : activeVolume.label.toUpperCase(),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelMedium?.copyWith(
                    color: tokens.ink3,
                    fontWeight: FontWeight.w800,
                    letterSpacing: 0.48,
                  ),
                ),
                Text(
                  activeVolume == null ? 'Choose your ROMs folder' : currentPath.value,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.headlineSmall?.copyWith(
                    fontSize: activeVolume == null ? 20 : 16,
                    fontWeight: FontWeight.w900,
                    color: tokens.ink,
                  ),
                ),
              ],
            ),
            if (isLoading.value)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 28),
                child: Center(
                  child: Text(
                    'Scanning storage…',
                    style: textTheme.bodyMedium?.copyWith(color: tokens.ink2),
                  ),
                ),
              )
            else if (loadError.value != null && items.isEmpty)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 20),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: 10,
                  children: [
                    Text(
                      loadError.value!,
                      style: textTheme.bodyMedium?.copyWith(color: tokens.badInk),
                    ),
                    TshopButton(
                      label: 'Retry',
                      tone: TshopButtonTone.retry,
                      focused: true,
                      onPressed: () {
                        if (activeVolume == null) {
                          unawaited(loadVolumes());
                        } else {
                          unawaited(loadDirectory(activeVolume, currentPath.value));
                        }
                      },
                    ),
                  ],
                ),
              )
            else if (items.isEmpty)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 20),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: 12,
                  children: [
                    Text(
                      'No mounted storage volumes were found on this device.',
                      style: textTheme.bodyMedium?.copyWith(color: tokens.ink2),
                    ),
                    TshopButton(
                      label: 'Close',
                      tone: TshopButtonTone.quiet,
                      focused: true,
                      onPressed: closeCancel,
                    ),
                  ],
                ),
              )
            else
              Flexible(
                child: SingleChildScrollView(
                  controller: scrollController,
                  padding: const EdgeInsets.fromLTRB(10, 8, 10, 10),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    spacing: 2,
                    children: [
                      if (loadError.value != null)
                        Padding(
                          padding: const EdgeInsets.only(bottom: 6),
                          child: Text(
                            loadError.value!,
                            style: textTheme.bodySmall?.copyWith(color: tokens.badInk),
                          ),
                        ),
                      for (var i = 0; i < items.length; i++) ...[
                        if (i > 0)
                          Divider(
                            height: 1,
                            indent: 14,
                            endIndent: 14,
                            color: i == effectiveFocus || i - 1 == effectiveFocus ? Colors.transparent : tokens.hairline,
                          ),
                        _PickerRow(
                          key: rowKeys.value[i],
                          item: items[i],
                          focused: i == effectiveFocus,
                          onHover: () => focusedIndex.value = i,
                          onTap: () {
                            focusedIndex.value = i;
                            activateItem(items[i]);
                          },
                        ),
                      ],
                    ],
                  ),
                ),
              ),
            TshopLegend(
              left: <LegendItem>[
                if (items.length > 1) const LegendItem(button: PadButton.dpad, label: 'Move'),
                if (confirmLabel != null)
                  LegendItem(
                    button: PadButton.a,
                    label: confirmLabel,
                    onTap: () => activateItem(items[effectiveFocus]),
                  ),
              ],
              right: <LegendItem>[
                LegendItem(
                  button: PadButton.b,
                  label: backLabel,
                  onTap: activeVolume != null ? navigateUp : closeCancel,
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _EmptyRomsFolderDialog extends HookWidget {
  const _EmptyRomsFolderDialog({
    required this.folderPath,
    required this.isBusy,
    required this.onSetupFolders,
    required this.onLeaveEmpty,
    required this.onCancel,
  });

  final String folderPath;
  final bool isBusy;
  final Future<void> Function() onSetupFolders;
  final VoidCallback onLeaveEmpty;
  final VoidCallback onCancel;

  @override
  Widget build(BuildContext context) {
    final tokens = context.tshop;
    final textTheme = Theme.of(context).textTheme;
    // Focus starts on "Set up folders" (true).
    final setupFocused = useState(true);

    void handleAction(GamepadAction action) {
      if (isBusy) {
        return;
      }
      switch (action) {
        case GamepadAction.left:
          setupFocused.value = false;
        case GamepadAction.right:
          setupFocused.value = true;
        case GamepadAction.confirm:
          if (setupFocused.value) {
            unawaited(onSetupFolders());
          } else {
            onLeaveEmpty();
          }
        case GamepadAction.back:
          onCancel();
        case GamepadAction.up:
        case GamepadAction.down:
        case GamepadAction.secondary:
        case GamepadAction.searchOrRetry:
        case GamepadAction.tabPrev:
        case GamepadAction.tabNext:
        case GamepadAction.menu:
          break;
      }
    }

    return TshopGamepadScope(
      onAction: handleAction,
      child: _DialogShell(
        semanticLabel: 'Empty ROMs folder',
        onBackdropTap: isBusy ? null : onCancel,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 12,
          children: [
            Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 4,
              children: [
                Text(
                  'ROMS FOLDER',
                  style: textTheme.labelMedium?.copyWith(
                    color: tokens.ink3,
                    fontWeight: FontWeight.w800,
                    letterSpacing: 0.48,
                  ),
                ),
                Text(
                  'Empty ROMs folder',
                  style: textTheme.headlineSmall?.copyWith(
                    fontSize: 20,
                    fontWeight: FontWeight.w900,
                    color: tokens.ink,
                  ),
                ),
              ],
            ),
            Text(
              'You picked an empty ROMs folder — should tShop set up standard ROM folders for you?',
              style: textTheme.bodyMedium?.copyWith(
                color: tokens.ink2,
                height: 1.35,
              ),
            ),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
              decoration: BoxDecoration(
                color: tokens.chip,
                borderRadius: BorderRadius.circular(TshopMetrics.cardRadius),
              ),
              child: Text(
                folderPath,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: textTheme.bodySmall?.copyWith(
                  color: tokens.ink,
                  fontFamily: 'monospace',
                ),
              ),
            ),
            Wrap(
              alignment: WrapAlignment.end,
              spacing: 10,
              runSpacing: 8,
              children: [
                TshopButton(
                  label: 'Leave empty',
                  pad: !setupFocused.value ? PadButton.a : null,
                  tone: isBusy ? TshopButtonTone.disabled : TshopButtonTone.quiet,
                  focused: !setupFocused.value && !isBusy,
                  onPressed: isBusy
                      ? null
                      : () {
                          setupFocused.value = false;
                          onLeaveEmpty();
                        },
                ),
                TshopButton(
                  label: isBusy ? 'Setting up…' : 'Set up folders',
                  pad: setupFocused.value && !isBusy ? PadButton.a : null,
                  tone: isBusy ? TshopButtonTone.disabled : TshopButtonTone.primary,
                  focused: setupFocused.value && !isBusy,
                  onPressed: isBusy
                      ? null
                      : () {
                          setupFocused.value = true;
                          unawaited(onSetupFolders());
                        },
                ),
              ],
            ),
            TshopLegend(
              left: const <LegendItem>[
                LegendItem(button: PadButton.dpad, label: 'Choose'),
              ],
              right: <LegendItem>[
                LegendItem(
                  button: PadButton.b,
                  label: 'Back',
                  onTap: isBusy ? null : onCancel,
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _CreateFolderDialog extends HookWidget {
  const _CreateFolderDialog({
    required this.parentPath,
    required this.onCreate,
    required this.onCancel,
  });

  final String parentPath;
  final Future<String?> Function(String name) onCreate;
  final VoidCallback onCancel;

  @override
  Widget build(BuildContext context) {
    final tokens = context.tshop;
    final textTheme = Theme.of(context).textTheme;
    final controller = useTextEditingController(text: _defaultNewFolderName);
    final createFocused = useState(true);
    final isSubmitting = useState(false);
    final errorMessage = useState<String?>(null);

    Future<void> submit() async {
      if (isSubmitting.value) {
        return;
      }
      isSubmitting.value = true;
      errorMessage.value = null;
      final error = await onCreate(controller.text);
      if (context.mounted) {
        isSubmitting.value = false;
        if (error != null) {
          errorMessage.value = error;
        }
      }
    }

    void handleAction(GamepadAction action) {
      if (isSubmitting.value) {
        return;
      }
      switch (action) {
        case GamepadAction.left:
          createFocused.value = false;
        case GamepadAction.right:
          createFocused.value = true;
        case GamepadAction.confirm:
          if (createFocused.value) {
            unawaited(submit());
          } else {
            onCancel();
          }
        case GamepadAction.back:
          onCancel();
        case GamepadAction.up:
        case GamepadAction.down:
        case GamepadAction.secondary:
        case GamepadAction.searchOrRetry:
        case GamepadAction.tabPrev:
        case GamepadAction.tabNext:
        case GamepadAction.menu:
          break;
      }
    }

    return TshopGamepadScope(
      onAction: handleAction,
      child: _DialogShell(
        semanticLabel: 'New folder',
        onBackdropTap: isSubmitting.value ? null : onCancel,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: 12,
          children: [
            Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 4,
              children: [
                Text(
                  'NEW FOLDER',
                  style: textTheme.labelMedium?.copyWith(
                    color: tokens.ink3,
                    fontWeight: FontWeight.w800,
                    letterSpacing: 0.48,
                  ),
                ),
                Text(
                  'Create folder',
                  style: textTheme.headlineSmall?.copyWith(
                    fontSize: 20,
                    fontWeight: FontWeight.w900,
                    color: tokens.ink,
                  ),
                ),
                Text(
                  parentPath,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.bodySmall?.copyWith(color: tokens.ink2),
                ),
              ],
            ),
            TextField(
              controller: controller,
              enabled: !isSubmitting.value,
              textInputAction: TextInputAction.done,
              onSubmitted: (_) => unawaited(submit()),
              decoration: InputDecoration(
                labelText: 'Folder name',
                errorText: errorMessage.value,
                filled: true,
                fillColor: tokens.chip,
                border: OutlineInputBorder(
                  borderRadius: BorderRadius.circular(TshopMetrics.cardRadius),
                  borderSide: BorderSide(color: tokens.hairline),
                ),
              ),
            ),
            Wrap(
              alignment: WrapAlignment.end,
              spacing: 10,
              runSpacing: 8,
              children: [
                TshopButton(
                  label: 'Cancel',
                  pad: !createFocused.value ? PadButton.a : PadButton.b,
                  tone: isSubmitting.value ? TshopButtonTone.disabled : TshopButtonTone.quiet,
                  focused: !createFocused.value && !isSubmitting.value,
                  onPressed: isSubmitting.value
                      ? null
                      : () {
                          createFocused.value = false;
                          onCancel();
                        },
                ),
                TshopButton(
                  label: isSubmitting.value ? 'Creating…' : 'Create',
                  pad: createFocused.value && !isSubmitting.value ? PadButton.a : null,
                  tone: isSubmitting.value ? TshopButtonTone.disabled : TshopButtonTone.primary,
                  focused: createFocused.value && !isSubmitting.value,
                  onPressed: isSubmitting.value
                      ? null
                      : () {
                          createFocused.value = true;
                          unawaited(submit());
                        },
                ),
              ],
            ),
            TshopLegend(
              left: const <LegendItem>[
                LegendItem(button: PadButton.dpad, label: 'Choose'),
              ],
              right: <LegendItem>[
                LegendItem(
                  button: PadButton.b,
                  label: 'Cancel',
                  onTap: isSubmitting.value ? null : onCancel,
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _PickerRow extends StatelessWidget {
  const _PickerRow({
    required this.item,
    required this.focused,
    required this.onHover,
    required this.onTap,
    super.key,
  });

  final _PickerItem item;
  final bool focused;
  final VoidCallback onHover;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final tokens = context.tshop;
    final textTheme = Theme.of(context).textTheme;

    final String title;
    final String? subtitle;
    final Widget? trailing;

    switch (item) {
      case _SuggestedFolderItem(:final path, :final volume):
        title = path;
        subtitle = 'Suggested on ${volume.label}';
        trailing = const TshopChip('Suggested', tone: TshopChipTone.accent);
      case _VolumeItem(:final volume):
        title = volume.label;
        subtitle = volume.rootPath;
        trailing = TshopChip(volume.isRemovable ? 'SD card' : 'Internal');
      case _ActionItem(:final action, title: final label, subtitle: final note):
        title = label;
        subtitle = note;
        trailing = switch (action) {
          _PickerAction.useThisFolder => const TshopChip('Select', tone: TshopChipTone.good),
          _PickerAction.newFolder => const TshopChip('+'),
          _PickerAction.up => Text('↑', style: textTheme.labelMedium?.copyWith(color: tokens.ink2)),
        };
      case _DirectoryItem(:final entry):
        title = entry.name;
        subtitle = entry.hasRecognizedRomSubfolders ? 'Contains ROM folders' : null;
        trailing = Row(
          mainAxisSize: MainAxisSize.min,
          spacing: 6,
          children: [
            if (entry.hasRecognizedRomSubfolders) const TshopChip('ROMs', tone: TshopChipTone.good),
            Text('›', style: textTheme.titleMedium?.copyWith(color: tokens.ink3)),
          ],
        );
    }

    return Semantics(
      button: true,
      selected: focused,
      label: title,
      child: MouseRegion(
        cursor: SystemMouseCursors.click,
        onEnter: (_) => onHover(),
        child: TshopLift(
          focused: focused,
          onTap: onTap,
          radius: BorderRadius.circular(TshopMetrics.cardRadius),
          scale: 1.01,
          shadow: const <BoxShadow>[],
          child: Container(
            constraints: const BoxConstraints(minHeight: 48),
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
            decoration: BoxDecoration(
              color: focused ? tokens.card : Colors.transparent,
              borderRadius: BorderRadius.circular(TshopMetrics.cardRadius),
            ),
            child: Row(
              spacing: 12,
              children: [
                Expanded(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    spacing: 2,
                    children: [
                      Text(
                        title,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: textTheme.titleSmall?.copyWith(color: tokens.ink),
                      ),
                      if (subtitle != null)
                        Text(
                          subtitle,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: textTheme.bodySmall?.copyWith(
                            color: tokens.ink2,
                            height: 1.25,
                          ),
                        ),
                    ],
                  ),
                ),
                trailing,
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _DialogShell extends StatelessWidget {
  const _DialogShell({
    required this.semanticLabel,
    required this.child,
    this.onBackdropTap,
  });

  final String semanticLabel;
  final Widget child;
  final VoidCallback? onBackdropTap;

  @override
  Widget build(BuildContext context) {
    final tokens = context.tshop;
    final viewportWidth = MediaQuery.sizeOf(context).width;
    final cardWidth = math.min(_maxDialogWidth, viewportWidth * _dialogWidthFraction);

    return Material(
      type: MaterialType.transparency,
      child: Semantics(
        scopesRoute: true,
        explicitChildNodes: true,
        namesRoute: true,
        label: semanticLabel,
        child: Stack(
          fit: StackFit.expand,
          children: [
            GestureDetector(
              onTap: onBackdropTap,
              behavior: HitTestBehavior.opaque,
              child: BackdropFilter(
                filter: ImageFilter.blur(
                  sigmaX: _backdropBlurSigma,
                  sigmaY: _backdropBlurSigma,
                ),
                child: const ColoredBox(color: _scrimOverlayColor),
              ),
            ),
            SafeArea(
              child: Center(
                child: GestureDetector(
                  onTap: () {},
                  child: Container(
                    width: cardWidth,
                    constraints: const BoxConstraints(maxHeight: _dialogMaxHeight),
                    padding: const EdgeInsets.fromLTRB(18, 16, 18, 10),
                    decoration: BoxDecoration(
                      color: tokens.card,
                      borderRadius: BorderRadius.circular(TshopMetrics.shelfRadius),
                      boxShadow: <BoxShadow>[
                        ...tokens.cardShadow,
                        _dialogLiftShadow,
                      ],
                    ),
                    child: child,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

bool _isRecognizedRomFolderName(String name) {
  return _recognizedRomFolderNames.contains(name.trim().toLowerCase());
}

String _normalizePath(String path) {
  final collapsed = path.trim().replaceAll(RegExp('/+'), '/');
  if (collapsed.length > 1 && collapsed.endsWith('/')) {
    return collapsed.substring(0, collapsed.length - 1);
  }
  return collapsed;
}

String? _parentPathOf(String path) {
  final normalized = _normalizePath(path);
  final slashIndex = normalized.lastIndexOf('/');
  if (slashIndex <= 0) {
    return null;
  }
  return normalized.substring(0, slashIndex);
}

String? _validateNewFolderName(String name) {
  if (name.isEmpty) {
    return 'Enter a folder name.';
  }
  if (name == '.' || name == '..') {
    return 'Choose a different folder name.';
  }
  if (name.contains('/') || name.contains(r'\')) {
    return 'Folder name cannot contain slashes.';
  }
  return null;
}
