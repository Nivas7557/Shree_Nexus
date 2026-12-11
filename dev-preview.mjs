import http from 'node:http';

const PORT = Number(process.env.DEFAULT_APP_PORT || 3000);
const PREVIEW_STUB_ENABLED = (process.env.NEXUS_PREVIEW_STUB ?? '1') !== '0';

const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>ShreeNexus TV — Native Android Suite</title>
  <style>
    * { box-sizing: border-box; }
    body {
      margin: 0;
      min-height: 100vh;
      display: grid;
      place-items: center;
      padding: 24px;
      font-family: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
      background: radial-gradient(circle at 50% 0%, #0e2a1f 0%, #07130e 60%, #040907 100%);
      color: #ecfdf5;
    }
    .card {
      width: 100%;
      max-width: 540px;
      padding: 32px 30px;
      border-radius: 20px;
      background: rgba(14, 34, 26, 0.88);
      border: 1px solid rgba(52, 211, 153, 0.28);
      box-shadow: 0 24px 64px rgba(0, 0, 0, 0.55);
      text-align: center;
    }
    .badges {
      display: flex;
      justify-content: center;
      flex-wrap: wrap;
      gap: 8px;
      margin-bottom: 14px;
    }
    .tag {
      display: inline-block;
      padding: 5px 12px;
      border-radius: 8px;
      background: rgba(16, 185, 129, 0.16);
      border: 1px solid rgba(52, 211, 153, 0.35);
      color: #6ee7b7;
      font-size: 11px;
      font-weight: 700;
      letter-spacing: 0.08em;
      text-transform: uppercase;
    }
    .flag {
      background: rgba(56, 189, 248, 0.14);
      border-color: rgba(56, 189, 248, 0.35);
      color: #7dd3fc;
    }
    h1 {
      margin: 0 0 8px;
      font-size: 26px;
      font-weight: 700;
      color: #f0fdf4;
    }
    .pkg {
      margin: 0 0 18px;
      font-size: 13px;
      color: #6ee7b7;
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    }
    .desc {
      margin: 0 0 22px;
      font-size: 14px;
      line-height: 1.6;
      color: #a7f3d0;
      opacity: 0.9;
    }
    .grid {
      display: grid;
      grid-template-columns: repeat(2, 1fr);
      gap: 10px;
      text-align: left;
    }
    .item {
      padding: 12px 14px;
      border-radius: 12px;
      background: rgba(6, 20, 15, 0.7);
      border: 1px solid rgba(52, 211, 153, 0.16);
    }
    .item strong {
      display: block;
      font-size: 13px;
      color: #ecfdf5;
      margin-bottom: 3px;
    }
    .item span {
      font-size: 12px;
      color: #86efac;
      opacity: 0.78;
    }
  </style>
</head>
<body>
  <main class="card">
    <div class="badges">
      <div class="tag">Native Android TV &amp; Mobile • Kotlin</div>
      <div class="tag flag">NEXUS_PREVIEW_STUB=${PREVIEW_STUB_ENABLED ? '1' : '0'}</div>
    </div>
    <h1>ShreeNexus TV</h1>
    <p class="pkg">shree.nexustv • Preview Port ${PORT}</p>
    <p class="desc">
      Dummy preview stub is active so this workspace serves cleanly with zero TypeScript or browser-runtime dependencies. All app UI &amp; D-Pad logic lives in <code>app/</code> (Kotlin + Jetpack Compose).
    </p>
    <section class="grid">
      <div class="item">
        <strong>Live TV</strong>
        <span>IPTV playlists &amp; instant zapping</span>
      </div>
      <div class="item">
        <strong>Video Player</strong>
        <span>Media3 ExoPlayer + GLSL AI+</span>
      </div>
      <div class="item">
        <strong>ShreeSurf</strong>
        <span>Ad Shield, StreamRadar &amp; TV Cursor</span>
      </div>
      <div class="item">
        <strong>File Manager</strong>
        <span>Local storage &amp; offline library</span>
      </div>
    </section>
  </main>
</body>
</html>`;

const server = http.createServer((req, res) => {
  const urlPath = (req.url || '/').split('?')[0];

  if (!PREVIEW_STUB_ENABLED) {
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end(JSON.stringify({ ok: true, previewStub: false, message: 'Preview stub disabled via NEXUS_PREVIEW_STUB=0' }));
    return;
  }

  if (urlPath === '/health' || urlPath === '/api/health') {
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
    res.end(
      JSON.stringify({
        ok: true,
        previewStub: true,
        flag: 'NEXUS_PREVIEW_STUB=1',
        app: 'shree.nexustv',
        runtime: 'kotlin-jetpack-compose',
        port: PORT
      })
    );
    return;
  }

  if (urlPath === '/favicon.ico') {
    res.writeHead(204);
    res.end();
    return;
  }

  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' });
  if (req.method === 'HEAD') {
    res.end();
    return;
  }
  res.end(html);
});

server.on('clientError', (_err, socket) => {
  if (socket && !socket.destroyed) {
    socket.end('HTTP/1.1 400 Bad Request\r\n\r\n');
  }
});

server.on('error', (err) => {
  if (err && err.code === 'EADDRINUSE') {
    console.log(`ShreeNexus preview already active on port ${PORT}`);
    process.exit(0);
  }
  console.error('ShreeNexus preview error:', err);
  process.exit(1);
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`ShreeNexus dummy preview listening on http://0.0.0.0:${PORT} (NEXUS_PREVIEW_STUB=${PREVIEW_STUB_ENABLED ? '1' : '0'})`);
});
