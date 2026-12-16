import { describe, it, expect, vi, beforeAll } from "vitest";
import { screen, fireEvent, within } from "@testing-library/react";
import { installMatchMedia, renderWithClient } from "../management/testUtils";

vi.mock("@/features/trips/hooks/useTripQueries", () => ({
  useTripLookups: () => ({
    isError: false,
    data: {
      routes: [{ id: 1, name: "Bornova", direction: "MORNING" }],
      vehicles: [
        { id: 1, plate: "35KR001", capacity: 14, assignedDriverId: 5, ownershipType: "RENTED_WITH_DRIVER" },
        { id: 2, plate: "34CO002", capacity: 16, assignedDriverId: 7, ownershipType: "COMPANY" },
        { id: 3, plate: "34CO003", capacity: 16, assignedDriverId: null, ownershipType: "COMPANY" },
      ],
      drivers: [
        { value: 5, label: "Kiralık Şoför" },
        { value: 7, label: "Şirket Şoförü" },
        { value: 8, label: "Yedek Şoför" },
      ],
      hostesses: [],
    },
  }),
}));
vi.mock("@/features/trips/action/useTripActions", () => ({
  useCreateTrip: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateTrip: () => ({ mutateAsync: vi.fn(), isPending: false }),
}));

import { TripCreateDialog } from "@/features/trips/components/TripFormDialogs";

beforeAll(() => installMatchMedia(false));

/** PrimeReact Dropdown: etiketten bulunan alanın kabını açıp seçeneği tıklar. */
async function choose(label, optionText) {
  const input = screen.getAllByLabelText(new RegExp(`^${label}`))[0];
  fireEvent.click(input.closest(".p-dropdown"));
  fireEvent.click(await within(document.body).findByRole("option", { name: optionText, hidden: true }));
}
const driverBox = () => screen.getAllByLabelText(/^Şoför/)[0].closest(".p-dropdown");

describe("Sefer formu: araç–şoför bağı", () => {
  it("şirket aracı seçilince sabit şoför önerilir ve alan açık kalır", async () => {
    renderWithClient(<TripCreateDialog visible onHide={vi.fn()} />);
    await choose("Araç", "34CO002 · 16 kişi");
    expect(driverBox()).toHaveTextContent("Şirket Şoförü");
    expect(driverBox()).not.toHaveClass("p-disabled");
  });

  it("şoförüyle kiralık araç seçilince kendi şoförü gelir; yedek şoför seçilebilir ve not gösterilir", async () => {
    renderWithClient(<TripCreateDialog visible onHide={vi.fn()} />);
    await choose("Şoför", "Yedek Şoför");
    await choose("Araç", "35KR001 · 14 kişi");
    expect(driverBox()).toHaveTextContent("Kiralık Şoför");
    expect(driverBox()).not.toHaveClass("p-disabled");
    await choose("Şoför", "Yedek Şoför");
    expect(driverBox()).toHaveTextContent("Yedek Şoför");
    expect(screen.getByText(/Yedek şoför: kiralık aracın kendi şoförü Kiralık Şoför/)).toBeInTheDocument();
  });

  it("elle seçilmiş farklı şoföre şirket aracı önerisi dokunmaz", async () => {
    renderWithClient(<TripCreateDialog visible onHide={vi.fn()} />);
    await choose("Şoför", "Yedek Şoför");
    await choose("Araç", "34CO002 · 16 kişi");
    expect(driverBox()).toHaveTextContent("Yedek Şoför");
  });

  it("kiralık araca bağlı şoför seçilince aracı da seçilir", async () => {
    renderWithClient(<TripCreateDialog visible onHide={vi.fn()} />);
    await choose("Şoför", "Kiralık Şoför");
    expect(screen.getAllByLabelText(/^Araç/)[0].closest(".p-dropdown")).toHaveTextContent("35KR001");
  });
});
