// Service Worker PWA (iOS + Android + Desktop)
// Faz cache apenas do app shell da mesma origem; nunca intercepta chamadas ao Supabase/CDNs.

const CACHE_NAME = 'fs-ltda-obsidian-v6';
const SHELL_ASSETS = [
  './',
  './index.html',
  './style.css',
  './phone-style.css',
  './obsidian-theme.css',
  './shopping.css',
  './app.js',
  './shopping.js',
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
  event.respondWith(
    fetch(req)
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
