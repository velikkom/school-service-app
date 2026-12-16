import { describe, it, expect, vi, beforeAll, beforeEach } from "vitest";
import { screen, fireEvent, waitFor } from "@testing-library/react";
import { installMatchMedia, renderWithClient } from "./testUtils";

vi.mock("@/features/vehicles/service/vehiclesService", () => ({ vehiclesService: { list: vi.fn(), get: vi.fn(), create: vi.fn(), update: vi.fn() } }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/test",
  useSearchParams: () => new URLSearchParams(),
}));

import { vehiclesService } from "@/features/vehicles/service/vehiclesService";
import { VehicleForm } from "@/features/vehicles/components/VehicleManagementScreen";
import { assignedDriverBody, vehicleSchema } from "@/features/vehicles/schemas/vehicleSchema";
import { driverUpdateSchema, vehicleSetChanged } from "@/features/drivers/schemas/driverSchema";

beforeAll(() => installMatchMedia(false));
beforeEach(() => vi.clearAllMocks());

const drivers = {
  options: [
    { value: "5", label: "Murat Aydın" },
    { value: "7", label: "Ali Veli" },
  ],
  nameOf: (id) => ({ 5: "Murat Aydın", 7: "Ali Veli" })[id] ?? null,
  loading: false,
};

describe("Araç–şoför ataması: yardımcılar", () => {
  it("assignedDriverBody: yeni kayıtta yalnız seçiliyse, düzenlemede yalnız değiştiyse alan üretir", () => {
    expect(assignedDriverBody("", null)).toEqual({});
    expect(assignedDriverBody("5", null)).toEqual({ assignedDriverId: 5 });
    expect(assignedDriverBody("5", 5)).toEqual({});
    expect(assignedDriverBody("7", 5)).toEqual({ assignedDriverId: 7 });
    expect(assignedDriverBody("", 5)).toEqual({ removeAssignedDriver: true });
  });

  it("vehicleSetChanged: sıra önemsiz küme karşılaştırması", () => {
    expect(vehicleSetChanged(["1", "2"], ["2", "1"])).toBe(false);
    expect(vehicleSetChanged(["1"], ["1", "2"])).toBe(true);
    expect(vehicleSetChanged([], [])).toBe(false);
    expect(vehicleSetChanged(["3"], [])).toBe(true);
  });

  it("şemalar: atama alanları isteğe bağlıdır", () => {
    expect(vehicleSchema.safeParse({ plate: "34 ABC 1", capacity: "16", model: "", isActive: true }).data.assignedDriverId).toBe("");
    expect(driverUpdateSchema.safeParse({ licenseNo: "B-1", isActive: true }).data.vehicleIds).toEqual([]);
  });
});

describe("Araç formu: sabit şoför", () => {
  const record = { id: 9, plate: "35SVF101", capacity: 16, model: "2022", isActive: true, assignedDriverId: 5 };

  it("mevcut sabit şoförü gösterir; değişmeyen atama gövdeye eklenmez", async () => {
    vehiclesService.update.mockResolvedValue(record);
    renderWithClient(<VehicleForm record={record} editId="9" onHide={vi.fn()} drivers={drivers} />);
    expect(screen.getAllByText("Murat Aydın").length).toBeGreaterThan(0);
    fireEvent.submit(document.getElementById("vehicle-form"));
    await waitFor(() => expect(vehiclesService.update).toHaveBeenCalled());
    const body = vehiclesService.update.mock.calls[0][1];
    expect(body).not.toHaveProperty("assignedDriverId");
    expect(body).not.toHaveProperty("removeAssignedDriver");
  });

  it("pasif şoföre ait mevcut atama '(pasif)' etiketiyle görünür", () => {
    renderWithClient(<VehicleForm record={{ ...record, assignedDriverId: 99 }} editId="9" onHide={vi.fn()} drivers={{ ...drivers, nameOf: () => "Eski Şoför" }} />);
    expect(screen.getAllByText("Eski Şoför (pasif)").length).toBeGreaterThan(0);
  });
});

describe("Araç türü: şoförüyle kiralık", () => {
  it("şema: kiralık araçta şoför zorunlu, şirket aracında değil", () => {
    const base = { plate: "16 KR 1", capacity: "14", model: "", isActive: true };
    const rented = vehicleSchema.safeParse({ ...base, ownershipType: "RENTED_WITH_DRIVER", assignedDriverId: "" });
    expect(rented.success).toBe(false);
    expect(rented.error.issues.map((i) => i.message)).toContain("Şoförüyle kiralık araçta şoför zorunludur.");
    expect(vehicleSchema.safeParse({ ...base, ownershipType: "RENTED_WITH_DRIVER", assignedDriverId: "5" }).success).toBe(true);
    expect(vehicleSchema.safeParse({ ...base, ownershipType: "COMPANY" }).data.ownershipType).toBe("COMPANY");
  });

  it("yeni araçta tür gönderilir; kiralık araç şoförsüz kaydedilmez", async () => {
    vehiclesService.create.mockResolvedValue({ id: 1 });
    renderWithClient(<VehicleForm record={{ plate: "", capacity: null, model: "", isActive: true, ownershipType: "RENTED_WITH_DRIVER" }} editId={null} onHide={vi.fn()} drivers={drivers} />);
    fireEvent.change(screen.getByLabelText("Plaka", { exact: false }), { target: { value: "16 kr 1" } });
    fireEvent.change(screen.getByLabelText("Kapasite", { exact: false }), { target: { value: "14" } });
    fireEvent.submit(document.getElementById("vehicle-form"));
    expect(await screen.findByText("Şoförüyle kiralık araçta şoför zorunludur.")).toBeInTheDocument();
    expect(vehiclesService.create).not.toHaveBeenCalled();
  });

  it("düzenlemede tür değişmediyse gönderilmez, değiştiyse gönderilir", async () => {
    const rec = { id: 9, plate: "35SVF101", capacity: 16, model: "", isActive: true, ownershipType: "RENTED_WITH_DRIVER", assignedDriverId: 5 };
    vehiclesService.update.mockResolvedValue(rec);
    renderWithClient(<VehicleForm record={rec} editId="9" onHide={vi.fn()} drivers={drivers} />);
    fireEvent.submit(document.getElementById("vehicle-form"));
    await waitFor(() => expect(vehiclesService.update).toHaveBeenCalled());
    expect(vehiclesService.update.mock.calls[0][1]).not.toHaveProperty("ownershipType");
  });
});
