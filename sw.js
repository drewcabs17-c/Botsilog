/* Botsilog service worker: cache the app shell for fast repeat loads.
   API/database requests always go to the network. */
const CACHE = 'botsilog-v51';
const SHELL = [
  './', 'index.html', 'styles.css?v=51', 'app.js?v=51', 'config.js?v=51', 'menu-data.js?v=51',
  'manifest.webmanifest?v=51',
  'icons/icon.svg', 'icons/maskable.svg'
];
self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});
self.addEventListener('fetch', (e) => {
  const url = new URL(e.request.url);
  if (e.request.method !== 'GET' || url.origin !== self.location.origin) return;
  if (/botsilog-apk(-2)?\.js$/.test(url.pathname)) return; // 530K APK: fetch on tap only, never cache
  e.respondWith(
    fetch(e.request, { cache: 'no-store' })
      .then((res) => {
        const copy = res.clone();
        caches.open(CACHE).then((c) => c.put(e.request, copy));
        return res;
      })
      .catch(() => caches.match(e.request, { ignoreSearch: true }).then((hit) => hit || caches.match('index.html')))
  );
});
