// The WebUI uses a browser-owned download and unload prompt.
void download(String url, String name) => throw UnsupportedError('Web only');
void Function() warnBeforeUnload() => () {};
