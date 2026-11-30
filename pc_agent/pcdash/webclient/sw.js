/* Service worker: lets the dashboard be installed as an app and open while the PC is away
   (it then shows "connecting" until the PC answers). Network first, so a new agent version
   is used as soon as the PC is reachable; the cache is only the fallback. */
'use strict';
const CACHE = 'pcdash-web-v1';
const SHELL = ['./', 'index.html', 'app.css', 'app.js', 'widgets.js', 'widgets-extra.js', 'i18n.js', 'icons.js', 'icon.svg',
  'icon-192.png', 'icon-512.png', 'manifest.webmanifest'];

self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).catch(() => {}).then(() => self.skipWaiting()));
});

self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(keys => Promise.all(keys.filter(k => k !== CACHE).map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});

self.addEventListener('fetch', e => {
  const req = e.request, url = new URL(req.url);
  if (req.method !== 'GET' || url.origin !== location.origin || url.pathname === '/ws' || url.pathname.startsWith('/ca.')) return;
  e.respondWith(fetch(req).then(res => {
    if (res.ok) { const copy = res.clone(); caches.open(CACHE).then(c => c.put(req, copy)).catch(() => {}); }
    return res;
  }).catch(() => caches.match(req, { ignoreSearch: true }).then(r => r || caches.match('index.html'))));
});
