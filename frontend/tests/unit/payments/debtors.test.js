import { describe, expect, it } from "vitest";
import {
  DEBTORS_PATH,
  DEBTOR_REMINDERS_PATH,
  MAX_REMINDER_BATCH,
  buildDebtorsPath,
  chunkIds,
  debtorsCsvFallbackName,
  mergeReminderResults,
  normalizeDebtors,
  normalizeReminderResult,
  overdueLabel,
  overdueTone,
  overdueToneText,
  parentsText,
  relativeDays,
  skipReasonLabel,
  summarizeReminderResult,
  telHref,
} from "@/features/payments/lib/debtors";

// API §32 borçlu listesi yanıt örneği (tutarlar metin, gecikme null olabilir).
const RAW = {
  asOf: "2026-12-23",
  dueDay: 10,
  totals: { students: 2, balance: "3500.00", overdueAmount: "2500.00" },
  rows: [
    {
      studentId: 11,
      fullName: "Çağla Işık",
      schoolName: "Atatürk İlkokulu",
      parents: [{ parentId: 1, fullName: "Ayşe Işık", phone: "05321234567" }],
      balance: "2500.00",
      overdueAmount: "2500.00",
      unpaidPeriods: ["2026-10", "2026-11", "2026-12"],
      oldestUnpaidPeriod: "2026-10",
      dueDate: "2026-10-10",
      daysOverdue: 74,
      lastReminderAt: "2026-12-22T07:00:00Z",
    },
    {
      studentId: 12,
      fullName: "Deniz Kaya",
      schoolName: null,
      parents: [],
      balance: "1000.00",
      overdueAmount: "0.00",
      unpaidPeriods: ["2027-01"],
      oldestUnpaidPeriod: "2027-01",
      dueDate: "2027-01-10",
      daysOverdue: 0,
      lastReminderAt: null,
    },
  ],
};

describe("sabitler", () => {
  it("§32 uç yolları ve parti sınırı", () => {
    expect(DEBTORS_PATH).toBe("/billing/debtors");
    expect(DEBTOR_REMINDERS_PATH).toBe("/billing/debtors/reminders");
    expect(MAX_REMINDER_BATCH).toBe(200);
  });
});

describe("overdueTone / overdueLabel / overdueToneText", () => {
  it.each([
    [null, "none", "Hesaplanmıyor", "son ödeme günü tanımlı değil"],
    [undefined, "none", "Hesaplanmıyor", "son ödeme günü tanımlı değil"],
    ["", "none", "Hesaplanmıyor", "son ödeme günü tanımlı değil"],
    [0, "neutral", "Gecikme yok", "gecikmede değil"],
    [1, "warn", "1 gün", "gecikmede"],
    [15, "warn", "15 gün", "gecikmede"],
    [16, "danger", "16 gün", "uzun süredir gecikmede"],
    ["30", "danger", "30 gün", "uzun süredir gecikmede"],
  ])("%s gün → %s", (days, tone, label, text) => {
    expect(overdueTone(days)).toBe(tone);
    expect(overdueLabel(days)).toBe(label);
    expect(overdueToneText(days)).toBe(text);
  });
});

describe("buildDebtorsPath", () => {
  it("boş parametreler atılır", () => {
    expect(buildDebtorsPath()).toBe("/billing/debtors");
    expect(buildDebtorsPath({ minDaysOverdue: "", schoolId: "", q: "   " })).toBe("/billing/debtors");
  });

  it("minDaysOverdue tam sayıya iner; negatif/geçersiz gönderilmez; q kırpılır; format eklenir", () => {
    expect(buildDebtorsPath({ minDaysOverdue: "16", schoolId: 3, q: "  ışık " })).toBe(
      `/billing/debtors?minDaysOverdue=16&schoolId=3&q=${encodeURIComponent("ışık").replace(/%20/g, "+")}`
    );
    expect(buildDebtorsPath({ minDaysOverdue: 2.7 })).toBe("/billing/debtors?minDaysOverdue=2");
    expect(buildDebtorsPath({ minDaysOverdue: 0 })).toBe("/billing/debtors?minDaysOverdue=0");
    expect(buildDebtorsPath({ minDaysOverdue: -1 })).toBe("/billing/debtors");
    expect(buildDebtorsPath({ minDaysOverdue: "abc" })).toBe("/billing/debtors");
    expect(buildDebtorsPath({ q: "ali" }, "csv")).toBe("/billing/debtors?q=ali&format=csv");
    // Bilinmeyen parametreler sızmaz.
    expect(buildDebtorsPath({ page: 2, foo: "x" })).toBe("/billing/debtors");
  });
});

describe("debtorsCsvFallbackName", () => {
  it("§32 dosya adı", () => {
    expect(debtorsCsvFallbackName("2026-12-23")).toBe("borclu-veliler-2026-12-23.csv");
  });
});

describe("normalizeDebtors", () => {
  it("tam yanıtı korur ve sıralama kopyalarını üretir", () => {
    const data = normalizeDebtors(RAW);
    expect(data.asOf).toBe("2026-12-23");
    expect(data.dueDay).toBe(10);
    expect(data.totals).toEqual({ students: 2, balance: "3500.00", overdueAmount: "2500.00" });
    expect(data.rows).toHaveLength(2);
    const [a, b] = data.rows;
    expect(a).toMatchObject({
      studentId: 11,
      fullName: "Çağla Işık",
      schoolName: "Atatürk İlkokulu",
      parents: [{ parentId: 1, fullName: "Ayşe Işık", phone: "05321234567" }],
      balance: "2500.00",
      overdueAmount: "2500.00",
      unpaidPeriods: ["2026-10", "2026-11", "2026-12"],
      oldestUnpaidPeriod: "2026-10",
      dueDate: "2026-10-10",
      daysOverdue: 74,
      balanceValue: 2500,
      overdueValue: 2500,
      daysValue: 74,
      unpaidCount: 3,
      lastReminderValue: Date.parse("2026-12-22T07:00:00Z"),
    });
    expect(b).toMatchObject({ daysOverdue: 0, daysValue: 0, lastReminderAt: null, lastReminderValue: 0, parents: [] });
  });

  it("dueDay null → null; gecikme null → daysValue -1 (sıralamada en sonda)", () => {
    const data = normalizeDebtors({
      ...RAW,
      dueDay: null,
      rows: [{ ...RAW.rows[0], daysOverdue: null, dueDate: null, overdueAmount: "0.00" }],
    });
    expect(data.dueDay).toBeNull();
    expect(data.rows[0].daysOverdue).toBeNull();
    expect(data.rows[0].daysValue).toBe(-1);
    expect(data.rows[0].dueDate).toBeNull();
  });

  it("dueDay 0 kapalı sayılır", () => {
    expect(normalizeDebtors({ dueDay: 0, rows: [] }).dueDay).toBeNull();
  });

  it("eksik alanlar güvenli varsayılan; totals yoksa satırlardan hesaplanır", () => {
    const data = normalizeDebtors({
      rows: [
        { id: 5, studentName: "Eski Ad", balance: "10.50", overdueAmount: "5.25", unpaidPeriods: [null, "2026-11"], parents: [{ id: 9, name: "Veli" }] },
        { studentId: 6, balance: 4 },
      ],
    });
    expect(data.asOf).toBeNull();
    expect(data.totals).toEqual({ students: 2, balance: "14.50", overdueAmount: "5.25" });
    expect(data.rows[0]).toMatchObject({
      studentId: 5,
      fullName: "Eski Ad",
      unpaidPeriods: ["2026-11"],
      oldestUnpaidPeriod: "2026-11",
      parents: [{ parentId: 9, fullName: "Veli", phone: null }],
    });
    expect(data.rows[1]).toMatchObject({ overdueAmount: "0.00", unpaidPeriods: [], oldestUnpaidPeriod: null, schoolName: null });
  });

  it("boş/bozuk yanıt", () => {
    expect(normalizeDebtors(null)).toEqual({ asOf: null, dueDay: null, totals: { students: 0, balance: "0.00", overdueAmount: "0.00" }, rows: [] });
    expect(normalizeDebtors([RAW.rows[0]]).rows).toHaveLength(1);
  });
});

describe("normalizeReminderResult / mergeReminderResults", () => {
  it("normalize", () => {
    expect(normalizeReminderResult(null)).toEqual({ sent: [], skipped: [], recipientCount: 0 });
    expect(normalizeReminderResult({ sent: [1], skipped: [{ studentId: 2, reason: "NO_PARENT", extra: 1 }], recipientCount: "3" })).toEqual({
      sent: [1],
      skipped: [{ studentId: 2, reason: "NO_PARENT" }],
      recipientCount: 3,
    });
  });

  it("parça sonuçlarını birleştirir (recipientCount toplanır)", () => {
    expect(
      mergeReminderResults([
        { sent: [1, 2], skipped: [], recipientCount: 2 },
        { sent: [3], skipped: [{ studentId: 4, reason: "NO_DEBT" }], recipientCount: 1 },
      ])
    ).toEqual({ sent: [1, 2, 3], skipped: [{ studentId: 4, reason: "NO_DEBT" }], recipientCount: 3 });
    expect(mergeReminderResults([])).toEqual({ sent: [], skipped: [], recipientCount: 0 });
  });
});

describe("chunkIds", () => {
  it("200'lük parçalar", () => {
    const ids = Array.from({ length: 401 }, (_, i) => i + 1);
    const chunks = chunkIds(ids);
    expect(chunks.map((c) => c.length)).toEqual([200, 200, 1]);
    expect(chunks[2]).toEqual([401]);
    expect(chunkIds([])).toEqual([]);
    expect(chunkIds([1, 2, 3], 2)).toEqual([[1, 2], [3]]);
  });
});

describe("skipReasonLabel", () => {
  it("bilinen ve bilinmeyen nedenler", () => {
    expect(skipReasonLabel("NO_DEBT")).toBe("borcu yok");
    expect(skipReasonLabel("NO_PARENT")).toBe("velisi yok");
    expect(skipReasonLabel("ALREADY_SENT_TODAY")).toBe("bugün zaten hatırlatıldı");
    expect(skipReasonLabel("NOT_FOUND")).toBe("bulunamadı");
    expect(skipReasonLabel("XYZ")).toBe("gönderilemedi");
  });
});

describe("summarizeReminderResult", () => {
  const names = { 1: "Ali Yılmaz", 2: "Ayşe Kaya" };
  const nameOf = (id) => names[id];

  it("tek öğrenci gönderildi", () => {
    expect(summarizeReminderResult({ sent: [1], skipped: [], recipientCount: 2 }, nameOf)).toEqual({
      severity: "success",
      summary: "Hatırlatma gönderildi",
      detail: "Ali Yılmaz · 2 veliye bildirim gitti.",
    });
  });

  it("tek öğrenci atlandı", () => {
    expect(summarizeReminderResult({ sent: [], skipped: [{ studentId: 2, reason: "ALREADY_SENT_TODAY" }], recipientCount: 0 }, nameOf)).toEqual({
      severity: "info",
      summary: "Hatırlatma gönderilmedi",
      detail: "Ayşe Kaya: bugün zaten hatırlatıldı.",
    });
  });

  it("toplu: gönderilen + atlanan nedenleri gruplu", () => {
    const r = summarizeReminderResult(
      {
        sent: [1, 2, 3],
        skipped: [
          { studentId: 4, reason: "NO_PARENT" },
          { studentId: 5, reason: "ALREADY_SENT_TODAY" },
          { studentId: 6, reason: "NO_PARENT" },
        ],
        recipientCount: 4,
      },
      nameOf
    );
    expect(r).toEqual({
      severity: "success",
      summary: "Hatırlatmalar gönderildi",
      detail: "3 öğrenci için 4 veliye gönderildi. 3 atlandı (2 velisi yok, 1 bugün zaten hatırlatıldı).",
    });
  });

  it("toplu: hepsi atlandı → info", () => {
    expect(summarizeReminderResult({ sent: [], skipped: [{ studentId: 1, reason: "NO_DEBT" }, { studentId: 2, reason: "NO_DEBT" }], recipientCount: 0 })).toEqual({
      severity: "info",
      summary: "Hatırlatma gönderilmedi",
      detail: "2 atlandı (2 borcu yok).",
    });
  });

  it("boş sonuç", () => {
    expect(summarizeReminderResult({}).detail).toBe("Gönderilecek öğrenci yok.");
  });

  it("nameOf yoksa tek öğrenci de toplu metinle", () => {
    expect(summarizeReminderResult({ sent: [1], skipped: [], recipientCount: 1 }).detail).toBe("1 öğrenci için 1 veliye gönderildi.");
  });
});

describe("parentsText / telHref", () => {
  it("parentsText", () => {
    expect(parentsText([])).toBe("Veli yok");
    expect(parentsText(null)).toBe("Veli yok");
    expect(parentsText([{ fullName: "Ayşe Yılmaz" }, { fullName: "" }])).toBe("Ayşe Yılmaz, Adsız veli");
  });

  it("telHref yalnız rakam ve baştaki +", () => {
    expect(telHref("0532 123 45 67")).toBe("tel:05321234567");
    expect(telHref("+90 (532) 123-45-67")).toBe("tel:+905321234567");
    expect(telHref("05+32")).toBe("tel:0532");
    expect(telHref("")).toBeNull();
    expect(telHref(null)).toBeNull();
    expect(telHref("yok")).toBeNull();
  });
});

describe("relativeDays", () => {
  const toIsoDay = (v) => v.slice(0, 10);
  it("bugün / dün / N gün önce", () => {
    expect(relativeDays("2026-12-23T07:00:00Z", "2026-12-23", toIsoDay)).toBe("bugün");
    expect(relativeDays("2026-12-22T07:00:00Z", "2026-12-23", toIsoDay)).toBe("dün");
    expect(relativeDays("2026-12-13T07:00:00Z", "2026-12-23", toIsoDay)).toBe("10 gün önce");
    // Gelecekteki zaman (saat farkı) "bugün" sayılır.
    expect(relativeDays("2026-12-24T07:00:00Z", "2026-12-23", toIsoDay)).toBe("bugün");
  });

  it("eksik girdiler → null", () => {
    expect(relativeDays(null, "2026-12-23", toIsoDay)).toBeNull();
    expect(relativeDays("2026-12-23T07:00:00Z", null, toIsoDay)).toBeNull();
    expect(relativeDays("2026-12-23T07:00:00Z", "2026-12-23", null)).toBeNull();
    expect(relativeDays("x", "2026-12-23", () => null)).toBeNull();
  });
});
