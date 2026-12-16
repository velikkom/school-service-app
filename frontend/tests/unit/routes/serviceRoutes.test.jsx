import { describe, it, expect, vi, beforeAll, beforeEach } from "vitest";
import { screen, fireEvent, waitFor, within } from "@testing-library/react";
import { installMatchMedia, renderWithClient } from "../management/testUtils";

vi.mock("@/features/routes/service/routesService", () => ({
  routesService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    stops: vi.fn(),
    reorderStops: vi.fn(),
    deleteStop: vi.fn(),
    updateStop: vi.fn(),
    createStop: vi.fn(),
    mergeStops: vi.fn(),
  },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/test",
  useSearchParams: () => new URLSearchParams(),
}));
// Leaflet jsdom'da çizilmez: harita, tıklamayı ve iğneleri sınamaya yetecek bir sahte bileşenle değiştirilir.
vi.mock("@/components/map/RouteMap", () => ({
  default: ({ stops = [], vehicle, onMapClick }) => (
    <div data-testid="route-map">
      {stops
        .filter((s) => s.lat != null)
        .map((s) => (
          <span key={s.id} data-testid="pin" data-highlight={s.highlight ? "1" : "0"}>
            {s.title}
          </span>
        ))}
      {vehicle && <span data-testid="bus" />}
      {onMapClick && (
        <button type="button" onClick={() => onMapClick(38.4621, 27.2153)}>
          haritaya tıkla
        </button>
      )}
    </div>
  ),
}));

import { routesService } from "@/features/routes/service/routesService";
import RouteDetailScreen from "@/features/routes/components/RouteDetailScreen";
import { RouteFormDialog } from "@/features/routes/components/RouteManagementScreen";

const STOPS = [
  { id: 11, routeId: 3, name: "Gül Sitesi A", sequenceNo: 1, plannedTime: "07:00:00", kind: "HOME", addressText: "A Blok", students: [{ studentId: 1, fullName: "Ayşe" }], latitude: 38.46, longitude: 27.21, note: "Çıtır Ekmek Fırını yanı" },
  { id: 12, routeId: 3, name: "Gül Sitesi B", sequenceNo: 2, plannedTime: "07:05:00", kind: "HOME", addressText: "B Blok", students: [{ studentId: 2, fullName: "Berk" }], latitude: null, longitude: null, note: null },
];

beforeAll(() => installMatchMedia(false));
beforeEach(() => {
  vi.clearAllMocks();
  routesService.stops.mockResolvedValue(STOPS);
  routesService.get.mockResolvedValue({ id: 3, name: "Bornova toplama", direction: "MORNING", isActive: true, targetTime: "08:15:00" });
});

describe("Saatli güzergâh", () => {
  it("yeni güzergâh hedef saatle (okula varış) kaydedilir", async () => {
    routesService.create.mockResolvedValue({ id: 5 });
    renderWithClient(<RouteFormDialog visible editId={null} onHide={() => {}} />);
    fireEvent.change(screen.getByLabelText(/Güzergâh adı/), { target: { value: "Bornova 1. servis" } });
    fireEvent.change(screen.getByLabelText("Okula varış saati"), { target: { value: "08:15" } });
    fireEvent.submit(document.getElementById("route-form"));
    await waitFor(() => expect(routesService.create).toHaveBeenCalledWith({ name: "Bornova 1. servis", direction: "MORNING", targetTime: "08:15" }));
  });

  it("detayda yön ve hedef saat Toplama/varış olarak görünür", async () => {
    renderWithClient(<RouteDetailScreen id="3" />);
    await waitFor(() => expect(screen.getAllByText(/Okula varış saati/).length).toBeGreaterThan(0));
    expect(screen.getAllByText("08:15").length).toBeGreaterThan(0);
    expect(screen.getAllByText("Toplama (ev → okul)").length).toBeGreaterThan(0);
  });
});

describe("Durak haritası ve tarif notu", () => {
  it("tarif notu listede görünür; konumu olmayan durak haritaya tıklanarak işaretlenir", async () => {
    routesService.updateStop.mockResolvedValue({});
    renderWithClient(<RouteDetailScreen id="3" />);
    await waitFor(() => expect(screen.getAllByText(/Çıtır Ekmek Fırını yanı/).length).toBeGreaterThan(0));
    expect(await screen.findByText("1/2 durağın konumu işaretli")).toBeTruthy();
    expect(screen.getAllByTestId("pin")).toHaveLength(1);

    fireEvent.click(screen.getAllByRole("button", { name: "Gül Sitesi B haritada işaretle" })[0]);
    expect(screen.getByText("“Gül Sitesi B” için konum seçiliyor")).toBeTruthy();
    fireEvent.click(await screen.findByRole("button", { name: "haritaya tıkla" }));
    await waitFor(() => expect(routesService.updateStop).toHaveBeenCalledWith(3, 12, { latitude: 38.4621, longitude: 27.2153 }));
  });

  it("durak düzenlemede tarif notu ve koordinat gönderilir", async () => {
    routesService.updateStop.mockResolvedValue({});
    renderWithClient(<RouteDetailScreen id="3" />);
    await waitFor(() => expect(screen.getAllByText("Gül Sitesi B").length).toBeGreaterThan(0));
    fireEvent.click(screen.getAllByRole("button", { name: "Düzenle" })[2]);
    const dialog = await screen.findByRole("dialog");
    fireEvent.change(within(dialog).getByLabelText(/Tarif notu/), { target: { value: "Eczane karşısı" } });
    fireEvent.change(within(dialog).getByLabelText(/Enlem/), { target: { value: "38,47" } });
    fireEvent.change(within(dialog).getByLabelText(/Boylam/), { target: { value: "27.22" } });
    fireEvent.submit(document.getElementById("stop-form"));
    await waitFor(() => expect(routesService.updateStop).toHaveBeenCalled());
    const [, stopId, body] = routesService.updateStop.mock.calls[0];
    expect(stopId).toBe(12);
    expect(body).toMatchObject({ note: "Eczane karşısı", latitude: 38.47, longitude: 27.22 });
  });

  it("yalnız enlem girilirse kaydetmez", async () => {
    renderWithClient(<RouteDetailScreen id="3" />);
    await waitFor(() => expect(screen.getAllByText("Gül Sitesi B").length).toBeGreaterThan(0));
    fireEvent.click(screen.getAllByRole("button", { name: "Düzenle" })[2]);
    const dialog = await screen.findByRole("dialog");
    fireEvent.change(within(dialog).getByLabelText(/Enlem/), { target: { value: "38.47" } });
    fireEvent.submit(document.getElementById("stop-form"));
    expect(await within(dialog).findByText(/Enlem ve boylam birlikte girilmelidir/)).toBeTruthy();
    expect(routesService.updateStop).not.toHaveBeenCalled();
  });
});

describe("Tek durakta birleştir", () => {
  it("seçilen durakları sıraya göre ortak durak adı ve tarif notuyla gönderir", async () => {
    routesService.mergeStops.mockResolvedValue({ id: 11 });
    renderWithClient(<RouteDetailScreen id="3" />);
    await waitFor(() => expect(screen.getAllByText("Gül Sitesi B").length).toBeGreaterThan(0));
    fireEvent.click(screen.getAllByRole("button", { name: "Tek durakta birleştir" })[0]);
    const dialog = await screen.findByRole("dialog");

    fireEvent.click(within(dialog).getByText("Durak seçin"));
    fireEvent.click(await screen.findByRole("option", { name: /2\. Gül Sitesi B/, hidden: true }));
    fireEvent.click(await screen.findByRole("option", { name: /1\. Gül Sitesi A/, hidden: true }));
    fireEvent.change(within(dialog).getByLabelText(/Ortak durak adı/), { target: { value: "Gül Sitesi önü" } });
    fireEvent.change(within(dialog).getByLabelText(/Tarif notu/), { target: { value: "Fırın yanı" } });
    fireEvent.submit(document.getElementById("merge-form"));
    await waitFor(() => expect(routesService.mergeStops).toHaveBeenCalledWith(3, { stopIds: [11, 12], name: "Gül Sitesi önü", note: "Fırın yanı" }));
  });
});
