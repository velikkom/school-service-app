import { describe, it, expect, vi, beforeEach } from "vitest";
import { screen, fireEvent, waitFor, renderHook, render } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { renderWithClient, stubMatchMedia } from "../admin-ops/helpers";

const push = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, replace: vi.fn(), refresh: vi.fn(), prefetch: vi.fn() }),
  usePathname: () => "/panel",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/features/notifications/service/notificationsService", () => ({
  notificationsService: {
    list: vi.fn(),
    markRead: vi.fn(),
    readAll: vi.fn(),
    unreadCount: vi.fn(),
    broadcast: vi.fn(),
  },
}));
vi.mock("@/components/feedback/feedback", () => ({ toastSuccess: vi.fn(), toastError: vi.fn(), toastInfo: vi.fn(), confirmAction: vi.fn() }));

import { notificationsService } from "@/features/notifications/service/notificationsService";
import NotificationBell, { unreadBadgeText } from "@/features/notifications/components/NotificationBell";
import NotificationItem, { notificationActionLabel } from "@/features/notifications/components/NotificationItem";
import { useUnreadCount } from "@/features/notifications/hooks/useUnreadCount";
import { NOTIFICATION_REFRESH_MS, notificationPolling } from "@/features/notifications/hooks/refresh";

const page = (content) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 });
const at = "2026-12-20T07:00:00Z";
const RECENT = [
  { id: 11, channel: "IN_APP", category: "APPROACH", link: "/servisim", title: "Servis yaklaşıyor", body: "Ali için servis durağa yaklaşıyor.", read: false, createdAt: at },
  { id: 12, channel: "EMAIL", title: "E-posta kopyası", body: "x", read: false, createdAt: at },
  { id: 13, channel: "IN_APP", title: "Eski duyuru", body: "y", read: false, createdAt: at },
];

beforeEach(() => {
  stubMatchMedia();
  vi.clearAllMocks();
  notificationsService.unreadCount.mockResolvedValue({ count: 5 });
  notificationsService.list.mockResolvedValue(page(RECENT));
  notificationsService.markRead.mockResolvedValue({ read: true });
  notificationsService.readAll.mockResolvedValue({ updated: 2 });
});

describe("unreadBadgeText", () => {
  it.each([
    [0, ""],
    [-3, ""],
    [undefined, ""],
    [null, ""],
    ["abc", ""],
    [1, "1"],
    ["7", "7"],
    [99, "99"],
    [100, "99+"],
    [2500, "99+"],
  ])("%j → %j", (input, out) => {
    expect(unreadBadgeText(input)).toBe(out);
  });
});

describe("notificationActionLabel", () => {
  it("kategori + başlık + eylem", () => {
    expect(notificationActionLabel({ category: "APPROACH", title: "T", link: "/servisim", read: false })).toBe(
      "Yaklaşma: T — aç ve okundu işaretle",
    );
    expect(notificationActionLabel({ category: "APPROACH", title: "T", link: "/servisim", read: true })).toBe("Yaklaşma: T — aç");
    expect(notificationActionLabel({ title: "T", link: "//evil", read: false })).toBe("Diğer: T — okundu işaretle");
  });
});

describe("NotificationItem", () => {
  it("okunmuş ve bağlantısız bildirim düğme değildir", () => {
    render(<NotificationItem n={{ id: 1, title: "Okundu", body: "b", read: true, createdAt: at }} onOpen={vi.fn()} />);
    expect(screen.getByText("Okundu")).toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("tıklanınca onOpen bildirimle çağrılır; busy iken devre dışı", () => {
    const onOpen = vi.fn();
    const n = { id: 2, category: "REMINDER", title: "Yarınki seferleriniz", body: "b", read: false, link: "/seferler", createdAt: at };
    const { rerender } = render(<NotificationItem n={n} onOpen={onOpen} />);
    expect(screen.getByText("Hatırlatma")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: /Hatırlatma: Yarınki seferleriniz/ }));
    expect(onOpen).toHaveBeenCalledWith(n);
    rerender(<NotificationItem n={n} onOpen={onOpen} busy />);
    expect(screen.getByRole("button", { name: /Yarınki seferleriniz/ })).toBeDisabled();
  });
});

describe("NotificationBell", () => {
  it("rozet unread-count'tan gelir, aria-label sayıyı söyler; liste panel açılmadan istenmez", async () => {
    renderWithClient(<NotificationBell className="b" dotClassName="d" />);
    const bell = await screen.findByRole("button", { name: "Bildirimler, 5 okunmamış" });
    expect(bell).toHaveTextContent("5");
    expect(bell).toHaveAttribute("aria-haspopup", "dialog");
    expect(bell).toHaveAttribute("aria-expanded", "false");
    expect(notificationsService.unreadCount).toHaveBeenCalled();
    expect(notificationsService.list).not.toHaveBeenCalled();
  });

  it("okunmamış yoksa rozet yok", async () => {
    notificationsService.unreadCount.mockResolvedValue({ count: 0 });
    renderWithClient(<NotificationBell className="b" dotClassName="d" />);
    await waitFor(() => expect(notificationsService.unreadCount).toHaveBeenCalled());
    const bell = screen.getByRole("button", { name: "Bildirimler" });
    expect(bell.querySelector(".d")).toBeNull();
  });

  it("100+ okunmamış 99+ gösterilir", async () => {
    notificationsService.unreadCount.mockResolvedValue({ count: 150 });
    renderWithClient(<NotificationBell className="b" dotClassName="d" />);
    expect(await screen.findByRole("button", { name: "Bildirimler, 150 okunmamış" })).toHaveTextContent("99+");
  });

  // jsdom'da PrimeReact OverlayPanel açık panelin kökünde `display: none` bırakıyor (geçiş/konumlandırma
  // ölçümü yok); panel içi rol sorguları bu yüzden `hidden: true` ile yapılır. İçeriğin render edildiği
  // ve olayların çalıştığı doğrulanır, görsel görünürlük E2E'nin işi.
  const inPanel = { hidden: true };

  async function openPanel() {
    renderWithClient(<NotificationBell className="b" dotClassName="d" />);
    fireEvent.click(await screen.findByRole("button", { name: "Bildirimler, 5 okunmamış" }));
    return screen.findByText("Servis yaklaşıyor");
  }

  it("zile tıklanınca panel açılır: son IN_APP bildirimler ve 'Tüm bildirimleri gör' bağlantısı", async () => {
    await openPanel();
    expect(screen.getByRole("heading", { name: "Bildirimler", ...inPanel })).toBeInTheDocument();
    expect(screen.getByText("Eski duyuru")).toBeInTheDocument();
    expect(screen.queryByText("E-posta kopyası")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Tüm bildirimleri gör", ...inPanel })).toHaveAttribute("href", "/bildirimler");
    expect(notificationsService.list).toHaveBeenCalled();
    expect(screen.getByRole("button", { name: "Bildirimler, 5 okunmamış" })).toHaveAttribute("aria-expanded", "true");
  });

  it("paneldeki bağlantılı bildirim: okundu işaretlenir ve sayfaya gidilir", async () => {
    await openPanel();
    fireEvent.click(screen.getByRole("button", { name: /Yaklaşma: Servis yaklaşıyor — aç ve okundu işaretle/, ...inPanel }));
    await waitFor(() => expect(notificationsService.markRead).toHaveBeenCalledWith(11));
    expect(push).toHaveBeenCalledWith("/servisim");
  });

  it("paneldeki bağlantısız bildirim: yalnız okundu işaretlenir", async () => {
    await openPanel();
    fireEvent.click(screen.getByRole("button", { name: /Eski duyuru — okundu işaretle/, ...inPanel }));
    await waitFor(() => expect(notificationsService.markRead).toHaveBeenCalledWith(13));
    expect(push).not.toHaveBeenCalled();
  });

  it("panelde 'Tümünü okundu say' read-all çağırır", async () => {
    await openPanel();
    fireEvent.click(screen.getByRole("button", { name: "Tümünü okundu say", ...inPanel }));
    await waitFor(() => expect(notificationsService.readAll).toHaveBeenCalledTimes(1));
  });

  it("panel boşken bilgi metni gösterilir", async () => {
    notificationsService.list.mockResolvedValue(page([]));
    renderWithClient(<NotificationBell className="b" dotClassName="d" />);
    fireEvent.click(await screen.findByRole("button", { name: "Bildirimler, 5 okunmamış" }));
    expect(await screen.findByText("Henüz bildiriminiz yok.")).toBeInTheDocument();
  });
});

describe("useUnreadCount", () => {
  function wrapper({ children }) {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    return <QueryClientProvider client={client}>{children}</QueryClientProvider>;
  }

  it("GET /notifications/unread-count kullanır, listeyi çekmez", async () => {
    notificationsService.unreadCount.mockResolvedValue({ count: 4 });
    const { result } = renderHook(() => useUnreadCount(), { wrapper });
    await waitFor(() => expect(result.current.data).toBe(4));
    expect(notificationsService.unreadCount).toHaveBeenCalledTimes(1);
    expect(notificationsService.list).not.toHaveBeenCalled();
  });

  it("count yoksa 0", async () => {
    notificationsService.unreadCount.mockResolvedValue({});
    const { result } = renderHook(() => useUnreadCount(), { wrapper });
    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(result.current.data).toBe(0);
  });

  it("enabled=false iken istek atılmaz", async () => {
    renderHook(() => useUnreadCount({ enabled: false }), { wrapper });
    await new Promise((r) => setTimeout(r, 20));
    expect(notificationsService.unreadCount).not.toHaveBeenCalled();
  });

  it("yenileme ayarı 30 sn + odakta yenile", () => {
    expect(NOTIFICATION_REFRESH_MS).toBe(30_000);
    expect(notificationPolling).toEqual({ refetchInterval: 30_000, refetchOnWindowFocus: true });
  });
});
