import 'dart:io';
import 'dart:isolate';
import 'dart:typed_data';

const _downloadTimeout = Duration(seconds: 60);
const _parallelDownloads = 8;
const _fontBaseUrl = 'https://fonts.gstatic.com/s/';

/// Bundles the pinned Flutter engine's complete fallback font set after a build.
Future<void> main(List<String> arguments) async {
  try {
    if (arguments.length > 1 || arguments.any((argument) => argument.startsWith('-'))) {
      throw const FormatException('Usage: dart run tool/bundle_web_fonts.dart [output-directory]');
    }
    final output = Directory(arguments.singleOrNull ?? 'build/web');
    if (!output.existsSync()) {
      throw FileSystemException('Run flutter build web before bundling fonts', output.path);
    }
    final flutterLibrary = await Isolate.resolvePackageUri(Uri.parse('package:flutter/widgets.dart'));
    if (flutterLibrary == null) {
      throw StateError('Cannot locate Flutter SDK. Run flutter pub get first.');
    }
    final sdk = flutterLibrary.resolve('../../../');
    final engine = sdk.resolve('bin/cache/flutter_web_sdk/lib/ui/src/engine/');
    final urls = extractFallbackFontUrls(
      await File.fromUri(engine.resolve('font_fallback_data.dart')).readAsString(),
      await File.fromUri(engine.resolve('canvaskit/fonts.dart')).readAsString(),
    );

    // Flutter's font roller distributes this notice with the same Noto assets.
    final notoLicense = extractNotoLicense(
      await File.fromUri(sdk.resolve('engine/src/flutter/lib/web_ui/dev/roll_fallback_fonts.dart')).readAsString(),
    );
    final robotoLicense = await File.fromUri(sdk.resolve('bin/cache/artifacts/material_fonts/Roboto_LICENSE.txt')).readAsString();
    if (!robotoLicense.contains('Apache License')) {
      throw const FormatException('Missing Roboto license in Flutter SDK');
    }

    final fonts = Directory.fromUri(output.uri.resolve('fallback-fonts/'));
    final bytes = await bundleFontAssets(
      urls: urls,
      output: fonts,
      cache: Directory('.dart_tool/web_fonts'),
    );
    await File.fromUri(fonts.uri.resolve('Noto_LICENSE.txt')).writeAsString(notoLicense);
    await File.fromUri(fonts.uri.resolve('Roboto_LICENSE.txt')).writeAsString(robotoLicense);
    stdout.writeln('Bundled ${urls.length} fallback fonts (${(bytes / 1024 / 1024).toStringAsFixed(1)} MiB) into ${fonts.path}');
  } on Object catch (error) {
    stderr.writeln('Could not bundle Flutter web fallback fonts: $error');
    exitCode = 1;
  }
}

/// Extracts every Noto subset and the renderer's default Roboto font.
///
/// Rejects changed SDK formats instead of silently omitting glyph coverage.
List<String> extractFallbackFontUrls(String fallbackData, String canvasKitFonts) {
  final constructors = RegExp(r'\bNotoFont\s*\(').allMatches(fallbackData).length;
  final noto = RegExp(r"NotoFont\s*\(\s*'[^']+'\s*,\s*'([^']+)'").allMatches(fallbackData).map((match) => match[1]!).toList();
  final roboto = RegExp(
    r'''\$\{configuration\.fontFallbackBaseUrl\}([^'"]+)''',
  ).allMatches(canvasKitFonts).map((match) => match[1]!).toList();
  if (noto.isEmpty || noto.length != constructors || roboto.length != 1 || !roboto.single.startsWith('roboto/')) {
    throw const FormatException('Unexpected Flutter fallback font manifests; expected Noto URLs and one Roboto URL');
  }
  return {...noto, ...roboto}.toList()
    ..sort()
    ..forEach(_validateFontPath);
}

/// Downloads missing fonts in bounded batches, then copies validated cache files.
///
/// [baseUrl] allows local HTTP fixtures in tests; production uses Google's
/// versioned font URLs only at build time.
Future<int> bundleFontAssets({
  required List<String> urls,
  required Directory output,
  required Directory cache,
  Uri? baseUrl,
}) async {
  if (urls.isEmpty) {
    throw const FormatException('No fallback fonts to bundle');
  }
  urls.forEach(_validateFontPath);
  final client = HttpClient()
    ..connectionTimeout = _downloadTimeout
    ..autoUncompress = false;
  var totalBytes = 0;
  try {
    for (var start = 0; start < urls.length; start += _parallelDownloads) {
      final batch = urls.skip(start).take(_parallelDownloads);
      final sizes = await Future.wait(
        batch.map(
          (url) => _bundleFont(
            client,
            (baseUrl ?? Uri.parse(_fontBaseUrl)).resolve(url),
            File.fromUri(cache.uri.resolve(url)),
            File.fromUri(output.uri.resolve(url)),
          ),
        ),
      );
      totalBytes += sizes.fold<int>(0, (total, size) => total + size);
    }
  } finally {
    client.close(force: true);
  }
  return totalBytes;
}

/// Reads the license distributed by Flutter's own fallback font roller.
String extractNotoLicense(String rollerSource) {
  final license = RegExp(r"const licenseString = r'''([\s\S]*?)''';").firstMatch(rollerSource)?[1];
  if (license == null || !license.contains('Copyright') || !license.contains('SIL OPEN FONT LICENSE Version 1.1')) {
    throw const FormatException('Missing Noto font license in Flutter SDK');
  }
  return license;
}

Future<int> _bundleFont(HttpClient client, Uri url, File cached, File output) async {
  Uint8List? bytes;
  if (cached.existsSync()) {
    bytes = await cached.readAsBytes();
    if (!_isWoff2(bytes)) {
      await cached.delete();
      bytes = null;
    }
  }
  if (bytes == null) {
    final request = await client.getUrl(url).timeout(_downloadTimeout);
    request.headers.set(HttpHeaders.acceptEncodingHeader, 'identity');
    final response = await request.close().timeout(_downloadTimeout);
    if (response.statusCode != HttpStatus.ok) {
      throw HttpException('Font download returned HTTP ${response.statusCode}', uri: url);
    }
    final body = await response
        .fold<BytesBuilder>(BytesBuilder(copy: false), (builder, chunk) => builder..add(chunk))
        .timeout(_downloadTimeout);
    bytes = body.takeBytes();
    if ((response.contentLength >= 0 && response.contentLength != bytes.length) || !_isWoff2(bytes)) {
      throw FormatException('Invalid or incomplete WOFF2 font: $url');
    }
    await cached.parent.create(recursive: true);
    final partial = File('${cached.path}.part-$pid');
    try {
      await partial.writeAsBytes(bytes, flush: true);
      await partial.rename(cached.path);
    } finally {
      if (partial.existsSync()) {
        await partial.delete();
      }
    }
  }
  await output.parent.create(recursive: true);
  await cached.copy(output.path);
  return bytes.length;
}

void _validateFontPath(String url) {
  if (!RegExp(r'^[a-z0-9]+/v[0-9]+/[A-Za-z0-9_.-]+\.woff2$').hasMatch(url)) {
    throw FormatException('Unexpected relative Flutter font URL: $url');
  }
}

bool _isWoff2(Uint8List bytes) {
  // The WOFF2 header is 48 bytes; its length field also catches truncated caches.
  return bytes.length >= 48 &&
      bytes[0] == 0x77 &&
      bytes[1] == 0x4f &&
      bytes[2] == 0x46 &&
      bytes[3] == 0x32 &&
      ByteData.sublistView(bytes).getUint32(8) == bytes.length;
}
