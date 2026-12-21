import 'dart:js_interop';

import 'package:web/web.dart' as web;

void download(String url, String name) {
  web.HTMLAnchorElement()
    ..href = url
    ..download = name
    ..click();
}

void Function() warnBeforeUnload() {
  final listener = ((web.BeforeUnloadEvent event) {
    event.preventDefault();
    event.returnValue = '1';
  }).toJS;
  web.window.addEventListener('beforeunload', listener);
  return () => web.window.removeEventListener('beforeunload', listener);
}
