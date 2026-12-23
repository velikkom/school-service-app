import "@testing-library/jest-dom/vitest";
import { describe, it, expect, vi, beforeAll, afterAll, beforeEach } from "vitest";
import { fireEvent, screen, waitFor, within } from "@testing-library/react";
import { installMatchMedia, renderWithClient, apiError, page } from "../management/testUtils";

// `?tab=` gerçekten değişsin diye durumlu sahte yönlendirici (router.replace → useSearchParams yeniden okunur).
const nav = vi.hoisted(() => {
  const state = { search: "", listeners: new Set(), replace: null };
  state.set = (search) => {
    state.search = search;
    state.listeners.forEach((l) => l());
  };
  return state;
});

vi.mock("next/navigation", async () => {
  const React = await import("react");
  const { vi: v } = await import("vitest");
  nav.replace = v.fn((url) => nav.set(url.includes("?") ? url.split("?")[1] : ""));
  return {
    useRouter: () => ({ replace: nav.replace, push: v.fn() }),
    usePathname: () => "/odemeler",
    useSearchParams: () => {
      const search = React.useSyncExternalStore(
        (cb) => {
          nav.listeners.add(cb);
          return () => nav.listeners.delete(cb);
        },
        () => nav.search
      );
      return new URLSearchParams(search);
    },
  };
});

vi.mock("@/features/payments/service/debtorsService", () => ({
  debtorsService: { list: vi.fn(), remind: vi.fn(), exportCsv: vi.fn() },
}));
vi.mock("@/features/payments/service/paymentsService", () => ({
  paymentsService: { list: vi.fn(), create: vi.fn(), cancel: vi.fn(), receiptPath: (id) => `/payments/${id}/receipt` },
}));
vi.mock("@/features/students/service/studentsService", () => ({ studentsService: { list: vi.fn() } }));
vi.mock("@/features/schools/service/schoolsService", () => ({ schoolsService: { list: vi.fn() } }));
vi.mock("@/components/feedback/feedback", () => ({
  FeedbackHost: () => null,
  toastSuccess: vi.fn(),
  toastError: vi.fn(),
  toastInfo: vi.fn(),
  confirmAction: vi.fn(),
}));

import { debtorsService } from "@/features/payments/service/debtorsService";
import { paymentsService } from "@/features/payments/service/paymentsService";
import { studentsService } from "@/features/students/service/studentsService";
import { schoolsService } from "@/features/schools/service/schoolsService";
import { confirmAction, toastError, toastInfo, toastSuccess } from "@/components/feedback/feedback";
import { normalizeDebtors } from "@/features/payments/lib/debtors";
import PaymentsScreen from "@/features/payments/components/PaymentsScreen";
import DebtorsTab from "@/features/payments/components/DebtorsTab";

const row = (over) => ({
  schoolName: "Atatürk İlkokulu",
  parents: [{ parentId: 1, fullName: "Ayşe Yılmaz", phone: "05321234567" }],
  balance: "1000.00",
  overdueAmount: "1000.00",
  unpaidPeriods: ["2026-11"],
  oldestUnpaidPeriod: "2026-11",
  dueDate: "2026-11-10",
  daysOverdue: 43,
  lastReminderAt: null,
  ...over,
});

const DATA = normalizeDebtors({
  asOf: "2026-12-23",
  dueDay: 10,
  totals: { students: 3, balance: "3500.00", overdueAmount: "2000.00" },
  rows: [
    row({ studentId: 11, fullName: "Ali Yılmaz", balance: "2000.00", overdueAmount: "1000.00", daysOverdue: 43 }),
    row({ studentId: 12, fullName: "Can Demir", daysOverdue: 5, lastReminderAt: "2026-12-20T08:00:00Z" }),
    row({ studentId: 13, fullName: "Velisiz Öğrenci", parents: [], overdueAmount: "0.00", daysOverdue: 0, balance: "500.00" }),
  ],
});

const NO_DUE_DAY = normalizeDebtors({
  asOf: "2026-12-23",
  dueDay: null,
  totals: { students: 1, balance: "1000.00", overdueAmount: "0.00" },
  rows: [row({ studentId: 11, fullName: "Ali Yılmaz", overdueAmount: "0.00", daysOverdue: null, dueDate: null })],
});

beforeAll(() => {
  installMatchMedia(false);
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-12-23T09:00:00Z"));
});
afterAll(() => vi.useRealTimers());

beforeEach(() => {
  vi.clearAllMocks();
  nav.search = "";
  nav.listeners.clear();
  debtorsService.list.mockResolvedValue(DATA);
  paymentsService.list.mockResolvedValue(page([]));
  studentsService.list.mockResolvedValue(page([]));
  schoolsService.list.mockResolvedValue(page([{ id: 3, name: "Atatürk İlkokulu" }]));
});

/** DataTable satırı: öğrenci adından satır öğesi. */
const rowOf = (name) => screen.getByRole("link", { name }).closest("tr");

describe("PaymentsScreen sekmeleri (?tab=borclular)", () => {
  it("varsayılan Ödemeler; Borçlu veliler sekmesine geçince URL ve içerik değişir", async () => {
    renderWithClient(<PaymentsScreen />);

    const paymentsTab = screen.getByRole("tab", { name: /Ödemeler/ });
    const debtorsTab = screen.getByRole("tab", { name: /Borçlu veliler/ });
    expect(paymentsTab).toHaveAttribute("aria-selected", "true");
    expect(debtorsTab).toHaveAttribute("aria-selected", "false");
    await waitFor(() => expect(paymentsService.list).toHaveBeenCalled());
    expect(debtorsService.list).not.toHaveBeenCalled();

    fireEvent.click(debtorsTab);
    expect(nav.replace).toHaveBeenLastCalledWith("/odemeler?tab=borclular", { scroll: false });
    await screen.findByRole("link", { name: "Ali Yılmaz" });
    expect(screen.getByRole("tab", { name: /Borçlu veliler/ })).toHaveAttribute("aria-selected", "true");
    expect(screen.getByRole("tabpanel")).toHaveAttribute("id", "pay-panel-borclular");
    expect(debtorsService.list).toHaveBeenCalledWith({ minDaysOverdue: "", schoolId: "", q: "" });

    // Varsayılana dönüş parametreyi siler.
    fireEvent.click(screen.getByRole("tab", { name: /Ödemeler/ }));
    expect(nav.replace).toHaveBeenLastCalledWith("/odemeler", { scroll: false });
    expect(screen.getByRole("tabpanel")).toHaveAttribute("id", "pay-panel-odemeler");
  });

  it("?tab=borclular doğrudan açılır; bilinmeyen sekme varsayılana düşer", async () => {
    nav.search = "tab=borclular";
    const { unmount } = renderWithClient(<PaymentsScreen />);
    await screen.findByRole("link", { name: "Ali Yılmaz" });
    expect(screen.getByRole("tab", { name: /Borçlu veliler/ })).toHaveAttribute("aria-selected", "true");
    unmount();

    nav.search = "tab=xyz";
    renderWithClient(<PaymentsScreen />);
    expect(screen.getByRole("tab", { name: /Ödemeler/ })).toHaveAttribute("aria-selected", "true");
  });
});

describe("DebtorsTab", () => {
  it("özet kutuları, gecikme metni ve son hatırlatma görünür", async () => {
    renderWithClient(<DebtorsTab />);
    await screen.findByRole("link", { name: "Ali Yılmaz" });

    expect(screen.getByText("Borçlu öğrenci").nextSibling).toHaveTextContent("3");
    expect(screen.getByText("Toplam bakiye").nextSibling).toHaveTextContent("3.500,00 TL");
    expect(screen.getByText("Son ödeme günü").nextSibling).toHaveTextContent("Her ayın 10'u");
    expect(within(rowOf("Ali Yılmaz")).getByText("43 gün")).toBeInTheDocument();
    expect(within(rowOf("Velisiz Öğrenci")).getByText("Gecikme yok")).toBeInTheDocument();
    expect(within(rowOf("Ali Yılmaz")).getByText("Gönderilmedi")).toBeInTheDocument();
    expect(within(rowOf("Can Demir")).getByText("3 gün önce")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Ali Yılmaz" })).toHaveAttribute("href", "/ogrenciler/11?tab=finans");
    // Velisiz öğrencide satır "Hatırlat" pasif.
    expect(within(rowOf("Velisiz Öğrenci")).getByRole("button", { name: /velisi yok/ })).toBeDisabled();
    expect(screen.queryByText(/Son ödeme günü ayarlanmadığı/)).not.toBeInTheDocument();
  });

  it("son ödeme günü yoksa uyarı + ayarlara bağlantı; gecikme 'Hesaplanmıyor'", async () => {
    debtorsService.list.mockResolvedValue(NO_DUE_DAY);
    renderWithClient(<DebtorsTab />);
    await screen.findByRole("link", { name: "Ali Yılmaz" });

    expect(screen.getByText("Son ödeme günü ayarlanmadığı için gecikme hesaplanmıyor")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Ayarlara git" })).toHaveAttribute("href", "/ayarlar#odeme-hatirlatmalari");
    expect(screen.getByText("Son ödeme günü").nextSibling).toHaveTextContent("Tanımlı değil");
    expect(within(rowOf("Ali Yılmaz")).getByText("Hesaplanmıyor")).toBeInTheDocument();
  });

  it("satır 'Hatırlat': onay sormadan gönderir, tek öğrenci özet toast'u", async () => {
    debtorsService.remind.mockResolvedValue({ sent: [11], skipped: [], recipientCount: 2 });
    renderWithClient(<DebtorsTab />);
    await screen.findByRole("link", { name: "Ali Yılmaz" });

    fireEvent.click(within(rowOf("Ali Yılmaz")).getByRole("button", { name: /Ali Yılmaz için velilere hatırlatma gönder/ }));

    await waitFor(() => expect(debtorsService.remind).toHaveBeenCalledWith([11]));
    expect(confirmAction).not.toHaveBeenCalled();
    await waitFor(() => expect(toastSuccess).toHaveBeenCalledWith("Hatırlatma gönderildi", "Ali Yılmaz · 2 veliye bildirim gitti."));
    // Liste yenilenir (son hatırlatma görünsün).
    await waitFor(() => expect(debtorsService.list.mock.calls.length).toBeGreaterThanOrEqual(2));
  });

  it("satır 'Hatırlat' atlanırsa bilgi toast'u (neden Türkçe)", async () => {
    debtorsService.remind.mockResolvedValue({ sent: [], skipped: [{ studentId: 12, reason: "ALREADY_SENT_TODAY" }], recipientCount: 0 });
    renderWithClient(<DebtorsTab />);
    await screen.findByRole("link", { name: "Can Demir" });

    fireEvent.click(within(rowOf("Can Demir")).getByRole("button", { name: /Can Demir için/ }));
    await waitFor(() => expect(toastInfo).toHaveBeenCalledWith("Hatırlatma gönderilmedi", "Can Demir: bugün zaten hatırlatıldı."));
    expect(toastSuccess).not.toHaveBeenCalled();
  });

  it("toplu hatırlatma: önce onay; vazgeçilirse POST yok, onaylanırsa seçilenler gönderilir ve özet toast'u", async () => {
    debtorsService.remind.mockResolvedValue({
      sent: [11, 12],
      skipped: [{ studentId: 13, reason: "NO_PARENT" }],
      recipientCount: 2,
    });
    renderWithClient(<DebtorsTab />);
    await screen.findByRole("link", { name: "Ali Yılmaz" });

    const bulk = screen.getByRole("button", { name: /Seçilenlere hatırlat/ });
    expect(bulk).toBeDisabled();

    // Başlıktaki "tümünü seç" kutusu.
    fireEvent.click(document.querySelector("thead input[type=checkbox]"));
    const bulkSelected = await screen.findByRole("button", { name: "Seçilenlere hatırlat (3)" });
    expect(bulkSelected).toBeEnabled();

    confirmAction.mockResolvedValueOnce(false);
    fireEvent.click(bulkSelected);
    await waitFor(() => expect(confirmAction).toHaveBeenCalledTimes(1));
    expect(confirmAction.mock.calls[0][0]).toMatchObject({ title: "Seçilenlere hatırlat", acceptLabel: "Hatırlatma gönder" });
    expect(confirmAction.mock.calls[0][0].message).toContain("3 öğrencinin velilerine ödeme hatırlatması gönderilecek");
    expect(confirmAction.mock.calls[0][0].message).toContain("tutar yazmaz");
    expect(debtorsService.remind).not.toHaveBeenCalled();

    confirmAction.mockResolvedValueOnce(true);
    fireEvent.click(screen.getByRole("button", { name: "Seçilenlere hatırlat (3)" }));
    await waitFor(() => expect(debtorsService.remind).toHaveBeenCalledTimes(1));
    expect([...debtorsService.remind.mock.calls[0][0]].sort()).toEqual([11, 12, 13]);
    await waitFor(() =>
      expect(toastSuccess).toHaveBeenCalledWith("Hatırlatmalar gönderildi", "2 öğrenci için 2 veliye gönderildi. 1 atlandı (1 velisi yok).")
    );
    // Gönderilenler seçimden düşer.
    await waitFor(() => expect(screen.getByRole("button", { name: /Seçilenlere hatırlat/ })).toBeDisabled());
  });

  it("gönderim hatası → hata toast'u", async () => {
    debtorsService.remind.mockRejectedValue(apiError(500, "Sunucu hatası"));
    renderWithClient(<DebtorsTab />);
    await screen.findByRole("link", { name: "Ali Yılmaz" });

    fireEvent.click(within(rowOf("Ali Yılmaz")).getByRole("button", { name: /Ali Yılmaz için/ }));
    await waitFor(() => expect(toastError).toHaveBeenCalledWith("Hatırlatma gönderilemedi", expect.any(String)));
    expect(toastSuccess).not.toHaveBeenCalled();
  });

  it("Excel'e aktar: geçerli süzgeçlerle CSV indirir", async () => {
    debtorsService.exportCsv.mockResolvedValue("borclu-veliler-2026-12-23.csv");
    renderWithClient(<DebtorsTab />);
    await screen.findByRole("link", { name: "Ali Yılmaz" });

    fireEvent.click(screen.getByRole("button", { name: "Excel'e aktar" }));
    await waitFor(() => expect(debtorsService.exportCsv).toHaveBeenCalledWith({ minDaysOverdue: "", schoolId: "", q: "" }));
    await waitFor(() => expect(toastSuccess).toHaveBeenCalledWith("Dosya indirildi", "borclu-veliler-2026-12-23.csv"));
  });

  it("boş liste ve 403 durumları", async () => {
    debtorsService.list.mockResolvedValue(normalizeDebtors({ asOf: "2026-12-23", dueDay: 10, rows: [] }));
    const { unmount } = renderWithClient(<DebtorsTab />);
    expect(await screen.findByText("Borçlu veli yok")).toBeInTheDocument();
    unmount();

    debtorsService.list.mockRejectedValue(apiError(403, "Yetkisiz"));
    renderWithClient(<DebtorsTab />);
    await waitFor(() => expect(screen.queryByRole("table")).not.toBeInTheDocument());
    expect(await screen.findByText(/yetki|erişim/i)).toBeInTheDocument();
  });
});
