import 'dart:js_interop';

import 'package:flutter_web_plugins/url_strategy.dart';
import 'package:go_router/go_router.dart';

@JS('window.top')
external JSObject? get _top;

/// Use the deployment's base href and reflect pushed pages only outside iframes.
bool configureWebRouting() {
  if (_top != globalContext) return false;
  usePathUrlStrategy();
  GoRouter.optionURLReflectsImperativeAPIs = true;
  return true;
}
