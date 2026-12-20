import { describe, it, expect, vi } from "vitest";
import {
  SW_URL,
  ensureSubscription,
  readDeviceSubscription,
  registerWorker,
  requestBodyFor,
  requestPermission,
  unsubscribeThisDevice,
} from "@/features/push/lib/pushDevice";
import { urlBase64ToUint8Array } from "@/features/push/lib/pushSupport";

const toB64Url = (bytes) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const KEY_A = toB64Url(new Uint8Array(65).map((_, i) => (i === 0 ? 4 : i)));
const KEY_B = toB64Url(new Uint8Array(65).map((_, i) => (i === 0 ? 4 : 200 - i)));

function fakeSubscription({ endpoint = "https://fcm.googleapis.com/fcm/send/abc", key = KEY_A, unsubscribe } = {}) {
  return {
    endpoint,
    options: { applicationServerKey: key ? urlBase64ToUint8Array(key).buffer : null },
    unsubscribe: unsubscribe ?? vi.fn().mockResolvedValue(true),
    toJSON: () => ({ endpoint, keys: { p256dh: "P", auth: "A" } }),
  };
}

function fakeRegistration(existing = null, created = fakeSubscription({ endpoint: "https://fcm.googleapis.com/fcm/send/new" })) {
  return {
    pushManager: {
      getSubscription: vi.fn().mockResolvedValue(existing),
      subscribe: vi.fn().mockResolvedValue(created),
    },
  };
}

function fakeNav(registration) {
  return {
    userAgent: "TestAgent/1.0",
    serviceWorker: {
      getRegistration: vi.fn().mockResolvedValue(registration),
      register: vi.fn().mockResolvedValue({}),
      ready: Promise.resolve(registration ?? { ready: true }),
    },
  };
}

describe("requestPermission", () => {
  it("zaten verilmiş / reddedilmişse yeniden sormaz", async () => {
    for (const permission of ["granted", "denied"]) {
      const api = { permission, requestPermission: vi.fn() };
      await expect(requestPermission(api)).resolves.toBe(permission);
      expect(api.requestPermission).not.toHaveBeenCalled();
    }
  });

  it("default ise sorar ve sonucu döndürür", async () => {
    const api = { permission: "default", requestPermission: vi.fn().mockResolvedValue("granted") };
    await expect(requestPermission(api)).resolves.toBe("granted");
    expect(api.requestPermission).toHaveBeenCalledTimes(1);
  });

  it("Notification API yoksa denied", async () => {
    await expect(requestPermission(null)).resolves.toBe("denied");
  });
});

describe("readDeviceSubscription / registerWorker", () => {
  it("kayıt yoksa ikisi de null; service worker kaydetmez", async () => {
    const nav = fakeNav(undefined);
    await expect(readDeviceSubscription(nav)).resolves.toEqual({ registration: null, subscription: null });
    expect(nav.serviceWorker.getRegistration).toHaveBeenCalledWith("/");
    expect(nav.serviceWorker.register).not.toHaveBeenCalled();
  });

  it("kayıt varsa aboneliği okur", async () => {
    const sub = fakeSubscription();
    const reg = fakeRegistration(sub);
    await expect(readDeviceSubscription(fakeNav(reg))).resolves.toEqual({ registration: reg, subscription: sub });
  });

  it("registerWorker /sw.js'i kök kapsamla kaydeder ve ready döndürür", async () => {
    const reg = fakeRegistration();
    const nav = fakeNav(reg);
    await expect(registerWorker(nav)).resolves.toBe(reg);
    expect(SW_URL).toBe("/sw.js");
    expect(nav.serviceWorker.register).toHaveBeenCalledWith("/sw.js", { scope: "/" });
  });
});

describe("ensureSubscription", () => {
  it("aynı anahtarlı mevcut aboneliği yeniden kullanır", async () => {
    const existing = fakeSubscription({ key: KEY_A });
    const reg = fakeRegistration(existing);
    await expect(ensureSubscription(reg, KEY_A)).resolves.toBe(existing);
    expect(reg.pushManager.subscribe).not.toHaveBeenCalled();
    expect(existing.unsubscribe).not.toHaveBeenCalled();
  });

  it("anahtar bilgisi olmayan mevcut aboneliği de kullanır", async () => {
    const existing = fakeSubscription({ key: null });
    const reg = fakeRegistration(existing);
    await expect(ensureSubscription(reg, KEY_A)).resolves.toBe(existing);
    expect(reg.pushManager.subscribe).not.toHaveBeenCalled();
  });

  it("sunucu anahtarı değiştiyse eskisini iptal edip yeniden abone olur", async () => {
    const existing = fakeSubscription({ key: KEY_A });
    const reg = fakeRegistration(existing);
    const result = await ensureSubscription(reg, KEY_B);
    expect(existing.unsubscribe).toHaveBeenCalledTimes(1);
    expect(reg.pushManager.subscribe).toHaveBeenCalledTimes(1);
    const options = reg.pushManager.subscribe.mock.calls[0][0];
    expect(options.userVisibleOnly).toBe(true);
    expect(Array.from(options.applicationServerKey)).toEqual(Array.from(urlBase64ToUint8Array(KEY_B)));
    expect(result.endpoint).toMatch(/new$/);
  });

  it("eski aboneliğin iptali başarısız olsa da yeniden abone olur", async () => {
    const existing = fakeSubscription({ key: KEY_A, unsubscribe: vi.fn().mockRejectedValue(new Error("x")) });
    const reg = fakeRegistration(existing);
    await expect(ensureSubscription(reg, KEY_B)).resolves.toBeTruthy();
    expect(reg.pushManager.subscribe).toHaveBeenCalledTimes(1);
  });

  it("abonelik yoksa yeni abonelik", async () => {
    const reg = fakeRegistration(null);
    await ensureSubscription(reg, KEY_A);
    expect(reg.pushManager.subscribe).toHaveBeenCalledTimes(1);
  });
});

describe("requestBodyFor", () => {
  it("navigator userAgent'ını ekler", () => {
    expect(requestBodyFor(fakeSubscription(), { userAgent: "UA/2" })).toEqual({
      endpoint: "https://fcm.googleapis.com/fcm/send/abc",
      keys: { p256dh: "P", auth: "A" },
      userAgent: "UA/2",
    });
  });
});

describe("unsubscribeThisDevice", () => {
  it("abonelik varsa önce sunucudan siler, sonra yerelde iptal eder", async () => {
    const order = [];
    const sub = fakeSubscription({ unsubscribe: vi.fn(async () => order.push("local")) });
    const deleteOnServer = vi.fn(async () => order.push("server"));
    await expect(unsubscribeThisDevice({ deleteOnServer, nav: fakeNav(fakeRegistration(sub)) })).resolves.toBe(true);
    expect(deleteOnServer).toHaveBeenCalledWith(sub.endpoint);
    expect(order).toEqual(["server", "local"]);
  });

  it("sunucu silmesi başarısız olsa da yerel iptal yapılır", async () => {
    const sub = fakeSubscription();
    const deleteOnServer = vi.fn().mockRejectedValue(new Error("401"));
    await expect(unsubscribeThisDevice({ deleteOnServer, nav: fakeNav(fakeRegistration(sub)) })).resolves.toBe(true);
    expect(sub.unsubscribe).toHaveBeenCalled();
  });

  it("senkron fırlatan deleteOnServer yutulur ve yerel abonelik yine kaldırılır", async () => {
    const sub = fakeSubscription();
    const deleteOnServer = vi.fn(() => {
      throw new Error("sync");
    });
    await expect(unsubscribeThisDevice({ deleteOnServer, nav: fakeNav(fakeRegistration(sub)) })).resolves.toBe(true);
    expect(sub.unsubscribe).toHaveBeenCalled();
  });

  it("abonelik/kayıt/serviceWorker yoksa false ve sunucu çağrılmaz", async () => {
    const deleteOnServer = vi.fn();
    await expect(unsubscribeThisDevice({ deleteOnServer, nav: fakeNav(fakeRegistration(null)) })).resolves.toBe(false);
    await expect(unsubscribeThisDevice({ deleteOnServer, nav: fakeNav(undefined) })).resolves.toBe(false);
    await expect(unsubscribeThisDevice({ deleteOnServer, nav: {} })).resolves.toBe(false);
    await expect(unsubscribeThisDevice({ deleteOnServer, nav: undefined })).resolves.toBe(false);
    expect(deleteOnServer).not.toHaveBeenCalled();
  });

  it("hiçbir hatayı fırlatmaz", async () => {
    const throwingNav = { serviceWorker: { getRegistration: vi.fn().mockRejectedValue(new Error("SecurityError")) } };
    await expect(unsubscribeThisDevice({ nav: throwingNav })).resolves.toBe(false);
    const sub = fakeSubscription({ unsubscribe: vi.fn().mockRejectedValue(new Error("x")) });
    await expect(unsubscribeThisDevice({ nav: fakeNav(fakeRegistration(sub)) })).resolves.toBe(false);
    await expect(unsubscribeThisDevice()).resolves.toBe(false);
  });
});
