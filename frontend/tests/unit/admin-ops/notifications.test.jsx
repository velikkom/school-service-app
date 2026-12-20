import { describe, it, expect, vi, beforeEach } from "vitest";
import { screen, fireEvent, waitFor, within } from "@testing-library/react";
import { renderWithClient, stubMatchMedia } from "./helpers";

const push = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, replace: vi.fn(), refresh: vi.fn(), prefetch: vi.fn() }),
  usePathname: () => "/bildirimler",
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
vi.mock("@/providers/AuthProvider", () => ({ useAuth: () => ({ role: "PARENT", user: { id: 1 } }) }));
vi.mock("@/components/feedback/feedback", () => ({ toastSuccess: vi.fn(), toastError: vi.fn(), toastInfo: vi.fn(), confirmAction: vi.fn() }));

import { notificationsService } from "@/features/notifications/service/notificationsService";
import NotificationsScreen from "@/features/notifications/components/NotificationsScreen";
import { onlyInApp } from "@/features/notifications/hooks/useNotificationList";

const page = (content) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 });
const at = "2026-11-19T07:00:00Z";

const ITEMS = [
  { id: 1, channel: "IN_APP", title: "Uygulama duyurusu", body: "Metin", read: false, createdAt: at },
  { id: 2, channel: "EMAIL", title: "E-posta kopyası", body: "Metin", read: false, createdAt: at },
  { id: 3, channel: "IN_APP", category: "TRIP_STATUS", link: "/servisim", title: "Servis yola çıktı", body: "Ali için servis yola çıktı.", read: false, createdAt: at },
  { id: 4, channel: "IN_APP", category: "OPERATIONS", link: "/seferler/9", title: "Sefer iptal edildi", body: "İptal", read: true, createdAt: at },
  { id: 5, channel: "IN_APP", category: "ATTENDANCE", link: "https://evil.example/x", title: "Dış bağlantı", body: "x", read: false, createdAt: at },
];

describe("Bildirimler ekranı", () => {
  beforeEach(() => {
    stubMatchMedia();
    vi.clearAllMocks();
    notificationsService.list.mockResolvedValue(page(ITEMS));
    notificationsService.markRead.mockResolvedValue({ id: 1, read: true });
    notificationsService.unreadCount.mockResolvedValue({ count: 3 });
    notificationsService.readAll.mockResolvedValue({ updated: 3 });
  });

  it("onlyInApp EMAIL kanalını eler", () => {
    expect(onlyInApp([{ channel: "IN_APP" }, { channel: "EMAIL" }])).toEqual([{ channel: "IN_APP" }]);
  });

  it("listede EMAIL kanalı gösterilmez, IN_APP gösterilir", async () => {
    renderWithClient(<NotificationsScreen />);
    expect(await screen.findByText("Uygulama duyurusu")).toBeInTheDocument();
    expect(screen.queryByText("E-posta kopyası")).not.toBeInTheDocument();
  });

  it("bağlantısız okunmamış bildirime tıklanınca yalnız okundu işaretlenir, yönlendirme yok", async () => {
    renderWithClient(<NotificationsScreen />);
    fireEvent.click(await screen.findByRole("button", { name: /Uygulama duyurusu — okundu işaretle/ }));
    await waitFor(() => expect(notificationsService.markRead).toHaveBeenCalledWith(1));
    expect(push).not.toHaveBeenCalled();
  });

  it("bağlantılı okunmamış bildirim: okundu işaretlenir ve uygulama içi sayfaya gidilir", async () => {
    renderWithClient(<NotificationsScreen />);
    fireEvent.click(await screen.findByRole("button", { name: /Sefer durumu: Servis yola çıktı — aç ve okundu işaretle/ }));
    await waitFor(() => expect(notificationsService.markRead).toHaveBeenCalledWith(3));
    expect(push).toHaveBeenCalledWith("/servisim");
  });

  it("okunmuş bağlantılı bildirim: yalnız yönlendirir, tekrar okundu işaretlemez", async () => {
    renderWithClient(<NotificationsScreen />);
    fireEvent.click(await screen.findByRole("button", { name: /Operasyon: Sefer iptal edildi — aç$/ }));
    expect(push).toHaveBeenCalledWith("/seferler/9");
    expect(notificationsService.markRead).not.toHaveBeenCalled();
  });

  it("dış bağlantı izlenmez: yalnız okundu işaretlenir", async () => {
    renderWithClient(<NotificationsScreen />);
    fireEvent.click(await screen.findByRole("button", { name: /Dış bağlantı — okundu işaretle/ }));
    await waitFor(() => expect(notificationsService.markRead).toHaveBeenCalledWith(5));
    expect(push).not.toHaveBeenCalled();
  });

  it("Tümünü okundu say tek istekle read-all çağırır", async () => {
    renderWithClient(<NotificationsScreen />);
    await screen.findByText("Uygulama duyurusu");
    const btn = screen.getByRole("button", { name: "Tümünü okundu say" });
    await waitFor(() => expect(btn).toBeEnabled());
    fireEvent.click(btn);
    await waitFor(() => expect(notificationsService.readAll).toHaveBeenCalledTimes(1));
    expect(notificationsService.markRead).not.toHaveBeenCalled();
  });

  it("okunmamış yoksa Tümünü okundu say devre dışı", async () => {
    notificationsService.list.mockResolvedValue(page([{ ...ITEMS[3] }]));
    notificationsService.unreadCount.mockResolvedValue({ count: 0 });
    renderWithClient(<NotificationsScreen />);
    await screen.findByText("Sefer iptal edildi");
    await waitFor(() => expect(notificationsService.unreadCount).toHaveBeenCalled());
    expect(screen.getByRole("button", { name: "Tümünü okundu say" })).toBeDisabled();
  });

  it("okunmamış sekmesi sayacı unread-count'tan gösterir", async () => {
    renderWithClient(<NotificationsScreen />);
    expect(await screen.findByText("Okunmamış (3)")).toBeInTheDocument();
  });

  it("kategori çipleri listeyi süzer (eski kayıt OTHER sayılır)", async () => {
    renderWithClient(<NotificationsScreen />);
    await screen.findByText("Uygulama duyurusu");
    const group = screen.getByRole("group", { name: "Kategoriye göre süz" });
    const all = within(group).getByRole("button", { name: "Tüm kategoriler" });
    expect(all).toHaveAttribute("aria-pressed", "true");

    const tripChip = within(group).getByRole("button", { name: "Sefer durumu" });
    fireEvent.click(tripChip);
    expect(tripChip).toHaveAttribute("aria-pressed", "true");
    expect(await screen.findByText("Servis yola çıktı")).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText("Uygulama duyurusu")).not.toBeInTheDocument());
    expect(screen.queryByText("Sefer iptal edildi")).not.toBeInTheDocument();

    fireEvent.click(within(group).getByRole("button", { name: "Diğer" }));
    expect(await screen.findByText("Uygulama duyurusu")).toBeInTheDocument();
    expect(screen.queryByText("Servis yola çıktı")).not.toBeInTheDocument();

    fireEvent.click(within(group).getByRole("button", { name: "Duyuru" }));
    expect(await screen.findByText("Bu kategoride bildirim yok")).toBeInTheDocument();
  });
});
