package cn.com.omnimind.bot.mcp

import java.util.Locale

private val WebChatPhase.heading: String
    get() = when (this) {
        WebChatPhase.IDLE, WebChatPhase.PREPARING -> "正在准备 WebUI"
        WebChatPhase.DOWNLOADING -> "正在下载 WebUI"
        WebChatPhase.VERIFYING -> "正在校验 WebUI"
        WebChatPhase.READY -> "正在打开小万"
        WebChatPhase.FAILED -> "WebUI 下载或校验失败"
    }

internal fun webChatStatusPage(progress: WebChatProgress): String {
    val phase = if (progress.available) WebChatPhase.READY else progress.phase
    val total = if (phase == WebChatPhase.PREPARING) 0L else progress.totalBytes.coerceAtLeast(0)
    val done = progress.downloadedBytes.coerceIn(0, total)
    val percent = if (total > 0) done * 100 / total else 0
    fun mib(bytes: Long) = String.format(Locale.ROOT, "%.2f", bytes / 1048576.0)
    val headings = WebChatPhase.entries.joinToString(",") { "${it.name.lowercase()}: '${it.heading}'" }

    return """
        <!doctype html>
        <html lang="zh-CN">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
          <meta name="referrer" content="no-referrer">
          <title>小万 · WebUI</title>
          <style>
            :root {
              color-scheme:light dark;
              --bg:#fff; --ink:#161616; --muted:#6e6e73; --track:#eff0f3;
              --accent:#2C7FEB; --tint:#e6edff; --link:#1762bf; --danger:#ba3535;
            }
            @media (prefers-color-scheme:dark) {
              :root {
                --bg:#151515; --ink:#f3f3f3; --muted:#b0b0b0; --track:#292929;
                --accent:#98AD90; --tint:#2e382d; --link:#afcaa5; --danger:#ff9191;
              }
            }
            * { box-sizing:border-box }
            body {
              margin:0; min-height:100vh; min-height:100svh; padding:32px 24px;
              display:grid; place-items:center; background:var(--bg); color:var(--ink);
              font:14px/1.65 system-ui,-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;
            }
            main { width:min(100%, 380px); min-width:0; text-align:center }
            .mark {
              display:grid; place-items:center; margin:0 auto 20px; width:64px; height:64px;
              background:var(--tint); border-radius:24px; position:relative;
            }
            .mark::before, .mark::after { content:""; background:var(--accent); border-radius:100px }
            .mark::before { width:34px; height:24px }
            .mark::after {
              position:absolute; height:8px; width:4px; background:var(--bg);
              transform:translateX(-5px); box-shadow:10px 0 var(--bg);
            }
            h1 { margin:0; font-size:clamp(21px,5vw,24px); line-height:1.4; font-weight:600 }
            p { margin:10px 0 0; color:var(--muted); text-wrap:pretty }
            #meter { margin:28px 0 0; height:6px; border-radius:10px; background:var(--track); overflow:hidden }
            #fill { height:100%; border-radius:inherit; background:var(--accent); transition:width .3s ease }
            #meter:not([aria-valuenow]) #fill { width:36%; animation:waiting 1.5s ease-in-out infinite alternate }
            @keyframes waiting { to { transform:translateX(178%) } }
            @media (prefers-reduced-motion:reduce) {
              #fill { transition:none }
              #meter:not([aria-valuenow]) #fill { animation:none; margin:auto }
            }
            .numbers {
              display:flex; justify-content:space-between; margin-top:10px; font-size:13px;
              font-variant-numeric:tabular-nums; color:var(--muted);
            }
            strong { color:var(--ink); font-weight:600 }
            #meter:not([aria-valuenow]) + .numbers, main:not([data-phase="failed"]) #help,
            main[data-phase="failed"] .normal { display:none }
            #help { margin-top:16px; text-align:left }
            a { text-decoration:none; color:var(--link); white-space:nowrap }
            form { display:flex; gap:10px; margin-top:18px }
            input,button { font:inherit; padding:10px 16px; border:none; border-radius:24px }
            input { min-width:0; flex:1; background:var(--track); color:var(--ink) }
            button { color:var(--bg); background:var(--ink); cursor:pointer; font-weight:600 }
            button:disabled { opacity:.6; cursor:wait }
            :focus-visible { outline:2px solid var(--accent); outline-offset:3px }
            #error { color:var(--danger) }
            p:empty { display:none }
          </style>
        </head>
        <body>
          <main data-phase="${phase.name.lowercase()}">
            <div class="mark" aria-hidden="true"></div>
            <h1 id="heading" role="status">${phase.heading}</h1>
            <section class="normal">
              <p>下载完成后自动打开。之后可在局域网内离线使用。</p>
              <div id="meter" role="progressbar" aria-label="WebUI 下载进度"
                   ${if (total > 0) """aria-valuenow="$percent"""" else ""}>
                <div id="fill" ${if (total > 0) """style="width:$percent%"""" else ""}></div>
              </div>
              <div class="numbers">
                <span id="amount">${if (total > 0) "${mib(done)} / ${mib(total)} MiB" else ""}</span>
                <strong id="percent">${if (total > 0) "$percent%" else ""}</strong>
              </div>
            </section>
            <section id="help">
              <p>检查手机网络和存储空间后，可在手机上重试。也可以在「设置 → 关于小万 → 安装包下载源」切换来源后<a href="">刷新此页</a>。</p>
              <form id="retry" method="post">
                <input id="token" type="password" autocomplete="off" placeholder="本机服务 Token"
                       aria-label="本机服务 Token" aria-describedby="error" required>
                <button>重试下载</button>
              </form>
              <p id="error" role="alert"></p>
            </section>
            <p id="connection" role="status"></p>
            <noscript>请启用 JavaScript 后刷新页面。</noscript>
          </main>
          <script>
            const main = document.querySelector('main');
            const byId = id => document.getElementById(id);
            const headings = { $headings };
            const mib = bytes => (bytes / 1048576).toFixed(2);
            let timer, polling = false, retrying = false, opening = false;

            function render(state) {
              const phase = state.available ? 'ready' : state.phase;
              if (main.dataset.phase !== phase) {
                main.dataset.phase = phase;
                byId('heading').textContent = headings[phase];
                byId('error').textContent = '';
                byId('token').value = '';
              }
              // A restarted service is idle until a page request starts preparation.
              if (phase === 'ready' || phase === 'idle') {
                opening = true;
                location.reload();
                return;
              }
              const total = phase === 'preparing' ? 0 : state.totalBytes;
              if (total > 0) {
                const done = Math.min(total, Math.max(0, state.downloadedBytes));
                const pct = Math.floor(done * 100 / total);
                byId('meter').setAttribute('aria-valuenow', pct);
                byId('fill').style.width = pct + '%';
                byId('percent').textContent = pct + '%';
                byId('amount').textContent = mib(done) + ' / ' + mib(total) + ' MiB';
              } else {
                byId('meter').removeAttribute('aria-valuenow');
                byId('fill').style.removeProperty('width');
              }
            }

            async function request(path, options) {
              const controller = new AbortController();
              const timeout = setTimeout(() => controller.abort(), 8000);
              try {
                return await fetch(path, {cache:'no-store', signal:controller.signal, ...options});
              } finally {
                clearTimeout(timeout);
              }
            }

            function schedule(delay) {
              clearTimeout(timer);
              if (!opening && !retrying) timer = setTimeout(poll, delay);
            }

            async function poll() {
              if (polling || retrying || opening) return;
              polling = true;
              try {
                const result = await request('/webchat/progress');
                if (!result.ok) throw new Error();
                const state = await result.json();
                byId('connection').textContent = '';
                if (!retrying) render(state);
              } catch {
                byId('connection').textContent = '正在重新连接手机，请保持本机服务开启。';
              } finally {
                polling = false;
                const slow = document.hidden || main.dataset.phase === 'failed' || byId('connection').textContent;
                schedule(slow ? 3500 : 400);
              }
            }

            byId('retry').onsubmit = async event => {
              event.preventDefault();
              if (retrying || opening) return;
              const token = byId('token').value.trim();
              if (!token) {
                byId('error').textContent = '请输入本机服务 Token。';
                return;
              }
              retrying = true;
              const button = event.currentTarget.querySelector('button');
              button.disabled = true;
              byId('error').textContent = '';
              try {
                const result = await request('/webchat/retry', {
                  method:'POST', headers:{Authorization:'Bearer ' + token}
                });
                if (result.ok) {
                  render({phase:'preparing', totalBytes:0});
                } else {
                  byId('error').textContent = result.status === 401 || result.status === 403
                    ? '请检查本机服务 Token。' : '重试失败，请稍后再试。';
                }
              } catch {
                byId('error').textContent = '连接失败，请确认本机服务正在运行。';
              } finally {
                retrying = false;
                button.disabled = false;
                schedule(150);
              }
            };
            document.addEventListener('visibilitychange', () => {
              if (!document.hidden) schedule(0);
            });
            if (main.dataset.phase === 'ready') location.reload();
            else schedule(300);
          </script>
        </body>
        </html>
    """.trimIndent()
}
