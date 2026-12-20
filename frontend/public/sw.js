/* ServisFlow service worker — yalnız Web Push (docs/API.md §29). Önbellek/çevrimdışı yok.
 * Düz JS: derleme adımı ve import yok. Yük: { id, title, body, category, link } (adres içermez).
 */
/* global self */

var DEFAULT_TITLE = "ServisFlow";
var ICON = "/icons/icon-192.png";
var BADGE = "/icons/badge-96.png";

/** Yalnız uygulama içi yol: "/" ile başlar, "//" veya "/\" ile başlamaz, boşluk/kontrol karakteri yok (safeInternalLink ile aynı kural). */
function safeLink(link) {
  if (typeof link !== "string") return "/";
  var value = link.trim();
  if (value.charAt(0) !== "/" || value.indexOf("//") === 0 || value.indexOf("/\\") === 0) return "/";
  if (/[\s\u0000-\u001f\u007f]/.test(value)) return "/";
  return value;
}

function parsePayload(event) {
  if (!event.data) return {};
  try {
    var data = event.data.json();
    return data && typeof data === "object" ? data : {};
  } catch {
    try {
      return { body: event.data.text() };
    } catch {
      return {};
    }
  }
}

self.addEventListener("install", function () {
  self.skipWaiting();
});

self.addEventListener("activate", function (event) {
  event.waitUntil(self.clients.claim());
});

self.addEventListener("push", function (event) {
  var data = parsePayload(event);
  var title = typeof data.title === "string" && data.title ? data.title : DEFAULT_TITLE;
  var options = {
    body: typeof data.body === "string" ? data.body : "",
    icon: ICON,
    badge: BADGE,
    lang: "tr",
    data: { link: safeLink(data.link), category: typeof data.category === "string" ? data.category : "OTHER" },
  };
  if (data.id !== undefined && data.id !== null) {
    options.tag = "n-" + data.id;
  }
  event.waitUntil(self.registration.showNotification(title, options));
});

self.addEventListener("notificationclick", function (event) {
  event.notification.close();
  var link = safeLink(event.notification.data && event.notification.data.link);
  var target = new URL(link, self.location.origin).href;

  event.waitUntil(
    self.clients.matchAll({ type: "window", includeUncontrolled: true }).then(function (list) {
      for (var i = 0; i < list.length; i++) {
        var client = list[i];
        if (new URL(client.url).origin !== self.location.origin) continue;
        return client.focus().then(function (focused) {
          var c = focused || client;
          if (c.url === target || typeof c.navigate !== "function") return c;
          return c.navigate(target).catch(function () {
            return self.clients.openWindow(target);
          });
        });
      }
      return self.clients.openWindow(target);
    }),
  );
});
