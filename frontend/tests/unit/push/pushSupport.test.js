import { describe, it, expect } from "vitest";
import {
  DEVICE_STATE_META,
  UNSUPPORTED_REASON_TEXT,
  isIosDevice,
  isStandaloneDisplay,
  pushDeviceState,
  pushSupport,
  sameKey,
  subscriptionToRequest,
  urlBase64ToUint8Array,
} from "@/features/push/lib/pushSupport";

const ANDROID_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36";
const IPHONE_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 Version/17.5 Mobile/15E148 Safari/604.1";
const MAC_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/17.5 Safari/605.1.15";

/** Tam destekli sahte pencere; `over` ile alanlar ezilir (undefined → alan silinir). */
function fakeWindow({ nav = {}, standalone = false, ...over } = {}) {
  const win = {
    isSecureContext: true,
    navigator: { userAgent: ANDROID_UA, platform: "Linux armv8l", maxTouchPoints: 5, serviceWorker: {}, ...nav },
    PushManager: function PushManager() {},
    Notification: function Notification() {},
    matchMedia: (q) => ({ matches: standalone && q === "(display-mode: standalone)" }),
    ...over,
  };
  for (const [k, v] of Object.entries(over)) if (v === undefined) delete win[k];
  for (const [k, v] of Object.entries(nav)) if (v === undefined) delete win.navigator[k];
  return win;
}

describe("urlBase64ToUint8Array", () => {
  it("base64url (dolgusuz, - ve _) → baytlar", () => {
    // 0xfb 0xff 0xfe → base64 "+//+" → base64url "-__-"
    expect(Array.from(urlBase64ToUint8Array("-__-"))).toEqual([0xfb, 0xff, 0xfe]);
    expect(Array.from(urlBase64ToUint8Array("AQ"))).toEqual([1]);
    expect(Array.from(urlBase64ToUint8Array("AQI"))).toEqual([1, 2]);
    expect(Array.from(urlBase64ToUint8Array(" AQID "))).toEqual([1, 2, 3]);
  });

  it("65 baytlık VAPID anahtarını çözer", () => {
    const bytes = new Uint8Array(65).map((_, i) => (i === 0 ? 4 : i));
    const b64url = btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
    const out = urlBase64ToUint8Array(b64url);
    expect(out).toBeInstanceOf(Uint8Array);
    expect(out).toHaveLength(65);
    expect(Array.from(out)).toEqual(Array.from(bytes));
  });

  it("boş / metin olmayan → boş dizi", () => {
    expect(urlBase64ToUint8Array("")).toHaveLength(0);
    expect(urlBase64ToUint8Array(undefined)).toHaveLength(0);
    expect(urlBase64ToUint8Array(null)).toHaveLength(0);
  });
});

describe("sameKey", () => {
  it("ArrayBuffer ve Uint8Array karşılaştırır", () => {
    const a = new Uint8Array([1, 2, 3]);
    expect(sameKey(a, new Uint8Array([1, 2, 3]))).toBe(true);
    expect(sameKey(a.buffer, new Uint8Array([1, 2, 3]))).toBe(true);
    expect(sameKey(a, new Uint8Array([1, 2, 4]))).toBe(false);
    expect(sameKey(a, new Uint8Array([1, 2]))).toBe(false);
  });

  it("biri yoksa false", () => {
    expect(sameKey(null, new Uint8Array([1]))).toBe(false);
    expect(sameKey(new Uint8Array([1]), undefined)).toBe(false);
    expect(sameKey(null, null)).toBe(false);
  });
});

describe("isIosDevice", () => {
  it.each([
    [{ userAgent: IPHONE_UA }, true],
    [{ userAgent: "Mozilla/5.0 (iPad; CPU OS 16_0 like Mac OS X)" }, true],
    [{ userAgent: "Mozilla/5.0 (iPod touch; CPU iPhone OS 15_0)" }, true],
    [{ userAgent: MAC_UA, platform: "MacIntel", maxTouchPoints: 5 }, true],
    [{ userAgent: MAC_UA, platform: "MacIntel", maxTouchPoints: 0 }, false],
    [{ userAgent: MAC_UA, platform: "MacIntel", maxTouchPoints: 1 }, false],
    [{ userAgent: MAC_UA, platform: "MacIntel" }, false],
    [{ userAgent: ANDROID_UA, platform: "Linux armv8l", maxTouchPoints: 5 }, false],
    [{}, false],
  ])("%j → %s", (nav, expected) => {
    expect(isIosDevice(nav)).toBe(expected);
  });

  it("navigator yoksa false", () => {
    expect(isIosDevice(undefined)).toBe(false);
    expect(isIosDevice(null)).toBe(false);
  });
});

describe("isStandaloneDisplay", () => {
  it("iOS navigator.standalone", () => {
    expect(isStandaloneDisplay({ navigator: { standalone: true } })).toBe(true);
  });

  it("display-mode: standalone medya sorgusu", () => {
    expect(isStandaloneDisplay({ navigator: {}, matchMedia: (q) => ({ matches: q === "(display-mode: standalone)" }) })).toBe(true);
    expect(isStandaloneDisplay({ navigator: {}, matchMedia: () => ({ matches: false }) })).toBe(false);
  });

  it("matchMedia yok/hata → false", () => {
    expect(isStandaloneDisplay({ navigator: {} })).toBe(false);
    expect(
      isStandaloneDisplay({
        navigator: {},
        matchMedia: () => {
          throw new Error("boom");
        },
      }),
    ).toBe(false);
    expect(isStandaloneDisplay(undefined)).toBe(false);
  });
});

describe("pushSupport", () => {
  it("tam destek", () => {
    expect(pushSupport(fakeWindow())).toEqual({ supported: true, reason: null });
  });

  it("pencere yok (null; undefined varsayılan olarak global window'a düşer)", () => {
    expect(pushSupport(null)).toEqual({ supported: false, reason: "no-window" });
  });

  it("güvensiz bağlam her şeyden önce", () => {
    const win = fakeWindow({ isSecureContext: false, nav: { userAgent: IPHONE_UA, serviceWorker: undefined } });
    expect(pushSupport(win).reason).toBe("insecure-context");
  });

  it("iPhone Safari sekmesi: PushManager olmasa da neden ios-home-screen (API kontrollerinden önce)", () => {
    const win = fakeWindow({ nav: { userAgent: IPHONE_UA, serviceWorker: undefined }, PushManager: undefined, Notification: undefined });
    expect(pushSupport(win)).toEqual({ supported: false, reason: "ios-home-screen" });
  });

  it("iPadOS (MacIntel + dokunmatik) sekmesi de ios-home-screen", () => {
    const win = fakeWindow({ nav: { userAgent: MAC_UA, platform: "MacIntel", maxTouchPoints: 5 } });
    expect(pushSupport(win).reason).toBe("ios-home-screen");
  });

  it("iPhone ana ekrandan açıldığında desteklenir", () => {
    expect(pushSupport(fakeWindow({ nav: { userAgent: IPHONE_UA, standalone: true } }))).toEqual({ supported: true, reason: null });
    expect(pushSupport(fakeWindow({ nav: { userAgent: IPHONE_UA }, standalone: true }))).toEqual({ supported: true, reason: null });
  });

  it("eksik API sırası: serviceWorker → PushManager → Notification", () => {
    expect(pushSupport(fakeWindow({ nav: { serviceWorker: undefined }, PushManager: undefined, Notification: undefined })).reason).toBe("no-service-worker");
    expect(pushSupport(fakeWindow({ PushManager: undefined, Notification: undefined })).reason).toBe("no-push-manager");
    expect(pushSupport(fakeWindow({ Notification: undefined })).reason).toBe("no-notification");
  });

  it("navigator yoksa no-service-worker", () => {
    expect(pushSupport({ isSecureContext: true }).reason).toBe("no-service-worker");
  });

  it("her nedenin Türkçe açıklaması var", () => {
    for (const reason of ["no-window", "insecure-context", "ios-home-screen", "no-service-worker", "no-push-manager", "no-notification"]) {
      expect(UNSUPPORTED_REASON_TEXT[reason]).toEqual(expect.any(String));
    }
    expect(UNSUPPORTED_REASON_TEXT["ios-home-screen"]).toMatch(/Ana Ekrana Ekle/);
  });
});

describe("pushDeviceState", () => {
  const ok = { supported: true, reason: null };
  it.each([
    [{ serverEnabled: false, support: { supported: false, reason: "ios-home-screen" }, permission: "denied" }, "server-disabled"],
    [{ serverEnabled: true, support: { supported: false, reason: "ios-home-screen" }, permission: "denied" }, "ios-home-screen"],
    [{ serverEnabled: true, support: { supported: false, reason: "no-push-manager" } }, "unsupported"],
    [{ serverEnabled: true, support: undefined }, "unsupported"],
    [{ serverEnabled: true, support: ok, permission: "denied", subscribed: true }, "denied"],
    [{ serverEnabled: true, support: ok, permission: "granted", subscribed: true }, "on"],
    [{ serverEnabled: true, support: ok, permission: "granted", subscribed: false }, "off"],
    [{ serverEnabled: true, support: ok, permission: "default", subscribed: true }, "off"],
    [{ serverEnabled: undefined, support: ok, permission: "granted", subscribed: true }, "on"],
  ])("%j → %s", (input, expected) => {
    expect(pushDeviceState(input)).toBe(expected);
  });

  it("argümansız → unsupported; her durumun rozeti var", () => {
    expect(pushDeviceState()).toBe("unsupported");
    for (const s of ["on", "off", "denied", "unsupported", "ios-home-screen", "server-disabled"]) {
      expect(DEVICE_STATE_META[s]).toMatchObject({ tone: expect.any(String), icon: expect.any(String), label: expect.any(String) });
    }
  });
});

describe("subscriptionToRequest", () => {
  const json = { endpoint: "https://fcm.googleapis.com/fcm/send/x", expirationTime: null, keys: { p256dh: "P", auth: "A" } };

  it("toJSON() çıktısından gövde; userAgent 255 karaktere kırpılır", () => {
    const sub = { endpoint: "ignored", toJSON: () => json };
    expect(subscriptionToRequest(sub, "UA")).toEqual({ endpoint: json.endpoint, keys: { p256dh: "P", auth: "A" }, userAgent: "UA" });
    expect(subscriptionToRequest(sub, "x".repeat(400)).userAgent).toHaveLength(255);
  });

  it("düz nesne de kabul edilir; userAgent yok/boşsa alan eklenmez", () => {
    const body = subscriptionToRequest(json);
    expect(body).toEqual({ endpoint: json.endpoint, keys: { p256dh: "P", auth: "A" } });
    expect(subscriptionToRequest(json, "")).not.toHaveProperty("userAgent");
    expect(subscriptionToRequest(json, 42)).not.toHaveProperty("userAgent");
  });

  it("eksik alan → null", () => {
    expect(subscriptionToRequest(null)).toBeNull();
    expect(subscriptionToRequest({ endpoint: "e", keys: { p256dh: "P" } })).toBeNull();
    expect(subscriptionToRequest({ endpoint: "e", keys: { auth: "A" } })).toBeNull();
    expect(subscriptionToRequest({ keys: { p256dh: "P", auth: "A" } })).toBeNull();
    expect(subscriptionToRequest({ endpoint: "e" })).toBeNull();
  });
});
