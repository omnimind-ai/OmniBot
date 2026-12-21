{{flutter_js}}
{{flutter_build_config}}

// Keep one cross-browser engine in the downloadable bundle.
_flutter.loader.load({
  config: {
    renderer: 'canvaskit',
    canvasKitVariant: 'full',
    canvasKitBaseUrl: '/webchat/canvaskit/',
    fontFallbackBaseUrl: '/webchat/fonts/'
  }
}).catch(() => {
  const launch = document.getElementById('launch');
  if (launch) launch.textContent = '加载失败，请检查手机的本机服务并刷新页面。';
});
