// Service worker mínimo: cache da casca do app para abrir mais rápido.
// As chamadas de mapa e de altitude sempre vão para a rede.
const CACHE = 'pontecel-desnivel-v6';
const SHELL = ['./', './index.html', './simulador.html', './manifest.json', './icon-192.png', './icon-512.png', './apple-touch-icon.png'];

self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)));
  self.skipWaiting();
});

self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(keys =>
    Promise.all(keys.filter(k => k !== CACHE).map(k => caches.delete(k)))
  ));
  self.clients.claim();
});

self.addEventListener('fetch', e => {
  const url = new URL(e.request.url);
  if (url.origin !== self.location.origin) return; // mapa e API: direto da rede
  e.respondWith(
    caches.match(e.request).then(hit => hit || fetch(e.request))
  );
});
