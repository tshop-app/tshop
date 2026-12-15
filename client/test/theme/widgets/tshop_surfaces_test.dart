import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:tshop/src/theme/tshop_theme.dart';
import 'package:tshop/src/theme/widgets/tshop_surfaces.dart';

void main() {
  testWidgets('TshopFrame right-aligns the count on the label baseline', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        theme: buildTshopTheme(Brightness.light),
        home: Scaffold(
          body: TshopFrame(
            label: 'Emulators',
            tiles: [
              for (var i = 0; i < 6; i++) const ColoredBox(color: Color(0xFF000000)),
            ],
          ),
        ),
      ),
    );

    final headingRow = tester.widget<Row>(
      find.descendant(of: find.byType(TshopFrameHeading), matching: find.byType(Row)),
    );
    expect(headingRow.crossAxisAlignment, CrossAxisAlignment.baseline);
    expect(headingRow.textBaseline, TextBaseline.alphabetic);
    expect(headingRow.mainAxisAlignment, MainAxisAlignment.spaceBetween);

    final labelFinder = find.text('Emulators');
    final countFinder = find.text('6');
    final frameRect = tester.getRect(find.byType(TshopFrame));
    final countRect = tester.getRect(countFinder);
    // Frame padding 14 + heading padding 2.
    expect(countRect.right, closeTo(frameRect.right - 16, 1.0));
    expect(tester.getRect(labelFinder).left, lessThan(countRect.left));
    expect(tester.takeException(), isNull);
  });
}
