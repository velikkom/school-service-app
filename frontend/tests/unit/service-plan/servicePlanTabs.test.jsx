import "@testing-library/jest-dom/vitest";
import { describe, it, expect, vi, beforeAll, afterAll, beforeEach } from "vitest";
import { fireEvent, screen, waitFor, within } from "@testing-library/react";
import { installMatchMedia, renderWithClient, page } from "../management/testUtils";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/servis-plani",
  useSearchParams: () => new URLSearchParams(""),
}));
vi.mock("@/features/service-plan/service/servicePlanService", () => ({
  servicePlanService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    end: vi.fn(),
    generate: vi.fn(),
    createTrip: vi.fn(),
    calendar: vi.fn(),
    holidays: vi.fn(),
    addHolidays: vi.fn(),
    deleteHoliday: vi.fn(),
    bulkUpdateTrips: vi.fn(),
    bulkCancelTrips: vi.fn(),
  },
}));
vi.mock("@/features/trips/service/tripsService", () => ({
  tripsService: { get: vi.fn(), update: vi.fn(), cancel: vi.fn(), list: vi.fn() },
}));
vi.mock("@/features/routes/service/routesService", () => ({ routesService: { list: vi.fn() } }));
vi.mock("@/features/vehicles/service/vehiclesService", () => ({ vehiclesService: { list: vi.fn() } }));
vi.mock("@/features/drivers/service/driversService", () => ({ driversService: { list: vi.fn() } }));
vi.mock("@/features/hostesses/service/hostessesService", () => ({ hostessesService: { list: vi.fn() } }));
vi.mock("@/features/users/service/usersService", () => ({ usersService: { list: vi.fn() } }));
vi.mock("@/components/feedback/feedback", () => ({
  FeedbackHost: () => null,
  toastSuccess: vi.fn(),
  toastError: vi.fn(),
  toastInfo: vi.fn(),
  confirmAction: vi.fn(),
}));

import { servicePlanService } from "@/features/service-plan/service/servicePlanService";
import { tripsService } from "@/features/trips/service/tripsService";
import { routesService } from "@/features/routes/service/routesService";
import { vehiclesService } from "@/features/vehicles/service/vehiclesService";
import { driversService } from "@/features/drivers/service/driversService";
import { hostessesService } from "@/features/hostesses/service/hostessesService";
import { usersService } from "@/features/users/service/usersService";
import { confirmAction, toastInfo, toastSuccess } from "@/components/feedback/feedback";
import CalendarTab from "@/features/service-plan/components/CalendarTab";
import PlansTab from "@/features/service-plan/components/PlansTab";
import HolidaysTab from "@/features/service-plan/components/HolidaysTab";

// ------------------------------------------------------------------ fixture'lar

const ROUTE = "Buca Hat";

const none = (date) => ({
  date,
  kind: "NONE",
  tripId: null,
  status: null,
  plannedStartTime: null,
  vehiclePlate: null,
  driverFullName: null,
  hostessFullName: null,
  servicePlanId: null,
  manuallyModified: null,
});
const trip = (date, tripId, over = {}) => ({
  date,
  kind: "TRIP",
  tripId,
  status: "PLANNED",
  plannedStartTime: "07:00:00",
  vehiclePlate: "35 ABC 123",
  driverFullName: "Emre Çelik",
  hostessFullName: "Ayşe Kaya",
  servicePlanId: 7,
  manuallyModified: false,
  ...over,
});

const SPECIAL = {
  "2027-01-04": trip("2027-01-04", 101),
  "2027-01-05": trip("2027-01-05", 102, { manuallyModified: true, driverFullName: "Yedek Şoför" }),
  "2027-01-06": trip("2027-01-06", 103, { servicePlanId: null }),
  "2027-01-07": trip("2027-01-07", 104, { status: "CANCELLED" }),
  "2027-01-08": trip("2027-01-08", 105, { status: "IN_PROGRESS" }),
  "2027-01-25": { ...trip("2027-01-25", null), kind: "PROJECTED", status: null, manuallyModified: false },
};

function januaryCalendar() {
  const days = [];
  const cells = [];
  for (let d = 1; d <= 31; d += 1) {
    const date = `2027-01-${String(d).padStart(2, "0")}`;
    days.push({ date, weekday: null, holiday: d === 1 ? { id: 9, name: "Yılbaşı" } : null });
    cells.push(SPECIAL[date] ?? none(date));
  }
  return {
    month: "2027-01",
    days,
    routes: [{ routeId: 1, routeName: ROUTE, direction: "MORNING", targetTime: "08:00:00", cells }],
  };
}

const TRIP_DETAIL = {
  id: 101,
  routeId: 1,
  routeName: ROUTE,
  direction: "MORNING",
  businessDate: "2027-01-04",
  status: "PLANNED",
  servicePlanId: 7,
  manuallyModified: false,
  vehicleId: 1,
  vehiclePlate: "35 ABC 123",
  driverId: 2,
  driverFullName: "Emre Çelik",
  hostessId: null,
  hostessFullName: null,
  plannedStartTime: "07:00:00",
  version: 0,
};

const cellButton = (date) => screen.getByRole("button", { name: new RegExp(`^${ROUTE} · ${date}:`) });
const submitOf = (formId) => document.querySelector(`button[type=submit][form="${formId}"]`);

beforeAll(() => {
  installMatchMedia(false);
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2027-01-06T09:00:00Z"));
});
afterAll(() => vi.useRealTimers());

beforeEach(() => {
  vi.clearAllMocks();
  servicePlanService.calendar.mockResolvedValue(januaryCalendar());
  servicePlanService.list.mockResolvedValue([]);
  servicePlanService.holidays.mockResolvedValue([]);
  tripsService.get.mockResolvedValue(TRIP_DETAIL);
  routesService.list.mockResolvedValue(page([{ id: 1, name: ROUTE, direction: "MORNING", targetTime: "08:00:00" }]));
  vehiclesService.list.mockResolvedValue(page([{ id: 1, plate: "35 ABC 123", capacity: 16, assignedDriverId: null }]));
  driversService.list.mockResolvedValue(page([{ id: 2, userId: 20 }]));
  hostessesService.list.mockResolvedValue(page([{ id: 3, userId: 30 }]));
  usersService.list.mockImplementation(({ role }) =>
    Promise.resolve(page(role === "DRIVER" ? [{ id: 20, fullName: "Emre Çelik" }] : [{ id: 30, fullName: "Ayşe Kaya" }]))
  );
});

// ------------------------------------------------------------------ takvim

describe("CalendarTab", () => {
  it("bu ayın takvimini ızgara olarak çizer; hücre türleri sınıf ve metinle ayrışır, tatil işaretlenir", async () => {
    renderWithClient(<CalendarTab />);
    expect(await screen.findByText(ROUTE)).toBeInTheDocument();
    expect(servicePlanService.calendar).toHaveBeenCalledWith("2027-01");

    expect(cellButton("2027-01-04").className).toMatch(/cell_plan/);
    expect(cellButton("2027-01-05").className).toMatch(/cell_modified/);
    expect(cellButton("2027-01-06").className).toMatch(/cell_manual/);
    expect(cellButton("2027-01-07").className).toMatch(/cell_cancelled/);
    expect(cellButton("2027-01-07")).toHaveTextContent("İptal");
    expect(cellButton("2027-01-25").className).toMatch(/cell_projected/);
    expect(cellButton("2027-01-04")).toHaveTextContent("Emre Ç.");
    expect(cellButton("2027-01-04")).toHaveTextContent("07:00 · 35 ABC 123");
    expect(cellButton("2027-01-04")).toHaveAccessibleName(/Plandan oluşturuldu, çıkış 07:00, şoför Emre Çelik/);
    // NONE günler için düğme yok.
    expect(screen.queryByRole("button", { name: new RegExp(`^${ROUTE} · 2027-01-12:`) })).toBeNull();

    const holidayHead = screen.getAllByRole("columnheader").find((th) => th.getAttribute("title") === "Tatil: Yılbaşı");
    expect(holidayHead).toBeTruthy();
    expect(holidayHead.className).toMatch(/holiday/);
    expect(holidayHead).toHaveTextContent("Tatil");

    // Ay gezinme: sonraki ay isteği.
    fireEvent.click(screen.getByRole("button", { name: "Sonraki ay" }));
    await waitFor(() => expect(servicePlanService.calendar).toHaveBeenCalledWith("2027-02"));
  });

  it("gerçek sefer hücresine tıklayınca o günün düzenleyicisi açılır", async () => {
    renderWithClient(<CalendarTab />);
    await screen.findByText(ROUTE);
    fireEvent.click(cellButton("2027-01-04"));
    await waitFor(() => expect(tripsService.get).toHaveBeenCalledWith(101));
    expect(await screen.findByText("Bu günün seferi")).toBeInTheDocument();
    expect(screen.getByText("Plandan")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Bu günü iptal et/ })).toBeInTheDocument();
  });

  it("öngörülen güne tıklayınca plandan sefer oluşturma dialogu açılır", async () => {
    servicePlanService.createTrip.mockResolvedValue({ ...TRIP_DETAIL, id: 201, businessDate: "2027-01-25" });
    renderWithClient(<CalendarTab />);
    await screen.findByText(ROUTE);
    fireEvent.click(cellButton("2027-01-25"));
    expect(await screen.findByText("Plandan öngörülen gün")).toBeInTheDocument();
    fireEvent.click(submitOf("projected-day-form"));
    await waitFor(() => expect(servicePlanService.createTrip).toHaveBeenCalledWith(7, "2027-01-25"));
    await waitFor(() => expect(tripsService.get).toHaveBeenCalledWith(201));
  });

  it("çoklu seçim → toplu değişiklik → atlanan seferlerin özeti", async () => {
    servicePlanService.bulkUpdateTrips.mockResolvedValue({
      doneTripIds: [101],
      skipped: [{ tripId: 102, reason: "Bu şoför, bu tarihte başka bir sefere atanmış." }],
    });
    renderWithClient(<CalendarTab />);
    await screen.findByText(ROUTE);

    fireEvent.click(screen.getByRole("switch", { name: "Çoklu seçim" }));
    expect(await screen.findByText("0 sefer seçildi")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Seçilenleri değiştir" })).toBeDisabled();
    // İptal edilmiş / yolda / plandan öngörülen hücreler seçilemez.
    expect(cellButton("2027-01-07")).toBeDisabled();
    expect(cellButton("2027-01-08")).toBeDisabled();
    expect(cellButton("2027-01-25")).toBeDisabled();

    fireEvent.click(cellButton("2027-01-04"));
    fireEvent.click(cellButton("2027-01-05"));
    expect(screen.getByText("2 sefer seçildi")).toBeInTheDocument();
    expect(cellButton("2027-01-04")).toHaveAttribute("aria-pressed", "true");
    expect(tripsService.get).not.toHaveBeenCalled();
    // Tekrar tıklama seçimi kaldırır.
    fireEvent.click(cellButton("2027-01-05"));
    expect(screen.getByText("1 sefer seçildi")).toBeInTheDocument();
    fireEvent.click(cellButton("2027-01-05"));

    fireEvent.click(screen.getByRole("button", { name: "Seçilenleri değiştir" }));
    const time = await waitFor(() => {
      const el = document.querySelector('#bulk-edit-form input[type="time"]');
      expect(el).toBeTruthy();
      return el;
    });
    fireEvent.change(time, { target: { value: "07:30" } });
    fireEvent.click(submitOf("bulk-edit-form"));

    await waitFor(() =>
      expect(servicePlanService.bulkUpdateTrips).toHaveBeenCalledWith({ tripIds: [101, 102], plannedStartTime: "07:30" })
    );
    expect(await screen.findByText("Toplu değişiklik")).toBeInTheDocument();
    expect(screen.getByText("1 sefer değiştirildi, 1 sefer atlandı.")).toBeInTheDocument();
    expect(screen.getByText("Atlanan seferler")).toBeInTheDocument();
    expect(screen.getByText(/Buca Hat · Toplama · 05\.01\.2027/)).toBeInTheDocument();
    expect(screen.getByText("Bu şoför, bu tarihte başka bir sefere atanmış.")).toBeInTheDocument();
    expect(toastSuccess).not.toHaveBeenCalled();
  });

  it("toplu değişiklik: hiçbir alan doldurulmazsa istek gitmez", async () => {
    renderWithClient(<CalendarTab />);
    await screen.findByText(ROUTE);
    fireEvent.click(screen.getByRole("switch", { name: "Çoklu seçim" }));
    fireEvent.click(cellButton("2027-01-04"));
    fireEvent.click(screen.getByRole("button", { name: "Seçilenleri değiştir" }));
    await waitFor(() => expect(submitOf("bulk-edit-form")).toBeTruthy());
    fireEvent.click(submitOf("bulk-edit-form"));
    expect(await screen.findByText("Değiştirilecek en az bir alan seçin.")).toBeInTheDocument();
    expect(servicePlanService.bulkUpdateTrips).not.toHaveBeenCalled();
  });

  it("toplu iptal tam başarıda toast gösterir ve seçimi temizler", async () => {
    servicePlanService.bulkCancelTrips.mockResolvedValue({ doneTripIds: [101, 103], skipped: [] });
    renderWithClient(<CalendarTab />);
    await screen.findByText(ROUTE);
    fireEvent.click(screen.getByRole("switch", { name: "Çoklu seçim" }));
    fireEvent.click(cellButton("2027-01-04"));
    fireEvent.click(cellButton("2027-01-06"));
    fireEvent.click(screen.getByRole("button", { name: "Seçilenleri iptal et" }));
    const dialog = await screen.findByRole("dialog");
    fireEvent.change(within(dialog).getByRole("textbox"), { target: { value: "Kar tatili" } });
    fireEvent.click(within(document.body).getByRole("button", { name: "Seferleri iptal et" }));

    await waitFor(() =>
      expect(servicePlanService.bulkCancelTrips).toHaveBeenCalledWith({ tripIds: [101, 103], reason: "Kar tatili" })
    );
    await waitFor(() => expect(toastSuccess).toHaveBeenCalledWith("2 sefer iptal edildi", expect.any(String)));
    await waitFor(() => expect(screen.getByText("0 sefer seçildi")).toBeInTheDocument());
  });
});

// ------------------------------------------------------------------ planlar

const PLAN = {
  id: 7,
  routeId: 1,
  routeName: ROUTE,
  direction: "MORNING",
  targetTime: "08:00:00",
  vehicleId: 1,
  vehiclePlate: "35 ABC 123",
  driverId: 2,
  driverFullName: "Emre Çelik",
  hostessId: null,
  hostessFullName: null,
  plannedStartTime: "07:00:00",
  weekdays: ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY"],
  validFrom: "2027-01-04",
  validTo: null,
  version: 0,
};

async function choose(label, optionText) {
  const input = screen.getAllByLabelText(new RegExp(`^${label}`))[0];
  fireEvent.click(input.closest(".p-dropdown"));
  fireEvent.click(await within(document.body).findByRole("option", { name: optionText, hidden: true }));
}

describe("PlansTab", () => {
  it("plan listesini gösterir (günler kısa metin, süresiz, durum)", async () => {
    servicePlanService.list.mockResolvedValue([PLAN]);
    renderWithClient(<PlansTab />);
    expect(await screen.findByText(ROUTE)).toBeInTheDocument();
    expect(screen.getByText("Pzt–Cum")).toBeInTheDocument();
    expect(screen.getByText(/süresiz/)).toBeInTheDocument();
    expect(screen.getByText("Geçerli")).toBeInTheDocument();
    expect(servicePlanService.list).toHaveBeenCalledWith({});
  });

  it("yeni plan dialogu varsayılan Pzt–Cum ve bugün ile açılır; kayıt gövdesi doğru", async () => {
    servicePlanService.create.mockResolvedValue(PLAN);
    renderWithClient(<PlansTab />);
    fireEvent.click((await screen.findAllByRole("button", { name: /Yeni plan/ }))[0]);
    expect(await screen.findByText("Yeni servis planı")).toBeInTheDocument();

    for (const day of ["Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma"]) {
      expect(screen.getByRole("button", { name: day })).toHaveAttribute("aria-pressed", "true");
    }
    expect(screen.getByRole("button", { name: "Cumartesi" })).toHaveAttribute("aria-pressed", "false");
    expect(screen.getByRole("button", { name: "Pazar" })).toHaveAttribute("aria-pressed", "false");
    expect(document.querySelector('#service-plan-form input[type="date"]')).toHaveValue("2027-01-06");

    // Cuma çıkar, Cumartesi ekle.
    fireEvent.click(screen.getByRole("button", { name: "Cuma" }));
    fireEvent.click(screen.getByRole("button", { name: "Cumartesi" }));
    expect(screen.getByRole("button", { name: "Cuma" })).toHaveAttribute("aria-pressed", "false");

    await choose("Güzergâh", /Buca Hat/);
    await choose("Araç", /35 ABC 123/);
    await choose("Şoför", "Emre Çelik");
    fireEvent.click(submitOf("service-plan-form"));

    await waitFor(() =>
      expect(servicePlanService.create).toHaveBeenCalledWith({
        routeId: 1,
        vehicleId: 1,
        driverId: 2,
        weekdays: ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "SATURDAY"],
        validFrom: "2027-01-06",
      })
    );
    await waitFor(() => expect(toastSuccess).toHaveBeenCalledWith("Plan oluşturuldu", undefined));
  });

  it("yeni plan: zorunlu alanlar boşsa istek gitmez", async () => {
    renderWithClient(<PlansTab />);
    fireEvent.click((await screen.findAllByRole("button", { name: /Yeni plan/ }))[0]);
    await screen.findByText("Yeni servis planı");
    fireEvent.click(screen.getByRole("button", { name: "Pazartesi" }));
    fireEvent.click(screen.getByRole("button", { name: "Salı" }));
    fireEvent.click(screen.getByRole("button", { name: "Çarşamba" }));
    fireEvent.click(screen.getByRole("button", { name: "Perşembe" }));
    fireEvent.click(screen.getByRole("button", { name: "Cuma" }));
    fireEvent.click(submitOf("service-plan-form"));
    expect(await screen.findByText("Güzergâh seçin.")).toBeInTheDocument();
    expect(screen.getByText("En az bir gün seçin.")).toBeInTheDocument();
    expect(servicePlanService.create).not.toHaveBeenCalled();
  });

  it("planı bitir: onay istenir, onaylanınca DELETE çağrılır", async () => {
    servicePlanService.list.mockResolvedValue([PLAN]);
    servicePlanService.end.mockResolvedValue(undefined);
    confirmAction.mockResolvedValueOnce(false).mockResolvedValueOnce(true);
    renderWithClient(<PlansTab />);
    const endButton = await screen.findByRole("button", { name: `${ROUTE} planını bitir` });

    fireEvent.click(endButton);
    await waitFor(() => expect(confirmAction).toHaveBeenCalledTimes(1));
    expect(confirmAction.mock.calls[0][0].message).toMatch(/dün itibarıyla bitirilecek/);
    expect(servicePlanService.end).not.toHaveBeenCalled();

    fireEvent.click(endButton);
    await waitFor(() => expect(servicePlanService.end).toHaveBeenCalledWith(7));
    await waitFor(() => expect(toastSuccess).toHaveBeenCalledWith("Plan bitirildi", undefined));
  });

  it("ileride başlayan plan için onay metni 'silinecek' der; bitmiş planda bitir düğmesi yok", async () => {
    servicePlanService.list.mockResolvedValue([
      { ...PLAN, id: 8, routeName: "Gelecek Hat", validFrom: "2027-02-01" },
      { ...PLAN, id: 9, routeName: "Eski Hat", validFrom: "2026-09-01", validTo: "2026-12-31" },
    ]);
    confirmAction.mockResolvedValue(false);
    renderWithClient(<PlansTab />);
    fireEvent.click(await screen.findByRole("button", { name: "Gelecek Hat planını bitir" }));
    await waitFor(() => expect(confirmAction.mock.calls[0][0].message).toMatch(/silinecek/));
    expect(screen.queryByRole("button", { name: "Eski Hat planını bitir" })).toBeNull();
    expect(screen.getByText("Bitti")).toBeInTheDocument();
    expect(screen.getByText("İleride başlıyor")).toBeInTheDocument();
  });

  it("seferleri şimdi oluştur: atlanan gün varsa özet dialogu", async () => {
    servicePlanService.list.mockResolvedValue([PLAN]);
    servicePlanService.generate.mockResolvedValue({
      created: 3,
      skipped: [{ planId: 7, routeName: ROUTE, date: "2027-01-08", reason: "Bu şoför, bu tarihte başka bir sefere atanmış." }],
    });
    renderWithClient(<PlansTab />);
    await screen.findByText(ROUTE);
    fireEvent.click(screen.getByRole("button", { name: /Seferleri şimdi oluştur/ }));
    expect(await screen.findByText("3 sefer oluşturuldu, 1 gün atlandı.")).toBeInTheDocument();
    expect(screen.getByText(/08\.01\.2027/)).toBeInTheDocument();
  });
});

// ------------------------------------------------------------------ tatiller

describe("HolidaysTab", () => {
  const dateInputs = () => document.querySelectorAll('input[type="date"]');

  it("bu yılın tatillerini listeler; aralık ekler, atlanan günleri bildirir", async () => {
    servicePlanService.holidays.mockResolvedValue([{ id: 9, date: "2027-01-01", name: "Yılbaşı" }]);
    servicePlanService.addHolidays.mockResolvedValue({
      created: [{ id: 10, date: "2027-01-25", name: "Yarıyıl" }, { id: 11, date: "2027-01-26", name: "Yarıyıl" }],
      skippedDates: ["2027-01-27"],
    });
    renderWithClient(<HolidaysTab />);
    expect(await screen.findByText("Yılbaşı")).toBeInTheDocument();
    expect(servicePlanService.holidays).toHaveBeenCalledWith(2027);

    fireEvent.change(dateInputs()[0], { target: { value: "2027-01-25" } });
    fireEvent.change(dateInputs()[1], { target: { value: "2027-01-27" } });
    fireEvent.change(screen.getByPlaceholderText(/Yılbaşı, Yarıyıl/), { target: { value: "  Yarıyıl  " } });
    fireEvent.click(screen.getByRole("button", { name: /Tatil ekle/ }));

    await waitFor(() =>
      expect(servicePlanService.addHolidays).toHaveBeenCalledWith({ from: "2027-01-25", to: "2027-01-27", name: "Yarıyıl" })
    );
    await waitFor(() =>
      expect(toastSuccess).toHaveBeenCalledWith("2 tatil günü eklendi", expect.stringContaining("27.01.2027"))
    );
  });

  it("tek gün (bitiş boş) gönderilir; hiçbiri eklenmezse bilgi verir", async () => {
    servicePlanService.addHolidays.mockResolvedValue({ created: [], skippedDates: ["2027-01-01"] });
    renderWithClient(<HolidaysTab />);
    expect(await screen.findByText("2027 için tatil yok")).toBeInTheDocument();
    fireEvent.change(dateInputs()[0], { target: { value: "2027-01-01" } });
    fireEvent.change(screen.getByPlaceholderText(/Yılbaşı, Yarıyıl/), { target: { value: "Yılbaşı" } });
    fireEvent.click(screen.getByRole("button", { name: /Tatil ekle/ }));
    await waitFor(() =>
      expect(servicePlanService.addHolidays).toHaveBeenCalledWith({ from: "2027-01-01", to: undefined, name: "Yılbaşı" })
    );
    await waitFor(() => expect(toastInfo).toHaveBeenCalledWith("Yeni tatil günü eklenmedi", expect.stringContaining("01.01.2027")));
  });

  it("60 günden uzun aralık istemcide reddedilir", async () => {
    renderWithClient(<HolidaysTab />);
    await screen.findByText("2027 için tatil yok");
    fireEvent.change(dateInputs()[0], { target: { value: "2027-01-01" } });
    fireEvent.change(dateInputs()[1], { target: { value: "2027-03-02" } });
    fireEvent.change(screen.getByPlaceholderText(/Yılbaşı, Yarıyıl/), { target: { value: "Uzun" } });
    fireEvent.click(screen.getByRole("button", { name: /Tatil ekle/ }));
    expect(await screen.findByText("En çok 60 gün eklenebilir.")).toBeInTheDocument();
    expect(servicePlanService.addHolidays).not.toHaveBeenCalled();
  });

  it("tatil silme onaydan sonra yapılır; yıl gezinme", async () => {
    servicePlanService.holidays.mockResolvedValue([{ id: 9, date: "2027-01-01", name: "Yılbaşı" }]);
    servicePlanService.deleteHoliday.mockResolvedValue(undefined);
    confirmAction.mockResolvedValueOnce(false).mockResolvedValueOnce(true);
    renderWithClient(<HolidaysTab />);
    const del = await screen.findByRole("button", { name: "01.01.2027 Yılbaşı tatilini sil" });
    fireEvent.click(del);
    await waitFor(() => expect(confirmAction).toHaveBeenCalledTimes(1));
    expect(servicePlanService.deleteHoliday).not.toHaveBeenCalled();
    fireEvent.click(del);
    await waitFor(() => expect(servicePlanService.deleteHoliday).toHaveBeenCalledWith(9));
    await waitFor(() => expect(toastSuccess).toHaveBeenCalledWith("Tatil silindi", expect.any(String)));

    fireEvent.click(screen.getByRole("button", { name: "Sonraki yıl" }));
    await waitFor(() => expect(servicePlanService.holidays).toHaveBeenCalledWith(2028));
  });
});
