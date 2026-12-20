import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import { screen, fireEvent, waitFor, within } from "@testing-library/react";
import { renderWithClient, stubMatchMedia } from "../admin-ops/helpers";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn(), refresh: vi.fn(), prefetch: vi.fn() }),
  usePathname: () => "/profil/bildirimler",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/features/push/service/pushService", () => ({
  pushService: {
    config: vi.fn(),
    subscribe: vi.fn(),
    unsubscribe: vi.fn(),
    getPreferences: vi.fn(),
    savePreferences: vi.fn(),
  },
}));
vi.mock("@/components/feedback/feedback", () => ({ toastSuccess: vi.fn(), toastError: vi.fn(), toastInfo: vi.fn(), confirmAction: vi.fn() }));

import { pushService } from "@/features/push/service/pushService";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import NotificationSettingsScreen, { IOS_HINT, LOCKED_NOTE, SERVER_DISABLED_TEXT } from "@/features/push/components/NotificationSettingsScreen";

const PUBLIC_KEY = btoa(String.fromCharCode(...new Uint8Array(65).map((_, i) => (i === 0 ? 4 : i))))
  .replace(/\+/g, "-")
  .replace(/\//g, "_")
  .replace(/=+$/, "");
const ENDPOINT = "https://fcm.googleapis.com/fcm/send/device-1";
const PREFS = [
  { category: "TRIP_STATUS", pushEnabled: true, locked: false },
  { category: "APPROACH", pushEnabled: true, locked: false },
  { category: "ATTENDANCE", pushEnabled: true, locked: false },
  { category: "OPERATIONS", pushEnabled: true, locked: true },
  { category: "REQUESTS", pushEnabled: true, locked: false },
  { category: "ANNOUNCEMENT", pushEnabled: true, locked: false },
  { category: "REMINDER", pushEnabled: false, locked: false },
];
const ANDROID_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36";
const IPHONE_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 Version/17.5 Mobile/15E148 Safari/604.1";

let calls;
let serverPrefs;
let currentSubscription;
let registration;

function makeSubscription(endpoint = ENDPOINT) {
  return {
    endpoint,
    options: { applicationServerKey: null },
    toJSON: () => ({ endpoint, keys: { p256dh: "P256", auth: "AUTH" } }),
    unsubscribe: vi.fn(async () => {
      calls.push("local-unsubscribe");
      currentSubscription = null;
      return true;
    }),
  };
}

function define(target, key, value) {
  Object.defineProperty(target, key, { value, configurable: true, writable: true });
}

/** jsdom'a tarayıcı push API'lerini ekler. */
function installBrowser({ userAgent = ANDROID_UA, permission = "default", grant = "granted", subscribed = false } = {}) {
  calls = [];
  currentSubscription = subscribed ? makeSubscription() : null;
  registration = {
    pushManager: {
      getSubscription: vi.fn(async () => currentSubscription),
      subscribe: vi.fn(async (options) => {
        calls.push("subscribe");
        registration.lastOptions = options;
        currentSubscription = makeSubscription();
        return currentSubscription;
      }),
    },
  };
  define(window, "isSecureContext", true);
  define(window.navigator, "userAgent", userAgent);
  define(window.navigator, "serviceWorker", {
    getRegistration: vi.fn(async () => (currentSubscription || calls.includes("register") ? registration : undefined)),
    register: vi.fn(async (url, opts) => {
      calls.push("register");
      registration.registeredWith = [url, opts];
      return registration;
    }),
    get ready() {
      return Promise.resolve(registration);
    },
  });
  define(window, "PushManager", function PushManager() {});
  const NotificationApi = {
    permission,
    requestPermission: vi.fn(async () => {
      calls.push("permission");
      NotificationApi.permission = grant;
      return grant;
    }),
  };
  define(window, "Notification", NotificationApi);
  define(globalThis, "Notification", NotificationApi);
  return NotificationApi;
}

function uninstallBrowser() {
  delete window.navigator.serviceWorker;
  delete window.PushManager;
  delete window.Notification;
  delete globalThis.Notification;
}

beforeEach(() => {
  stubMatchMedia(false);
  vi.clearAllMocks();
  pushService.config.mockResolvedValue({ enabled: true, publicKey: PUBLIC_KEY });
  serverPrefs = PREFS.map((p) => ({ ...p }));
  pushService.getPreferences.mockImplementation(async () => serverPrefs.map((p) => ({ ...p })));
  pushService.subscribe.mockImplementation(async () => {
    calls.push("post");
    return { id: 1, endpoint: ENDPOINT };
  });
  pushService.unsubscribe.mockImplementation(async () => {
    calls.push("delete");
  });
  pushService.savePreferences.mockImplementation(async (items) => {
    serverPrefs = serverPrefs.map((p) => {
      const change = items.find((i) => i.category === p.category);
      return change ? { ...p, pushEnabled: change.pushEnabled } : p;
    });
    return serverPrefs.map((p) => ({ ...p }));
  });
});

afterEach(() => {
  uninstallBrowser();
});

describe("NotificationSettingsScreen — cihaz kartı", () => {
  it("sunucuda push kapalıysa 'yapılandırılmamış' metni, aç düğmesi yok", async () => {
    installBrowser();
    pushService.config.mockResolvedValue({ enabled: false, publicKey: null });
    renderWithClient(<NotificationSettingsScreen />);
    expect(await screen.findByText("Yapılandırılmamış")).toBeInTheDocument();
    expect(screen.getAllByText(new RegExp(SERVER_DISABLED_TEXT)).length).toBeGreaterThanOrEqual(1);
    expect(screen.queryByRole("button", { name: /Bu cihazda aç/ })).not.toBeInTheDocument();
    // Tercihler yine de gösterilir.
    expect(await screen.findByLabelText("Yaklaşma")).toBeInTheDocument();
  });

  it("enabled:true ama publicKey yoksa da kapalı sayılır", async () => {
    installBrowser();
    pushService.config.mockResolvedValue({ enabled: true, publicKey: null });
    renderWithClient(<NotificationSettingsScreen />);
    expect(await screen.findByText("Yapılandırılmamış")).toBeInTheDocument();
  });

  it("iPhone Safari sekmesinde ana ekrana ekleme ipucu, aç düğmesi yok", async () => {
    installBrowser({ userAgent: IPHONE_UA });
    renderWithClient(<NotificationSettingsScreen />);
    expect(await screen.findByText("iPhone'da ana ekrana ekleyin")).toBeInTheDocument();
    expect(screen.getByText(IOS_HINT)).toBeInTheDocument();
    expect(screen.getByText("Ana ekrana ekleyin")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Bu cihazda aç/ })).not.toBeInTheDocument();
  });

  it("aç: önce izin, sonra /sw.js kaydı, abonelik ve POST; durum 'Açık' olur", async () => {
    installBrowser();
    renderWithClient(<NotificationSettingsScreen />);
    const enable = await screen.findByRole("button", { name: /Bu cihazda aç/ });
    expect(screen.getByText("Kapalı")).toBeInTheDocument();
    fireEvent.click(enable);

    await waitFor(() => expect(screen.getByText("Açık")).toBeInTheDocument());
    expect(calls).toEqual(["permission", "register", "subscribe", "post"]);
    expect(registration.registeredWith).toEqual(["/sw.js", { scope: "/" }]);
    expect(registration.lastOptions.userVisibleOnly).toBe(true);
    expect(registration.lastOptions.applicationServerKey).toHaveLength(65);
    expect(pushService.subscribe).toHaveBeenCalledWith({
      endpoint: ENDPOINT,
      keys: { p256dh: "P256", auth: "AUTH" },
      userAgent: ANDROID_UA,
    });
    expect(toastSuccess).toHaveBeenCalledWith("Anlık bildirim bu cihazda açıldı");
    expect(screen.getByRole("button", { name: /Bu cihazda kapat/ })).toBeInTheDocument();
  });

  it("izin reddedilirse abonelik/POST yapılmaz, durum 'İzin reddedildi'", async () => {
    installBrowser({ grant: "denied" });
    renderWithClient(<NotificationSettingsScreen />);
    fireEvent.click(await screen.findByRole("button", { name: /Bu cihazda aç/ }));
    await waitFor(() => expect(screen.getByText("İzin reddedildi")).toBeInTheDocument());
    expect(calls).toEqual(["permission"]);
    expect(pushService.subscribe).not.toHaveBeenCalled();
    expect(toastError).toHaveBeenCalledWith("Bildirim izni reddedildi", expect.any(String));
  });

  it("POST başarısızsa yerel abonelik geri alınır", async () => {
    installBrowser();
    pushService.subscribe.mockRejectedValue(Object.assign(new Error("Bad"), { status: 400 }));
    renderWithClient(<NotificationSettingsScreen />);
    fireEvent.click(await screen.findByRole("button", { name: /Bu cihazda aç/ }));
    await waitFor(() => expect(toastError).toHaveBeenCalledWith("Anlık bildirim açılamadı", expect.anything()));
    expect(calls).toContain("local-unsubscribe");
    await waitFor(() => expect(screen.getByText("Kapalı")).toBeInTheDocument());
  });

  it("mevcut abonelik açılışta sessizce yeniden gönderilir; kapat → DELETE + yerel iptal", async () => {
    installBrowser({ permission: "granted", subscribed: true });
    renderWithClient(<NotificationSettingsScreen />);
    expect(await screen.findByText("Açık")).toBeInTheDocument();
    await waitFor(() => expect(pushService.subscribe).toHaveBeenCalledTimes(1));
    expect(window.navigator.serviceWorker.register).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: /Bu cihazda kapat/ }));
    await waitFor(() => expect(screen.getByText("Kapalı")).toBeInTheDocument());
    expect(pushService.unsubscribe).toHaveBeenCalledWith(ENDPOINT);
    expect(calls).toEqual(["post", "delete", "local-unsubscribe"]);
  });

  it("tarayıcı push desteklemiyorsa 'Desteklenmiyor'", async () => {
    installBrowser();
    delete window.PushManager;
    renderWithClient(<NotificationSettingsScreen />);
    expect(await screen.findByText("Desteklenmiyor")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Bu cihazda aç/ })).not.toBeInTheDocument();
  });
});

describe("NotificationSettingsScreen — tercihler", () => {
  it("kategoriler §28 sırasıyla; OPERATIONS kilitli ve notlu, OTHER yok", async () => {
    installBrowser();
    renderWithClient(<NotificationSettingsScreen />);
    const list = await screen.findByRole("list", { name: "Bildirim türleri" });
    const labels = within(list).getAllByRole("listitem").map((li) => li.querySelector("label").textContent);
    expect(labels).toEqual(["Sefer durumu", "Yaklaşma", "Yoklama", "Operasyon", "Talepler", "Duyuru", "Hatırlatma"]);

    const operations = screen.getByLabelText("Operasyon");
    expect(operations).toBeDisabled();
    expect(operations).toBeChecked();
    expect(screen.getByText(LOCKED_NOTE)).toBeInTheDocument();
    expect(operations.getAttribute("aria-describedby")).toBeTruthy();
    expect(document.getElementById(operations.getAttribute("aria-describedby"))).toHaveTextContent(LOCKED_NOTE);

    expect(screen.getByLabelText("Hatırlatma")).not.toBeChecked();
    expect(screen.getByLabelText("Yaklaşma")).toBeChecked();
    expect(screen.getByLabelText("Yaklaşma")).not.toBeDisabled();
  });

  it("anahtar değiştirmek hemen kaydeder", async () => {
    installBrowser();
    renderWithClient(<NotificationSettingsScreen />);
    fireEvent.click(await screen.findByLabelText("Yaklaşma"));
    await waitFor(() => expect(pushService.savePreferences).toHaveBeenCalledWith([{ category: "APPROACH", pushEnabled: false }]));
    await waitFor(() => expect(screen.getByLabelText("Yaklaşma")).not.toBeChecked());
    expect(toastSuccess).toHaveBeenCalledWith("Yaklaşma: anlık bildirim kapalı");

    fireEvent.click(screen.getByLabelText("Hatırlatma"));
    await waitFor(() => expect(pushService.savePreferences).toHaveBeenCalledWith([{ category: "REMINDER", pushEnabled: true }]));
  });

  it("kayıt hatasında eski değer geri gelir ve hata gösterilir", async () => {
    installBrowser();
    pushService.savePreferences.mockRejectedValue(Object.assign(new Error("Sunucu hatası"), { status: 500 }));
    renderWithClient(<NotificationSettingsScreen />);
    fireEvent.click(await screen.findByLabelText("Yaklaşma"));
    await waitFor(() => expect(toastError).toHaveBeenCalledWith("Tercih kaydedilemedi", expect.anything()));
    await waitFor(() => expect(screen.getByLabelText("Yaklaşma")).toBeChecked());
  });
});
