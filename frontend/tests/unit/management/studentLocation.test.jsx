import { describe, it, expect, vi, beforeAll, beforeEach } from "vitest";
import { screen, fireEvent, waitFor } from "@testing-library/react";
import { installMatchMedia, renderWithClient, page } from "./testUtils";

// V24 (Sprint 7) — öğrencinin ev konumu: şema (çift kuralı), form ↔ kayıt, gövde (clearLocation) ve formdaki harita.

vi.mock("@/features/students/service/studentsService", () => ({
  studentsService: { list: vi.fn(), get: vi.fn(), create: vi.fn(), update: vi.fn(), deactivate: vi.fn() },
}));
vi.mock("@/features/schools/service/schoolsService", () => ({ schoolsService: { list: vi.fn() } }));
vi.mock("@/features/routes/service/routesService", () => ({ routesService: { list: vi.fn() } }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/test",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/components/map/RouteMap", () => ({
  default: ({ school, stops = [], onMapClick }) => (
    <div data-testid="route-map">
      {school && <span data-testid="school-pin">{`${school.name}@${school.lat},${school.lng}`}</span>}
      {stops.map((s) => (
        <span key={s.id} data-testid="home-pin">{`${s.title}@${s.lat},${s.lng}`}</span>
      ))}
      <button type="button" onClick={() => onMapClick?.(38.4621, 27.2153)}>
        haritaya tıkla
      </button>
    </div>
  ),
}));

import { studentsService } from "@/features/students/service/studentsService";
import { schoolsService } from "@/features/schools/service/schoolsService";
import { StudentForm } from "@/features/students/components/StudentManagementScreen";
import { STUDENT_DEFAULTS, studentSchema, studentToBody, studentToForm } from "@/features/students/schemas/studentSchema";

beforeAll(() => installMatchMedia(false));
beforeEach(() => {
  vi.clearAllMocks();
  schoolsService.list.mockResolvedValue(
    page([
      { id: 1, name: "Ege Koleji", isActive: true, latitude: 38.46, longitude: 27.21 },
      { id: 2, name: "Konumsuz Okul", isActive: true, latitude: null, longitude: null },
    ])
  );
});

const form = (over = {}) => ({ ...STUDENT_DEFAULTS, fullName: "Ada Yılmaz", birthDate: "2015-03-02", ...over });

describe("studentSchema — konum", () => {
  it("konum isteğe bağlıdır; varsayılan null", () => {
    const r = studentSchema.safeParse({ fullName: "Ada", birthDate: "2015-03-02", tcNo: "", schoolId: "", grade: "" });
    expect(r.success).toBe(true);
    expect(r.data.latitude).toBeNull();
    expect(r.data.longitude).toBeNull();
  });

  it("enlem ve boylam birlikte olmalıdır (hata latitude alanında)", () => {
    for (const half of [form({ latitude: 38.4, longitude: null }), form({ latitude: null, longitude: 27.1 })]) {
      const r = studentSchema.safeParse(half);
      expect(r.success).toBe(false);
      expect(r.error.issues).toHaveLength(1);
      expect(r.error.issues[0].path).toEqual(["latitude"]);
      expect(r.error.issues[0].message).toBe("Enlem ve boylam birlikte olmalıdır (haritaya tıklayarak seçin).");
    }
    expect(studentSchema.safeParse(form({ latitude: 38.4, longitude: 27.1 })).success).toBe(true);
    expect(studentSchema.safeParse(form()).success).toBe(true);
  });

  it("aralık dışı koordinat reddedilir, sınırlar geçerli", () => {
    const lat = studentSchema.safeParse(form({ latitude: 90.01, longitude: 27 }));
    expect(lat.success).toBe(false);
    expect(lat.error.issues.map((i) => i.message)).toContain("Enlem geçersiz.");
    const lng = studentSchema.safeParse(form({ latitude: 38, longitude: -180.5 }));
    expect(lng.success).toBe(false);
    expect(lng.error.issues.map((i) => i.message)).toContain("Boylam geçersiz.");
    expect(studentSchema.safeParse(form({ latitude: -90, longitude: 180 })).success).toBe(true);
    expect(studentSchema.safeParse(form({ latitude: 90, longitude: -180 })).success).toBe(true);
  });

  it("sayı olmayan koordinat reddedilir", () => {
    const r = studentSchema.safeParse(form({ latitude: "38.4", longitude: 27 }));
    expect(r.success).toBe(false);
    expect(r.error.issues.map((i) => i.message)).toContain("Enlem geçersiz.");
  });
});

describe("studentToForm — konum", () => {
  it("kayıttaki konumu taşır, yoksa null", () => {
    expect(studentToForm({ fullName: "A", birthDate: "2015-01-01", latitude: 38.4, longitude: 27.1 })).toMatchObject({ latitude: 38.4, longitude: 27.1 });
    expect(studentToForm({ fullName: "A", birthDate: "2015-01-01" })).toMatchObject({ latitude: null, longitude: null });
    expect(studentToForm(null)).toBe(STUDENT_DEFAULTS);
    expect(STUDENT_DEFAULTS).toMatchObject({ latitude: null, longitude: null });
  });
});

describe("studentToBody — konum", () => {
  it("yeni kayıt: konum yalnız işaretlendiyse gönderilir, clearLocation hiç gönderilmez", () => {
    const plain = studentToBody(form());
    expect(plain).not.toHaveProperty("latitude");
    expect(plain).not.toHaveProperty("longitude");
    expect(plain).not.toHaveProperty("clearLocation");
    const located = studentToBody(form({ latitude: 38.4621, longitude: 27.2153 }));
    expect(located).toMatchObject({ fullName: "Ada Yılmaz", latitude: 38.4621, longitude: 27.2153 });
    expect(located).not.toHaveProperty("clearLocation");
  });

  const locatedRecord = { id: 5, fullName: "Ada Yılmaz", latitude: 38.4, longitude: 27.1 };
  const unlocatedRecord = { id: 6, fullName: "Ada Yılmaz", latitude: null, longitude: null };

  it("düzenleme: konum değişmediyse koordinat ve clearLocation gönderilmez", () => {
    const same = studentToBody(form({ latitude: 38.4, longitude: 27.1 }), locatedRecord);
    expect(same).not.toHaveProperty("latitude");
    expect(same).not.toHaveProperty("longitude");
    expect(same).not.toHaveProperty("clearLocation");
    const none = studentToBody(form(), unlocatedRecord);
    expect(none).not.toHaveProperty("latitude");
    expect(none).not.toHaveProperty("clearLocation");
  });

  it("düzenleme: konum taşındıysa ya da ilk kez işaretlendiyse yeni koordinatlar gönderilir", () => {
    expect(studentToBody(form({ latitude: 38.5, longitude: 27.1 }), locatedRecord)).toMatchObject({ latitude: 38.5, longitude: 27.1 });
    expect(studentToBody(form({ latitude: 38.4, longitude: 27.2 }), locatedRecord)).toMatchObject({ latitude: 38.4, longitude: 27.2 });
    const first = studentToBody(form({ latitude: 38.4, longitude: 27.1 }), unlocatedRecord);
    expect(first).toMatchObject({ latitude: 38.4, longitude: 27.1 });
    expect(first).not.toHaveProperty("clearLocation");
  });

  it("düzenleme: konum temizlendiyse yalnız clearLocation: true gönderilir", () => {
    const body = studentToBody(form(), locatedRecord);
    expect(body.clearLocation).toBe(true);
    expect(body).not.toHaveProperty("latitude");
    expect(body).not.toHaveProperty("longitude");
  });
});

describe("StudentForm — evin konumu", () => {
  const input = (label) => screen.getByLabelText(label, { exact: false });
  const submit = () => fireEvent.submit(document.getElementById("student-form"));

  it("yeni öğrenci: haritaya tıklanınca ev iğnesi konur ve konum gövdeye girer", async () => {
    studentsService.create.mockResolvedValue({ id: 9 });
    const onHide = vi.fn();
    renderWithClient(<StudentForm record={null} editId={null} onHide={onHide} />);
    fireEvent.change(input("Ad soyad"), { target: { value: "Ada Yılmaz" } });
    fireEvent.change(input("Doğum tarihi"), { target: { value: "2015-03-02" } });

    expect(await screen.findByText("Konum işaretlenmedi — haritada evin yerine tıklayın.")).toBeInTheDocument();
    fireEvent.click(await screen.findByText("haritaya tıkla"));
    expect(await screen.findByTestId("home-pin")).toHaveTextContent("Ada Yılmaz — ev@38.4621,27.2153");

    submit();
    await waitFor(() => expect(studentsService.create).toHaveBeenCalledTimes(1));
    expect(studentsService.create.mock.calls[0][0]).toMatchObject({ fullName: "Ada Yılmaz", latitude: 38.4621, longitude: 27.2153 });
    expect(studentsService.create.mock.calls[0][0]).not.toHaveProperty("clearLocation");
    await waitFor(() => expect(onHide).toHaveBeenCalled());
  });

  it("düzenleme: konumlu okul referans işareti olur; 'Konumu temizle' clearLocation gönderir", async () => {
    studentsService.update.mockResolvedValue({ id: 5 });
    const record = { id: 5, fullName: "Ada Yılmaz", birthDate: "2015-03-02", schoolId: 1, schoolName: "Ege Koleji", latitude: 38.45, longitude: 27.2 };
    renderWithClient(<StudentForm record={record} editId={5} onHide={vi.fn()} />);

    expect(await screen.findByTestId("home-pin")).toHaveTextContent("Ada Yılmaz — ev@38.45,27.2");
    expect(await screen.findByTestId("school-pin")).toHaveTextContent("Ege Koleji@38.46,27.21");

    fireEvent.click(screen.getByRole("button", { name: /Konumu temizle/ }));
    await waitFor(() => expect(screen.queryByTestId("home-pin")).not.toBeInTheDocument());
    submit();

    await waitFor(() => expect(studentsService.update).toHaveBeenCalledTimes(1));
    const [id, body] = studentsService.update.mock.calls[0];
    expect(id).toBe(5);
    expect(body.clearLocation).toBe(true);
    expect(body).not.toHaveProperty("latitude");
  });

  it("düzenleme: konum değişmeden kaydedilirse koordinat gönderilmez", async () => {
    studentsService.update.mockResolvedValue({ id: 5 });
    const record = { id: 5, fullName: "Ada Yılmaz", birthDate: "2015-03-02", schoolId: 2, latitude: 38.45, longitude: 27.2 };
    renderWithClient(<StudentForm record={record} editId={5} onHide={vi.fn()} />);
    await screen.findByTestId("home-pin");
    expect(screen.queryByTestId("school-pin")).not.toBeInTheDocument(); // okulun konumu yok
    submit();
    await waitFor(() => expect(studentsService.update).toHaveBeenCalledTimes(1));
    const body = studentsService.update.mock.calls[0][1];
    expect(body).not.toHaveProperty("latitude");
    expect(body).not.toHaveProperty("clearLocation");
  });
});
