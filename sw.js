/* Offline shell for VeloMusic web. API calls always go to the network. */
const CACHE = 'velomusic-v26';
const SHELL = [
  './', 'index.html', 'css/app.css',
  'js/icons.js', 'js/util.js', 'js/store.js', 'js/sync.js', 'js/api.js', 'js/player.js', 'js/ui.js', 'js/connect.js',
  'js/views-home.js', 'js/views-search.js', 'js/views-library.js', 'js/views-youtube.js', 'js/views-me.js', 'js/views-player.js', 'js/views-import.js',
  'js/app.js', 'assets/icon.svg', 'assets/app-icon.svg', 'manifest.webmanifest',
];

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting()).catch(() => {}));
});

self.addEventListener('activate', (e) => {
  e.waitUntil(caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim()));
});

self.addEventListener('fetch', (e) => {
  const url = new URL(e.request.url);
  if (url.origin !== location.origin) return;
  if (e.request.method !== 'GET') return;
  e.respondWith(
    fetch(e.request).then((res) => {
      const copy = res.clone();
      caches.open(CACHE).then((c) => c.put(e.request, copy)).catch(() => {});
      return res;
    }).catch(() => caches.match(e.request).then((hit) => hit || caches.match('index.html')))
  );
});
