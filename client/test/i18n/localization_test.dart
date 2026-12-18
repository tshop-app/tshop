import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/features/browse/browse_widgets.dart';
import 'package:tshop/src/i18n/strings.g.dart';
import 'package:tshop/src/theme/tshop_theme.dart';

void main() {
  testWidgets('TranslationProvider wires locale and renders localized BrowseTopBar search label', (tester) async {
    await LocaleSettings.setLocale(AppLocale.en);

    late Locale activeLocale;
    late String resolvedSearchLabel;

    await tester.pumpWidget(
      TranslationProvider(
        child: Builder(
          builder: (context) {
            activeLocale = TranslationProvider.of(context).flutterLocale;
            resolvedSearchLabel = context.t.browse.search;
            return MaterialApp(
              locale: activeLocale,
              supportedLocales: AppLocaleUtils.supportedLocales,
              localizationsDelegates: GlobalMaterialLocalizations.delegates,
              theme: buildTshopTheme(Brightness.light),
              home: Scaffold(
                body: BrowseTopBar(
                  libraryCount: 0,
                  online: true,
                  showSearch: true,
                  compact: false,
                  onDestination: (_) {},
                ),
              ),
            );
          },
        ),
      ),
    );

    expect(activeLocale, const Locale('en'));
    expect(AppLocaleUtils.supportedLocales, contains(const Locale('en')));
    expect(resolvedSearchLabel, 'Search');
    expect(find.text('Search'), findsOneWidget);
  });
}
