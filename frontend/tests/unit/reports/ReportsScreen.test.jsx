import "@testing-library/jest-dom/vitest";
import { describe, it, expect, vi, beforeAll, afterAll, beforeEach } from "vitest";
import { act, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { installMatchMedia, renderWithClient, apiError } from "../management/testUtils";

// `?tab=` gerçekten değişsin diye durumlu sahte yönlendirici (router.replace → useSearchParams yeniden okunur).
const nav = vi.hoisted(() => {
  const state = { search: "", listeners: new Set() };
  state.set = (search) => {
    state.search = search;
    state.listeners.forEach((l) => l());
  };
  return state;
});

vi.mock("next/navigation", async () => {
  const React = await import("react");
  const replace = vi.fn((url) => nav.set(url.includes("?") ? url.split("?")[1] : ""));
  return {
    useRouter: () => ({ replace, push: vi.fn() }),
    usePathname: () => "/raporlar",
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

vi.mock("@/features/reports/service/reportsService", () => ({
  reportsService: {
    dailySummary: vi.fn(),
    collections: vi.fn(),
    receivables: vi.fn(),
    attendance: vi.fn(),
    punctuality: vi.fn(),
    occupancy: vi.fn(),
    monthlySummary: vi.fn(),
    exportCsv: vi.fn(),
  },
}));
vi.mock("@/features/schools/service/schoolsService", () => ({ schoolsService: { list: vi.fn() } }));
vi.mock("@/features/routes/service/routesService", () => ({ routesService: { list: vi.fn() } }));
vi.mock("@/features/drivers/hooks/useDriverOptions", () => ({
  useDriverOptions: () => ({ options: [{ value: "4", label: "Ahmet Yılmaz" }], nameOf: () => null, loading: false }),
}));
vi.mock("@/components/feedback/feedback", () => ({
  FeedbackHost: () => null,
  toastSuccess: vi.fn(),
  toastError: vi.fn(),
  toastInfo: vi.fn(),
  confirmAction: vi.fn(),
}));

import { reportsService } from "@/features/reports/service/reportsService";
import { schoolsService } from "@/features/schools/service/schoolsService";
import { routesService } from "@/features/routes/service/routesService";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import ReportsScreen from "@/features/reports/components/ReportsScreen";
import { normalizeAttendance, normalizeMonthlySummary, normalizeOccupancy, normalizePunctuality } from "@/features/reports/service/reportsMapping";

const ATTENDANCE = normalizeAttendance({
  from: "2026-12-01",
  to: "2026-12-22",
  totals: { students: 2, trips: 4, boarded: 2, absent: 1, noRecord: 1, attendanceRate: 0.5 },
  rows: [
    { studentId: 1, fullName: "Deniz Kaya", schoolName: "Atatürk İlkokulu", routeNames: ["Bornova 1", "Bornova 2"], trips: 2, boarded: 1, absent: 1, noRecord: 0, absenceRate: 0.5 },
    { studentId: 2, fullName: "Ayla Demir", schoolName: null, routeNames: [], trips: 2, boarded: 1, absent: 0, noRecord: 1, absenceRate: 0 },
  ],
});

const PUNCTUALITY = normalizePunctuality({
  summary: { totalTrips: 3, startedCount: 2, cancelledCount: 1, notStartedCount: 0, onTimeCount: 1, lateCount: 1, avgDelayMinutes: 1.5 },
  byRoute: [{ routeId: 1, routeName: "Karşıyaka Hattı", trips: 3, started: 2, cancelled: 1, onTime: 1, late: 1, avgDelayMinutes: 1.5 }],
  byDriver: [{ driverId: 4, driverName: "Ahmet Yılmaz", trips: 3, started: 2, cancelled: 1, onTime: 1, late: 1, avgDelayMinutes: 1.5 }],
  trips: [
    { tripId: 10, businessDate: "2026-12-02", routeName: "Karşıyaka Hattı", direction: "MORNING", driverName: "Ahmet Yılmaz", plannedStartTime: "07:30", startedTime: "07:36", delayMinutes: 6, status: "COMPLETED" },
    { tripId: 11, businessDate: "2026-12-03", routeName: "Karşıyaka Hattı", direction: "AFTERNOON", driverName: "Ahmet Yılmaz", plannedStartTime: "16:00", startedTime: "15:57", delayMinutes: -3, status: "COMPLETED" },
    { tripId: 12, businessDate: "2026-12-04", routeName: "Karşıyaka Hattı", direction: "MORNING", driverName: null, plannedStartTime: "07:30", startedTime: null, delayMinutes: null, status: "CANCELLED" },
  ],
  truncated: true,
});

const OCCUPANCY = normalizeOccupancy({
  routes: [
    { routeId: 2, routeName: "Buca Dağıtım", direction: "AFTERNOON", assigned: 3, capacity: 2, loadPercent: 150, trips: 0, avgBoarded: null, maxBoarded: null },
    { routeId: 1, routeName: "Bornova Toplama", direction: "MORNING", assigned: 12, capacity: 16, loadPercent: 75, trips: 20, avgBoarded: 10.25, maxBoarded: 14 },
    { routeId: 3, routeName: "Yeni Hat", direction: "MORNING", assigned: 1, capacity: null, loadPercent: null, trips: 0, avgBoarded: null, maxBoarded: null },
  ],
});

const MONTHLY = normalizeMonthlySummary({
  month: "2026-12",
  operations: { totalTrips: 5, completed: 2, cancelled: 1, onTime: 2, late: 1, avgDelayMinutes: 4, boarded: 7, absent: 9, attendanceRate: 0.3333 },
  finance: { charged: "1250.50", collected: "500.25", byMethod: [{ method: "CASH", amount: "400.00" }, { method: "BANK_TRANSFER", amount: "100.25" }], receivableTotal: "9876.00" },
  topAbsentees: [{ studentId: 9, fullName: "Ahu Çelik", schoolName: "Atatürk İlkokulu", trips: 3, absent: 3, absenceRate: 1, routeNames: [] }],
});

beforeAll(() => {
  installMatchMedia(false);
  // Yalnız Date sahte: "bugün" İstanbul'da 2026-12-22 (zamanlayıcılar gerçek kalır, TanStack Query etkilenmez).
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2026-12-22T09:00:00Z"));
});
afterAll(() => vi.useRealTimers());

beforeEach(() => {
  vi.clearAllMocks();
  nav.search = "";
  nav.listeners.clear();
  reportsService.dailySummary.mockResolvedValue({ totalTrips: 4, plannedCount: 1, inProgressCount: 1, completedCount: 1, cancelledCount: 1 });
  reportsService.collections.mockResolvedValue({ totalCollected: "0.00", byMethod: [] });
  reportsService.receivables.mockResolvedValue({ totalCharged: "0.00", totalCollected: "0.00", totalReceivable: "0.00" });
  reportsService.attendance.mockResolvedValue(ATTENDANCE);
  reportsService.punctuality.mockResolvedValue(PUNCTUALITY);
  reportsService.occupancy.mockResolvedValue(OCCUPANCY);
  reportsService.monthlySummary.mockResolvedValue(MONTHLY);
  schoolsService.list.mockResolvedValue({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 });
  routesService.list.mockResolvedValue({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 1 });
});

function renderAt(search = "") {
  nav.search = search;
  return renderWithClient(<ReportsScreen />);
}

const tab = (name) => screen.getByRole("tab", { name });

/** PrimeReact DataTable `aria-label`ı kök kapsayıcıya yazar (iç <table>'a değil). */
const labelled = (label) => document.querySelector(`[aria-label="${label}"]`);
const findLabelled = (label) =>
  waitFor(() => {
    const el = labelled(label);
    expect(el).not.toBeNull();
    return el;
  });

describe("ReportsScreen sekmeleri", () => {
  it("varsayılan sekme Günlük özet; sekmeye tıklamak ?tab= ile sekmeyi değiştirir ve doğru raporu ister", async () => {
    renderAt();
    expect(tab("Günlük özet")).toHaveAttribute("aria-selected", "true");
    await waitFor(() => expect(reportsService.dailySummary).toHaveBeenCalled());
    expect(reportsService.attendance).not.toHaveBeenCalled();

    fireEvent.click(tab("Devam"));
    await waitFor(() => expect(tab("Devam")).toHaveAttribute("aria-selected", "true"));
    expect(nav.search).toBe("tab=devam");
    await waitFor(() =>
      expect(reportsService.attendance).toHaveBeenCalledWith({ from: "2026-12-01", to: "2026-12-22", schoolId: "", routeId: "" })
    );
    expect(await screen.findByText("Deniz Kaya")).toBeInTheDocument();

    fireEvent.click(tab("Dakiklik"));
    await waitFor(() =>
      expect(reportsService.punctuality).toHaveBeenCalledWith({ from: "2026-12-01", to: "2026-12-22", routeId: "", driverId: "" })
    );
    expect(nav.search).toBe("tab=dakiklik");

    fireEvent.click(tab("Doluluk"));
    await waitFor(() => expect(reportsService.occupancy).toHaveBeenCalledWith({ from: "2026-12-01", to: "2026-12-22", routeId: "" }));

    fireEvent.click(tab("Aylık özet"));
    await waitFor(() => expect(reportsService.monthlySummary).toHaveBeenCalledWith("2026-12"));
    expect(tab("Aylık özet")).toHaveAttribute("aria-selected", "true");
    expect(screen.getByRole("tabpanel")).toHaveAttribute("id", "rep-panel-aylik");
  });

  it("bilinmeyen ?tab= değeri varsayılana düşer", async () => {
    renderAt("tab=xyz");
    expect(tab("Günlük özet")).toHaveAttribute("aria-selected", "true");
    await waitFor(() => expect(reportsService.dailySummary).toHaveBeenCalled());
  });

  it("?tab=dakiklik doğrudan açılır; filtrelerde şoför seçimi vardır, okul yoktur", async () => {
    renderAt("tab=dakiklik");
    expect(tab("Dakiklik")).toHaveAttribute("aria-selected", "true");
    const filters = screen.getByRole("group", { name: "Rapor filtreleri" });
    expect(within(filters).getByText("Şoför")).toBeInTheDocument();
    expect(within(filters).getByText("Güzergâh")).toBeInTheDocument();
    expect(within(filters).queryByText("Okul")).not.toBeInTheDocument();
    await waitFor(() => expect(reportsService.punctuality).toHaveBeenCalled());
  });
});

describe("tarih aralığı doğrulaması", () => {
  it("başlangıç bitişten sonra → uyarı, istek yok, dışa aktarma kapalı", async () => {
    renderAt("tab=devam");
    await waitFor(() => expect(reportsService.attendance).toHaveBeenCalledTimes(1));
    reportsService.attendance.mockClear();

    fireEvent.change(document.getElementById("rep-range-from"), { target: { value: "2026-12-25" } });

    expect(await screen.findByRole("alert")).toHaveTextContent("Başlangıç tarihi bitişten sonra olamaz.");
    expect(screen.getByRole("button", { name: /Excel'e aktar/ })).toBeDisabled();
    await act(async () => {
      await new Promise((r) => setTimeout(r, 50));
    });
    expect(reportsService.attendance).not.toHaveBeenCalled();
    expect(screen.queryByText("Deniz Kaya")).not.toBeInTheDocument();
  });

  it("366 günden uzun aralık → uyarı ve istek yok; düzeltilince istek gider", async () => {
    renderAt("tab=doluluk");
    await waitFor(() => expect(reportsService.occupancy).toHaveBeenCalledTimes(1));
    reportsService.occupancy.mockClear();

    fireEvent.change(document.getElementById("rep-range-from"), { target: { value: "2025-12-21" } });
    expect(await screen.findByRole("alert")).toHaveTextContent("Aralık en çok 366 gün olabilir.");
    await act(async () => {
      await new Promise((r) => setTimeout(r, 50));
    });
    expect(reportsService.occupancy).not.toHaveBeenCalled();

    fireEvent.change(document.getElementById("rep-range-from"), { target: { value: "2025-12-22" } });
    await waitFor(() => expect(reportsService.occupancy).toHaveBeenCalledWith({ from: "2025-12-22", to: "2026-12-22", routeId: "" }));
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("geçersiz ay → uyarı ve aylık özet isteği yok", async () => {
    renderAt("tab=aylik");
    await waitFor(() => expect(reportsService.monthlySummary).toHaveBeenCalledTimes(1));
    reportsService.monthlySummary.mockClear();

    fireEvent.change(document.getElementById("rep-month"), { target: { value: "" } });
    expect(await screen.findByRole("alert")).toHaveTextContent("Geçerli bir ay seçin.");
    expect(screen.getByRole("button", { name: /Excel'e aktar/ })).toBeDisabled();
    await act(async () => {
      await new Promise((r) => setTimeout(r, 50));
    });
    expect(reportsService.monthlySummary).not.toHaveBeenCalled();
  });
});

describe("tablolar (sahte servis verisiyle)", () => {
  it("Devam: özet kutucukları ve öğrenci satırları", async () => {
    renderAt("tab=devam");
    const table = await screen.findByRole("table");
    expect(within(table).getByText("Deniz Kaya")).toBeInTheDocument();
    expect(within(table).getByText("Atatürk İlkokulu")).toBeInTheDocument();
    expect(within(table).getByText("Bornova 1, Bornova 2")).toBeInTheDocument();
    expect(within(table).getByText("Ayla Demir")).toBeInTheDocument();
    expect(within(table).getAllByText("%50").length).toBeGreaterThan(0);
    expect(screen.getByText("Devam oranı")).toBeInTheDocument();
  });

  it("Devam: boş sonuçta boş durum metni", async () => {
    reportsService.attendance.mockResolvedValue(normalizeAttendance({ rows: [] }));
    renderAt("tab=devam");
    expect(await screen.findByText("Devam verisi yok")).toBeInTheDocument();
  });

  it("Dakiklik: kırılımlar, gecikme metinleri ve 2000 satır uyarısı", async () => {
    renderAt("tab=dakiklik");
    const trips = await findLabelled("Sefer bazında dakiklik");
    expect(within(trips).getByText("+6 dk")).toBeInTheDocument();
    expect(within(trips).getByText("3 dk erken")).toBeInTheDocument();
    expect(within(trips).getByText("07:36")).toBeInTheDocument();
    expect(within(trips).getAllByText("Toplama").length).toBe(2);
    expect(within(trips).getByText("Dağıtım")).toBeInTheDocument();
    expect(labelled("Güzergâha göre dakiklik")).toHaveTextContent("Karşıyaka Hattı");
    expect(labelled("Şoföre göre dakiklik")).toHaveTextContent("Ahmet Yılmaz");
    expect(screen.getByText(/ilk 2000 seferle sınırlandı/)).toBeInTheDocument();
  });

  it("Dakiklik: truncated=false iken uyarı yok", async () => {
    reportsService.punctuality.mockResolvedValue({ ...PUNCTUALITY, truncated: false });
    renderAt("tab=dakiklik");
    await findLabelled("Sefer bazında dakiklik");
    expect(screen.queryByText(/ilk 2000 seferle sınırlandı/)).not.toBeInTheDocument();
  });

  it("Doluluk: %100 üstü, bilinmeyen kapasite ve ortalama biniş", async () => {
    renderAt("tab=doluluk");
    const table = await findLabelled("Güzergâh doluluk tablosu");
    expect(within(table).getByText("%150 (kapasite dolu/aşıldı)")).toBeInTheDocument();
    expect(within(table).getByText("%75")).toBeInTheDocument();
    expect(within(table).getByText("Kapasite bilinmiyor")).toBeInTheDocument();
    expect(within(table).getByText("10,3")).toBeInTheDocument();
    expect(screen.getByText("1 güzergâhta kapasite yok")).toBeInTheDocument();
  });

  it("Aylık özet: finans tutarları, yöntemler ve en çok devamsızlık", async () => {
    renderAt("tab=aylik");
    expect(await screen.findByText("1.250,50 TL")).toBeInTheDocument();
    expect(screen.getByText("500,25 TL")).toBeInTheDocument();
    expect(screen.getByText("9.876,00 TL")).toBeInTheDocument();
    expect(screen.getByText("400,00 TL")).toBeInTheDocument();
    expect(screen.getByText("Havale/EFT")).toBeInTheDocument();
    const top = labelled("En çok devamsızlık yapan öğrenciler");
    expect(within(top).getByText("Ahu Çelik")).toBeInTheDocument();
    expect(within(top).getByText("%100")).toBeInTheDocument();
  });
});

describe("Excel'e aktar", () => {
  it("hata → toastError (sunucu mesajıyla)", async () => {
    reportsService.exportCsv.mockRejectedValue(apiError(400, "Tarih aralığı en fazla 366 gün olabilir."));
    renderAt("tab=devam");
    await screen.findByText("Deniz Kaya");
    fireEvent.click(screen.getByRole("button", { name: /Excel'e aktar/ }));
    await waitFor(() =>
      expect(toastError).toHaveBeenCalledWith("Dosya indirilemedi", "Tarih aralığı en fazla 366 gün olabilir.")
    );
    expect(reportsService.exportCsv).toHaveBeenCalledWith("attendance", { from: "2026-12-01", to: "2026-12-22", schoolId: "", routeId: "" });
    expect(toastSuccess).not.toHaveBeenCalled();
    await waitFor(() => expect(screen.getByRole("button", { name: /Excel'e aktar/ })).toBeEnabled());
  });

  it("500 → genel sunucu hatası metni", async () => {
    reportsService.exportCsv.mockRejectedValue(apiError(500, "stack trace"));
    renderAt("tab=dakiklik");
    await findLabelled("Sefer bazında dakiklik");
    fireEvent.click(screen.getByRole("button", { name: /Excel'e aktar/ }));
    await waitFor(() =>
      expect(toastError).toHaveBeenCalledWith("Dosya indirilemedi", "Sunucuda beklenmeyen bir hata oluştu. Lütfen tekrar deneyin.")
    );
  });

  it("başarı → toastSuccess dosya adıyla; aylıkta ay parametresi", async () => {
    reportsService.exportCsv.mockResolvedValue("rapor-aylik-2026-12.csv");
    renderAt("tab=aylik");
    await screen.findByText("1.250,50 TL");
    fireEvent.click(screen.getByRole("button", { name: /Excel'e aktar/ }));
    await waitFor(() => expect(toastSuccess).toHaveBeenCalledWith("Dosya indirildi", "rapor-aylik-2026-12.csv"));
    expect(reportsService.exportCsv).toHaveBeenCalledWith("monthly", { month: "2026-12" });
    expect(toastError).not.toHaveBeenCalled();
  });
});
