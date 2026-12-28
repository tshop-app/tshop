import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:path_provider/path_provider.dart';
import 'package:tshop/src/catalog/catalog_provider.dart';
import 'package:tshop/src/install/install_queue_provider.dart';
import 'package:tshop/src/logging/app_talker.dart';
import 'package:tshop/src/platform/app_services.dart';
import 'package:tshop/src/settings/settings_providers.dart';
import 'package:tshop/src/settings/settings_store.dart';

// Debug-only batch entry point for rooted test devices. See autoconfig_smoke.md.
Future<void> main() async {
  if (!kDebugMode || !Platform.isAndroid) throw UnsupportedError('Android debug only');
  WidgetsFlutterBinding.ensureInitialized();
  final talker = createAppTalker();
  final store = createDefaultSettingsStore();
  final container = ProviderContainer(
    overrides: [
      talkerProvider.overrideWithValue(talker),
      appServicesProvider.overrideWithValue(bindAppServices(talker: talker)),
      settingsStoreProvider.overrideWithValue(store),
      initialUserSettingsProvider.overrideWithValue(await store.read()),
    ],
  );
  runApp(
    UncontrolledProviderScope(
      container: container,
      child: const ColoredBox(color: Color(0xff183043)),
    ),
  );
  final directory = await getApplicationSupportDirectory();
  final job = File.fromUri(directory.uri.resolve('smoke.txt'));
  if (!job.existsSync()) {
    talker.warning('Smoke: missing ${job.path}');
    return;
  }
  final lines = await job.readAsLines();
  if (lines.length < 3 || lines.any((line) => line.trim().isEmpty)) {
    throw const FormatException('Expected ROM path, volume ID and package names');
  }
  await job.delete();
  final settings = container.read(autoConfigSettingsProvider.notifier);
  await settings.setAutoConfigEnabled(true);
  await settings.setRomsFolder(rootPath: lines[0], volumeId: lines[1]);
  final catalog = (await container.read(catalogProvider.future)).catalog;
  final queue = container.read(installQueueProvider.notifier);
  for (final package in lines.skip(2)) {
    final entry = catalog.entries.where((e) => e.packageName == package).firstOrNull;
    if (entry == null) {
      talker.warning('Smoke: not in catalog: $package');
      continue;
    }
    await queue.enqueueInstall(entry, privacyMode: true);
  }
  while (container.read(installQueueProvider).hasActiveWork) {
    await Future<void>.delayed(const Duration(seconds: 1));
  }
  for (final task in container.read(installQueueProvider).orderedTasks) {
    talker.warning('Smoke: ${task.packageName} ${task.stage} ${task.errorMessage}');
  }
  talker.info('Smoke: batch finished');
}
