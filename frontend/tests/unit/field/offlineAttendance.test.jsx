import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { act, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { onlineManager } from "@tanstack/react-query";
import { installMatchMedia, renderWithClient } from "./testUtils";

const auth = vi.hoisted(() => ({ role: "DRIVER", userId: 1 }));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/seferler/7",
  useSearchParams: () => new URLSearchParams(""),
}));
vi.mock("@/providers/AuthProvider", () => ({
  useAuth: () => ({ role: auth.role, user: { id: auth.userId, fullName: "Test Kullanıcı" } }),
}));
vi.mock("@/features/trips/service/tripsService", () => ({
  tripsService: {
    get: vi.fn(),
    roster: vi.fn(),
    incidents: vi.fn(),
    absenceNotices: vi.fn(),
    recordAttendanceEvent: vi.fn(),
    recordBoarding: vi.fn(),
    recordDropoff: vi.fn(),
    recordAbsence: vi.fn(),
    start: vi.fn(),
    complete: vi.fn(),
  },
}));
vi.mock("@/features/routes/service/routesService", () => ({ routesService: { stops: vi.fn().mockResolvedValue([]) } }));
vi.mock("@/features/tracking/service/trackingService", () => ({
  trackingService: { latest: vi.fn().mockResolvedValue(null), send: vi.fn() },
}));
vi.mock("@/components/feedback/feedback", () => ({
  toastSuccess: vi.fn(),
  toastError: vi.fn(),
  toastInfo: vi.fn(),
  confirmAction: vi.fn(),
}));

import { tripsService } from "@/features/trips/service/tripsService";
import { confirmAction, toastError, toastInfo, toastSuccess } from "@/components/feedback/feedback";
import TripDetailScreen from "@/features/trips/components/TripDetailScreen";
import RosterList from "@/features/trips/components/RosterList";
import OfflineSyncStrip from "@/features/trips/components/OfflineSyncStrip";
import AttendanceOutboxSync from "@/features/trips/components/AttendanceOutboxSync";
import { __resetFlushState } from "@/features/trips/lib/attendanceFlush";
import { readOutbox, writeOutbox } from "@/features/trips/lib/attendanceOutbox";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const trip = (extra = {}) => ({
  id: 7,
  routeId: 3,
  routeName: "Kuzey Hattı",
  vehiclePlate: "34 ABC 12",
  driverFullName: "Ali Şoför",
  hostessFullName: "Ayşe Hostes",
  businessDate: "2026-12-21",
  direction: "MORNING",
  status: "IN_PROGRESS",
  plannedStartTime: "07:00:00",
  openCancellationRequestId: null,
  ...extra,
});

const base = { stopId: 10, stopName: "Okul Kapısı", sequenceNo: 1, stopPlannedTime: "07:10:00", absenceNotice: null, pendingCorrectionId: null };
const rosterRows = [
  { ...base, studentId: 1, studentFullName: "Can Yılmaz", status: "NONE" },
  { ...base, studentId: 2, studentFullName: "Ece Demir", status: "BOARDED" },
];

function queued(extra = {}) {
  return {
    clientEventId: "00000000-0000-4000-8000-000000000001",
    type: "BOARDING",
    tripId: 7,
    studentId: 1,
    studentName: "Can Yılmaz",
    recordedAt: "2026-12-21T04:30:00.000Z",
    state: "pending",
    attempts: 0,
    nextAttemptAt: null,
    ...extra,
  };
}

let online = true;
const networkError = () => Object.assign(new TypeError("Failed to fetch"), { status: 0 });
const apiError = (status, error, message) => Object.assign(new Error(message), { status, error });

beforeAll(() => {
  installMatchMedia(false);
  Object.defineProperty(window.navigator, "onLine", { configurable: true, get: () => online });
});
afterAll(() => {
  delete window.navigator.onLine;
});
beforeEach(() => {
  vi.clearAllMocks();
  localStorage.clear();
  __resetFlushState();
  online = true;
  // TanStack Query'nin onlineManager'ı önceki testteki "offline" olayını hatırlar; çevrim içine döndür.
  onlineManager.setOnline(true);
  auth.role = "DRIVER";
  auth.userId = 1;
  tripsService.get.mockResolvedValue(trip());
  tripsService.roster.mockResolvedValue(rosterRows);
  tripsService.incidents.mockResolvedValue([]);
  tripsService.absenceNotices.mockResolvedValue([]);
  tripsService.complete.mockResolvedValue(trip({ status: "COMPLETED" }));
});

const row = (id) => screen.getByTestId(`roster-row-${id}`);
const strip = () => screen.getByTestId("offline-sync-strip");

async function renderField() {
  renderWithClient(<TripDetailScreen id="7" />);
  await screen.findByText("Can Yılmaz");
}

describe("saha yoklaması — telefondaki kuyruk", () => {
  it("'Bindi' önce kuyruğa yazılır, satır hemen 'Telefonda bekliyor' olur ve §30 gövdesiyle gönderilir", async () => {
    tripsService.recordAttendanceEvent.mockReturnValue(new Promise(() => {})); // yanıt hiç gelmiyor
    await renderField();

    fireEvent.click(within(row(1)).getByRole("button", { name: /^bindi$/i }));

    expect(await within(row(1)).findByText(/Telefonda bekliyor/)).toBeInTheDocument();
    // İyimser durum: sıradaki işlem "İndi"; "Bindi"/"Gelmedi" gitti; gönderilmeden düzeltme istenemez.
    expect(within(row(1)).getByRole("button", { name: "İndi" })).toBeInTheDocument();
    expect(within(row(1)).queryByRole("button", { name: /^bindi$/i })).toBeNull();
    expect(within(row(1)).queryByRole("button", { name: /gelmedi/i })).toBeNull();
    expect(within(row(1)).queryByRole("button", { name: /düzeltme iste/i })).toBeNull();
    // Kuyrukta olmayan kayıtlı satırda "Düzeltme iste" duruyor.
    expect(within(row(2)).getByRole("button", { name: /düzeltme iste/i })).toBeInTheDocument();

    const [item] = readOutbox(1, 7);
    expect(item).toMatchObject({ type: "BOARDING", tripId: 7, studentId: 1, studentName: "Can Yılmaz", state: "pending" });
    expect(item.clientEventId).toMatch(UUID);
    expect(tripsService.recordAttendanceEvent).toHaveBeenCalledWith(7, "BOARDING", {
      studentId: 1,
      clientEventId: item.clientEventId,
      recordedAt: item.recordedAt,
    });
    expect(within(strip()).getByText("1 kayıt telefonda bekliyor")).toBeInTheDocument();
  });

  it("ağ hatasında kayıt kaybolmaz; çevrimdışıyken şerit 'Bağlantı yok' der", async () => {
    tripsService.recordAttendanceEvent.mockRejectedValue(networkError());
    await renderField();

    fireEvent.click(within(row(1)).getByRole("button", { name: /^bindi$/i }));
    await waitFor(() => expect(readOutbox(1, 7)[0]?.attempts).toBe(1));
    expect(readOutbox(1, 7)[0].state).toBe("pending");
    expect(toastError).not.toHaveBeenCalled();
    expect(within(row(1)).getByText(/Telefonda bekliyor/)).toBeInTheDocument();

    online = false;
    act(() => {
      window.dispatchEvent(new Event("offline"));
    });
    expect(await within(strip()).findByText("Bağlantı yok")).toBeInTheDocument();
    expect(within(strip()).getByText(/1 kayıt telefonda bekliyor \(1 yoklama\)/)).toBeInTheDocument();
  });

  it("sunucu kabul edince kayıt kuyruktan silinir, rozet kalkar", async () => {
    tripsService.recordAttendanceEvent.mockImplementation(async () => {
      tripsService.roster.mockResolvedValue([{ ...rosterRows[0], status: "BOARDED" }, rosterRows[1]]);
      return { id: 50 };
    });
    await renderField();

    fireEvent.click(within(row(1)).getByRole("button", { name: /^bindi$/i }));
    await waitFor(() => expect(toastSuccess).toHaveBeenCalledWith("Biniş kaydedildi", "Can Yılmaz"));
    expect(readOutbox(1, 7)).toEqual([]);
    await waitFor(() => expect(within(row(1)).queryByText(/Telefonda bekliyor/)).toBeNull());
    expect(await within(row(1)).findByRole("button", { name: "İndi" })).toBeInTheDocument();
    expect(strip()).toHaveClass("sr-only");
  });

  it("kalıcı hata (409): 'gönderilemedi' listesi + toast; kullanıcı onaylayınca kaldırılır", async () => {
    tripsService.recordAttendanceEvent.mockRejectedValue(
      apiError(409, "CONFLICT", "Bu sefer için bu öğrenciye ait BOARDING kaydı zaten var.")
    );
    confirmAction.mockResolvedValue(true);
    await renderField();

    fireEvent.click(within(row(1)).getByRole("button", { name: /^bindi$/i }));
    expect(await screen.findByText("1 yoklama kaydı gönderilemedi")).toBeInTheDocument();
    expect(screen.getByText("Bu sefer için bu öğrenciye ait BOARDING kaydı zaten var.")).toBeInTheDocument();
    expect(toastError).toHaveBeenCalledWith("Yoklama kaydı gönderilemedi", expect.stringContaining("Can Yılmaz · Biniş"));
    // Gönderilemeyen kayıt satıra uygulanmaz (sunucudaki gerçek durum).
    expect(within(row(1)).queryByText(/Telefonda bekliyor/)).toBeNull();
    expect(within(row(1)).getByRole("button", { name: /^bindi$/i })).toBeInTheDocument();
    expect(readOutbox(1, 7)[0].state).toBe("failed");

    fireEvent.click(screen.getByRole("button", { name: "Kaldır" }));
    await waitFor(() => expect(readOutbox(1, 7)).toEqual([]));
    expect(confirmAction).toHaveBeenCalledWith(expect.objectContaining({ title: "Kaydı kaldır", tone: "danger" }));
    await waitFor(() => expect(screen.queryByText("1 yoklama kaydı gönderilemedi")).toBeNull());
  });

  it("kaldırma onayı reddedilirse kayıt kalır", async () => {
    writeOutbox(1, 7, [queued({ state: "failed", error: { status: 400, message: "Hatalı" } })]);
    confirmAction.mockResolvedValue(false);
    await renderField();
    fireEvent.click(await screen.findByRole("button", { name: "Kaldır" }));
    await waitFor(() => expect(confirmAction).toHaveBeenCalled());
    expect(readOutbox(1, 7)).toHaveLength(1);
  });

  it("'Gelmedi' notuyla kuyruğa yazılır, gövdede reason var", async () => {
    tripsService.recordAttendanceEvent.mockReturnValue(new Promise(() => {}));
    await renderField();

    fireEvent.click(within(row(1)).getByRole("button", { name: /gelmedi/i }));
    const dialog = await screen.findByRole("dialog");
    fireEvent.change(within(dialog).getByRole("textbox"), { target: { value: "Durakta yoktu" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Gelmedi kaydet" }));

    await waitFor(() => expect(readOutbox(1, 7)).toHaveLength(1));
    const [item] = readOutbox(1, 7);
    expect(item).toMatchObject({ type: "ABSENCE", studentId: 1, reason: "Durakta yoktu" });
    expect(tripsService.recordAttendanceEvent).toHaveBeenCalledWith(7, "ABSENCE", expect.objectContaining({ reason: "Durakta yoktu" }));
    expect(tripsService.recordAbsence).not.toHaveBeenCalled();
    expect(await within(row(1)).findByText(/Telefonda bekliyor/)).toBeInTheDocument();
  });

  it("aynı öğrenciye çift dokunma tek kayıt üretir", async () => {
    tripsService.recordAttendanceEvent.mockReturnValue(new Promise(() => {}));
    writeOutbox(1, 7, [queued()]);
    await renderField();
    // Kuyruktaki biniş zaten uygulanmış: "Bindi" yok, satır bekliyor.
    expect(within(row(1)).queryByRole("button", { name: /^bindi$/i })).toBeNull();
    expect(readOutbox(1, 7)).toHaveLength(1);
  });

  it("başka kullanıcının kuyruğu gösterilmez ve gönderilmez", async () => {
    writeOutbox(2, 7, [queued()]);
    await renderField();
    expect(within(row(1)).queryByText(/Telefonda bekliyor/)).toBeNull();
    expect(strip()).toHaveClass("sr-only");
    expect(tripsService.recordAttendanceEvent).not.toHaveBeenCalled();
    expect(readOutbox(2, 7)).toHaveLength(1);
  });

  it("'Şimdi gönder' kuyruğu backoff'u yok sayarak gönderir", async () => {
    writeOutbox(1, 7, [queued({ attempts: 2, nextAttemptAt: Date.now() + 60_000 })]);
    tripsService.recordAttendanceEvent.mockResolvedValue({ id: 1 });
    await renderField();
    fireEvent.click(within(strip()).getByRole("button", { name: /şimdi gönder/i }));
    await waitFor(() => expect(tripsService.recordAttendanceEvent).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(readOutbox(1, 7)).toEqual([]));
  });
});

describe("'Seferi tamamla' ve bekleyen kayıtlar", () => {
  it("gönderilemeyen bekleyen kayıt varsa uyarı onayı çıkar; reddedilirse sefer tamamlanmaz", async () => {
    writeOutbox(1, 7, [queued()]);
    tripsService.recordAttendanceEvent.mockRejectedValue(networkError());
    confirmAction.mockResolvedValue(false);
    await renderField();

    fireEvent.click(screen.getByRole("button", { name: /seferi tamamla/i }));
    await waitFor(() => expect(confirmAction).toHaveBeenCalled());
    // Önce göndermeyi denedi.
    expect(tripsService.recordAttendanceEvent).toHaveBeenCalledTimes(1);
    const arg = confirmAction.mock.calls[0][0];
    expect(arg).toMatchObject({ title: "Kayıtlar telefonda bekliyor", acceptLabel: "Yine de tamamla", tone: "danger" });
    expect(arg.message).toContain("1 yoklama kaydı henüz gönderilemedi");
    expect(tripsService.complete).not.toHaveBeenCalled();
    expect(readOutbox(1, 7)).toHaveLength(1);
  });

  it("uyarı onaylanırsa sefer tamamlanır, kayıt telefonda kalır", async () => {
    writeOutbox(1, 7, [queued()]);
    tripsService.recordAttendanceEvent.mockRejectedValue(networkError());
    confirmAction.mockResolvedValue(true);
    await renderField();

    fireEvent.click(screen.getByRole("button", { name: /seferi tamamla/i }));
    await waitFor(() => expect(tripsService.complete).toHaveBeenCalledWith(7));
    expect(readOutbox(1, 7)).toHaveLength(1);
  });

  it("'gönderilemedi' kaydı varsa uyarıda belirtilir", async () => {
    writeOutbox(1, 7, [queued({ state: "failed", error: { status: 400, message: "x" } })]);
    confirmAction.mockResolvedValue(false);
    await renderField();
    fireEvent.click(screen.getByRole("button", { name: /seferi tamamla/i }));
    await waitFor(() => expect(confirmAction).toHaveBeenCalled());
    const arg = confirmAction.mock.calls[0][0];
    expect(arg.title).toBe("Kayıtlar telefonda bekliyor");
    expect(arg.message).toContain("1 kayıt sunucu tarafından kabul edilmedi");
    expect(tripsService.recordAttendanceEvent).not.toHaveBeenCalled();
  });

  it("bekleyen kayıt tamamlama öncesi gönderilebilirse normal onay çıkar", async () => {
    writeOutbox(1, 7, [queued()]);
    tripsService.recordAttendanceEvent.mockResolvedValue({ id: 1 });
    confirmAction.mockResolvedValue(true);
    await renderField();

    fireEvent.click(screen.getByRole("button", { name: /seferi tamamla/i }));
    await waitFor(() => expect(confirmAction).toHaveBeenCalled());
    expect(confirmAction.mock.calls[0][0].title).toBe("Seferi tamamla");
    expect(readOutbox(1, 7)).toEqual([]);
    await waitFor(() => expect(tripsService.complete).toHaveBeenCalledWith(7));
  });

  it("çevrimdışıyken tamamlama denenmez; bilgi mesajı gösterilir", async () => {
    const spy = vi.spyOn(window.navigator, "onLine", "get").mockReturnValue(false);
    try {
      await renderField();
      fireEvent.click(screen.getByRole("button", { name: /seferi tamamla/i }));
      await waitFor(() => expect(toastInfo).toHaveBeenCalledWith("Bağlantı yok", expect.stringContaining("internet gerekir")));
      expect(confirmAction).not.toHaveBeenCalled();
      expect(tripsService.complete).not.toHaveBeenCalled();
    } finally {
      spy.mockRestore();
    }
  });

  it("kuyruk boşsa doğrudan normal onay (gönderim denenmez)", async () => {
    confirmAction.mockResolvedValue(false);
    await renderField();
    fireEvent.click(screen.getByRole("button", { name: /seferi tamamla/i }));
    await waitFor(() => expect(confirmAction).toHaveBeenCalled());
    expect(confirmAction.mock.calls[0][0].title).toBe("Seferi tamamla");
    expect(tripsService.recordAttendanceEvent).not.toHaveBeenCalled();
  });
});

describe("OfflineSyncStrip", () => {
  const outbox = (extra = {}) => ({ pending: [], failed: [], flushNow: vi.fn().mockResolvedValue({}), dismiss: vi.fn(), ...extra });

  it("hiç bekleyen yokken ve çevrim içiyken görünmez (canlı bölge DOM'da)", () => {
    renderWithClient(<OfflineSyncStrip tripId={7} outbox={outbox()} />);
    expect(strip()).toHaveClass("sr-only");
    expect(strip()).toHaveAttribute("role", "status");
    expect(strip()).toBeEmptyDOMElement();
  });

  it("yoklama + konum kuyruğu tek sayıda toplanır", () => {
    localStorage.setItem(
      "ssp.locq.1.7", // Sprint 13 F1: kullanıcıya bağlı anahtar (userId 1)
      JSON.stringify([
        { lat: 41, lng: 29, recordedAt: "2026-12-21T04:30:00Z" },
        { lat: 41.1, lng: 29.1, recordedAt: "2026-12-21T04:30:10Z" },
      ])
    );
    renderWithClient(<OfflineSyncStrip tripId={7} outbox={outbox({ pending: [queued()] })} />);
    expect(within(strip()).getByText("3 kayıt telefonda bekliyor")).toBeInTheDocument();
    expect(within(strip()).getByText(/1 yoklama, 2 konum/)).toBeInTheDocument();
    expect(within(strip()).getByRole("button", { name: /şimdi gönder/i })).toBeInTheDocument();
  });

  it("yalnız konum bekliyorsa 'Şimdi gönder' yok", () => {
    localStorage.setItem("ssp.locq.1.7", JSON.stringify([{ lat: 41, lng: 29, recordedAt: "2026-12-21T04:30:00Z" }]));
    renderWithClient(<OfflineSyncStrip tripId={7} outbox={outbox()} />);
    expect(within(strip()).getByText("1 kayıt telefonda bekliyor")).toBeInTheDocument();
    expect(within(strip()).queryByRole("button", { name: /şimdi gönder/i })).toBeNull();
  });

  it("başka kullanıcının ve eski biçimli konum kuyruğu sayılmaz", () => {
    const pts = JSON.stringify([{ lat: 41, lng: 29, recordedAt: "2026-12-21T04:30:00Z" }]);
    localStorage.setItem("ssp.locq.2.7", pts); // başka kullanıcı
    localStorage.setItem("ssp.locq.7", pts); // Sprint 5–12 eski anahtar
    renderWithClient(<OfflineSyncStrip tripId={7} outbox={outbox()} />);
    expect(strip()).toBeEmptyDOMElement();
  });

  it("çevrimdışı ve kuyruk boş: bilgilendirici uyarı", () => {
    online = false;
    renderWithClient(<OfflineSyncStrip tripId={7} outbox={outbox()} />);
    expect(within(strip()).getByText("Bağlantı yok")).toBeInTheDocument();
    expect(within(strip()).getByText(/kayıtlar telefonda tutulur/)).toBeInTheDocument();
  });

  it("'Şimdi gönder' flushNow çağırır", async () => {
    const o = outbox({ pending: [queued()] });
    renderWithClient(<OfflineSyncStrip tripId={7} outbox={o} />);
    fireEvent.click(within(strip()).getByRole("button", { name: /şimdi gönder/i }));
    await waitFor(() => expect(o.flushNow).toHaveBeenCalledTimes(1));
  });
});

describe("RosterList — yönetici modu", () => {
  it("ADMIN yoklaması kuyruğa yazılmaz, doğrudan gönderilir", async () => {
    auth.role = "ADMIN";
    tripsService.recordBoarding.mockResolvedValue({ id: 1 });
    renderWithClient(<RosterList tripId={7} tripStatus="IN_PROGRESS" rows={rosterRows} mode="admin" />);
    fireEvent.click(within(row(1)).getByRole("button", { name: /^bindi$/i }));
    await waitFor(() => expect(tripsService.recordBoarding).toHaveBeenCalledWith(7, 1));
    expect(tripsService.recordAttendanceEvent).not.toHaveBeenCalled();
    expect(readOutbox(1, 7)).toEqual([]);
  });
});

describe("AttendanceOutboxSync", () => {
  it("açılışta yalnız oturumdaki kullanıcının tüm sefer kuyruklarını gönderir", async () => {
    writeOutbox(1, 7, [queued({ tripId: 7 })]);
    writeOutbox(1, 8, [queued({ tripId: 8, clientEventId: "00000000-0000-4000-8000-000000000002" })]);
    writeOutbox(2, 9, [queued({ tripId: 9, clientEventId: "00000000-0000-4000-8000-000000000003" })]);
    tripsService.recordAttendanceEvent.mockResolvedValue({ id: 1 });

    renderWithClient(<AttendanceOutboxSync />);

    await waitFor(() => expect(tripsService.recordAttendanceEvent).toHaveBeenCalledTimes(2));
    const tripIds = tripsService.recordAttendanceEvent.mock.calls.map((c) => c[0]).sort();
    expect(tripIds).toEqual([7, 8]);
    await waitFor(() => expect(readOutbox(1, 8)).toEqual([]));
    expect(readOutbox(1, 7)).toEqual([]);
    expect(readOutbox(2, 9)).toHaveLength(1);
  });

  it("bağlantı gelince (online olayı) backoff'u yok sayıp gönderir", async () => {
    online = false;
    writeOutbox(1, 7, [queued({ attempts: 1, nextAttemptAt: Date.now() + 60_000 })]);
    tripsService.recordAttendanceEvent.mockResolvedValue({ id: 1 });
    renderWithClient(<AttendanceOutboxSync />);
    await act(async () => {
      await new Promise((r) => setTimeout(r, 20));
    });
    expect(tripsService.recordAttendanceEvent).not.toHaveBeenCalled();

    online = true;
    act(() => {
      window.dispatchEvent(new Event("online"));
    });
    await waitFor(() => expect(tripsService.recordAttendanceEvent).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(readOutbox(1, 7)).toEqual([]));
  });
});
