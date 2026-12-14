import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const port = Number(process.env.PORT || process.env.DEFAULT_APP_PORT || 3000);
const host = '0.0.0.0';
const indexPath = path.join(__dirname, 'index.html');
const publicDir = path.join(__dirname, 'public');

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon'
};

const server = http.createServer((req, res) => {
  const urlPath = (req.url || '/').split('?')[0];

  if (urlPath === '/health' || urlPath === '/healthz') {
    res.writeHead(200, {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store'
    });
    if (req.method !== 'HEAD') res.end(JSON.stringify({ ok: true, app: 'ShreeNexus' }));
    else res.end();
    return;
  }

  if (urlPath !== '/') {
    const safePath = path.normalize(urlPath).replace(/^(\.\.[\/\\])+/, '');
    const candidateFile = path.join(publicDir, safePath);
    if (candidateFile.startsWith(publicDir) && fs.existsSync(candidateFile) && fs.statSync(candidateFile).isFile()) {
      const ext = path.extname(candidateFile).toLowerCase();
      const contentType = MIME_TYPES[ext] || 'application/octet-stream';
      res.writeHead(200, {
        'Content-Type': contentType,
        'Cache-Control': 'public, max-age=3600'
      });
      if (req.method !== 'HEAD') {
        fs.createReadStream(candidateFile).pipe(res);
      } else {
        res.end();
      }
      return;
    }
  }

  const indexHtml = fs.existsSync(indexPath) ? fs.readFileSync(indexPath, 'utf8') : '<h1>ShreeNexus</h1>';
  res.writeHead(200, {
    'Content-Type': 'text/html; charset=utf-8',
    'Cache-Control': 'no-store'
  });
  if (req.method !== 'HEAD') res.end(indexHtml);
  else res.end();
});

server.on('error', (err) => {
  console.error('Server error:', err);
});

server.listen(port, host, () => {
  console.log(`ShreeNexus preview running at http://${host}:${port}`);
});
