import { describe, it, expect, vi, beforeAll, beforeEach } from "vitest";
import { screen, fireEvent, waitFor } from "@testing-library/react";
import { installMatchMedia, renderWithClient, page } from "../management/testUtils";

// Sprint 7 (V24) — atama panosunda "Konum yok" işareti ve "Otomatik öner" düğmesi.

vi.mock("@/features/assignments/service/assignmentsService", () => ({
  assignmentsService: { board: vi.fn(), suggestions: vi.fn(), bulk: vi.fn(), bulkRemove: vi.fn() },
}));
vi.mock("@/features/routes/service/routesService", () => ({ routesService: { list: vi.fn() } }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/test",
  useSearchParams: () => new URLSearchParams(),
}));

import { assignmentsService } from "@/features/assignments/service/assignmentsService";
import { routesService } from "@/features/routes/service/routesService";
import { todayISO } from "@/lib/formatting/date";
import AssignmentBoard from "@/features/assignments/components/AssignmentBoard";

const boardRow = (over) => ({
  schoolName: "Ege Koleji",
  grade: "3-A",
  city: "İzmir",
  district: "Bornova",
  neighborhood: "Çamlık",
  hasAddress: true,
  hasLocation: true,
  assignmentId: null,
  routeId: null,
  routeName: null,
  stopId: null,
  stopName: null,
  validFrom: null,
  validTo: null,
  ...over,
});

beforeAll(() => installMatchMedia(false));
beforeEach(() => {
  vi.clearAllMocks();
  routesService.list.mockResolvedValue(page([{ id: 1, name: "Hat A", direction: "MORNING", isActive: true }]));
  assignmentsService.board.mockResolvedValue([
    boardRow({ studentId: 1, fullName: "Konumlu Öğrenci", addressLine: "1. Sk. 1" }),
    boardRow({ studentId: 2, fullName: "Konumsuz Öğrenci", addressLine: "2. Sk. 2", hasLocation: false }),
    boardRow({ studentId: 3, fullName: "Adressiz Öğrenci", addressLine: null, hasAddress: false, hasLocation: false, district: null, neighborhood: null }),
  ]);
  assignmentsService.suggestions.mockResolvedValue([]);
});

describe("AssignmentBoard — konum ve otomatik öneri", () => {
  it("adresi olup konumu olmayan öğrencide 'Konum yok' işareti", async () => {
    renderWithClient(<AssignmentBoard />);
    const konumsuz = (await screen.findByText("Konumsuz Öğrenci")).closest("tr");
    expect(konumsuz).toHaveTextContent("2. Sk. 2");
    expect(konumsuz).toHaveTextContent("Konum yok");
    expect(konumsuz.querySelector('[title*="mahalleye göre"]')).toHaveTextContent("Konum yok");

    expect(screen.getByText("Konumlu Öğrenci").closest("tr")).not.toHaveTextContent("Konum yok");
    const adressiz = screen.getByText("Adressiz Öğrenci").closest("tr");
    expect(adressiz).toHaveTextContent("Adres yok");
    expect(adressiz).not.toHaveTextContent("Konum yok");
  });

  it("'Otomatik öner' penceresi panonun yön ve tarihiyle öneri ister", async () => {
    renderWithClient(<AssignmentBoard />);
    await screen.findByText("Konumlu Öğrenci");
    expect(assignmentsService.suggestions).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: /Otomatik öner: Toplama/ }));

    await waitFor(() => expect(assignmentsService.suggestions).toHaveBeenCalledWith({ direction: "MORNING", date: todayISO() }));
    expect(await screen.findByText("Otomatik atama önerisi")).toBeInTheDocument();
    expect(await screen.findByText("Atanmamış öğrenci yok")).toBeInTheDocument();
  });
});
