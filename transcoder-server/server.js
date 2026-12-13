const express = require('express');
const { spawn } = require('child_process');

const app = express();
const PORT = parseInt(process.env.PORT || '7860', 10);
const ACCESS_TOKEN = (process.env.ACCESS_TOKEN || '').trim();

// Supported custom quality profiles matching ShreeNexus StreamQualityCap IDs
const QUALITY_PROFILES = {
  '1080p': { height: 1080, videoBitrate: '3200k', maxrate: '3600k', bufsize: '6400k', audioBitrate: '128k' },
  '720p':  { height: 720,  videoBitrate: '1800k', maxrate: '2100k', bufsize: '3600k', audioBitrate: '128k' },
  '540p':  { height: 540,  videoBitrate: '1100k', maxrate: '1300k', bufsize: '2200k', audioBitrate: '96k' },
  '480p':  { height: 480,  videoBitrate: '800k',  maxrate: '950k',  bufsize: '1600k', audioBitrate: '96k' },
  '360p':  { height: 360,  videoBitrate: '480k',  maxrate: '580k',  bufsize: '960k',  audioBitrate: '64k' }
};

// Block SSRF to private/loopback network ranges
function isAllowedPublicHttpUrl(raw) {
  try {
    const parsed = new URL(raw);
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return false;
    const host = parsed.hostname.toLowerCase();
    if (
      host === 'localhost' ||
      host === '127.0.0.1' ||
      host === '::1' ||
      host.startsWith('10.') ||
      host.startsWith('192.168.') ||
      host.startsWith('169.254.') ||
      /^172\.(1[6-9]|2\d|3[0-1])\./.test(host)
    ) {
      return false;
    }
    return true;
  } catch {
    return false;
  }
}

app.get('/', (_req, res) => {
  res.json({
    service: 'ShreeNexus Live Cloud Transcoder Relay',
    status: 'ready',
    qualities: Object.keys(QUALITY_PROFILES)
  });
});

app.get('/stream', (req, res) => {
  // Enforce optional ACCESS_TOKEN Bearer protection
  if (ACCESS_TOKEN) {
    const auth = req.headers.authorization || '';
    if (auth !== `Bearer ${ACCESS_TOKEN}`) {
      return res.status(401).json({ error: 'Unauthorized' });
    }
  }

  const srcUrl = typeof req.query.url === 'string' ? req.query.url.trim() : '';
  const qKey = typeof req.query.q === 'string' ? req.query.q.trim().toLowerCase() : '720p';
  const profile = QUALITY_PROFILES[qKey] || QUALITY_PROFILES['720p'];

  if (!srcUrl || !isAllowedPublicHttpUrl(srcUrl)) {
    return res.status(400).json({ error: 'Invalid or blocked source stream URL' });
  }

  const customHeaders = [];
  const origReferer = req.headers['x-original-referer'];
  const origCookie = req.headers['x-original-cookie'];
  const origUa = req.headers['x-original-ua'];
  if (typeof origReferer === 'string' && origReferer) customHeaders.push(`Referer: ${origReferer}`);
  if (typeof origCookie === 'string' && origCookie) customHeaders.push(`Cookie: ${origCookie}`);

  const ffmpegArgs = [
    '-hide_banner',
    '-loglevel', 'error',
    '-reconnect', '1',
    '-reconnect_streamed', '1',
    '-reconnect_delay_max', '4'
  ];

  if (typeof origUa === 'string' && origUa) {
    ffmpegArgs.push('-user_agent', origUa);
  }
  if (customHeaders.length > 0) {
    ffmpegArgs.push('-headers', `${customHeaders.join('\r\n')}\r\n`);
  }

  // Real-time RAM-only fragmented MP4 transcode pipe (saves mobile data immediately without downloading full file)
  ffmpegArgs.push(
    '-i', srcUrl,
    '-vf', `scale=-2:'min(${profile.height},ih)'`,
    '-c:v', 'libx264',
    '-preset', 'veryfast',
    '-tune', 'zerolatency',
    '-b:v', profile.videoBitrate,
    '-maxrate', profile.maxrate,
    '-bufsize', profile.bufsize,
    '-pix_fmt', 'yuv420p',
    '-c:a', 'aac',
    '-b:a', profile.audioBitrate,
    '-ac', '2',
    '-movflags', 'frag_keyframe+empty_moov+default_base_moof',
    '-f', 'mp4',
    'pipe:1'
  );

  res.setHeader('Content-Type', 'video/mp4');
  res.setHeader('Cache-Control', 'no-store');

  // Use 'ignore' for stderr so FFmpeg logs never fill the 64KB OS pipe buffer and deadlock the worker process
  const ffmpeg = spawn('ffmpeg', ffmpegArgs, { stdio: ['ignore', 'pipe', 'ignore'] });
  ffmpeg.stdout.pipe(res);

  const killFfmpeg = () => {
    if (!ffmpeg.killed) {
      try { ffmpeg.kill('SIGKILL'); } catch (_) {}
    }
  };

  ffmpeg.on('error', () => {
    killFfmpeg();
    if (!res.headersSent) res.status(500).end();
  });

  // Terminate FFmpeg immediately when ShreeNexus stops playback, switches quality, or disconnects
  req.on('close', killFfmpeg);
  res.on('close', killFfmpeg);
  res.on('error', killFfmpeg);
});

app.listen(PORT, '0.0.0.0', () => {
  console.log(`ShreeNexus Live Cloud Transcoder listening on port ${PORT}`);
});
