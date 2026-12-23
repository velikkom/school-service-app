import { describe, it, expect, vi, beforeEach } from "vitest";
import { act, renderHook, waitFor } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";

const router = { push: vi.fn(), replace: vi.fn(), refresh: vi.fn(), prefetch: vi.fn() };
vi.mock("next/navigation", () => ({
  useRouter: () => router,
  usePathname: () => "/panel",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/features/auth/service/authService", () => ({
  authService: { me: vi.fn(), logout: vi.fn() },
}));
vi.mock("@/features/push/service/pushService", () => ({
  pushService: { unsubscribe: vi.fn() },
}));
vi.mock("@/features/push/lib/pushDevice", () => ({
  unsubscribeThisDevice: vi.fn(),
}));
vi.mock("@/components/feedback/feedback", () => ({
  confirmAction: vi.fn(),
}));

import { authService } from "@/features/auth/service/authService";
import { pushService } from "@/features/push/service/pushService";
import { unsubscribeThisDevice } from "@/features/push/lib/pushDevice";
import { confirmAction } from "@/components/feedback/feedback";
import AuthProvider, { useAuth } from "@/providers/AuthProvider";

function renderAuth() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const wrapper = ({ children }) => (
    <QueryClientProvider client={client}>
      <AuthProvider>{children}</AuthProvider>
    </QueryClientProvider>
  );
  return renderHook(() => useAuth(), { wrapper });
}

beforeEach(() => {
  vi.clearAllMocks();
  localStorage.clear();
  authService.me.mockResolvedValue({ id: 1, role: "PARENT" });
});

describe("AuthProvider.logout — Sprint 9 cihaz aboneliği", () => {
  it("oturum kapatılmadan ÖNCE bu cihazın push aboneliği silinir (sunucu silmesi pushService.unsubscribe)", async () => {
    const order = [];
    unsubscribeThisDevice.mockImplementation(async () => {
      order.push("push");
      return true;
    });
    authService.logout.mockImplementation(async () => {
      order.push("logout");
    });
    const { result } = renderAuth();
    await act(async () => {
      await result.current.logout();
    });
    expect(unsubscribeThisDevice).toHaveBeenCalledWith({ deleteOnServer: pushService.unsubscribe });
    expect(order).toEqual(["push", "logout"]);
    expect(router.replace).toHaveBeenCalledWith("/");
  });

  it("abonelik yoksa (false) çıkış normal sürer; { to } korunur", async () => {
    unsubscribeThisDevice.mockResolvedValue(false);
    authService.logout.mockRejectedValue(new Error("ağ"));
    const { result } = renderAuth();
    await act(async () => {
      await result.current.logout({ to: "/login" });
    });
    expect(authService.logout).toHaveBeenCalled();
    expect(router.replace).toHaveBeenCalledWith("/login");
    expect(router.refresh).toHaveBeenCalled();
  });
});

describe("AuthProvider.logout — çıkış sırasında 401", () => {
  it("çıkış sırasında gelen 401 'oturum doldu' yönlendirmesi yapmaz; normalde yapar", async () => {
    unsubscribeThisDevice.mockResolvedValue(false);
    authService.logout.mockResolvedValue(undefined);
    window.history.replaceState(null, "", "/profil");
    const { result } = renderAuth();

    // Normal durumda 401 → /login?…&expired=1
    act(() => {
      window.dispatchEvent(new CustomEvent("ssp:unauthorized"));
    });
    expect(router.replace).toHaveBeenCalledWith(expect.stringContaining("expired=1"));
    router.replace.mockClear();

    await act(async () => {
      await result.current.logout();
    });
    act(() => {
      window.dispatchEvent(new CustomEvent("ssp:unauthorized"));
    });
    expect(router.replace).toHaveBeenCalledTimes(1);
    expect(router.replace).toHaveBeenCalledWith("/");
  });
});

describe("AuthProvider.logout — Sprint 13 F1 bekleyen saha kayıtları", () => {
  const att = (n) => ({
    clientEventId: `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`,
    type: "BOARDING",
    tripId: 7,
    studentId: n,
    recordedAt: "2026-12-21T06:30:00.000Z",
    state: "pending",
    attempts: 0,
    nextAttemptAt: null,
  });
  const pt = { lat: 38, lng: 27, recordedAt: "2026-12-21T06:30:00.000Z" };

  async function renderDriver() {
    authService.me.mockResolvedValue({ id: 5, role: "DRIVER" });
    const view = renderAuth();
    await waitFor(() => expect(view.result.current.user?.id).toBe(5));
    return view;
  }

  function seedPending() {
    localStorage.setItem("ssp.attq.5.7", JSON.stringify([att(1), att(2)]));
    localStorage.setItem("ssp.locq.5.7", JSON.stringify([pt]));
    localStorage.setItem("ssp.locshare.7", "1");
    localStorage.setItem("ssp.attq.6.7", JSON.stringify([att(3)])); // başka kullanıcı
  }

  beforeEach(() => {
    unsubscribeThisDevice.mockResolvedValue(false);
    authService.logout.mockResolvedValue(undefined);
  });

  it("bekleyen kayıt varsa onay sorulur; Vazgeç → çıkış yapılmaz, oturum ve kuyruklar korunur", async () => {
    seedPending();
    confirmAction.mockResolvedValue(false);
    const { result } = await renderDriver();
    let ret;
    await act(async () => {
      ret = await result.current.logout();
    });
    expect(ret).toBe(false);
    expect(confirmAction).toHaveBeenCalledTimes(1);
    const warning = confirmAction.mock.calls[0][0];
    expect(warning).toMatchObject({ title: "Gönderilmemiş kayıtlar var", acceptLabel: "Yine de çıkış yap", rejectLabel: "Vazgeç", tone: "danger" });
    expect(warning.message).toContain("2 yoklama kaydı");
    expect(unsubscribeThisDevice).not.toHaveBeenCalled();
    expect(authService.logout).not.toHaveBeenCalled();
    expect(router.replace).not.toHaveBeenCalled();
    expect(result.current.user?.id).toBe(5);
    expect(localStorage.getItem("ssp.attq.5.7")).not.toBeNull();
    expect(localStorage.getItem("ssp.locq.5.7")).not.toBeNull();
    expect(localStorage.getItem("ssp.locshare.7")).toBe("1");
  });

  it("onaylanırsa kullanıcının kuyrukları silinir ve çıkış yapılır; başka kullanıcının kuyruğu kalır", async () => {
    seedPending();
    confirmAction.mockResolvedValue(true);
    const { result } = await renderDriver();
    let ret;
    await act(async () => {
      ret = await result.current.logout();
    });
    expect(ret).toBe(true);
    expect(confirmAction).toHaveBeenCalledTimes(1);
    expect(authService.logout).toHaveBeenCalledTimes(1);
    expect(router.replace).toHaveBeenCalledWith("/");
    expect(localStorage.getItem("ssp.attq.5.7")).toBeNull();
    expect(localStorage.getItem("ssp.locq.5.7")).toBeNull();
    expect(localStorage.getItem("ssp.locshare.7")).toBeNull();
    expect(localStorage.getItem("ssp.attq.6.7")).not.toBeNull();
  });

  it("yalnız konum bekliyorsa da onay sorulur (konum sayısıyla)", async () => {
    localStorage.setItem("ssp.locq.5.7", JSON.stringify([pt]));
    confirmAction.mockResolvedValue(false);
    const { result } = await renderDriver();
    await act(async () => {
      await result.current.logout();
    });
    expect(confirmAction.mock.calls[0][0].message).toContain("1 konum kaydı");
  });

  it("bekleyen kayıt yoksa onay sorulmaz; eski konum kuyruğu ve paylaşım tercihi yine temizlenir", async () => {
    localStorage.setItem("ssp.attq.5.7", JSON.stringify([{ ...att(1), state: "failed", error: { status: 400, message: "x" } }]));
    localStorage.setItem("ssp.locq.7", JSON.stringify([pt])); // eski biçim: sayılmaz
    localStorage.setItem("ssp.locshare.7", "1");
    const { result } = await renderDriver();
    let ret;
    await act(async () => {
      ret = await result.current.logout({ to: "/login" });
    });
    expect(ret).toBe(true);
    expect(confirmAction).not.toHaveBeenCalled();
    expect(authService.logout).toHaveBeenCalledTimes(1);
    expect(router.replace).toHaveBeenCalledWith("/login");
    expect(localStorage.getItem("ssp.attq.5.7")).toBeNull();
    expect(localStorage.getItem("ssp.locq.7")).toBeNull();
    expect(localStorage.getItem("ssp.locshare.7")).toBeNull();
  });

  it("{ keepFieldQueues: true } onay sormaz ve kuyrukları korur (ör. şifre değişikliği sonrası zorunlu çıkış)", async () => {
    seedPending();
    const { result } = await renderDriver();
    let ret;
    await act(async () => {
      ret = await result.current.logout({ to: "/login", keepFieldQueues: true });
    });
    expect(ret).toBe(true);
    expect(confirmAction).not.toHaveBeenCalled();
    expect(authService.logout).toHaveBeenCalledTimes(1);
    expect(router.replace).toHaveBeenCalledWith("/login");
    expect(localStorage.getItem("ssp.attq.5.7")).not.toBeNull();
    expect(localStorage.getItem("ssp.locq.5.7")).not.toBeNull();
    expect(localStorage.getItem("ssp.locshare.7")).toBe("1");
  });

  it("onClick olayı argüman olarak gelirse keepFieldQueues sayılmaz (onay sorulur)", async () => {
    seedPending();
    confirmAction.mockResolvedValue(false);
    const { result } = await renderDriver();
    await act(async () => {
      await result.current.logout({ type: "click", target: {} });
    });
    expect(confirmAction).toHaveBeenCalledTimes(1);
  });
});
