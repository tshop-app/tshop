import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_hooks/flutter_hooks.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/catalog/catalog_provider.dart';
import 'package:tshop/src/crash/crash_report_dialog.dart';
import 'package:tshop/src/crash/crash_reporter.dart';
import 'package:tshop/src/i18n/strings.g.dart';
import 'package:tshop/src/input/controller_required_gate.dart';
import 'package:tshop/src/input/input_providers.dart';
import 'package:tshop/src/install/install_queue_provider.dart';
import 'package:tshop/src/routing/app_router.dart';
import 'package:tshop/src/theme/tshop_theme.dart';
import 'package:tshop/src/theme/widgets/pad_glyph.dart';

/// Root widget: [MaterialApp.router] wired to [appRouterProvider].
class TshopApp extends HookConsumerWidget {
  /// Creates the app shell.
  const TshopApp({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final router = ref.watch(appRouterProvider);
    final padLayout = ref.watch(padFaceGlyphModeProvider);
    final refreshInterval = ref.watch(catalogRefreshIntervalProvider);

    useEffect(() {
      final crashController = ref.read(crashReportControllerProvider.notifier);
      unawaited(crashController.configureNativeBridge());
      unawaited(crashController.checkPendingNativeCrash());
      return null;
    }, const <Object?>[]);

    useEffect(() {
      Timer? periodicTimer;
      final initialState = WidgetsBinding.instance.lifecycleState;
      var lostFocus = initialState != null && initialState != AppLifecycleState.resumed;

      void triggerBackgroundRefresh() {
        unawaited(ref.read(catalogProvider.notifier).refresh(silent: true));
      }

      void triggerInstalledPackagesRefresh() {
        unawaited(ref.read(installedPackagesProvider.notifier).refresh());
      }

      void startPeriodicTimer() {
        periodicTimer?.cancel();
        if (refreshInterval <= Duration.zero) {
          return;
        }
        periodicTimer = Timer.periodic(refreshInterval, (_) {
          triggerBackgroundRefresh();
        });
      }

      void stopPeriodicTimer() {
        periodicTimer?.cancel();
        periodicTimer = null;
      }

      if (!lostFocus) {
        startPeriodicTimer();
      }

      final lifecycleListener = AppLifecycleListener(
        onStateChange: (state) {
          if (state == AppLifecycleState.resumed) {
            startPeriodicTimer();
            if (lostFocus) {
              lostFocus = false;
              triggerBackgroundRefresh();
              triggerInstalledPackagesRefresh();
            }
          } else {
            lostFocus = true;
            stopPeriodicTimer();
          }
        },
      );

      return () {
        stopPeriodicTimer();
        lifecycleListener.dispose();
      };
    }, <Object?>[refreshInterval]);

    return TranslationProvider(
      child: Builder(
        builder: (context) => PadLayoutScope(
          layout: padLayout,
          child: MaterialApp.router(
            title: 'tShop',
            locale: TranslationProvider.of(context).flutterLocale,
            supportedLocales: AppLocaleUtils.supportedLocales,
            localizationsDelegates: GlobalMaterialLocalizations.delegates,
            theme: buildTshopTheme(Brightness.light),
            darkTheme: buildTshopTheme(Brightness.dark),
            routerConfig: router,
            builder: (context, child) {
              final isDark = Theme.of(context).brightness == Brightness.dark;
              final overlayStyle = (isDark ? SystemUiOverlayStyle.light : SystemUiOverlayStyle.dark).copyWith(
                statusBarColor: Colors.transparent,
              );
              return AnnotatedRegion<SystemUiOverlayStyle>(
                value: overlayStyle,
                child: CrashReportOverlay(
                  child: ControllerRequiredGate(
                    child: child ?? const SizedBox.shrink(),
                  ),
                ),
              );
            },
          ),
        ),
      ),
    );
  }
}
