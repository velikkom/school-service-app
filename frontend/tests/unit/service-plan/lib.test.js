import { describe, it, expect } from "vitest";
import {
  WEEKDAYS,
  WORKDAYS,
  formatWeekdays,
  sameWeekdays,
  sortWeekdays,
  toggleWeekday,
  weekdayOfISO,
} from "@/features/service-plan/lib/weekdays";
import {
  cellTitle,
  cellsByDate,
  classifyCell,
  currentMonth,
  dayHeader,
  isMonth,
  isSelectableCell,
  pruneSelection,
  routeDays,
  shiftMonth,
  shortName,
  tripIndex,
  visibleCells,
} from "@/features/service-plan/lib/calendar";
import {
  BULK_KEEP,
  BULK_REMOVE_HOSTESS,
  NO_HOSTESS,
  buildBulkUpdate,
  buildPlanCreate,
  buildPlanPatch,
  planDefaults,
  planPhase,
  planRangeText,
  planToForm,
} from "@/features/service-plan/lib/planForm";
import {
  planResultText,
  summarizeBulk,
  summarizeGenerate,
  summarizeHolidays,
  summarizePlanResult,
} from "@/features/service-plan/lib/results";
import { bulkUpdateSchema, dayTripSchema, holidaySchema, planSchema } from "@/features/service-plan/schemas/servicePlanSchemas";

describe("weekdays", () => {
  it("sabitler: hafta Pazartesi'den, iş günleri Pzt–Cum", () => {
    expect(WEEKDAYS).toHaveLength(7);
    expect(WEEKDAYS[0]).toBe("MONDAY");
    expect(WORKDAYS).toEqual(["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY"]);
  });

  it("sortWeekdays: hafta sırası, tekrar ve bilinmeyen atılır, null güvenli", () => {
    expect(sortWeekdays(["FRIDAY", "MONDAY", "FRIDAY", "FOO"])).toEqual(["MONDAY", "FRIDAY"]);
    expect(sortWeekdays(null)).toEqual([]);
  });

  it("toggleWeekday ekler/çıkarır ve sıralar", () => {
    expect(toggleWeekday(["FRIDAY"], "MONDAY")).toEqual(["MONDAY", "FRIDAY"]);
    expect(toggleWeekday(["MONDAY", "FRIDAY"], "MONDAY")).toEqual(["FRIDAY"]);
    expect(toggleWeekday(undefined, "SUNDAY")).toEqual(["SUNDAY"]);
  });

  it("sameWeekdays sırayı önemsemez", () => {
    expect(sameWeekdays(["FRIDAY", "MONDAY"], ["MONDAY", "FRIDAY"])).toBe(true);
    expect(sameWeekdays(["MONDAY"], ["MONDAY", "FRIDAY"])).toBe(false);
    expect(sameWeekdays([], null)).toBe(true);
  });

  it("formatWeekdays: her gün, ardışık blok, tekil günler, boş", () => {
    expect(formatWeekdays(WEEKDAYS)).toBe("Her gün");
    expect(formatWeekdays(WORKDAYS)).toBe("Pzt–Cum");
    expect(formatWeekdays(["MONDAY", "WEDNESDAY", "FRIDAY"])).toBe("Pzt, Çar, Cum");
    expect(formatWeekdays(["SATURDAY", "MONDAY", "TUESDAY", "WEDNESDAY"])).toBe("Pzt–Çar, Cmt");
    expect(formatWeekdays(["MONDAY", "TUESDAY"])).toBe("Pzt, Sal");
    expect(formatWeekdays([])).toBe("—");
  });

  it("weekdayOfISO", () => {
    expect(weekdayOfISO("2027-01-04")).toBe("MONDAY");
    expect(weekdayOfISO("2027-01-10")).toBe("SUNDAY");
    expect(weekdayOfISO("bozuk")).toBeNull();
  });
});

describe("calendar", () => {
  it("currentMonth Europe/Istanbul'a göre (UTC gece yarısı öncesi ertesi ay olabilir)", () => {
    expect(currentMonth(new Date("2026-12-31T21:30:00Z"))).toBe("2027-01");
    expect(currentMonth(new Date("2026-12-31T20:00:00Z"))).toBe("2026-12");
  });

  it("isMonth / shiftMonth", () => {
    expect(isMonth("2027-01")).toBe(true);
    expect(isMonth("2027-13")).toBe(false);
    expect(isMonth("2027-1")).toBe(false);
    expect(isMonth(null)).toBe(false);
    expect(shiftMonth("2026-12", 1)).toBe("2027-01");
    expect(shiftMonth("2027-01", -1)).toBe("2026-12");
    expect(shiftMonth("2027-03", -14)).toBe("2026-01");
    expect(shiftMonth("bozuk", 1)).toBe("bozuk");
  });

  it("dayHeader: hafta sonu, tatil, eksik weekday için yedek", () => {
    expect(dayHeader({ date: "2027-01-02", weekday: "SATURDAY", holiday: null })).toEqual({
      date: "2027-01-02",
      day: 2,
      weekday: "SATURDAY",
      weekdayShort: "Cmt",
      weekend: true,
      holiday: null,
    });
    const h = dayHeader({ date: "2027-01-01", holiday: { id: 9, name: "Yılbaşı" } });
    expect(h.weekday).toBe("FRIDAY");
    expect(h.weekend).toBe(false);
    expect(h.holiday).toEqual({ id: 9, name: "Yılbaşı" });
  });

  it("cellsByDate (ikili öğretim) ve visibleCells", () => {
    const cells = [
      { date: "2027-01-04", kind: "TRIP", tripId: 1 },
      { date: "2027-01-04", kind: "TRIP", tripId: 2 },
      { date: "2027-01-05", kind: "NONE" },
      { kind: "TRIP" },
      null,
    ];
    const map = cellsByDate(cells);
    expect(map.get("2027-01-04").map((c) => c.tripId)).toEqual([1, 2]);
    expect(map.has("2027-01-05")).toBe(true);
    expect(visibleCells(map.get("2027-01-05"))).toEqual([]);
    expect(visibleCells(undefined)).toEqual([]);
  });

  it("classifyCell: tüm türler", () => {
    expect(classifyCell(null)).toBe("none");
    expect(classifyCell({ kind: "NONE" })).toBe("none");
    expect(classifyCell({ kind: "PROJECTED", servicePlanId: 1 })).toBe("projected");
    expect(classifyCell({ kind: "TRIP", status: "CANCELLED", servicePlanId: 1, manuallyModified: true })).toBe("cancelled");
    expect(classifyCell({ kind: "TRIP", status: "PLANNED", servicePlanId: null })).toBe("manual");
    expect(classifyCell({ kind: "TRIP", status: "PLANNED", servicePlanId: 1, manuallyModified: true })).toBe("modified");
    expect(classifyCell({ kind: "TRIP", status: "PLANNED", servicePlanId: 1, manuallyModified: false })).toBe("plan");
  });

  it("isSelectableCell yalnız PLANNED gerçek sefer", () => {
    expect(isSelectableCell({ kind: "TRIP", tripId: 1, status: "PLANNED" })).toBe(true);
    expect(isSelectableCell({ kind: "TRIP", tripId: 1, status: "IN_PROGRESS" })).toBe(false);
    expect(isSelectableCell({ kind: "TRIP", tripId: 1, status: "CANCELLED" })).toBe(false);
    expect(isSelectableCell({ kind: "PROJECTED", tripId: null })).toBe(false);
    expect(isSelectableCell(null)).toBe(false);
  });

  it("shortName", () => {
    expect(shortName("Emre Çelik")).toBe("Emre Ç.");
    expect(shortName("Ali Rıza İnce")).toBe("Ali İ.");
    expect(shortName("Emre")).toBe("Emre");
    expect(shortName("  ")).toBe("");
    expect(shortName(null)).toBe("");
  });

  it("cellTitle: boş gün ve dolu hücre metni", () => {
    expect(cellTitle({ date: "2027-01-05", kind: "NONE" }, "Buca")).toBe("Buca · 2027-01-05: Sefer yok");
    const t = cellTitle(
      {
        date: "2027-01-04",
        kind: "TRIP",
        status: "PLANNED",
        servicePlanId: 1,
        plannedStartTime: "07:00:00",
        driverFullName: "Emre Çelik",
        vehiclePlate: "35 ABC 123",
        hostessFullName: null,
      },
      "Buca"
    );
    expect(t).toBe("Buca · 2027-01-04: Plandan oluşturuldu, çıkış 07:00, şoför Emre Çelik, araç 35 ABC 123, hostes yok");
  });

  const CAL = {
    days: [
      { date: "2027-01-04", weekday: "MONDAY", holiday: null },
      { date: "2027-01-05", weekday: "TUESDAY", holiday: null },
    ],
    routes: [
      {
        routeId: 1,
        routeName: "Buca",
        direction: "MORNING",
        cells: [
          { date: "2027-01-04", kind: "TRIP", tripId: 11, status: "PLANNED" },
          { date: "2027-01-05", kind: "TRIP", tripId: 12, status: "CANCELLED" },
        ],
      },
      {
        routeId: 2,
        routeName: "Bornova",
        direction: "AFTERNOON",
        cells: [
          { date: "2027-01-04", kind: "TRIP", tripId: 21, status: "PLANNED" },
          { date: "2027-01-05", kind: "NONE", tripId: null },
        ],
      },
    ],
  };

  it("routeDays: günler + görünür hücreler", () => {
    const days = routeDays(CAL.days, CAL.routes[1]);
    expect(days.map((d) => d.cells.length)).toEqual([1, 0]);
    expect(days[0].weekdayShort).toBe("Pzt");
  });

  it("pruneSelection seçilemeyen/kaybolan seferleri atar", () => {
    expect(pruneSelection([11, 12, 21, 99], CAL)).toEqual([11, 21]);
    expect(pruneSelection([11], undefined)).toEqual([]);
  });

  it("tripIndex", () => {
    const index = tripIndex(CAL);
    expect(index.get(21)).toEqual({ routeName: "Bornova", direction: "AFTERNOON", date: "2027-01-04" });
    expect(index.has(null)).toBe(false);
    expect(index.size).toBe(3);
  });
});

describe("planForm", () => {
  const PLAN = {
    id: 5,
    routeId: 1,
    routeName: "Buca",
    vehicleId: 2,
    driverId: 3,
    hostessId: 4,
    plannedStartTime: "07:00:00",
    weekdays: ["FRIDAY", "MONDAY"],
    validFrom: "2027-01-04",
    validTo: "2027-06-30",
  };

  it("planDefaults: Pzt–Cum, bugünden, hostes yok", () => {
    const d = planDefaults("2027-01-06");
    expect(d.weekdays).toEqual(WORKDAYS);
    expect(d.validFrom).toBe("2027-01-06");
    expect(d.hostessId).toBe(NO_HOSTESS);
    expect(d.validTo).toBe("");
    d.weekdays.push("SUNDAY");
    expect(WORKDAYS).toHaveLength(5);
  });

  it("planToForm", () => {
    expect(planToForm(PLAN)).toEqual({
      routeId: "1",
      vehicleId: "2",
      driverId: "3",
      hostessId: "4",
      plannedStartTime: "07:00",
      weekdays: ["MONDAY", "FRIDAY"],
      validFrom: "2027-01-04",
      validTo: "2027-06-30",
    });
    expect(planToForm({ ...PLAN, hostessId: null, validTo: null, plannedStartTime: null })).toMatchObject({
      hostessId: NO_HOSTESS,
      validTo: "",
      plannedStartTime: "",
    });
  });

  it("buildPlanCreate: sayılar, sıralı günler, opsiyoneller yalnız doluysa", () => {
    expect(
      buildPlanCreate({
        routeId: "1",
        vehicleId: "2",
        driverId: "3",
        hostessId: "",
        plannedStartTime: "",
        weekdays: ["WEDNESDAY", "MONDAY"],
        validFrom: "2027-01-04",
        validTo: "",
      })
    ).toEqual({ routeId: 1, vehicleId: 2, driverId: 3, weekdays: ["MONDAY", "WEDNESDAY"], validFrom: "2027-01-04" });
    expect(
      buildPlanCreate({
        routeId: "1",
        vehicleId: "2",
        driverId: "3",
        hostessId: "4",
        plannedStartTime: "07:15:00",
        weekdays: WORKDAYS,
        validFrom: "2027-01-04",
        validTo: "2027-06-30",
      })
    ).toMatchObject({ hostessId: 4, plannedStartTime: "07:15", validTo: "2027-06-30" });
  });

  it("buildPlanPatch: değişmeyen form → boş gövde", () => {
    expect(buildPlanPatch(PLAN, planToForm(PLAN))).toEqual({});
  });

  it("buildPlanPatch: yalnız değişenler; hostes kaldırma ve bitiş temizleme bayrakları; routeId yok", () => {
    const v = {
      ...planToForm(PLAN),
      routeId: "99",
      driverId: "7",
      hostessId: NO_HOSTESS,
      weekdays: ["MONDAY", "TUESDAY"],
      validTo: "",
      plannedStartTime: "07:30",
    };
    expect(buildPlanPatch(PLAN, v)).toEqual({
      driverId: 7,
      removeHostess: true,
      plannedStartTime: "07:30",
      weekdays: ["MONDAY", "TUESDAY"],
      clearValidTo: true,
    });
  });

  it("buildPlanPatch: boş saat mevcut saati korur; yeni hostes/araç/başlangıç", () => {
    const v = { ...planToForm(PLAN), plannedStartTime: "", hostessId: "8", vehicleId: "9", validFrom: "2027-02-01" };
    expect(buildPlanPatch(PLAN, v)).toEqual({ hostessId: 8, vehicleId: 9, validFrom: "2027-02-01" });
    const noHostessPlan = { ...PLAN, hostessId: null, validTo: null };
    expect(buildPlanPatch(noHostessPlan, { ...planToForm(noHostessPlan), validTo: "2027-03-01" })).toEqual({
      validTo: "2027-03-01",
    });
  });

  it("buildBulkUpdate", () => {
    expect(buildBulkUpdate([1, 2], { vehicleId: "", driverId: "", hostessId: BULK_KEEP, plannedStartTime: "" })).toBeNull();
    expect(buildBulkUpdate([1], { vehicleId: "3", driverId: "", hostessId: BULK_REMOVE_HOSTESS, plannedStartTime: "" })).toEqual({
      tripIds: [1],
      vehicleId: 3,
      removeHostess: true,
    });
    expect(buildBulkUpdate([1, 2], { driverId: "4", hostessId: "5", plannedStartTime: "07:45:00" })).toEqual({
      tripIds: [1, 2],
      driverId: 4,
      hostessId: 5,
      plannedStartTime: "07:45",
    });
    const ids = [1];
    const body = buildBulkUpdate(ids, { driverId: "4" });
    body.tripIds.push(2);
    expect(ids).toEqual([1]);
  });

  it("planRangeText / planPhase", () => {
    const fmt = (iso) => iso.split("-").reverse().join(".");
    expect(planRangeText(PLAN, fmt)).toBe("04.01.2027 – 30.06.2027");
    expect(planRangeText({ ...PLAN, validTo: null }, fmt)).toBe("04.01.2027 – süresiz");
    expect(planRangeText(null, fmt)).toBe("— – süresiz");
    expect(planPhase(PLAN, "2027-01-04")).toBe("active");
    expect(planPhase(PLAN, "2027-01-03")).toBe("future");
    expect(planPhase(PLAN, "2027-07-01")).toBe("ended");
    expect(planPhase({ ...PLAN, validTo: null }, "2099-01-01")).toBe("active");
  });
});

describe("results", () => {
  it("summarizePlanResult: PATCH yanıtı, düz plan, boş (204)", () => {
    const patch = summarizePlanResult({
      plan: { id: 5 },
      updatedTrips: 7,
      removedTrips: 1,
      createdTrips: 2,
      skipped: [{ planId: 5, date: "2027-01-08", reason: "çakışma" }],
    });
    expect(patch).toMatchObject({ plan: { id: 5 }, hasCounts: true, created: 2, updated: 7, removed: 1 });
    expect(patch.skipped).toHaveLength(1);
    expect(summarizePlanResult({ id: 5, routeId: 1 })).toMatchObject({ plan: { id: 5 }, hasCounts: false, created: 0, skipped: [] });
    expect(summarizePlanResult(undefined)).toMatchObject({ plan: null, hasCounts: false });
    expect(summarizePlanResult({ createdTrips: [1, 2, 3] }).created).toBe(3);
  });

  it("summarizeGenerate / summarizeBulk / summarizeHolidays", () => {
    expect(summarizeGenerate({ created: 4, skipped: [{ planId: 1 }] })).toEqual({ created: 4, skipped: [{ planId: 1 }] });
    expect(summarizeGenerate(null)).toEqual({ created: 0, skipped: [] });
    expect(summarizeBulk({ doneTripIds: [1, 2], skipped: [{ tripId: 3, reason: "x" }] })).toEqual({
      done: 2,
      doneTripIds: [1, 2],
      skipped: [{ tripId: 3, reason: "x" }],
    });
    expect(summarizeBulk(undefined)).toEqual({ done: 0, doneTripIds: [], skipped: [] });
    expect(summarizeHolidays({ created: [{ id: 1 }, { id: 2 }], skippedDates: ["2027-01-01"] })).toEqual({
      created: 2,
      skippedDates: ["2027-01-01"],
    });
    expect(summarizeHolidays({})).toEqual({ created: 0, skippedDates: [] });
  });

  it("planResultText", () => {
    expect(planResultText({ created: 3, updated: 2, removed: 1, skipped: [{}] })).toBe(
      "3 sefer oluşturuldu, 2 sefer güncellendi, 1 sefer kaldırıldı · 1 gün atlandı"
    );
    expect(planResultText({ created: 0, updated: 0, removed: 0, skipped: [] })).toBe("Seferlerde değişiklik olmadı");
  });
});

describe("şemalar", () => {
  const plan = {
    routeId: "1",
    vehicleId: "2",
    driverId: "3",
    hostessId: "",
    plannedStartTime: "",
    weekdays: ["MONDAY"],
    validFrom: "2027-01-04",
    validTo: "",
  };

  it("planSchema", () => {
    expect(planSchema.safeParse(plan).success).toBe(true);
    expect(planSchema.safeParse({ ...plan, weekdays: [] }).success).toBe(false);
    expect(planSchema.safeParse({ ...plan, routeId: "" }).success).toBe(false);
    expect(planSchema.safeParse({ ...plan, validFrom: "" }).success).toBe(false);
    const before = planSchema.safeParse({ ...plan, validTo: "2027-01-03" });
    expect(before.success).toBe(false);
    expect(before.error.issues[0].path).toEqual(["validTo"]);
    expect(planSchema.safeParse({ ...plan, validTo: "2027-01-04" }).success).toBe(true);
    expect(planSchema.safeParse({ ...plan, validTo: "bozuk" }).success).toBe(false);
    expect(planSchema.safeParse({ ...plan, weekdays: ["MONDAY", "FUNDAY"] }).success).toBe(false);
  });

  it("bulkUpdateSchema: en az bir alan (hostes 'değiştirme' sayılmaz)", () => {
    expect(bulkUpdateSchema.safeParse({ vehicleId: "", driverId: "", hostessId: BULK_KEEP, plannedStartTime: "" }).success).toBe(false);
    expect(bulkUpdateSchema.safeParse({ hostessId: BULK_REMOVE_HOSTESS }).success).toBe(true);
    expect(bulkUpdateSchema.safeParse({ plannedStartTime: "07:30" }).success).toBe(true);
    expect(bulkUpdateSchema.safeParse({ driverId: "3", hostessId: BULK_KEEP }).success).toBe(true);
  });

  it("holidaySchema: tek gün, aralık, ters aralık, 60 gün sınırı, ad", () => {
    expect(holidaySchema.safeParse({ from: "2027-01-01", to: "", name: "Yılbaşı" }).success).toBe(true);
    expect(holidaySchema.safeParse({ from: "2027-01-01", name: "Yılbaşı" }).success).toBe(true);
    expect(holidaySchema.safeParse({ from: "2027-01-10", to: "2027-01-09", name: "Ters" }).success).toBe(false);
    expect(holidaySchema.safeParse({ from: "2027-01-01", to: "2027-03-01", name: "60 gün" }).success).toBe(true);
    expect(holidaySchema.safeParse({ from: "2027-01-01", to: "2027-03-02", name: "61 gün" }).success).toBe(false);
    expect(holidaySchema.safeParse({ from: "2027-01-01", name: "   " }).success).toBe(false);
    expect(holidaySchema.safeParse({ from: "2027-01-01", name: "x".repeat(101) }).success).toBe(false);
    expect(holidaySchema.safeParse({ from: "", name: "Ad" }).success).toBe(false);
    expect(holidaySchema.safeParse({ from: "2027-01-01", to: "bozuk", name: "Ad" }).success).toBe(false);
  });

  it("dayTripSchema", () => {
    expect(dayTripSchema.safeParse({ vehicleId: "1", driverId: "2", hostessId: "", plannedStartTime: "" }).success).toBe(true);
    expect(dayTripSchema.safeParse({ vehicleId: "", driverId: "2" }).success).toBe(false);
  });
});
