import { describe, it, expect, vi, beforeAll, beforeEach } from "vitest";
import { screen, fireEvent, waitFor, within } from "@testing-library/react";
import { installMatchMedia, page, renderWithClient } from "../management/testUtils";

// V23 (Sprint 4) — okul konumu ve güzergâhın okulu (docs/API.md §7, §20).

let searchParams = new URLSearchParams();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/test",
  useSearchParams: () => searchParams,
}));
vi.mock("@/features/schools/service/schoolsService", () => ({
  schoolsService: { list: vi.fn(), get: vi.fn(), create: vi.fn(), update: vi.fn() },
}));
vi.mock("@/features/routes/service/routesService", () => ({
  routesService: { list: vi.fn(), get: vi.fn(), create: vi.fn(), update: vi.fn() },
}));
// Leaflet jsdom'da çizilmez: okul işaretini ve harita tıklamasını sınamaya yetecek sahte bileşen.
vi.mock("@/components/map/RouteMap", () => ({
  default: ({ school, direction, onMapClick }) => (
    <div data-testid="route-map" data-direction={direction ?? ""}>
      {school && <span data-testid="school-pin">{`${school.name}@${school.lat},${school.lng}`}</span>}
      {onMapClick && (
        <button type="button" onClick={() => onMapClick(38.4621, 27.2153)}>
          haritaya tıkla
        </button>
      )}
    </div>
  ),
}));

import { schoolsService } from "@/features/schools/service/schoolsService";
import { routesService } from "@/features/routes/service/routesService";
import { schoolSchema, schoolToBody, schoolToForm, SCHOOL_DEFAULTS } from "@/features/schools/schemas/schoolSchema";
import { routeSchema, routeToBody } from "@/features/routes/schemas/routeSchema";
import SchoolManagementScreen from "@/features/schools/components/SchoolManagementScreen";
import { RouteFormDialog } from "@/features/routes/components/RouteManagementScreen";

beforeAll(() => installMatchMedia(false));
beforeEach(() => {
  vi.clearAllMocks();
  searchParams = new URLSearchParams();
});

const form = (over = {}) => ({ ...SCHOOL_DEFAULTS, name: "Ege Koleji", ...over });

describe("schoolSchema", () => {
  it("konum isteğe bağlıdır; varsayılan null", () => {
    const parsed = schoolSchema.safeParse({ name: "Ege Koleji", address: "", phone: "", isActive: true });
    expect(parsed.success).toBe(true);
    expect(parsed.data.latitude).toBeNull();
    expect(parsed.data.longitude).toBeNull();
  });

  it("enlem ve boylam birlikte olmalıdır", () => {
    const half = schoolSchema.safeParse(form({ latitude: 38.4, longitude: null }));
    expect(half.success).toBe(false);
    expect(half.error.issues[0].path).toEqual(["latitude"]);
    expect(half.error.issues[0].message).toMatch(/birlikte/);
    expect(schoolSchema.safeParse(form({ latitude: 38.4, longitude: 27.1 })).success).toBe(true);
  });

  it("aralık dışı koordinat reddedilir", () => {
    expect(schoolSchema.safeParse(form({ latitude: 91, longitude: 27 })).success).toBe(false);
    expect(schoolSchema.safeParse(form({ latitude: 38, longitude: -181 })).success).toBe(false);
    expect(schoolSchema.safeParse(form({ latitude: -90, longitude: 180 })).success).toBe(true);
  });

  it("schoolToForm kayıttaki konumu taşır, yoksa null", () => {
    const id = (p) => p ?? "";
    expect(schoolToForm({ name: "A", latitude: 38.4, longitude: 27.1, isActive: true }, id)).toMatchObject({ latitude: 38.4, longitude: 27.1 });
    expect(schoolToForm({ name: "A", isActive: false }, id)).toMatchObject({ latitude: null, longitude: null, isActive: false });
  });
});

describe("schoolToBody", () => {
  it("yeni kayıt: konum yalnız işaretlendiyse gönderilir, clearLocation hiç gönderilmez", () => {
    const plain = schoolToBody(form());
    expect(plain).not.toHaveProperty("latitude");
    expect(plain).not.toHaveProperty("longitude");
    expect(plain).not.toHaveProperty("clearLocation");
    expect(plain).not.toHaveProperty("isActive");
    expect(schoolToBody(form({ latitude: 38.4621, longitude: 27.2153 }))).toMatchObject({ name: "Ege Koleji", latitude: 38.4621, longitude: 27.2153 });
    expect(schoolToBody(form({ latitude: 38.4621, longitude: 27.2153 }))).not.toHaveProperty("clearLocation");
  });

  const located = { id: 4, name: "Ege Koleji", latitude: 38.4, longitude: 27.1, isActive: true };
  const unlocated = { id: 5, name: "Ege Koleji", latitude: null, longitude: null, isActive: true };

  it("düzenleme: konum değişmediyse koordinat ve clearLocation gönderilmez", () => {
    const body = schoolToBody(form({ latitude: 38.4, longitude: 27.1 }), located);
    expect(body).not.toHaveProperty("latitude");
    expect(body).not.toHaveProperty("clearLocation");
    expect(body.isActive).toBe(true);
    const none = schoolToBody(form(), unlocated);
    expect(none).not.toHaveProperty("latitude");
    expect(none).not.toHaveProperty("clearLocation");
  });

  it("düzenleme: konum taşındıysa veya ilk kez işaretlendiyse yeni koordinatlar gönderilir", () => {
    expect(schoolToBody(form({ latitude: 38.5, longitude: 27.1 }), located)).toMatchObject({ latitude: 38.5, longitude: 27.1 });
    expect(schoolToBody(form({ latitude: 38.4, longitude: 27.2 }), located)).toMatchObject({ latitude: 38.4, longitude: 27.2 });
    const first = schoolToBody(form({ latitude: 38.4, longitude: 27.1 }), unlocated);
    expect(first).toMatchObject({ latitude: 38.4, longitude: 27.1 });
    expect(first).not.toHaveProperty("clearLocation");
  });

  it("düzenleme: konum temizlendiyse yalnız clearLocation: true gönderilir", () => {
    const body = schoolToBody(form(), located);
    expect(body.clearLocation).toBe(true);
    expect(body).not.toHaveProperty("latitude");
    expect(body).not.toHaveProperty("longitude");
  });
});

describe("routeSchema / routeToBody (güzergâhın okulu)", () => {
  const v = (over = {}) => ({ name: "Bornova 1", direction: "MORNING", targetTime: "08:15:00", schoolId: "", isActive: true, ...over });

  it("schoolId isteğe bağlıdır (varsayılan boş)", () => {
    const parsed = routeSchema.safeParse({ name: "Bornova 1", direction: "MORNING", isActive: true });
    expect(parsed.success).toBe(true);
    expect(parsed.data.schoolId).toBe("");
  });

  it("yeni kayıt: okul yalnız seçildiyse sayı olarak gönderilir", () => {
    expect(routeToBody(v())).toEqual({ name: "Bornova 1", direction: "MORNING", targetTime: "08:15" });
    expect(routeToBody(v({ schoolId: "4" }))).toEqual({ name: "Bornova 1", direction: "MORNING", targetTime: "08:15", schoolId: 4 });
    expect(routeToBody(v({ targetTime: "" })).targetTime).toBeNull();
  });

  it("düzenleme: değişmeyen okul gönderilmez; değişen schoolId, kaldırılan clearSchool olur", () => {
    const record = { id: 3, schoolId: 4 };
    const same = routeToBody(v({ schoolId: "4" }), record);
    expect(same).not.toHaveProperty("schoolId");
    expect(same).not.toHaveProperty("clearSchool");
    expect(same.isActive).toBe(true);

    const changed = routeToBody(v({ schoolId: "7" }), record);
    expect(changed.schoolId).toBe(7);
    expect(changed).not.toHaveProperty("clearSchool");

    const removed = routeToBody(v({ schoolId: "" }), record);
    expect(removed.clearSchool).toBe(true);
    expect(removed).not.toHaveProperty("schoolId");
  });

  it("düzenleme: okulsuz kayıtta okul seçilirse schoolId, seçilmezse hiçbir okul alanı gönderilmez", () => {
    const record = { id: 3, schoolId: null };
    expect(routeToBody(v({ schoolId: "2" }), record).schoolId).toBe(2);
    const none = routeToBody(v(), record);
    expect(none).not.toHaveProperty("schoolId");
    expect(none).not.toHaveProperty("clearSchool");
    expect(routeToBody(v(), { id: 3 })).not.toHaveProperty("clearSchool");
  });
});

const SCHOOLS = [
  { id: 1, name: "Ege Koleji", address: "Bornova", phone: null, isActive: true, latitude: 38.4621, longitude: 27.2153 },
  { id: 2, name: "Deniz İlkokulu", address: "Karşıyaka", phone: null, isActive: true, latitude: null, longitude: null },
];

describe("Okullar ekranı: konum", () => {
  it("listede 'Konum' sütunu konumlu okula 'Konum var', konumsuza 'Konum yok' gösterir", async () => {
    schoolsService.list.mockResolvedValue(page(SCHOOLS));
    renderWithClient(<SchoolManagementScreen />);
    await waitFor(() => expect(screen.getAllByText("Ege Koleji").length).toBeGreaterThan(0));
    const ege = screen.getAllByText("Ege Koleji")[0].closest("tr");
    const deniz = screen.getAllByText("Deniz İlkokulu")[0].closest("tr");
    expect(within(ege).getByText("Konum var")).toBeTruthy();
    expect(within(deniz).getByText("Konum yok")).toBeTruthy();
    expect(screen.getAllByText("Konum").length).toBeGreaterThan(0);
  });

  it("yeni okul: haritaya tıklanan konum oluşturma isteğine eklenir", async () => {
    searchParams = new URLSearchParams("yeni=1");
    schoolsService.list.mockResolvedValue(page([]));
    schoolsService.create.mockResolvedValue({ id: 9 });
    renderWithClient(<SchoolManagementScreen />);
    fireEvent.change(await screen.findByLabelText(/Okul adı/), { target: { value: "Yeni Okul" } });
    expect(screen.getByText(/Konum işaretlenmedi/)).toBeTruthy();
    fireEvent.click(screen.getByText("haritaya tıkla"));
    expect(await screen.findByTestId("school-pin")).toHaveTextContent("Yeni Okul@38.4621,27.2153");
    fireEvent.submit(document.getElementById("school-form"));
    await waitFor(() => expect(schoolsService.create).toHaveBeenCalled());
    expect(schoolsService.create.mock.calls[0][0]).toMatchObject({ name: "Yeni Okul", latitude: 38.4621, longitude: 27.2153 });
  });

  it("düzenleme: 'Konumu temizle' clearLocation: true gönderir", async () => {
    searchParams = new URLSearchParams("duzenle=1");
    schoolsService.list.mockResolvedValue(page(SCHOOLS));
    schoolsService.get.mockResolvedValue(SCHOOLS[0]);
    schoolsService.update.mockResolvedValue({ ...SCHOOLS[0], latitude: null, longitude: null });
    renderWithClient(<SchoolManagementScreen />);
    fireEvent.click(await screen.findByRole("button", { name: /Konumu temizle/ }));
    expect(screen.queryByTestId("school-pin")).toBeNull();
    fireEvent.submit(document.getElementById("school-form"));
    await waitFor(() => expect(schoolsService.update).toHaveBeenCalled());
    const [id, body] = schoolsService.update.mock.calls[0];
    expect(String(id)).toBe("1");
    expect(body.clearLocation).toBe(true);
    expect(body).not.toHaveProperty("latitude");
  });
});

describe("Güzergâh formu: okul", () => {
  it("düzenlemede kayıttaki okul görünür; değiştirilmeden kaydedilince okul alanı gönderilmez", async () => {
    schoolsService.list.mockResolvedValue(page(SCHOOLS));
    const record = { id: 3, name: "Bornova 1", direction: "MORNING", isActive: true, targetTime: "08:15:00", schoolId: 1, schoolName: "Ege Koleji" };
    routesService.update.mockResolvedValue(record);
    renderWithClient(<RouteFormDialog visible editId="3" fromList={record} onHide={() => {}} />);
    await waitFor(() => expect(screen.getAllByText("Ege Koleji").length).toBeGreaterThan(0));
    expect(screen.getByText("Toplama bu okulda biter.")).toBeTruthy();
    fireEvent.submit(document.getElementById("route-form"));
    await waitFor(() => expect(routesService.update).toHaveBeenCalled());
    const body = routesService.update.mock.calls[0][1];
    expect(body).not.toHaveProperty("schoolId");
    expect(body).not.toHaveProperty("clearSchool");
  });

  it("yeni güzergâhta okul seçilmezse schoolId gönderilmez", async () => {
    schoolsService.list.mockResolvedValue(page(SCHOOLS));
    routesService.create.mockResolvedValue({ id: 5 });
    renderWithClient(<RouteFormDialog visible editId={null} onHide={() => {}} />);
    fireEvent.change(screen.getByLabelText(/Güzergâh adı/), { target: { value: "Karşıyaka dağıtım" } });
    fireEvent.submit(document.getElementById("route-form"));
    await waitFor(() => expect(routesService.create).toHaveBeenCalled());
    expect(routesService.create.mock.calls[0][0]).not.toHaveProperty("schoolId");
  });
});
