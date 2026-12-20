/**
 * Web Push yardımcıları (API §29). Saf modül: React bağımlılığı yok; tarayıcı nesneleri parametre olarak
 * verilir (testte sahte nesne geçilebilir).
 */

/** VAPID genel anahtarı (base64url) → `pushManager.subscribe` için Uint8Array. */
export function urlBase64ToUint8Array(base64String) {
  const value = typeof base64String === "string" ? base64String.trim() : "";
  const padding = "=".repeat((4 - (value.length % 4)) % 4);
  const base64 = (value + padding).replace(/-/g, "+").replace(/_/g, "/");
  const raw = atob(base64);
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i += 1) out[i] = raw.charCodeAt(i);
  return out;
}

/** İki anahtar (ArrayBuffer/Uint8Array) bayt bayt aynı mı? Biri yoksa false. */
export function sameKey(a, b) {
  if (!a || !b) return false;
  const x = a instanceof Uint8Array ? a : new Uint8Array(a);
  const y = b instanceof Uint8Array ? b : new Uint8Array(b);
  if (x.length !== y.length) return false;
  for (let i = 0; i < x.length; i += 1) if (x[i] !== y[i]) return false;
  return true;
}

/** iPhone/iPad (iPadOS masaüstü kimliği dahil) mi? */
export function isIosDevice(nav) {
  if (!nav) return false;
  const ua = String(nav.userAgent ?? "");
  if (/iPad|iPhone|iPod/.test(ua)) return true;
  return nav.platform === "MacIntel" && Number(nav.maxTouchPoints) > 1;
}

/** Site ana ekrandan (standalone) mı açıldı? */
export function isStandaloneDisplay(win) {
  if (!win) return false;
  if (win.navigator?.standalone === true) return true;
  try {
    return Boolean(win.matchMedia?.("(display-mode: standalone)")?.matches);
  } catch {
    return false;
  }
}

/**
 * Bu tarayıcıda push mümkün mü? → `{ supported, reason }`.
 * reason: null | "no-window" | "insecure-context" | "ios-home-screen" | "no-service-worker" |
 * "no-push-manager" | "no-notification".
 * iPhone'da push yalnız ana ekrana eklenmiş (standalone) sitede vardır (iOS 16.4+); Safari sekmesinde
 * PushManager hiç olmadığından iOS kontrolü API kontrollerinden önce yapılır.
 */
export function pushSupport(win = typeof window === "undefined" ? undefined : window) {
  if (!win) return { supported: false, reason: "no-window" };
  if (win.isSecureContext === false) return { supported: false, reason: "insecure-context" };
  const nav = win.navigator;
  if (isIosDevice(nav) && !isStandaloneDisplay(win)) return { supported: false, reason: "ios-home-screen" };
  if (!nav || !("serviceWorker" in nav)) return { supported: false, reason: "no-service-worker" };
  if (!("PushManager" in win)) return { supported: false, reason: "no-push-manager" };
  if (!("Notification" in win)) return { supported: false, reason: "no-notification" };
  return { supported: true, reason: null };
}

/** Desteklenmeme nedeni → kullanıcıya gösterilecek Türkçe açıklama. */
export const UNSUPPORTED_REASON_TEXT = Object.freeze({
  "no-window": "Tarayıcı bilgisi okunamadı.",
  "insecure-context": "Anlık bildirim yalnız güvenli bağlantıda (HTTPS) çalışır.",
  "ios-home-screen": "iPhone'da önce Paylaş → Ana Ekrana Ekle, sonra buradan açın.",
  "no-service-worker": "Bu tarayıcı anlık bildirimi desteklemiyor.",
  "no-push-manager": "Bu tarayıcı anlık bildirimi desteklemiyor.",
  "no-notification": "Bu tarayıcı anlık bildirimi desteklemiyor.",
});

/**
 * Cihaz kartı durumu. Öncelik: sunucu kapalı → desteklenmiyor/iOS → izin reddedildi → açık/kapalı.
 * → "server-disabled" | "ios-home-screen" | "unsupported" | "denied" | "on" | "off"
 * @param {{ serverEnabled?: boolean, support?: {supported:boolean, reason:string|null}, permission?: string, subscribed?: boolean }} s
 */
export function pushDeviceState({ serverEnabled, support, permission, subscribed } = {}) {
  if (serverEnabled === false) return "server-disabled";
  if (!support?.supported) return support?.reason === "ios-home-screen" ? "ios-home-screen" : "unsupported";
  if (permission === "denied") return "denied";
  return subscribed && permission === "granted" ? "on" : "off";
}

/** Durum → rozet (StatusBadge tone/icon/label). */
export const DEVICE_STATE_META = Object.freeze({
  on: { tone: "ok", icon: "pi-check-circle", label: "Açık" },
  off: { tone: "muted", icon: "pi-bell-slash", label: "Kapalı" },
  denied: { tone: "danger", icon: "pi-ban", label: "İzin reddedildi" },
  unsupported: { tone: "muted", icon: "pi-times-circle", label: "Desteklenmiyor" },
  "ios-home-screen": { tone: "warn", icon: "pi-mobile", label: "Ana ekrana ekleyin" },
  "server-disabled": { tone: "muted", icon: "pi-cog", label: "Yapılandırılmamış" },
});

const USER_AGENT_MAX = 255;

/**
 * PushSubscription → `POST /api/push/subscriptions` gövdesi `{ endpoint, keys: { p256dh, auth }, userAgent }`.
 * Eksik alan varsa null.
 */
export function subscriptionToRequest(subscription, userAgent) {
  const json = typeof subscription?.toJSON === "function" ? subscription.toJSON() : subscription;
  const endpoint = json?.endpoint;
  const p256dh = json?.keys?.p256dh;
  const auth = json?.keys?.auth;
  if (!endpoint || !p256dh || !auth) return null;
  const body = { endpoint, keys: { p256dh, auth } };
  if (typeof userAgent === "string" && userAgent) body.userAgent = userAgent.slice(0, USER_AGENT_MAX);
  return body;
}
