import { http } from "@/lib/http/client";

/** Web Push ve bildirim tercihleri (API §29). Tüm roller, yalnız kendi kayıtları. */
export const pushService = {
  /** → `{ enabled, publicKey }`; sunucuda VAPID yoksa `{ enabled: false, publicKey: null }`. */
  config: () => http.get("/push/config"),
  /** `{ endpoint, keys: { p256dh, auth }, userAgent? }` → 201 yeni / 200 var olan. */
  subscribe: (body) => http.post("/push/subscriptions", body),
  /** → 204 (yoksa da 204). */
  unsubscribe: (endpoint) => http.del(`/push/subscriptions?endpoint=${encodeURIComponent(endpoint)}`),
  /** → `[{ category, pushEnabled, locked }]` (OTHER hariç). */
  getPreferences: () => http.get("/notification-preferences"),
  /** `items: [{ category, pushEnabled }]` → güncel liste. OPERATIONS kapatılırsa 400. */
  savePreferences: (items) => http.put("/notification-preferences", { items }),
};
