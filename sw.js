const CACHE = "pdf-command-bot-v1";
const PDF_LIB_URL =
  "ht" + "tps://" + "unpkg" + ".com/pdf-lib@1.17.1/dist/pdf-lib.min.js";
const ASSETS = ["./", "./index.html", "./manifest.json", "./icon.svg", PDF_LIB_URL];

self.addEventListener("install", (event) => {
  event.waitUntil(caches.open(CACHE).then((cache) => cache.addAll(ASSETS)));
  self.skipWaiting();
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))
    )
  );
  self.clients.claim();
});

self.addEventListener("fetch", (event) => {
  event.respondWith(
    caches.match(event.request).then((cached) => cached || fetch(event.request))
  );
});
