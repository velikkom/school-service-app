import { describe, it, expect, vi, beforeAll, beforeEach } from "vitest";
import { screen, waitFor } from "@testing-library/react";
import { installMatchMedia, renderWithClient } from "../management/testUtils";

vi.mock("@/features/routes/service/routesService", () => ({ routesService: { stops: vi.fn(), get: vi.fn() } }));
vi.mock("@/features/trips/service/tripsService", () => ({ tripsService: { roster: vi.fn() } }));
vi.mock("@/components/map/RouteMap", () => ({
  default: ({ stops = [], vehicle, school, direction }) => (
    <div data-testid="route-map" data-direction={direction ?? ""}>
      {school && <span data-testid="school-pin">{`${school.name}@${school.lat},${school.lng}`}</span>}
      {stops.filter((s) => s.lat != null).map((s) => (
        <span key={s.id} data-testid="pin" data-highlight={s.highlight ? "1" : "0"} />
      ))}
      {vehicle && <span data-testid="bus" />}
    </div>
  ),
}));

import { routesService } from "@/features/routes/service/routesService";
import { tripsService } from "@/features/trips/service/tripsService";
import TripRouteMap from "@/features/trips/components/TripRouteMap";

beforeAll(() => installMatchMedia(false));
beforeEach(() => {
  vi.clearAllMocks();
  routesService.get.mockResolvedValue({ id: 4, name: "Hat", direction: "MORNING", isActive: true, schoolId: null, schoolName: null, schoolLatitude: null, schoolLongitude: null });
});

describe("Sefer güzergâh haritası", () => {
  it("sıradaki durağı tarif notu ve binecek öğrencilerle gösterir, aracı haritaya koyar", async () => {
    routesService.stops.mockResolvedValue([
      { id: 1, name: "Lale Sk.", sequenceNo: 1, plannedTime: "07:00:00", latitude: 38.4, longitude: 27.1, note: null },
      { id: 2, name: "Gül Sitesi önü", sequenceNo: 2, plannedTime: "07:10:00", latitude: 38.41, longitude: 27.12, note: "Çıtır Ekmek Fırını yanı" },
      { id: 3, name: "Okul", sequenceNo: 3, plannedTime: "07:40:00", latitude: null, longitude: null, note: null },
    ]);
    tripsService.roster.mockResolvedValue([
      { studentId: 1, studentFullName: "Ayşe", stopId: 1, status: "BOARDED" },
      { studentId: 2, studentFullName: "Berk", stopId: 2, status: "NONE" },
      { studentId: 3, studentFullName: "Cem", stopId: 2, status: "NONE" },
    ]);
    const trip = { id: 7, routeId: 4, direction: "MORNING", status: "IN_PROGRESS" };
    renderWithClient(<TripRouteMap trip={trip} location={{ lat: 38.405, lng: 27.11, isOffline: false }} />);

    const card = await screen.findByLabelText("Sıradaki durak");
    await waitFor(() => expect(card.textContent).toContain("Gül Sitesi önü"));
    expect(card.textContent).toContain("Çıtır Ekmek Fırını yanı");
    expect(card.textContent).toContain("Binecek: Berk, Cem");
    expect(screen.getByText(/1 durağın konumu işaretlenmemiş/)).toBeTruthy();
    expect(screen.getAllByTestId("pin")).toHaveLength(2);
    expect(screen.getAllByTestId("pin")[1].dataset.highlight).toBe("1");
    expect(screen.getByTestId("bus")).toBeTruthy();
  });

  it("V23: güzergâhın okulu (konumluysa) haritaya yönle birlikte verilir ve başlıkta görünür", async () => {
    routesService.stops.mockResolvedValue([{ id: 1, name: "Lale Sk.", sequenceNo: 1, plannedTime: "15:10:00", latitude: 38.4, longitude: 27.1, note: null }]);
    tripsService.roster.mockResolvedValue([]);
    routesService.get.mockResolvedValue({ id: 4, name: "Hat", direction: "AFTERNOON", isActive: true, schoolId: 2, schoolName: "Ege Koleji", schoolLatitude: 38.46, schoolLongitude: 27.21 });
    renderWithClient(<TripRouteMap trip={{ id: 8, routeId: 4, direction: "AFTERNOON", status: "PLANNED" }} location={null} />);

    expect(await screen.findByTestId("school-pin")).toHaveTextContent("Ege Koleji@38.46,27.21");
    expect(routesService.get).toHaveBeenCalledWith(4);
    expect(screen.getByTestId("route-map").dataset.direction).toBe("AFTERNOON");
    expect(screen.getAllByText(/Ege Koleji/).length).toBeGreaterThan(0);
  });

  it("V23: okulun konumu yoksa harita okulsuz çizilir", async () => {
    routesService.stops.mockResolvedValue([{ id: 1, name: "Lale Sk.", sequenceNo: 1, plannedTime: "07:10:00", latitude: 38.4, longitude: 27.1, note: null }]);
    tripsService.roster.mockResolvedValue([]);
    routesService.get.mockResolvedValue({ id: 4, name: "Hat", direction: "MORNING", isActive: true, schoolId: 2, schoolName: "Ege Koleji", schoolLatitude: null, schoolLongitude: null });
    renderWithClient(<TripRouteMap trip={{ id: 9, routeId: 4, direction: "MORNING", status: "PLANNED" }} location={null} />);
    await waitFor(() => expect(routesService.get).toHaveBeenCalled());
    await screen.findAllByTestId("pin");
    expect(screen.queryByTestId("school-pin")).toBeNull();
  });
});
