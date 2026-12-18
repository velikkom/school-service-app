import { describe, it, expect, vi, beforeAll, beforeEach, afterEach } from "vitest";
import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { installMatchMedia, renderWithClient } from "../management/testUtils";

vi.mock("@/features/tracking/service/trackingService", () => ({
  trackingService: { latest: vi.fn(), send: vi.fn(), sendBatch: vi.fn() },
}));
// Leaflet jsdom'da çalışmaz; harita bu testin konusu değil.
vi.mock("@/features/trips/components/TripRouteMap", () => ({ default: () => <div data-testid="trip-map" /> }));

import { trackingService } from "@/features/tracking/service/trackingService";
import LocationTab from "@/features/trips/components/LocationTab";

const TRIP = { id: 7, routeId: 4, direction: "MORNING", status: "IN_PROGRESS" };
const QKEY = "ssp.locq.7";
const SKEY = "ssp.locshare.7";
const T0 = Date.UTC(2026, 11, 18, 8, 0, 0);
const M_PER_DEG_LAT = (6_371_000 * Math.PI) / 180;

let nowMs;
let geo;

/** Kontrol edilebilir sahte navigator.geolocation. */
function makeGeo() {
  const g = {
    success: null,
    error: null,
    nextId: 1,
    watchPosition: vi.fn((ok, err) => {
      g.success = ok;
      g.error = err;
      return g.nextId++;
    }),
    clearWatch: vi.fn(),
    getCurrentPosition: vi.fn(),
  };
  return g;
}

const pos = (lat, lng, accuracy = 8) => ({ coords: { latitude: lat, longitude: lng, accuracy }, timestamp: nowMs });

async function emit(position) {
  await act(async () => {
    geo.success(position);
  });
}

function setOnline(value) {
  Object.defineProperty(window.navigator, "onLine", { configurable: true, get: () => value });
}

function setSecure(value) {
  Object.defineProperty(window, "isSecureContext", { configurable: true, value });
}

const renderTab = () => renderWithClient(<LocationTab trip={TRIP} mode="driver" />);

async function startSharing() {
  const btn = await screen.findByRole("button", { name: /Paylaşımı başlat/ });
  await act(async () => {
    fireEvent.click(btn);
  });
  expect(geo.watchPosition).toHaveBeenCalledTimes(1);
}

beforeAll(() => installMatchMedia(false));

beforeEach(() => {
  vi.clearAllMocks();
  window.localStorage.clear();
  nowMs = T0;
  vi.spyOn(Date, "now").mockImplementation(() => nowMs);
  geo = makeGeo();
  Object.defineProperty(window.navigator, "geolocation", { configurable: true, value: geo });
  setOnline(true);
  setSecure(true);
  trackingService.latest.mockRejectedValue({ status: 404 });
  trackingService.send.mockResolvedValue({});
  trackingService.sendBatch.mockImplementation(async (_id, points) => ({ accepted: points.length, skipped: 0 }));
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe("Şoför konum paylaşımı (useLocationTracker + LocationTab)", () => {
  it("başlatınca ilk konum gönderilir, doğruluk gösterilir ve paylaşım hatırlanır", async () => {
    renderTab();
    await startSharing();
    expect(window.localStorage.getItem(SKEY)).toBe("1");
    await emit(pos(38.4, 27.1, 12.4));

    await waitFor(() => expect(trackingService.send).toHaveBeenCalledTimes(1));
    expect(trackingService.send).toHaveBeenCalledWith(7, { lat: 38.4, lng: 27.1, recordedAt: new Date(T0).toISOString() });
    expect(await screen.findByText(/Doğruluk ± 12 m/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Paylaşımı durdur/ })).toBeInTheDocument();
  });

  it("5 sn içinde gelen ikinci konum (uzakta olsa da) gönderilmez; 15 sn sonra hareketsiz konum gönderilir", async () => {
    renderTab();
    await startSharing();
    await emit(pos(38.4, 27.1));
    await waitFor(() => expect(trackingService.send).toHaveBeenCalledTimes(1));

    nowMs = T0 + 3_000;
    await emit(pos(38.4 + 500 / M_PER_DEG_LAT, 27.1));
    expect(trackingService.send).toHaveBeenCalledTimes(1);

    nowMs = T0 + 10_000; // 5–15 sn arası, hareket yok → gönderilmez
    await emit(pos(38.4, 27.1));
    expect(trackingService.send).toHaveBeenCalledTimes(1);

    nowMs = T0 + 16_000;
    await emit(pos(38.4, 27.1));
    await waitFor(() => expect(trackingService.send).toHaveBeenCalledTimes(2));
    expect(trackingService.send.mock.calls[1][1].recordedAt).toBe(new Date(T0 + 16_000).toISOString());
  });

  it("5 sn sonra ≥30 m hareket gönderilir", async () => {
    renderTab();
    await startSharing();
    await emit(pos(38.4, 27.1));
    await waitFor(() => expect(trackingService.send).toHaveBeenCalledTimes(1));
    nowMs = T0 + 6_000;
    await emit(pos(38.4 + 40 / M_PER_DEG_LAT, 27.1));
    await waitFor(() => expect(trackingService.send).toHaveBeenCalledTimes(2));
  });

  it("doğruluğu 100 m'yi aşan konum gönderilmez", async () => {
    renderTab();
    await startSharing();
    await emit(pos(38.4, 27.1, 250));
    expect(trackingService.send).not.toHaveBeenCalled();
    expect(await screen.findByText(/Doğruluk ± 250 m/)).toBeInTheDocument();
  });

  it("çevrimdışıyken konum kuyruğa alınır, 'Bekleyen' görünür; online olayı toplu gönderip kuyruğu temizler", async () => {
    setOnline(false);
    renderTab();
    await startSharing();
    await emit(pos(38.4, 27.1));

    expect(trackingService.send).not.toHaveBeenCalled();
    expect(await screen.findByText(/Bekleyen 1 konum/)).toBeInTheDocument();
    expect(screen.getByText("Bağlantı yok")).toBeInTheDocument();
    const stored = JSON.parse(window.localStorage.getItem(QKEY));
    expect(stored).toEqual([{ lat: 38.4, lng: 27.1, recordedAt: new Date(T0).toISOString() }]);

    nowMs = T0 + 16_000;
    await emit(pos(38.41, 27.1));
    expect(await screen.findByText(/Bekleyen 2 konum/)).toBeInTheDocument();

    setOnline(true);
    await act(async () => {
      window.dispatchEvent(new Event("online"));
    });
    await waitFor(() => expect(trackingService.sendBatch).toHaveBeenCalledTimes(1));
    expect(trackingService.sendBatch.mock.calls[0][0]).toBe(7);
    expect(trackingService.sendBatch.mock.calls[0][1]).toHaveLength(2);
    await waitFor(() => expect(screen.queryByText(/Bekleyen/)).toBeNull());
    expect(window.localStorage.getItem(QKEY)).toBeNull();
  });

  it("servis ağ hatasıyla (status 0) reddederse nokta kuyruğa alınır", async () => {
    trackingService.send.mockRejectedValue({ status: 0, message: "Failed to fetch" });
    renderTab();
    await startSharing();
    await emit(pos(38.4, 27.1));
    expect(await screen.findByText(/Bekleyen 1 konum/)).toBeInTheDocument();
    expect(JSON.parse(window.localStorage.getItem(QKEY))).toHaveLength(1);
  });

  it("online olayında 250 noktalık kuyruk 100'lük parçalarla gönderilir", async () => {
    const pts = Array.from({ length: 250 }, (_, i) => ({ lat: 38 + i / 10000, lng: 27, recordedAt: new Date(T0 - (250 - i) * 1000).toISOString() }));
    window.localStorage.setItem(QKEY, JSON.stringify(pts));
    setOnline(false);
    renderTab();
    expect(await screen.findByText(/Bekleyen 250 konum/)).toBeInTheDocument();

    setOnline(true);
    await act(async () => {
      window.dispatchEvent(new Event("online"));
    });
    await waitFor(() => expect(trackingService.sendBatch).toHaveBeenCalledTimes(3));
    expect(trackingService.sendBatch.mock.calls.map((c) => c[1].length)).toEqual([100, 100, 50]);
    expect(trackingService.sendBatch.mock.calls[0][1][0]).toEqual(pts[0]);
    await waitFor(() => expect(screen.queryByText(/Bekleyen/)).toBeNull());
    expect(window.localStorage.getItem(QKEY)).toBeNull();
  });

  it("409 paylaşımı durdurur, ssp.locshare ve ssp.locq silinir", async () => {
    window.localStorage.setItem(QKEY, JSON.stringify([{ lat: 1, lng: 2, recordedAt: new Date(T0 - 5000).toISOString() }]));
    setOnline(false); // mount'taki flush kuyruğu göndermesin
    renderTab();
    expect(await screen.findByText(/Bekleyen 1 konum/)).toBeInTheDocument();
    setOnline(true);
    trackingService.send.mockRejectedValue({ status: 409, message: "Sefer yolda değil" });

    await startSharing();
    await emit(pos(38.4, 27.1));

    expect(await screen.findByText("Paylaşım durdu")).toBeInTheDocument();
    expect(geo.clearWatch).toHaveBeenCalledWith(1);
    expect(window.localStorage.getItem(SKEY)).toBeNull();
    expect(window.localStorage.getItem(QKEY)).toBeNull();
    expect(screen.queryByText(/Bekleyen/)).toBeNull();
    expect(screen.getByRole("button", { name: /Paylaşımı başlat/ })).toBeInTheDocument();
  });

  it("toplu gönderimde 409 da paylaşımı durdurup kuyruğu siler", async () => {
    window.localStorage.setItem(SKEY, "1");
    window.localStorage.setItem(QKEY, JSON.stringify([{ lat: 1, lng: 2, recordedAt: new Date(T0 - 5000).toISOString() }]));
    trackingService.sendBatch.mockRejectedValue({ status: 409 });
    renderTab();
    expect(await screen.findByText("Paylaşım durdu")).toBeInTheDocument();
    expect(window.localStorage.getItem(SKEY)).toBeNull();
    expect(window.localStorage.getItem(QKEY)).toBeNull();
  });

  it("hatırlanan paylaşım bayrağı varsa mount'ta kendiliğinden devam eder", async () => {
    window.localStorage.setItem(SKEY, "1");
    renderTab();
    await waitFor(() => expect(geo.watchPosition).toHaveBeenCalledTimes(1));
    expect(await screen.findByRole("button", { name: /Paylaşımı durdur/ })).toBeInTheDocument();
    await emit(pos(38.4, 27.1));
    await waitFor(() => expect(trackingService.send).toHaveBeenCalledTimes(1));
  });

  it("bayrak yoksa mount'ta paylaşım başlamaz", async () => {
    renderTab();
    await screen.findByRole("button", { name: /Paylaşımı başlat/ });
    await act(async () => {
      await new Promise((r) => setTimeout(r, 10));
    });
    expect(geo.watchPosition).not.toHaveBeenCalled();
  });

  it("güvensiz bağlamda HTTPS uyarısı görünür ve düğmeler devre dışıdır", async () => {
    setSecure(false);
    window.localStorage.setItem(SKEY, "1"); // hatırlansa bile başlamamalı
    renderTab();
    expect(await screen.findByText("Güvenli bağlantı gerekli")).toBeInTheDocument();
    expect(screen.getByText(/HTTPS/)).toBeInTheDocument();
    const startBtn = screen.getByRole("button", { name: /Paylaşımı başlat/ });
    expect(startBtn).toBeDisabled();
    expect(screen.getByRole("button", { name: /Şimdi gönder/ })).toBeDisabled();
    fireEvent.click(startBtn);
    await act(async () => {
      await new Promise((r) => setTimeout(r, 10));
    });
    expect(geo.watchPosition).not.toHaveBeenCalled();
  });

  it("konum izni reddedilince (code 1) uyarı gösterilir, izleme kapanır ve bayrak silinir", async () => {
    renderTab();
    await startSharing();
    expect(window.localStorage.getItem(SKEY)).toBe("1");
    await act(async () => {
      geo.error({ code: 1, message: "denied" });
    });
    expect(await screen.findByText("Konum izni reddedildi")).toBeInTheDocument();
    expect(geo.clearWatch).toHaveBeenCalledWith(1);
    expect(window.localStorage.getItem(SKEY)).toBeNull();
    expect(screen.getByRole("button", { name: /Paylaşımı başlat/ })).toBeInTheDocument();
  });

  it("zaman aşımı (code 3) paylaşımı durdurmaz, 'Konum alınamadı' gösterir", async () => {
    renderTab();
    await startSharing();
    await act(async () => {
      geo.error({ code: 3, message: "timeout" });
    });
    expect(await screen.findByText("Konum alınamadı")).toBeInTheDocument();
    expect(geo.clearWatch).not.toHaveBeenCalled();
    expect(window.localStorage.getItem(SKEY)).toBe("1");
  });

  it("durdur düğmesi izlemeyi kapatır ve bayrağı siler", async () => {
    renderTab();
    await startSharing();
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: /Paylaşımı durdur/ }));
    });
    expect(geo.clearWatch).toHaveBeenCalledWith(1);
    expect(window.localStorage.getItem(SKEY)).toBeNull();
  });

  it("unmount clearWatch çağırır ama hatırlanan paylaşımı silmez", async () => {
    const view = renderTab();
    await startSharing();
    view.unmount();
    expect(geo.clearWatch).toHaveBeenCalledWith(1);
    expect(window.localStorage.getItem(SKEY)).toBe("1");
  });
});
