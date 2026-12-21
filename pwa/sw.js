/* Sri Kumaran Agro Service — Controlled Service Worker (Phase 11)
 * Security rules:
 *  - NEVER cache OTP, login, token, password, profile mutation, or payment endpoints.
 *  - Only cache static app-shell assets and allow safe fallback to offline.html.
 */
const APP_CACHE = "skas-shell-v11.0.0";
const SHELL_ASSETS = [
  "./",
  "./index.html",
  "./offline.html",
  "./manifest.webmanifest",
  "./icon.svg"
];

const NEVER_CACHE_PATTERNS = [
  "/api/auth/",
  "/api/otp",
  "/login",
  "/token",
  "/password",
  "/api/farmer/payment-intents",
  "/api/staff/offline-bills/sync",
  "/api/push/subscribe",
  "/api/push/unsubscribe"
];

function shouldBypassCache(url) {
  const path = url.pathname.toLowerCase();
  if (NEVER_CACHE_PATTERNS.some((p) => path.includes(p))) return true;
  if (url.searchParams.has("token") || url.searchParams.has("otp")) return true;
  return false;
}

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(APP_CACHE).then((cache) => cache.addAll(SHELL_ASSETS))
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(
        keys
          .filter((key) => key !== APP_CACHE)
          .map((key) => caches.delete(key))
      )
    ).then(() => self.clients.claim())
  );
});

self.addEventListener("message", (event) => {
  if (event.data && event.data.type === "SKIP_WAITING") {
    self.skipWaiting();
  }
  if (event.data && event.data.type === "CLEAR_CACHE") {
    event.waitUntil(
      caches.keys().then((keys) => Promise.all(keys.map((k) => caches.delete(k))))
    );
  }
});

self.addEventListener("fetch", (event) => {
  const req = event.request;
  if (req.method !== "GET") return;

  const url = new URL(req.url);
  if (shouldBypassCache(url)) {
    event.respondWith(fetch(req));
    return;
  }

  // Navigations: network-first, fall back to cached shell or offline.html
  if (req.mode === "navigate") {
    event.respondWith(
      fetch(req)
        .then((res) => {
          if (res && res.ok) {
            const copy = res.clone();
            caches.open(APP_CACHE).then((cache) => cache.put("./index.html", copy));
          }
          return res;
        })
        .catch(() =>
          caches.match(req).then((hit) => hit || caches.match("./offline.html"))
        )
    );
    return;
  }

  // Same-origin static assets: stale-while-revalidate
  if (url.origin === self.location.origin && !url.pathname.startsWith("/api/")) {
    event.respondWith(
      caches.match(req).then((cached) => {
        const fetched = fetch(req)
          .then((res) => {
            if (res && res.ok && res.type === "basic") {
              const copy = res.clone();
              caches.open(APP_CACHE).then((cache) => cache.put(req, copy));
            }
            return res;
          })
          .catch(() => cached || caches.match("./offline.html"));
        return cached || fetched;
      })
    );
    return;
  }

  // API reads: network-first, do NOT persist sensitive API responses in SW CacheStorage
  event.respondWith(fetch(req));
});

// Web Push notification handler (VAPID-backed; no Firebase)
self.addEventListener("push", (event) => {
  if (!event.data) return;
  let payload = {};
  try {
    payload = event.data.json();
  } catch {
    payload = { title: "Sri Kumaran Agro Service", body: event.data.text() };
  }

  const title = payload.title || "Sri Kumaran Agro Service";
  const tag = payload.dedupKey || payload.tag || "skas-alert";
  const options = {
    body: payload.body || "You have a new update on your farmer account.",
    icon: "./icon.svg",
    badge: "./icon.svg",
    tag,
    renotify: false,
    data: {
      url: payload.url || "./index.html#notifications"
    }
  };

  event.waitUntil(self.registration.showNotification(title, options));
});

self.addEventListener("notificationclick", (event) => {
  event.notification.close();
  const targetUrl = (event.notification.data && event.notification.data.url) || "./index.html";
  event.waitUntil(
    self.clients.matchAll({ type: "window", includeUncontrolled: true }).then((clients) => {
      for (const client of clients) {
        if ("focus" in client) {
          client.navigate(targetUrl).catch(() => {});
          return client.focus();
        }
      }
      if (self.clients.openWindow) return self.clients.openWindow(targetUrl);
    })
  );
});
