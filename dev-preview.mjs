import http from 'node:http';

const PORT = 3000;

const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>ShreeNexus TV (Kotlin)</title>
  <style>
    body {
      margin: 0;
      font-family: system-ui, -apple-system, sans-serif;
      background: radial-gradient(circle at top, #0D2018 0%, #07110D 65%, #040907 100%);
      color: #ECFDF5;
      display: grid;
      place-items: center;
      min-height: 100vh;
    }
    .card {
      background: rgba(16, 36, 27, 0.85);
      border: 1px solid rgba(52, 211, 153, 0.25);
      border-radius: 18px;
      padding: 32px 36px;
      max-width: 500px;
      text-align: center;
      box-shadow: 0 24px 60px rgba(0, 0, 0, 0.55);
    }
    .badge {
      display: inline-block;
      background: #10B981;
      color: #032216;
      font-weight: 700;
      font-size: 12px;
      letter-spacing: 0.06em;
      padding: 5px 12px;
      border-radius: 999px;
      margin-bottom: 14px;
    }
    h1 { margin: 0 0 10px; font-size: 24px; color: #F0FDF4; }
    p { margin: 0; color: #A7F3D0; font-size: 14px; line-height: 1.6; opacity: 0.88; }
  </style>
</head>
<body>
  <div class="card">
    <div class="badge">ANDROID TV • 100% KOTLIN</div>
    <h1>ShreeNexus (shree.nexustv)</h1>
    <p>Preview server is active on port ${PORT}. Safe to delete in GitHub — your full Android TV APK (Live TV, Video Player, File Manager &amp; ShreeSurf Browser) is 100% Kotlin in <code>app/</code>.</p>
  </div>
</body>
</html>`;

const server = http.createServer((_req, res) => {
  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
  res.end(html);
});

server.on('error', (err) => {
  if (err && err.code === 'EADDRINUSE') {
    console.log(`Port ${PORT} is already serving ShreeNexus preview.`);
    process.exit(0);
  }
  console.error('Preview server error:', err);
  process.exit(1);
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`ShreeNexus preview stub running on http://0.0.0.0:${PORT}`);
});
