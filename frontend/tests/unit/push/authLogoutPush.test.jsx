import { describe, it, expect, vi, beforeEach } from "vitest";
import { act, renderHook } from "@testing-library/react";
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

import { authService } from "@/features/auth/service/authService";
import { pushService } from "@/features/push/service/pushService";
import { unsubscribeThisDevice } from "@/features/push/lib/pushDevice";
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
