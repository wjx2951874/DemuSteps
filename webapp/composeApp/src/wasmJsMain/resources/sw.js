// Demu 刷步 · 离线兜底（Service Worker）
// wasm 存在 IndexedDB；这里让「启动页 + 入口脚本」离线可用。
const CACHE = 'demu-shell-20261114d';

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(['/'])).catch(() => {}));
  self.skipWaiting();
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

function put(c, key, res) {
  if (res && res.ok) return c.put(key, res.clone());
  return Promise.resolve();
}

self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;

  const isShell = url.pathname === '/' || url.pathname === '/index.html';
  const isEntry = url.pathname.endsWith('/demu.js');
  if (!isShell && !isEntry) return;

  if (isEntry) {
    // 入口脚本：本地优先（断网也能起），联网时顺手更新
    e.respondWith(
      caches.open(CACHE).then((c) =>
        c.match(req.url).then((hit) => {
          const net = fetch(req).then((res) => { put(c, req.url, res); return res; }).catch(() => null);
          return hit || net || Response.error();
        })
      )
    );
    return;
  }

  // 启动页：联网优先，断网回本地
  e.respondWith(
    caches.open(CACHE).then((c) =>
      fetch(req)
        .then((res) => { put(c, '/', res); return res; })
        .catch(() => c.match('/').then((hit) => hit || c.match(req) || Response.error()))
    )
  );
});
