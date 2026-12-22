import { describe, it, expect } from "vitest";
import {
  MAX_RANGE_DAYS,
  ON_TIME_THRESHOLD_MINUTES,
  absenceTone,
  barWidth,
  buildReportPath,
  csvFallbackName,
  currentMonth,
  defaultMonthRange,
  delayLabel,
  delayStatus,
  directionText,
  formatDelay,
  formatHm,
  formatNumber,
  formatPercent,
  formatRatio,
  isValidMonth,
  loadTone,
  monthRange,
  occupancySummary,
  onTimeRatio,
  onTimeTone,
  rangeDays,
  validateRange,
} from "@/features/reports/lib/reportUtils";

describe("sabitler (API §31)", () => {
  it("zamanında eşiği 5 dk, en uzun aralık 366 gün", () => {
    expect(ON_TIME_THRESHOLD_MINUTES).toBe(5);
    expect(MAX_RANGE_DAYS).toBe(366);
  });
});

describe("Europe/Istanbul gün/ay sınırı", () => {
  it("2026-12-31T22:30Z İstanbul'da 2027-01-01'dir", () => {
    const now = new Date("2026-12-31T22:30:00Z");
    expect(currentMonth(now)).toBe("2027-01");
    expect(defaultMonthRange(now)).toEqual({ from: "2027-01-01", to: "2027-01-01" });
  });

  it("2026-12-31T20:59Z İstanbul'da hâlâ 2026-12-31'dir", () => {
    const now = new Date("2026-12-31T20:59:00Z");
    expect(currentMonth(now)).toBe("2026-12");
    expect(defaultMonthRange(now)).toEqual({ from: "2026-12-01", to: "2026-12-31" });
  });

  it("varsayılan aralık ayın 1'i → bugün", () => {
    expect(defaultMonthRange(new Date("2026-12-22T09:00:00Z"))).toEqual({ from: "2026-12-01", to: "2026-12-22" });
  });
});

describe("isValidMonth / monthRange", () => {
  it("YYYY-MM ve 01–12 kabul edilir", () => {
    expect(isValidMonth("2026-01")).toBe(true);
    expect(isValidMonth("2026-12")).toBe(true);
    for (const bad of ["2026-00", "2026-13", "2026-1", "26-01", "2026/01", "2026-01-01", "", null, undefined, 202601]) {
      expect(isValidMonth(bad)).toBe(false);
    }
  });

  it("ayın son günü (artık yıl dahil)", () => {
    expect(monthRange("2026-12")).toEqual({ from: "2026-12-01", to: "2026-12-31" });
    expect(monthRange("2027-02")).toEqual({ from: "2027-02-01", to: "2027-02-28" });
    expect(monthRange("2028-02")).toEqual({ from: "2028-02-01", to: "2028-02-29" });
    expect(monthRange("2026-04")).toEqual({ from: "2026-04-01", to: "2026-04-30" });
    expect(monthRange("2026-13")).toBeNull();
  });
});

describe("rangeDays / validateRange", () => {
  it("uçlar dahil gün sayısı", () => {
    expect(rangeDays("2026-12-01", "2026-12-01")).toBe(1);
    expect(rangeDays("2026-12-01", "2026-12-31")).toBe(31);
    expect(rangeDays("2027-01-01", "2028-01-01")).toBe(366);
    expect(rangeDays("2028-01-01", "2028-12-31")).toBe(366);
    // Yaz saati geçişi olmayan Türkiye'de de öğlen sabitlemesi kaymayı önler.
    expect(rangeDays("2026-03-28", "2026-03-30")).toBe(3);
    expect(Number.isNaN(rangeDays("abc", "2026-12-01"))).toBe(true);
  });

  it("eksik, ters, 366'dan uzun ve geçersiz aralık hata verir", () => {
    expect(validateRange("", "2026-12-01")).toBe("Başlangıç ve bitiş tarihi gerekli.");
    expect(validateRange("2026-12-01", null)).toBe("Başlangıç ve bitiş tarihi gerekli.");
    expect(validateRange("2026-12-02", "2026-12-01")).toBe("Başlangıç tarihi bitişten sonra olamaz.");
    expect(validateRange("2026-01-01", "2027-01-02")).toBe("Aralık en çok 366 gün olabilir.");
    expect(validateRange("abc", "2026-12-01")).toBe("Geçerli bir tarih girin.");
    expect(validateRange("2026-13-01", "2026-12-01")).toBe("Geçerli bir tarih girin.");
  });

  it("366 gün ve tek gün geçerli", () => {
    expect(validateRange("2027-01-01", "2028-01-01")).toBeNull();
    expect(validateRange("2026-12-22", "2026-12-22")).toBeNull();
  });
});

describe("buildReportPath / csvFallbackName", () => {
  it("yalnız türün parametreleri, boşlar atılır", () => {
    const params = { from: "2026-12-01", to: "2026-12-22", schoolId: "4", routeId: "", driverId: "9", month: "2026-12" };
    expect(buildReportPath("attendance", params)).toBe("/reports/attendance?from=2026-12-01&to=2026-12-22&schoolId=4");
    expect(buildReportPath("punctuality", params)).toBe("/reports/punctuality?from=2026-12-01&to=2026-12-22&driverId=9");
    expect(buildReportPath("occupancy", { ...params, routeId: 3 })).toBe("/reports/occupancy?from=2026-12-01&to=2026-12-22&routeId=3");
    expect(buildReportPath("monthly", params)).toBe("/reports/monthly-summary?month=2026-12");
  });

  it("format=csv eklenir", () => {
    expect(buildReportPath("monthly", { month: "2026-12" }, "csv")).toBe("/reports/monthly-summary?month=2026-12&format=csv");
    expect(buildReportPath("attendance", { from: "2026-12-01", to: "2026-12-02" }, "csv")).toBe(
      "/reports/attendance?from=2026-12-01&to=2026-12-02&format=csv"
    );
  });

  it("bilinmeyen tür hata fırlatır", () => {
    expect(() => buildReportPath("x", {})).toThrow(/Bilinmeyen rapor türü/);
  });

  it("dosya adları backend adlandırmasıyla aynı", () => {
    const p = { from: "2026-12-01", to: "2026-12-22" };
    expect(csvFallbackName("attendance", p)).toBe("rapor-devam-2026-12-01_2026-12-22.csv");
    expect(csvFallbackName("punctuality", p)).toBe("rapor-dakiklik-2026-12-01_2026-12-22.csv");
    expect(csvFallbackName("occupancy", p)).toBe("rapor-doluluk-2026-12-01_2026-12-22.csv");
    expect(csvFallbackName("monthly", { month: "2026-12" })).toBe("rapor-aylik-2026-12.csv");
  });
});

describe("sayı biçimleri (tr-TR)", () => {
  it("formatNumber", () => {
    expect(formatNumber(12.5)).toBe("12,5");
    expect(formatNumber(12.46)).toBe("12,5");
    expect(formatNumber(3)).toBe("3");
    expect(formatNumber("4.25", 2)).toBe("4,25");
    expect(formatNumber(null)).toBe("—");
    expect(formatNumber("")).toBe("—");
    expect(formatNumber("abc")).toBe("—");
  });

  it("formatRatio (0–1 → yüzde)", () => {
    expect(formatRatio(0.125)).toBe("%12,5");
    expect(formatRatio(0.3333)).toBe("%33,3");
    expect(formatRatio(1)).toBe("%100");
    expect(formatRatio(0)).toBe("%0");
    expect(formatRatio(null)).toBe("—");
  });

  it("formatPercent (100'ü aşabilir)", () => {
    expect(formatPercent(87)).toBe("%87");
    expect(formatPercent(150)).toBe("%150");
    expect(formatPercent(undefined)).toBe("—");
  });

  it("barWidth 0–100'e sıkıştırır", () => {
    expect(barWidth(150)).toBe(100);
    expect(barWidth(-5)).toBe(0);
    expect(barWidth(42)).toBe(42);
    expect(barWidth(null)).toBe(0);
  });
});

describe("tonlar", () => {
  it("loadTone", () => {
    expect(loadTone(null)).toBe("none");
    expect(loadTone(84)).toBe("ok");
    expect(loadTone(85)).toBe("warn");
    expect(loadTone(99)).toBe("warn");
    expect(loadTone(100)).toBe("danger");
    expect(loadTone(150)).toBe("danger");
  });

  it("absenceTone", () => {
    expect(absenceTone(undefined)).toBe("none");
    expect(absenceTone(0.05)).toBe("ok");
    expect(absenceTone(0.1)).toBe("warn");
    expect(absenceTone(0.2)).toBe("danger");
  });

  it("onTimeRatio / onTimeTone", () => {
    expect(onTimeRatio(9, 1)).toBe(0.9);
    expect(onTimeRatio(0, 0)).toBeNull();
    expect(onTimeRatio(null, 2)).toBe(0);
    expect(onTimeTone(0.9)).toBe("ok");
    expect(onTimeTone(0.75)).toBe("warn");
    expect(onTimeTone(0.74)).toBe("danger");
    expect(onTimeTone(null)).toBe("none");
  });
});

describe("gecikme", () => {
  it("delayStatus: ≤5 zamanında (erken dahil), >5 geç", () => {
    expect(delayStatus(5)).toBe("onTime");
    expect(delayStatus(-3)).toBe("onTime");
    expect(delayStatus(6)).toBe("late");
    expect(delayStatus(5.1)).toBe("late");
    expect(delayStatus(null)).toBe("none");
  });

  it("formatDelay / delayLabel", () => {
    expect(formatDelay(7)).toBe("+7 dk");
    expect(formatDelay(-3)).toBe("3 dk erken");
    expect(formatDelay(0)).toBe("0 dk");
    expect(formatDelay(10.25)).toBe("+10,3 dk");
    expect(formatDelay(null)).toBe("—");
    expect(delayLabel(6)).toBe("Geç");
    expect(delayLabel(5)).toBe("Zamanında");
    expect(delayLabel(undefined)).toBe("Hesaplanamadı");
  });

  it("formatHm", () => {
    expect(formatHm("08:05:00")).toBe("08:05");
    expect(formatHm("08:05")).toBe("08:05");
    expect(formatHm(null)).toBe("—");
  });
});

describe("directionText / occupancySummary", () => {
  it("yön kısa etiketi", () => {
    expect(directionText("MORNING")).toBe("Toplama");
    expect(directionText("AFTERNOON")).toBe("Dağıtım");
    expect(directionText(null)).toBe("—");
  });

  it("kapasitesi bilinmeyen güzergâh genel dolulukta sayılmaz", () => {
    const s = occupancySummary([
      { assigned: 12, capacity: 16, loadPercent: 75 },
      { assigned: 3, capacity: 2, loadPercent: 150 },
      { assigned: 17, capacity: 20, loadPercent: 85 },
      { assigned: 5, capacity: null, loadPercent: null },
    ]);
    expect(s).toEqual({ routes: 4, assigned: 37, overall: Math.round((32 / 38) * 100), high: 2, unknown: 1 });
  });

  it("boş liste", () => {
    expect(occupancySummary([])).toEqual({ routes: 0, assigned: 0, overall: null, high: 0, unknown: 0 });
    expect(occupancySummary()).toEqual({ routes: 0, assigned: 0, overall: null, high: 0, unknown: 0 });
  });
});

describe("isValidIsoDate / validateRange taşan tarihler", () => {
  it("takvimde olmayan günleri reddeder", async () => {
    const { isValidIsoDate, validateRange } = await import("@/features/reports/lib/reportUtils");
    expect(isValidIsoDate("2026-02-28")).toBe(true);
    expect(isValidIsoDate("2028-02-29")).toBe(true);
    expect(isValidIsoDate("2026-02-30")).toBe(false);
    expect(isValidIsoDate("2026-13-01")).toBe(false);
    expect(isValidIsoDate("26-02-01")).toBe(false);
    expect(validateRange("2026-02-01", "2026-02-30")).toBe("Geçerli bir tarih girin.");
  });
});
