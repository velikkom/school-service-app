import { sameKey, subscriptionToRequest, urlBase64ToUint8Array } from "./pushSupport";

/**
 * Tarayıcı tarafı push işlemleri (service worker + PushManager). React'ten bağımsız; `nav`/`NotificationApi`
 * parametreleri testte sahte nesneyle değiştirilebilir. Çağıranlar önce `pushSupport()` ile destek kontrolü yapar.
 */
export const SW_URL = "/sw.js";

/** Mevcut kayıt + abonelik (kayıt yoksa ikisi de null). Service worker kaydetmez. */
export async function readDeviceSubscription(nav = navigator) {
  const registration = (await nav.serviceWorker.getRegistration("/")) ?? null;
  const subscription = registration ? await registration.pushManager.getSubscription() : null;
  return { registration, subscription };
}

/** `/sw.js` kaydı (kapsam "/") ve etkinleşmesini bekler. */
export async function registerWorker(nav = navigator) {
  await nav.serviceWorker.register(SW_URL, { scope: "/" });
  return nav.serviceWorker.ready;
}

/** İzin ister (zaten verildiyse sormaz). → "granted" | "denied" | "default" */
export async function requestPermission(NotificationApi = globalThis.Notification) {
  if (!NotificationApi) return "denied";
  if (NotificationApi.permission === "granted" || NotificationApi.permission === "denied") return NotificationApi.permission;
  return NotificationApi.requestPermission();
}

/**
 * Abonelik oluşturur; var olan abonelik farklı bir sunucu anahtarına aitse önce iptal eder.
 * → PushSubscription
 */
export async function ensureSubscription(registration, publicKey) {
  const applicationServerKey = urlBase64ToUint8Array(publicKey);
  const existing = await registration.pushManager.getSubscription();
  if (existing) {
    const currentKey = existing.options?.applicationServerKey;
    if (!currentKey || sameKey(currentKey, applicationServerKey)) return existing;
    await existing.unsubscribe().catch(() => false);
  }
  return registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey });
}

/** Abonelikten backend gövdesi (userAgent dahil). */
export function requestBodyFor(subscription, nav = typeof navigator === "undefined" ? undefined : navigator) {
  return subscriptionToRequest(subscription, nav?.userAgent);
}

/**
 * Çıkışta çağrılmak üzere (oturum henüz açıkken, logout isteğinden ÖNCE): bu cihazın aboneliğini backend'den
 * siler ve yerelde iptal eder; ortak cihazda sonraki kullanıcıya önceki hesabın bildirimleri gitmez.
 * Hata fırlatmaz. → true: abonelik vardı ve iptal edildi.
 */
export async function unsubscribeThisDevice({ deleteOnServer, nav = typeof navigator === "undefined" ? undefined : navigator } = {}) {
  try {
    if (!nav?.serviceWorker) return false;
    const { subscription } = await readDeviceSubscription(nav);
    if (!subscription) return false;
    if (deleteOnServer) await Promise.resolve().then(() => deleteOnServer(subscription.endpoint)).catch(() => {});
    await subscription.unsubscribe();
    return true;
  } catch {
    return false;
  }
}
