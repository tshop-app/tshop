import 'dart:async';
import 'dart:ui' as ui;

import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_cache_manager/flutter_cache_manager.dart';
import 'package:tshop/src/logging/app_talker.dart';

/// 1×1 transparent PNG rendered when a remote image cannot be loaded or
/// decoded.
final Uint8List transparentPixelPng = Uint8List.fromList(const <int>[
  0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, //
  0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
  0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
  0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4,
  0x89, 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
  0x54, 0x78, 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00,
  0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4, 0x00,
  0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE,
  0x42, 0x60, 0x82,
]);

/// Cache keys already evicted per [BaseCacheManager] instance.
///
/// A failed decode can mean the cached bytes are corrupt (a truncated
/// download or an HTML error page saved as an image), so the cached file is
/// dropped and the next load re-fetches it. Evicting at most once per key per
/// cache manager keeps a device whose platform decoder rejects a format
/// outright from re-downloading the same image on every rebuild, while scoping
/// to the manager avoids cross-manager/test leakage.
final Expando<Set<String>> _evictedCacheKeysByManager = Expando<Set<String>>('evictedImageCacheKeys');

/// Drops the cached file for [url] once per [cacheManager] when a cached entry
/// actually exists, so a corrupt download is re-fetched instead of replayed
/// forever without burning the one-time eviction on transient offline errors.
///
/// [cacheManager] must be the same cache manager used to load the image, since
/// cache keys are scoped per [BaseCacheManager].
Future<void> evictCorruptImageCacheEntry(
  String url, {
  BaseCacheManager? cacheManager,
}) async {
  final key = url.trim();
  if (key.isEmpty) {
    return;
  }
  final manager = cacheManager ?? CachedNetworkImageProvider.defaultCacheManager;
  final evicted = _evictedCacheKeysByManager[manager] ??= <String>{};
  if (evicted.contains(key)) {
    return;
  }
  try {
    final cached = await manager.getFileFromCache(key);
    if (cached == null || !evicted.add(key)) {
      return;
    }
    await manager.removeFile(key);
  } on Object {
    // Eviction is best-effort; the fallback image is still shown.
  }
}

/// Builds a `CachedNetworkImage` error listener that drops the cached file so
/// the next attempt re-downloads it instead of replaying the same bad bytes.
ValueChanged<Object> cacheHealingErrorListener(
  String url, {
  BaseCacheManager? cacheManager,
}) {
  return (Object error) {
    unawaited(evictCorruptImageCacheEntry(url, cacheManager: cacheManager));
  };
}

/// Network image provider backed by [CachedNetworkImageProvider] that
/// silently resolves to a transparent fallback when offline, unreachable, or
/// undecodable, without caching failed loads in Flutter's in-memory
/// [ImageCache].
///
/// This keeps widgets free of uncaught `Image` stream exceptions in offline
/// mode, on devices whose platform decoder rejects an image, and in headless
/// widget tests while preserving disk/HTTP caching at runtime.
@immutable
final class ResilientImageProvider extends ImageProvider<ResilientImageProvider> {
  /// Creates a resilient image provider for [url].
  const ResilientImageProvider(this.url, {this.cacheManager});

  /// Remote or relative image URL.
  final String url;

  /// Optional [BaseCacheManager] wired to the shared Dio client.
  final BaseCacheManager? cacheManager;

  String get _normalizedUrl => url.trim();

  @override
  Future<ResilientImageProvider> obtainKey(
    ImageConfiguration configuration,
  ) {
    return SynchronousFuture<ResilientImageProvider>(this);
  }

  @override
  ImageStreamCompleter loadImage(
    ResilientImageProvider key,
    ImageDecoderCallback decode,
  ) {
    final trimmed = key._normalizedUrl;
    if (trimmed.isEmpty) {
      return _TransparentFallbackCompleter(decode);
    }
    return _ResilientImageStreamCompleter(
      key,
      url: trimmed,
      cacheManager: key.cacheManager,
      decode: decode,
    );
  }

  @override
  bool operator ==(Object other) {
    return identical(this, other) ||
        other is ResilientImageProvider && other._normalizedUrl == _normalizedUrl && other.cacheManager == cacheManager;
  }

  @override
  int get hashCode => Object.hash(_normalizedUrl, cacheManager);

  @override
  String toString() => 'ResilientImageProvider("$url")';
}

final class _ResilientImageStreamCompleter extends ImageStreamCompleter {
  _ResilientImageStreamCompleter(
    this._key, {
    required String url,
    required BaseCacheManager? cacheManager,
    required ImageDecoderCallback decode,
  }) : _url = url,
       _cacheManager = cacheManager,
       _decode = decode {
    try {
      final delegate = CachedNetworkImageProvider(
        url,
        cacheManager: cacheManager,
      );
      _inner = delegate.loadImage(delegate, decode);
      _innerListener = ImageStreamListener(
        _handleInnerImage,
        onError: _handleInnerError,
      );
      _inner!.addListener(_innerListener!);
      addOnLastListenerRemovedCallback(_detachInner);
    } on Object catch (error) {
      _handleFailure(error);
    }
  }

  final ResilientImageProvider _key;
  final String _url;
  final BaseCacheManager? _cacheManager;
  final ImageDecoderCallback _decode;
  ImageStreamCompleter? _inner;
  ImageStreamListener? _innerListener;
  bool _resolved = false;

  void _handleInnerImage(ImageInfo image, bool synchronousCall) {
    _resolved = true;
    setImage(image.clone());
  }

  void _handleInnerError(Object error, StackTrace? stackTrace) {
    _handleFailure(error);
  }

  void _handleFailure(Object error) {
    if (_resolved) {
      return;
    }
    _resolved = true;
    _detachInner();
    // Evict immediately so concurrent resolves don't coalesce onto this failed
    // completer; _emitFallback also evicts after awaiting so synchronous
    // constructor errors are removed once ImageCache.putIfAbsent registers key.
    PaintingBinding.instance.imageCache.evict(_key);
    appCrashLogBuffer.add('Image load failed ($_url): $error');
    unawaited(evictCorruptImageCacheEntry(_url, cacheManager: _cacheManager));
    unawaited(_emitFallback());
  }

  void _detachInner() {
    final inner = _inner;
    final listener = _innerListener;
    if (inner != null && listener != null) {
      inner.removeListener(listener);
    }
    _inner = null;
    _innerListener = null;
  }

  Future<void> _emitFallback() async {
    try {
      final info = await _decodeTransparentPixel(_decode);
      // Ensure ImageCache does not retain the transparent fallback as a
      // successful load for _key.
      PaintingBinding.instance.imageCache.evict(_key);
      setImage(info);
    } on Object {
      // Nothing else to report if the test binding is already torn down.
    }
  }
}

final class _TransparentFallbackCompleter extends ImageStreamCompleter {
  _TransparentFallbackCompleter(ImageDecoderCallback decode) {
    unawaited(_load(decode));
  }

  Future<void> _load(ImageDecoderCallback decode) async {
    try {
      setImage(await _decodeTransparentPixel(decode));
    } on Object {
      // Ignore shutdown races during teardown.
    }
  }
}

Future<ImageInfo> _decodeTransparentPixel(ImageDecoderCallback decode) async {
  final buffer = await ui.ImmutableBuffer.fromUint8List(transparentPixelPng);
  final ui.Codec codec;
  try {
    codec = await decode(buffer);
  } on Object {
    buffer.dispose();
    rethrow;
  }
  try {
    final frame = await codec.getNextFrame();
    return ImageInfo(image: frame.image);
  } finally {
    codec.dispose();
  }
}
