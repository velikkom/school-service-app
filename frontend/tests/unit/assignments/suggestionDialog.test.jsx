import { describe, it, expect, vi, beforeAll, beforeEach } from "vitest";
import { screen, fireEvent, waitFor, within } from "@testing-library/react";
import { installMatchMedia, renderWithClient, apiError } from "../management/testUtils";

// Sprint 7 (V24) — "Otomatik öner" penceresi (docs/API.md §8 "Otomatik atama önerisi").

vi.mock("@/features/assignments/service/assignmentsService", () => ({
  assignmentsService: { suggestions: vi.fn(), bulk: vi.fn(), board: vi.fn(), bulkRemove: vi.fn() },
}));
vi.mock("@/components/feedback/feedback", async (importOriginal) => ({
  ...(await importOriginal()),
  toastSuccess: vi.fn(),
  toastError: vi.fn(),
}));

import { assignmentsService } from "@/features/assignments/service/assignmentsService";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import SuggestionDialog from "@/features/assignments/components/SuggestionDialog";

beforeAll(() => installMatchMedia(false));
beforeEach(() => vi.clearAllMocks());

const DATE = "2026-12-21";

const hatA = { routeId: 1, routeName: "Hat A", basis: "DISTANCE", distanceMeters: 350, nearestStopName: "Çamlık kapısı", load: 12, capacity: 16 };
const hatB = { routeId: 2, routeName: "Hat B", basis: "NEIGHBORHOOD", sameNeighborhoodCount: 3, load: 5, capacity: null };
const hatC = { routeId: 3, routeName: "Hat C", basis: "DISTANCE", distanceMeters: 1200, nearestStopName: "Park", load: 8, capacity: 8 };

const ROWS = [
  { studentId: 10, fullName: "Ada Yılmaz", schoolName: "Ege Koleji", district: "Bornova", neighborhood: "Çamlık", hasAddress: true, hasLocation: true, best: hatA, alternatives: [hatB] },
  { studentId: 11, fullName: "Can Demir", schoolName: "Ege Koleji", district: "Bornova", neighborhood: "Çamlık", hasAddress: true, hasLocation: false, best: hatB, alternatives: [] },
  { studentId: 12, fullName: "Ece Kaya", schoolName: null, district: "Bornova", neighborhood: "Erzene", hasAddress: true, hasLocation: true, best: hatA, alternatives: [hatC, hatB] },
  { studentId: 13, fullName: "Deniz Ak", schoolName: null, district: null, neighborhood: null, hasAddress: false, hasLocation: false, best: null, alternatives: [], note: "Adres yok" },
];

function open(rows = ROWS) {
  assignmentsService.suggestions.mockResolvedValue(rows);
  const onHide = vi.fn();
  const utils = renderWithClient(<SuggestionDialog visible onHide={onHide} direction="MORNING" date={DATE} />);
  return { ...utils, onHide };
}

const submitButton = () => screen.getByRole("button", { name: /Seçilenleri ata/ });
const checkbox = (name) => document.getElementById(`sug-${ROWS.find((r) => r.fullName === name).studentId}`);
const listItem = (name) => screen.getByText(name).closest("li");
const routeBox = (name) => screen.getAllByLabelText(`${name} için güzergâh`)[0].closest(".p-dropdown");

/** Açık Dropdown panelinin seçenekleri (Dropdown'ların gizli <select>'leri de "option" rolündedir; onlar hariç). */
async function panelOptions() {
  await waitFor(() => expect(document.querySelector(".p-dropdown-panel")).not.toBeNull());
  return within(document.querySelector(".p-dropdown-panel")).getAllByRole("option", { hidden: true });
}

async function chooseRoute(name, optionRe) {
  fireEvent.click(routeBox(name));
  const option = (await panelOptions()).find((o) => optionRe.test(o.textContent));
  fireEvent.click(option);
}

describe("SuggestionDialog", () => {
  it("yön + tarihle öneri ister; önerisi olanlar listede, olmayanlar gerekçesiyle ayrı", async () => {
    open();
    expect(await screen.findByText("Ada Yılmaz")).toBeInTheDocument();
    expect(assignmentsService.suggestions).toHaveBeenCalledWith({ direction: "MORNING", date: DATE });

    const suggested = screen.getByRole("region", { name: "Önerilen atamalar" });
    expect(within(suggested).getByText("Ada Yılmaz")).toBeInTheDocument();
    expect(within(suggested).getByText("Can Demir")).toBeInTheDocument();
    expect(within(suggested).getByText("Ece Kaya")).toBeInTheDocument();
    expect(within(suggested).queryByText("Deniz Ak")).not.toBeInTheDocument();
    expect(screen.getByText(/Tümünü seç/)).toHaveTextContent("(3 öneri)");

    expect(screen.getByText("Önerisi olmayanlar (1)")).toBeInTheDocument();
    const noBest = screen.getByText("Deniz Ak").closest("li");
    expect(noBest).toHaveTextContent("Adres yok");
    expect(noBest).toHaveTextContent("Okul ve mahalle belirtilmedi");
  });

  it("alt başlık yönün etiketini ve tarihi gösterir", async () => {
    open();
    await screen.findByText("Ada Yılmaz");
    const subtitle = screen.getByText(/itibarıyla/);
    expect(subtitle).toHaveTextContent("21.12.2026 itibarıyla");
    // Hata (üretim): labelOf() nesne döner; SuggestionDialog `.label`/`.short` almadan yazdığı için "[object Object]".
    expect(subtitle).not.toHaveTextContent("[object Object]");
    expect(subtitle).toHaveTextContent(/^Toplama/);
  });

  it("satırda gerekçe, doluluk ve konumsuz öğrencide 'Konum yok' işareti", async () => {
    open();
    await screen.findByText("Ada Yılmaz");
    const ada = listItem("Ada Yılmaz");
    expect(ada).toHaveTextContent("Ege Koleji · Çamlık, Bornova");
    expect(ada).toHaveTextContent("Hat A");
    expect(ada).toHaveTextContent("En yakın durak 350 m · Çamlık kapısı");
    expect(within(ada).getByTitle("Doluluk (atanmış / kapasite)")).toHaveTextContent("Doluluk: 12/16");
    expect(ada).not.toHaveTextContent("Konum yok");

    const can = listItem("Can Demir");
    expect(can).toHaveTextContent("Aynı mahalleden 3 öğrenci");
    expect(can).toHaveTextContent("Konum yok");
    expect(within(can).getByTitle("Doluluk (atanmış / kapasite)")).toHaveTextContent(/^Doluluk: 5$/); // kapasitesiz: yalnız yük
  });

  it("varsayılan: önerisi olan herkes seçili, buton sayıyı gösterir; seçimi kaldırınca azalır", async () => {
    open();
    await screen.findByText("Ada Yılmaz");
    expect(submitButton()).toHaveTextContent("Seçilenleri ata (3)");
    expect(submitButton()).toBeEnabled();
    expect(checkbox("Ada Yılmaz")).toBeChecked();
    expect(checkbox("Can Demir")).toBeChecked();
    expect(checkbox("Ece Kaya")).toBeChecked();
    expect(document.getElementById("sug-all")).toBeChecked();

    fireEvent.click(checkbox("Can Demir"));
    await waitFor(() => expect(submitButton()).toHaveTextContent("Seçilenleri ata (2)"));
    expect(checkbox("Can Demir")).not.toBeChecked();
    expect(document.getElementById("sug-all")).not.toBeChecked();

    // Kısmi seçimdeyken "Tümünü seç" hepsini seçer (3); bir daha tıklanınca hepsini kaldırır (0, buton kapalı).
    fireEvent.click(document.getElementById("sug-all"));
    await waitFor(() => expect(submitButton()).toHaveTextContent("Seçilenleri ata (3)"));
    expect(checkbox("Can Demir")).toBeChecked();
    fireEvent.click(document.getElementById("sug-all"));
    await waitFor(() => expect(submitButton()).toHaveTextContent("Seçilenleri ata (0)"));
    expect(submitButton()).toBeDisabled();
  });

  it("güzergâh listesi best + alternatifler; tek adaylı satırda kapalı", async () => {
    open();
    await screen.findByText("Ada Yılmaz");
    expect(routeBox("Ada Yılmaz")).toHaveTextContent("Hat A");
    expect(routeBox("Ada Yılmaz")).not.toHaveClass("p-disabled");
    expect(routeBox("Can Demir")).toHaveClass("p-disabled");

    fireEvent.click(routeBox("Ece Kaya"));
    const options = await panelOptions();
    expect(options.map((o) => o.textContent)).toEqual([
      expect.stringContaining("Hat A"),
      expect.stringContaining("Hat C"),
      expect.stringContaining("Hat B"),
    ]);
    expect(options[1]).toHaveTextContent("En yakın durak 1,2 km · Park · Doluluk 8/8");
    expect(options[2]).toHaveTextContent("Aynı mahalleden 3 öğrenci · Doluluk 5");
  });

  it("alternatif seçilince satırın doluluğu ve gerekçesi değişir", async () => {
    open();
    await screen.findByText("Ada Yılmaz");
    await chooseRoute("Ada Yılmaz", /Hat B/);
    await waitFor(() => expect(routeBox("Ada Yılmaz")).toHaveTextContent("Hat B"));
    const ada = listItem("Ada Yılmaz");
    expect(ada).toHaveTextContent("Aynı mahalleden 3 öğrenci");
    expect(ada).not.toHaveTextContent("12/16");
  });

  it("uygula: güzergâh başına bir bulk (validFrom = tarih), seçili olmayan gönderilmez", async () => {
    assignmentsService.bulk.mockImplementation(async ({ studentIds }) => ({ doneStudentIds: studentIds, skipped: [] }));
    open();
    await screen.findByText("Ada Yılmaz");
    await chooseRoute("Ece Kaya", /Hat C/);
    fireEvent.click(checkbox("Can Demir"));
    await waitFor(() => expect(submitButton()).toHaveTextContent("(2)"));

    fireEvent.click(submitButton());

    await waitFor(() => expect(assignmentsService.bulk).toHaveBeenCalledTimes(2));
    expect(assignmentsService.bulk).toHaveBeenNthCalledWith(1, { studentIds: [10], routeId: 1, validFrom: DATE });
    expect(assignmentsService.bulk).toHaveBeenNthCalledWith(2, { studentIds: [12], routeId: 3, validFrom: DATE });
    expect(await screen.findByText("2 öğrenci atandı")).toBeInTheDocument();
    expect(toastSuccess).toHaveBeenCalledWith("2 öğrenci atandı", undefined);
  });

  it("aynı güzergâhtaki öğrenciler tek istekte gider", async () => {
    assignmentsService.bulk.mockImplementation(async ({ studentIds }) => ({ doneStudentIds: studentIds, skipped: [] }));
    open();
    await screen.findByText("Ada Yılmaz");
    fireEvent.click(submitButton());

    await waitFor(() => expect(assignmentsService.bulk).toHaveBeenCalledTimes(2));
    expect(assignmentsService.bulk).toHaveBeenNthCalledWith(1, { studentIds: [10, 12], routeId: 1, validFrom: DATE });
    expect(assignmentsService.bulk).toHaveBeenNthCalledWith(2, { studentIds: [11], routeId: 2, validFrom: DATE });
    expect(await screen.findByText("3 öğrenci atandı")).toBeInTheDocument();
  });

  it("bir güzergâhın isteği başarısız olursa öğrencileri atlananlarda gerekçesiyle, diğeri sürer", async () => {
    assignmentsService.bulk.mockImplementation(async ({ routeId, studentIds }) => {
      if (routeId === 1) throw apiError(409, "Güzergâh pasif.");
      return { doneStudentIds: studentIds, skipped: [] };
    });
    open();
    await screen.findByText("Ada Yılmaz");
    fireEvent.click(submitButton());

    await waitFor(() => expect(assignmentsService.bulk).toHaveBeenCalledTimes(2));
    expect(await screen.findByText("1 öğrenci atandı")).toBeInTheDocument();
    expect(screen.getByText("2 öğrenci atlandı")).toBeInTheDocument();
    expect(document.body).toHaveTextContent("Ada Yılmaz: Güzergâh pasif.");
    expect(document.body).toHaveTextContent("Ece Kaya: Güzergâh pasif.");
    expect(document.body).not.toHaveTextContent("Can Demir: Güzergâh pasif.");
    expect(toastSuccess).toHaveBeenCalledWith("1 öğrenci atandı", "2 öğrenci atlandı.");
  });

  it("sunucunun atladıkları da özette (ad satırdan tamamlanır); hiçbiri atanmazsa hata bildirimi", async () => {
    assignmentsService.bulk.mockImplementation(async ({ studentIds }) => ({
      doneStudentIds: [],
      skipped: studentIds.map((studentId) => ({ studentId, reason: "Zaten bu güzergâhta." })),
    }));
    open();
    await screen.findByText("Ada Yılmaz");
    fireEvent.click(submitButton());

    expect(await screen.findByText("3 öğrenci atlandı")).toBeInTheDocument();
    expect(screen.queryByText(/öğrenci atandı/)).not.toBeInTheDocument();
    expect(document.body).toHaveTextContent("Can Demir: Zaten bu güzergâhta.");
    expect(document.body).toHaveTextContent("Ada Yılmaz: Zaten bu güzergâhta.");
    expect(toastError).toHaveBeenCalledWith("Atama yapılamadı", expect.any(String));
    expect(toastSuccess).not.toHaveBeenCalled();
  });

  it("atanmamış öğrenci yoksa boş durum", async () => {
    open([]);
    expect(await screen.findByText("Atanmamış öğrenci yok")).toBeInTheDocument();
    expect(submitButton()).toHaveTextContent("Seçilenleri ata (0)");
    expect(submitButton()).toBeDisabled();
  });

  it("yalnız önerisi olmayanlar varsa bilgi notu ve liste açık", async () => {
    open([ROWS[3]]);
    expect(await screen.findByText("Önerilebilecek öğrenci yok")).toBeInTheDocument();
    expect(screen.getByText("Önerisi olmayanlar (1)").closest("details")).toHaveAttribute("open");
    expect(submitButton()).toBeDisabled();
  });

  it("kapalıyken istek atmaz", () => {
    renderWithClient(<SuggestionDialog visible={false} onHide={vi.fn()} direction="MORNING" date={DATE} />);
    expect(assignmentsService.suggestions).not.toHaveBeenCalled();
  });
});
