import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const port = Number(process.env.DEFAULT_APP_PORT || 3000);
const host = '0.0.0.0';
const indexPath = path.join(__dirname, 'index.html');
const indexHtml = fs.readFileSync(indexPath, 'utf8');

const server = http.createServer((req, res) => {
  const urlPath = (req.url || '/').split('?')[0];

  if (urlPath === '/health' || urlPath === '/healthz') {
    const body = JSON.stringify({ ok: true, app: 'ShreeNexus' });
    res.writeHead(200, {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store'
    });
    if (req.method !== 'HEAD') res.end(body);
    else res.end();
    return;
  }

  res.writeHead(200, {
    'Content-Type': 'text/html; charset=utf-8',
    'Cache-Control': 'no-store'
  });
  if (req.method !== 'HEAD') res.end(indexHtml);
  else res.end();
});

server.listen(port, host, () => {
  console.log(`ShreeNexus simple preview running at http://${host}:${port}`);
});
