import http from 'node:http';

const PORT = Number(process.env.PORT || 3000);

const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>ShreeNexus TV (Kotlin)</title>
  <style>
    body { margin: 0; font-family: system-ui, sans-serif; background: #090C11; color: #F3F6FA; display: grid; place-items: center; min-height: 100vh; }
    .card { background: #121720; border: 1px solid #283142; border-radius: 14px; padding: 28px 32px; max-width: 480px; text-align: center; }
    .badge { display: inline-block; background: #FF5A1F; color: #000; font-weight: 700; font-size: 12px; padding: 4px 10px; border-radius: 999px; margin-bottom: 12px; }
    h1 { margin: 0 0 8px; font-size: 22px; }
    p { margin: 0; color: #9AA5B8; font-size: 14px; line-height: 1.5; }
  </style>
</head>
<body>
  <div class="card">
    <div class="badge">ANDROID TV • 100% KOTLIN</div>
    <h1>ShreeNexus (tv.shree.nexus)</h1>
    <p>AI Studio preview keep-alive stub. Safe to delete in GitHub — does not affect the Kotlin/Gradle Android APK build.</p>
  </div>
</body>
</html>`;

const server = http.createServer((_req, res) => {
  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
  res.end(html);
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`ShreeNexus preview stub running on http://0.0.0.0:${PORT}`);
});
