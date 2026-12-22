import 'dart:async';
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:file/local.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_cache_manager/flutter_cache_manager.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tshop/src/images/app_image_cache.dart';
import 'package:tshop/src/images/resilient_image_provider.dart';

/// Valid 2×2 opaque red PNG used to verify recovery after a failed load.
const List<int> _validTwoByTwoPng = <int>[
  0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, //
  0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
  0x00, 0x00, 0x00, 0x02, 0x00, 0x00, 0x00, 0x02,
  0x08, 0x02, 0x00, 0x00, 0x00, 0xFD, 0xD4, 0x9A,
  0x73, 0x00, 0x00, 0x00, 0x13, 0x49, 0x44, 0x41,
  0x54, 0x78, 0x9C, 0x63, 0xF8, 0xCF, 0xC0, 0xF0,
  0x9F, 0x01, 0x8C, 0xFF, 0x33, 0x30, 0x00, 0x00,
  0x1F, 0xEE, 0x03, 0xFD, 0x35, 0x1B, 0x00, 0x33,
  0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
  0xAE, 0x42, 0x60, 0x82,
];

/// Configurable [BaseCacheManager] for testing failure, eviction, and recovery.
final class _FakeCacheManager implements BaseCacheManager {
  _FakeCacheManager({this.file, this.cachedFile, this.failStream = false});

  File? file;
  File? cachedFile;
  bool failStream;

  /// Keys passed to [removeFile].
  final List<String> removedKeys = <String>[];

  /// Number of times [getFileStream] was called.
  int streamCalls = 0;

  @override
  Stream<FileResponse> getFileStream(
    String url, {
    String? key,
    Map<String, String>? headers,
    bool withProgress = false,
  }) {
    streamCalls++;
    if (failStream) {
      return Stream<FileResponse>.error(StateError('offline'));
    }
    return Stream<FileResponse>.value(
      FileInfo(
        const LocalFileSystem().file(file!.path),
        FileSource.Cache,
        DateTime.now().add(const Duration(days: 1)),
        url,
      ),
    );
  }

  @override
  Future<FileInfo?> getFileFromCache(
    String key, {
    bool ignoreMemCache = false,
  }) async {
    final current = cachedFile;
    if (current == null) {
      return null;
    }
    return FileInfo(
      const LocalFileSystem().file(current.path),
      FileSource.Cache,
      DateTime.now().add(const Duration(days: 1)),
      key,
    );
  }

  @override
  Future<void> removeFile(String key) async {
    removedKeys.add(key);
    cachedFile = null;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

Future<ImageInfo> _resolveFirstImage(
  WidgetTester tester,
  ResilientImageProvider provider,
) async {
  final info = await tester.runAsync(() async {
    final completer = Completer<ImageInfo>();
    final stream = provider.resolve(ImageConfiguration.empty);
    late final ImageStreamListener listener;
    listener = ImageStreamListener(
      (image, synchronousCall) {
        if (!completer.isCompleted) {
          completer.complete(image);
        }
      },
      onError: (error, stackTrace) {
        if (!completer.isCompleted) {
          completer.completeError(error, stackTrace);
        }
      },
    );
    stream.addListener(listener);
    final result = await completer.future.timeout(const Duration(seconds: 5));
    stream.removeListener(listener);
    return result;
  });
  return info!;
}

void main() {
  late Directory tempDir;
  late File corruptFile;
  late File validFile;

  setUp(() {
    tempDir = Directory.systemTemp.createTempSync('tshop-resilient-image-');
    corruptFile = File('${tempDir.path}/corrupt.webp')..writeAsBytesSync(<int>[0, 1, 2, 3, 4, 5]);
    validFile = File('${tempDir.path}/valid.png')..writeAsBytesSync(_validTwoByTwoPng);
  });

  tearDown(() {
    PaintingBinding.instance.imageCache.clear();
    tempDir.deleteSync(recursive: true);
  });

  testWidgets('renders a transparent fallback instead of surfacing a decode error', (tester) async {
    final cacheManager = _FakeCacheManager(file: corruptFile, cachedFile: corruptFile);
    final provider = ResilientImageProvider(
      'https://tshop.dev/art/icon.webp',
      cacheManager: cacheManager,
    );

    final info = await _resolveFirstImage(tester, provider);

    expect(info.image.width, 1);
    expect(info.image.height, 1);
    expect(tester.takeException(), isNull);
  });

  testWidgets('does not cache failures in ImageCache and recovers when the image loads', (tester) async {
    final cacheManager = _FakeCacheManager(failStream: true);
    const url = 'https://tshop.dev/art/icon.png';
    final provider = ResilientImageProvider(url, cacheManager: cacheManager);

    final fallback = await _resolveFirstImage(tester, provider);
    expect(fallback.image.width, 1);
    expect(fallback.image.height, 1);
    expect(cacheManager.streamCalls, 1);

    // Network/cache recovers with a real 2x2 PNG.
    cacheManager
      ..failStream = false
      ..file = validFile;

    final recovered = await _resolveFirstImage(tester, provider);
    expect(recovered.image.width, 2);
    expect(recovered.image.height, 2);
    expect(cacheManager.streamCalls, 2);
  });

  testWidgets('evicts a corrupt cached file at most once per URL per cache manager', (tester) async {
    final cacheManager = _FakeCacheManager(file: corruptFile, cachedFile: corruptFile);
    const url = 'https://tshop.dev/art/corrupt.webp';
    final provider = ResilientImageProvider(url, cacheManager: cacheManager);

    await _resolveFirstImage(tester, provider);
    await tester.runAsync(pumpEventQueue);
    expect(cacheManager.removedKeys, <String>[url]);

    // Simulate the same corrupt file re-entering the cache on the next attempt.
    cacheManager.cachedFile = corruptFile;
    await _resolveFirstImage(tester, provider);
    await tester.runAsync(pumpEventQueue);

    expect(cacheManager.streamCalls, 2);
    expect(cacheManager.removedKeys, <String>[url]);
  });

  testWidgets('does not burn the one-time eviction on offline errors when nothing is cached', (tester) async {
    final cacheManager = _FakeCacheManager(failStream: true);
    const url = 'https://tshop.dev/art/offline-then-corrupt.webp';
    final provider = ResilientImageProvider(url, cacheManager: cacheManager);

    // First failure is offline with no file in cache.
    await _resolveFirstImage(tester, provider);
    await tester.runAsync(pumpEventQueue);
    expect(cacheManager.removedKeys, isEmpty);

    // Later a corrupt file is cached and fails to decode — eviction must still run.
    cacheManager
      ..failStream = false
      ..file = corruptFile
      ..cachedFile = corruptFile;

    await _resolveFirstImage(tester, provider);
    await tester.runAsync(pumpEventQueue);
    expect(cacheManager.removedKeys, <String>[url]);
  });

  testWidgets('empty URLs resolve to the transparent fallback without a cache lookup', (tester) async {
    final cacheManager = _FakeCacheManager(file: corruptFile, cachedFile: corruptFile);
    final provider = ResilientImageProvider('   ', cacheManager: cacheManager);

    final info = await _resolveFirstImage(tester, provider);

    expect(info.image.width, 1);
    expect(cacheManager.streamCalls, 0);
  });

  group('DioFileService', () {
    Dio buildStubDio(List<int> body, {String? contentType, int statusCode = 200}) {
      final dio = Dio();
      dio.interceptors.add(
        InterceptorsWrapper(
          onRequest: (options, handler) {
            handler.resolve(
              Response<List<int>>(
                requestOptions: options,
                data: body,
                statusCode: statusCode,
                headers: Headers.fromMap(<String, List<String>>{
                  if (contentType != null) 'content-type': <String>[contentType],
                }),
              ),
            );
          },
        ),
      );
      return dio;
    }

    test('rejects 200 OK HTML error pages so they are not cached', () async {
      final service = DioFileService(
        buildStubDio('<html>error</html>'.codeUnits, contentType: 'text/html; charset=utf-8'),
      );

      await expectLater(
        service.get('https://tshop.dev/art/icon.png'),
        throwsA(isA<FormatException>()),
      );
    });

    test('rejects empty 200 OK bodies so they are not cached', () async {
      final service = DioFileService(
        buildStubDio(const <int>[], contentType: 'image/png'),
      );

      await expectLater(
        service.get('https://tshop.dev/art/icon.png'),
        throwsA(isA<FormatException>()),
      );
    });

    test('accepts valid image and octet-stream responses', () async {
      final imageService = DioFileService(
        buildStubDio(_validTwoByTwoPng, contentType: 'image/png'),
      );
      final imageResponse = await imageService.get('https://tshop.dev/art/icon.png');
      expect(imageResponse.statusCode, 200);
      expect(imageResponse.fileExtension, '.png');

      final octetService = DioFileService(
        buildStubDio(_validTwoByTwoPng, contentType: 'application/octet-stream'),
      );
      final octetResponse = await octetService.get('https://tshop.dev/art/icon.bin');
      expect(octetResponse.statusCode, 200);
    });
  });
}
