// Service Worker PWA (iOS + Android + Desktop)
// Faz cache apenas do app shell da mesma origem; nunca intercepta chamadas ao Supabase/CDNs.

const CACHE_NAME = 'fs-ltda-obsidian-v17';
const SHELL_ASSETS = [
  './',
  './index.html',
  './style.css',
  './phone-style.css',
  './obsidian-theme.css?v=11',
  './shopping.css?v=8',
  './app.js?v=9',
  './shopping.js?v=11',
  './receipt-engine.js?v=3',
  './ai-engine.js?v=1',
  './ai-finance.js?v=1',
  './db.js',
  './ui.js',
  './utils.js',
  './recurrence.js',
  './insights.js',
  './export.js',
  './notifications.js',
  './chart-manager.js',
  './manifest.json',
  './media/logo-fs.svg'
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(SHELL_ASSETS)).catch(() => {})
  );
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  // Nunca intercepta requisições externas (Supabase, CDN de fontes/gráficos)
  if (url.origin !== self.location.origin) return;

  // Network-first com fallback para cache (garante atualização automática e abertura offline no iPhone)
  const networkFetch = req.mode === 'navigate'
    ? fetch(req, { cache: 'no-cache' })
    : fetch(req);
  event.respondWith(
    networkFetch
      .then((res) => {
        if (res && res.ok) {
          const copy = res.clone();
          caches.open(CACHE_NAME).then((cache) => cache.put(req, copy)).catch(() => {});
        }
        return res;
      })
      .catch(() => caches.match(req))
  );
});
