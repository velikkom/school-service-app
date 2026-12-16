import { describe, it, expect, vi, beforeAll, beforeEach } from "vitest";
import { screen, fireEvent, waitFor } from "@testing-library/react";
import { installMatchMedia, renderWithClient } from "./testUtils";

vi.mock("@/features/routes/service/routesService", () => ({
  routesService: { list: vi.fn(), get: vi.fn(), stops: vi.fn(), reorderStops: vi.fn(), deleteStop: vi.fn() },
}));
vi.mock("@/features/assignments/service/assignmentsService", () => ({
  assignmentsService: { list: vi.fn(), get: vi.fn(), create: vi.fn(), update: vi.fn() },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/test",
  useSearchParams: () => new URLSearchParams(),
}));

import { routesService } from "@/features/routes/service/routesService";
import { assignmentsService } from "@/features/assignments/service/assignmentsService";
import { AssignmentForm } from "@/features/assignments/components/AssignmentManagementScreen";
import RouteDetailScreen from "@/features/routes/components/RouteDetailScreen";

const lookup = (items) => ({
  items,
  byId: new Map(items.map((x) => [String(x.id), x])),
  options: items.map((x) => ({ value: String(x.id), label: x.fullName ?? x.name })),
  query: { isPending: false },
});

const STOPS = [
  { id: 11, routeId: 3, name: "Moda Mah. – Lale Sk. 5", sequenceNo: 1, plannedTime: "07:00:00", kind: "HOME", addressText: "Lale Sk. 5, Moda Mah., Kadıköy/İstanbul", students: [{ studentId: 1, fullName: "Ayşe" }, { studentId: 2, fullName: "Ali" }] },
  { id: 12, routeId: 3, name: "Okul kapısı", sequenceNo: 2, plannedTime: "07:30:00", kind: "MANUAL", addressText: null, students: [] },
];

beforeAll(() => installMatchMedia(false));
beforeEach(() => {
  vi.clearAllMocks();
  routesService.stops.mockResolvedValue(STOPS);
});

describe("Öğrenci ataması — ev durağı", () => {
  it("durak alanı zorunlu değil; güzergâh seçilmeden kaydetmez", async () => {
    assignmentsService.create.mockResolvedValue({ id: 9 });
    const students = lookup([{ id: 1, fullName: "Ayşe", isActive: true, addressLine: "Lale Sk. 5" }]);
    const routes = lookup([{ id: 3, name: "Haralar sabah", direction: "MORNING", isActive: true }]);
    renderWithClient(<AssignmentForm record={null} editId={null} presetStudent="1" onHide={() => {}} students={students} routes={routes} />);

    expect(screen.getByText("Yeni atama")).toBeTruthy();
    fireEvent.submit(document.getElementById("assignment-form"));
    await waitFor(() => expect(screen.getByText("Güzergâh seçin.")).toBeTruthy());
    expect(assignmentsService.create).not.toHaveBeenCalled();
  });

  it("düzenlemede ev durağındaki atama useHomeStop ile, stopId'siz kaydedilir", async () => {
    assignmentsService.update.mockResolvedValue({ id: 9 });
    const students = lookup([{ id: 1, fullName: "Ayşe", isActive: true, addressLine: "Lale Sk. 5" }]);
    const routes = lookup([{ id: 3, name: "Haralar sabah", direction: "MORNING", isActive: true }]);
    const record = { id: 9, studentId: 1, routeId: 3, stopId: 11, direction: "MORNING", validFrom: "2026-12-01", validTo: null };
    renderWithClient(<AssignmentForm record={record} editId="9" onHide={() => {}} students={students} routes={routes} />);

    await waitFor(() => expect(routesService.stops).toHaveBeenCalled());
    fireEvent.submit(document.getElementById("assignment-form"));
    await waitFor(() => expect(assignmentsService.update).toHaveBeenCalled());
    const body = assignmentsService.update.mock.calls[0][1];
    expect(body.stopId).toBeUndefined();
    expect(body.useHomeStop).toBe(true);
  });

  it("düzenlemede ortak duraktaki atama durağını korur", async () => {
    assignmentsService.update.mockResolvedValue({ id: 9 });
    const students = lookup([{ id: 1, fullName: "Ayşe", isActive: true, addressLine: "" }]);
    const routes = lookup([{ id: 3, name: "Haralar sabah", direction: "MORNING", isActive: true }]);
    const record = { id: 9, studentId: 1, routeId: 3, stopId: 12, direction: "MORNING", validFrom: "2026-12-01", validTo: null };
    renderWithClient(<AssignmentForm record={record} editId="9" onHide={() => {}} students={students} routes={routes} />);

    await waitFor(() => expect(screen.getAllByText(/Okul kapısı/).length).toBeGreaterThan(0));
    fireEvent.submit(document.getElementById("assignment-form"));
    await waitFor(() => expect(assignmentsService.update).toHaveBeenCalled());
    expect(assignmentsService.update.mock.calls[0][1].stopId).toBe(12);
  });

  it("adresi olmayan öğrenci için uyarı gösterir", async () => {
    const students = lookup([{ id: 1, fullName: "Adressiz", isActive: true, addressLine: null }]);
    const routes = lookup([]);
    renderWithClient(<AssignmentForm record={null} editId={null} presetStudent="1" onHide={() => {}} students={students} routes={routes} />);
    expect(screen.getByText("Öğrencinin adresi yok")).toBeTruthy();
  });
});

describe("Güzergâh durakları", () => {
  it("ev duraklarını öğrencileriyle listeler ve oklarla sırayı değiştirir", async () => {
    routesService.get.mockResolvedValue({ id: 3, name: "Haralar sabah", direction: "MORNING", isActive: true });
    routesService.reorderStops.mockResolvedValue([]);
    renderWithClient(<RouteDetailScreen id="3" />);

    await waitFor(() => expect(screen.getAllByText("Moda Mah. – Lale Sk. 5").length).toBeGreaterThan(0));
    expect(screen.getAllByText("Ayşe, Ali").length).toBeGreaterThan(0);
    expect(screen.getAllByText(/Lale Sk. 5, Moda Mah., Kadıköy\/İstanbul/).length).toBeGreaterThan(0);
    // Öğrencisi olan ev durağında Sil yok; ortak durakta var.
    expect(screen.getAllByRole("button", { name: /Sil/ })).toHaveLength(1);

    fireEvent.click(screen.getAllByRole("button", { name: "Okul kapısı yukarı taşı" })[0]);
    await waitFor(() => expect(routesService.reorderStops).toHaveBeenCalledWith(3, [12, 11]));
  });
});
