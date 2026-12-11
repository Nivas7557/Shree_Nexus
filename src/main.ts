interface PreviewModule {
  title: string;
  subtitle: string;
  tag: string;
}

const modules: PreviewModule[] = [
  { title: 'Live TV', subtitle: 'IPTV playlists, favorites & instant zapping', tag: 'D-Pad Ready' },
  { title: 'Video Player', subtitle: 'Media3 ExoPlayer + GLSL AI+ & Hold-OK Menu', tag: 'Cinema' },
  { title: 'ShreeSurf', subtitle: 'Ad Shield, StreamRadar & Windows Arrow/Hand Pointer', tag: 'Browser' },
  { title: 'File Manager', subtitle: 'Internal/USB browsing, Rename, Info & Delete', tag: 'Storage' }
];

const root = document.getElementById('app');

if (root) {
  document.documentElement.style.cssText = 'height:100%;margin:0;background:#040a08;color:#ecfdf5;font-family:system-ui,-apple-system,Segoe UI,sans-serif;';
  document.body.style.cssText = 'margin:0;min-height:100vh;display:grid;place-items:center;padding:24px;box-sizing:border-box;background:radial-gradient(circle at 50% 0%,#0f2e22 0%,#06130e 58%,#030806 100%);';

  const card = document.createElement('main');
  card.style.cssText = [
    'width:100%',
    'max-width:620px',
    'padding:30px',
    'border-radius:20px',
    'background:rgba(12,30,24,0.88)',
    'border:1px solid rgba(52,211,153,0.32)',
    'box-shadow:0 24px 64px rgba(0,0,0,0.55)',
    'box-sizing:border-box'
  ].join(';');

  const badge = document.createElement('div');
  badge.textContent = 'NATIVE ANDROID TV • KOTLIN + JETPACK COMPOSE';
  badge.style.cssText = [
    'display:inline-block',
    'padding:5px 12px',
    'border-radius:8px',
    'background:rgba(16,185,129,0.16)',
    'border:1px solid rgba(52,211,153,0.35)',
    'color:#6ee7b7',
    'font-size:11px',
    'font-weight:700',
    'letter-spacing:0.08em',
    'margin-bottom:14px'
  ].join(';');

  const heading = document.createElement('h1');
  heading.textContent = 'ShreeNexus TV Suite';
  heading.style.cssText = 'margin:0 0 6px;font-size:26px;font-weight:700;color:#f0fdf4;';

  const pkg = document.createElement('p');
  pkg.textContent = 'shree.nexustv  •  android/app/ (100% Kotlin Android Gradle Project)';
  pkg.style.cssText = 'margin:0 0 18px;font-size:13px;color:#6ee7b7;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;';

  const desc = document.createElement('p');
  desc.textContent = 'Lightweight TypeScript + Vite preview stub at root. Your complete Kotlin + Jetpack Compose Android project sits safely inside android/ with workflows untouched.';
  desc.style.cssText = 'margin:0 0 22px;font-size:14px;line-height:1.6;color:#a7f3d0;';

  const grid = document.createElement('section');
  grid.style.cssText = 'display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:10px;';

  for (const mod of modules) {
    const tile = document.createElement('div');
    tile.style.cssText = [
      'padding:14px',
      'border-radius:12px',
      'background:rgba(6,20,15,0.75)',
      'border:1px solid rgba(52,211,153,0.2)'
    ].join(';');

    const top = document.createElement('div');
    top.style.cssText = 'display:flex;justify-content:space-between;align-items:center;margin-bottom:5px;gap:8px;';

    const title = document.createElement('strong');
    title.textContent = mod.title;
    title.style.cssText = 'font-size:14px;color:#ecfdf5;';

    const tag = document.createElement('span');
    tag.textContent = mod.tag;
    tag.style.cssText = 'font-size:10px;font-weight:700;color:#34d399;text-transform:uppercase;letter-spacing:0.06em;';

    const sub = document.createElement('div');
    sub.textContent = mod.subtitle;
    sub.style.cssText = 'font-size:12px;color:#86efac;opacity:0.82;line-height:1.45;';

    top.append(title, tag);
    tile.append(top, sub);
    grid.appendChild(tile);
  }

  card.append(badge, heading, pkg, desc, grid);
  root.replaceChildren(card);
}
