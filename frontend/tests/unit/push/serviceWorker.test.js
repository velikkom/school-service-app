// @vitest-environment node
import { describe, it, expect, vi, beforeEach } from "vitest";
import fs from "node:fs";
import vm from "node:vm";
import { fileURLToPath } from "node:url";

/**
 * public/sw.js (API §29) — dosya, sahte bir ServiceWorkerGlobalScope (self/clients/registration) içinde
 * `vm` ile yürütülür; olay dinleyicileri yakalanıp elle tetiklenir.
 */
const SW_SOURCE = fs.readFileSync(fileURLToPath(new URL("../../../public/sw.js", import.meta.url)), "utf8");
const ORIGIN = "https://servis.example.test";

function loadWorker({ windows = [] } = {}) {
  const listeners = {};
  const self = {
    location: { origin: ORIGIN },
    addEventListener: (type, fn) => {
      listeners[type] = fn;
    },
    skipWaiting: vi.fn(),
    registration: { showNotification: vi.fn().mockResolvedValue(undefined) },
    clients: {
      claim: vi.fn().mockResolvedValue(undefined),
      matchAll: vi.fn().mockResolvedValue(windows),
      openWindow: vi.fn().mockResolvedValue({}),
    },
  };
  const sandbox = { self, URL, console };
  vm.createContext(sandbox);
  vm.runInContext(SW_SOURCE, sandbox, { filename: "sw.js" });
  return { self, listeners, sandbox };
}

function extendable(extra = {}) {
  const pending = [];
  return {
    ...extra,
    waitUntil: vi.fn((p) => pending.push(p)),
    done: () => Promise.all(pending),
  };
}

function pushEvent(data) {
  if (data === undefined) return extendable({ data: null });
  return extendable({
    data: {
      json: () => (typeof data === "string" ? JSON.parse(data) : data),
      text: () => (typeof data === "string" ? data : JSON.stringify(data)),
    },
  });
}

function clickEvent(link) {
  return extendable({ notification: { close: vi.fn(), data: link === undefined ? undefined : { link } } });
}

function windowClient(url, { navigate = true, focusResult } = {}) {
  const client = { url, focus: vi.fn() };
  client.focus.mockImplementation(async () => (focusResult === undefined ? client : focusResult));
  if (navigate) client.navigate = vi.fn().mockResolvedValue(client);
  return client;
}

describe("sw.js safeLink", () => {
  const { sandbox } = loadWorker();
  it.each([
    ["/servisim", "/servisim"],
    ["  /seferler/12?x=1  ", "/seferler/12?x=1"],
    ["/", "/"],
    ["//evil.example.com/x", "/"],
    ["/\\evil.example.com", "/"],
    ["https://evil.example.com", "/"],
    ["javascript:alert(1)", "/"],
    ["servisim", "/"],
    ["/a b", "/"],
    ["/a\tb", "/"],
    ["/a\u0000", "/"],
    ["/a\u007f", "/"],
    ["", "/"],
    [null, "/"],
    [undefined, "/"],
    [42, "/"],
  ])("%j → %j", (input, expected) => {
    expect(sandbox.safeLink(input)).toBe(expected);
  });
});

describe("sw.js yaşam döngüsü", () => {
  it("install → skipWaiting, activate → clients.claim", async () => {
    const { self, listeners } = loadWorker();
    listeners.install(extendable());
    expect(self.skipWaiting).toHaveBeenCalled();
    const ev = extendable();
    listeners.activate(ev);
    await ev.done();
    expect(self.clients.claim).toHaveBeenCalled();
  });
});

describe("sw.js push", () => {
  let worker;
  beforeEach(() => {
    worker = loadWorker();
  });

  it("yükten bildirim gösterir: başlık, gövde, simge, etiket, güvenli link", async () => {
    const ev = pushEvent({ id: 7, title: "Servis yola çıktı", body: "Ali için", category: "TRIP_STATUS", link: "/servisim" });
    worker.listeners.push(ev);
    await ev.done();
    expect(ev.waitUntil).toHaveBeenCalledTimes(1);
    const [title, options] = worker.self.registration.showNotification.mock.calls[0];
    expect(title).toBe("Servis yola çıktı");
    expect(options).toMatchObject({
      body: "Ali için",
      icon: "/icons/icon-192.png",
      badge: "/icons/badge-96.png",
      lang: "tr",
      tag: "n-7",
      data: { link: "/servisim", category: "TRIP_STATUS" },
    });
  });

  it("dış/bozuk link köke çekilir; eksik alanlar varsayılana döner", async () => {
    const ev = pushEvent({ title: "", link: "//evil.example.com", body: 5 });
    worker.listeners.push(ev);
    await ev.done();
    const [title, options] = worker.self.registration.showNotification.mock.calls[0];
    expect(title).toBe("ServisFlow");
    expect(options.body).toBe("");
    expect(options.data).toEqual({ link: "/", category: "OTHER" });
    expect(options).not.toHaveProperty("tag");
  });

  it("JSON olmayan yük gövde metni olur", async () => {
    const ev = extendable({
      data: {
        json: () => {
          throw new SyntaxError("bad json");
        },
        text: () => "düz metin",
      },
    });
    worker.listeners.push(ev);
    await ev.done();
    const [title, options] = worker.self.registration.showNotification.mock.calls[0];
    expect(title).toBe("ServisFlow");
    expect(options.body).toBe("düz metin");
  });

  it("yüksüz push yine de bildirim gösterir (userVisibleOnly)", async () => {
    const ev = pushEvent(undefined);
    worker.listeners.push(ev);
    await ev.done();
    expect(worker.self.registration.showNotification).toHaveBeenCalledWith("ServisFlow", expect.objectContaining({ body: "" }));
  });

  it("dizi/null JSON yük boş nesne sayılır", async () => {
    for (const data of [[1, 2], null]) {
      const ev = extendable({ data: { json: () => data, text: () => "" } });
      worker.listeners.push(ev);
      await ev.done();
    }
    expect(worker.self.registration.showNotification).toHaveBeenCalledTimes(2);
    for (const call of worker.self.registration.showNotification.mock.calls) {
      expect(call[0]).toBe("ServisFlow");
    }
  });
});

describe("sw.js notificationclick", () => {
  it("açık pencere yoksa linki yeni pencerede açar", async () => {
    const { self, listeners } = loadWorker();
    const ev = clickEvent("/servisim");
    listeners.notificationclick(ev);
    await ev.done();
    expect(ev.notification.close).toHaveBeenCalled();
    expect(self.clients.matchAll).toHaveBeenCalledWith({ type: "window", includeUncontrolled: true });
    expect(self.clients.openWindow).toHaveBeenCalledWith(`${ORIGIN}/servisim`);
  });

  it("dış link asla açılmaz → kök", async () => {
    const { self, listeners } = loadWorker();
    const ev = clickEvent("https://evil.example.com/phish");
    listeners.notificationclick(ev);
    await ev.done();
    expect(self.clients.openWindow).toHaveBeenCalledWith(`${ORIGIN}/`);
  });

  it("data yoksa kök açılır", async () => {
    const { self, listeners } = loadWorker();
    const ev = clickEvent(undefined);
    listeners.notificationclick(ev);
    await ev.done();
    expect(self.clients.openWindow).toHaveBeenCalledWith(`${ORIGIN}/`);
  });

  it("aynı kökenli açık pencereyi odaklar ve linke yönlendirir; başka kökenli pencere atlanır", async () => {
    const foreign = windowClient("https://other.example.com/");
    const own = windowClient(`${ORIGIN}/panel`);
    const { self, listeners } = loadWorker({ windows: [foreign, own] });
    const ev = clickEvent("/seferler/5");
    listeners.notificationclick(ev);
    await ev.done();
    expect(foreign.focus).not.toHaveBeenCalled();
    expect(own.focus).toHaveBeenCalled();
    expect(own.navigate).toHaveBeenCalledWith(`${ORIGIN}/seferler/5`);
    expect(self.clients.openWindow).not.toHaveBeenCalled();
  });

  it("pencere zaten hedefteyse yönlendirmez", async () => {
    const own = windowClient(`${ORIGIN}/servisim`);
    const { self, listeners } = loadWorker({ windows: [own] });
    const ev = clickEvent("/servisim");
    listeners.notificationclick(ev);
    await ev.done();
    expect(own.focus).toHaveBeenCalled();
    expect(own.navigate).not.toHaveBeenCalled();
    expect(self.clients.openWindow).not.toHaveBeenCalled();
  });

  it("navigate desteklenmiyorsa yalnız odaklar", async () => {
    const own = windowClient(`${ORIGIN}/panel`, { navigate: false });
    const { self, listeners } = loadWorker({ windows: [own] });
    const ev = clickEvent("/servisim");
    listeners.notificationclick(ev);
    await ev.done();
    expect(own.focus).toHaveBeenCalled();
    expect(self.clients.openWindow).not.toHaveBeenCalled();
  });

  it("navigate reddedilirse yeni pencere açar", async () => {
    const own = windowClient(`${ORIGIN}/panel`);
    own.navigate.mockRejectedValue(new TypeError("not controlled"));
    const { self, listeners } = loadWorker({ windows: [own] });
    const ev = clickEvent("/servisim");
    listeners.notificationclick(ev);
    await ev.done();
    expect(self.clients.openWindow).toHaveBeenCalledWith(`${ORIGIN}/servisim`);
  });

  it("focus null dönerse ilk istemci kullanılır", async () => {
    const own = windowClient(`${ORIGIN}/panel`, { focusResult: null });
    const { listeners } = loadWorker({ windows: [own] });
    const ev = clickEvent("/bildirimler");
    listeners.notificationclick(ev);
    await ev.done();
    expect(own.navigate).toHaveBeenCalledWith(`${ORIGIN}/bildirimler`);
  });
});
