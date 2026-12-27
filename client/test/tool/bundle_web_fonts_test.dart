import 'dart:io';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';

import '../../tool/bundle_web_fonts.dart';

const _notoSource = '''
List<NotoFont> getFallbackFontList() => <NotoFont>[
  NotoFont('Noto Color Emoji 0', 'notocoloremoji/v39/emoji.0.woff2', index: 0),
  NotoFont(
    'Noto Sans SC 1',
    'notosanssc/v39/chinese.1.woff2',
    index: 1,
    monolithicParent: 'Noto Sans SC',
  ),
  NotoFont('Noto Sans SC', 'notosanssc/v39/chinese.woff2', index: 2),
];
''';
const _robotoSource = r'''
String _robotoUrl =
    '${configuration.fontFallbackBaseUrl}roboto/v32/regular.woff2';
''';
const _fontPath = 'roboto/v32/regular.woff2';

void main() {
  group('extractFallbackFontUrls', () {
    test('preserves every Noto subset, monolithic font, and Roboto', () {
      expect(extractFallbackFontUrls(_notoSource, _robotoSource), [
        'notocoloremoji/v39/emoji.0.woff2',
        'notosanssc/v39/chinese.1.woff2',
        'notosanssc/v39/chinese.woff2',
        _fontPath,
      ]);
    });

    test('deduplicates identical URLs without omitting other subsets', () {
      expect(
        extractFallbackFontUrls(
          "$_notoSource\nNotoFont('Alias', 'notosanssc/v39/chinese.woff2', index: 3)",
          _robotoSource,
        ),
        hasLength(4),
      );
    });

    test('fails if the SDK omits or changes either font manifest', () {
      expect(() => extractFallbackFontUrls('', _robotoSource), throwsFormatException);
      expect(() => extractFallbackFontUrls(_notoSource, ''), throwsFormatException);
      expect(
        () => extractFallbackFontUrls("$_notoSource\nNotoFont('New font', computedUrl)", _robotoSource),
        throwsFormatException,
      );
      expect(() => extractFallbackFontUrls(_notoSource, '$_robotoSource\n$_robotoSource'), throwsFormatException);
    });

    test('rejects absolute URLs and path traversal', () {
      for (final path in ['https://fonts.example/font.woff2', '../font.woff2', 'roboto/v32/../../font.woff2']) {
        expect(
          () => extractFallbackFontUrls(_notoSource.replaceFirst('notocoloremoji/v39/emoji.0.woff2', path), _robotoSource),
          throwsFormatException,
        );
      }
    });
  });

  test('extractNotoLicense retains the SDK notice and fails on a missing license', () {
    const notice = 'Copyright Example\nSIL OPEN FONT LICENSE Version 1.1\nLicense text';
    expect(extractNotoLicense("const licenseString = r'''$notice''';"), notice);
    expect(() => extractNotoLicense(''), throwsFormatException);
    expect(() => extractNotoLicense("const licenseString = r'''Other license''';"), throwsFormatException);
  });

  group('bundleFontAssets', () {
    late Directory temporary;
    late Directory output;
    late Directory cache;
    late HttpServer server;
    late Uri baseUrl;
    late Uint8List font;
    late int requests;
    late void Function(HttpRequest) respond;

    setUp(() async {
      temporary = await Directory.systemTemp.createTemp('tshop-web-fonts-test-');
      output = Directory.fromUri(temporary.uri.resolve('custom-build/fallback-fonts/'));
      cache = Directory.fromUri(temporary.uri.resolve('cache/'));
      font = _fontBytes();
      requests = 0;
      respond = (request) {
        request.response.add(font);
      };
      server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
      baseUrl = Uri.parse('http://${server.address.address}:${server.port}/s/');
      server.listen((request) async {
        requests++;
        expect(request.uri.path, '/s/$_fontPath');
        respond(request);
        await request.response.close();
      });
    });

    tearDown(() async {
      await server.close(force: true);
      await temporary.delete(recursive: true);
    });

    test('downloads exact bytes, preserves paths, and reuses the cache', () async {
      expect(
        await bundleFontAssets(urls: [_fontPath], output: output, cache: cache, baseUrl: baseUrl),
        font.length,
      );
      expect(requests, 1);
      expect(await File.fromUri(output.uri.resolve(_fontPath)).readAsBytes(), font);
      expect(await File.fromUri(cache.uri.resolve(_fontPath)).readAsBytes(), font);

      await output.delete(recursive: true);
      await bundleFontAssets(urls: [_fontPath], output: output, cache: cache, baseUrl: baseUrl);
      expect(requests, 1);
      expect(await File.fromUri(output.uri.resolve(_fontPath)).readAsBytes(), font);
      expect(await _cachedFiles(cache), hasLength(1));
    });

    test('replaces an invalid or truncated cache entry', () async {
      final cached = File.fromUri(cache.uri.resolve(_fontPath));
      await cached.parent.create(recursive: true);
      await cached.writeAsBytes(font.sublist(0, 20));
      await bundleFontAssets(urls: [_fontPath], output: output, cache: cache, baseUrl: baseUrl);
      expect(requests, 1);
      expect(await cached.readAsBytes(), font);
    });

    test('fails on HTTP errors without caching the response', () async {
      respond = (request) {
        request.response.statusCode = HttpStatus.serviceUnavailable;
        request.response.write('Try again later');
      };
      await expectLater(
        bundleFontAssets(urls: [_fontPath], output: output, cache: cache, baseUrl: baseUrl),
        throwsA(isA<HttpException>()),
      );
      expect(await _cachedFiles(cache), isEmpty);
      expect(output.existsSync(), isFalse);
    });

    test('rejects non-font responses and partial WOFF2 bodies without caching', () async {
      for (final body in [
        Uint8List.fromList(List.filled(48, 0)),
        font.sublist(0, 20),
        Uint8List.fromList([...font, 0]),
      ]) {
        respond = (request) {
          request.response.add(body);
        };
        await expectLater(
          bundleFontAssets(urls: [_fontPath], output: output, cache: cache, baseUrl: baseUrl),
          throwsFormatException,
        );
        expect(await _cachedFiles(cache), isEmpty);
        expect(output.existsSync(), isFalse);
      }
    });

    test('rejects an empty URL list or invalid paths before writing', () async {
      for (final urls in <List<String>>[
        [],
        ['../escaped.woff2'],
      ]) {
        await expectLater(
          bundleFontAssets(urls: urls, output: output, cache: cache, baseUrl: baseUrl),
          throwsFormatException,
        );
      }
      expect(requests, 0);
      expect(await _cachedFiles(cache), isEmpty);
    });
  });
}

Uint8List _fontBytes() {
  // Minimal WOFF2 header fixture: magic plus the declared complete file length.
  final bytes = Uint8List(48)..setRange(0, 4, [0x77, 0x4f, 0x46, 0x32]);
  ByteData.sublistView(bytes).setUint32(8, bytes.length);
  return bytes;
}

Future<List<File>> _cachedFiles(Directory directory) async {
  if (!directory.existsSync()) {
    return [];
  }
  return directory.list(recursive: true).where((entity) => entity is File).cast<File>().toList();
}
