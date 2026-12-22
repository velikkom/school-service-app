import { describe, it, expect, vi, beforeEach } from "vitest";

vi.mock("@/lib/http/client", () => ({ http: { get: vi.fn() } }));
vi.mock("@/lib/http/download", () => ({ downloadFile: vi.fn() }));

import { http } from "@/lib/http/client";
import { downloadFile } from "@/lib/http/download";
import {
  normalizeAttendance,
  normalizeMonthlySummary,
  normalizeOccupancy,
  normalizePunctuality,
} from "@/features/reports/service/reportsMapping";
import { reportsService } from "@/features/reports/service/reportsService";

describe("normalizeAttendance", () => {
  it("sözleşme alanlarını korur", () => {
    const api = {
      from: "2026-12-01",
      to: "2026-12-22",
      totals: { students: 2, trips: 5, boarded: 3, absent: 1, noRecord: 1, attendanceRate: 0.6 },
      rows: [{ studentId: 7, fullName: "Ali", schoolName: "Okul", routeNames: ["H1", "H2"], trips: 3, boarded: 2, absent: 1, noRecord: 0, absenceRate: 0.3333 }],
    };
    expect(normalizeAttendance(api)).toEqual(api);
  });

  it("eksik/bozuk alanlar güvenli varsayılana düşer", () => {
    expect(normalizeAttendance(null)).toEqual({
      from: undefined,
      to: undefined,
      totals: { students: 0, trips: 0, boarded: 0, absent: 0, noRecord: 0, attendanceRate: null },
      rows: [],
    });
    const n = normalizeAttendance({ totals: [], rows: [{ studentId: 1, routeNames: "x" }, null] });
    expect(n.totals.students).toBe(0);
    expect(n.rows[0]).toEqual({
      studentId: 1,
      fullName: "",
      schoolName: null,
      routeNames: [],
      trips: 0,
      boarded: 0,
      absent: 0,
      noRecord: 0,
      absenceRate: 0,
    });
    expect(n.rows[1].fullName).toBe("");
  });

  it("0 değerleri korunur (?? ile, || değil)", () => {
    const n = normalizeAttendance({ totals: { attendanceRate: 0 }, rows: [{ studentId: 1, absenceRate: 0 }] });
    expect(n.totals.attendanceRate).toBe(0);
    expect(n.rows[0].absenceRate).toBe(0);
  });
});

describe("normalizePunctuality", () => {
  it("özet, kırılımlar, seferler ve truncated", () => {
    const n = normalizePunctuality({
      from: "2026-12-01",
      to: "2026-12-22",
      summary: { totalTrips: 9, startedCount: 6, cancelledCount: 2, notStartedCount: 1, onTimeCount: 3, lateCount: 2, avgDelayMinutes: 10 },
      byRoute: [{ routeId: 1, routeName: "PA", trips: 6, started: 3, cancelled: 2, onTime: 2, late: 1, avgDelayMinutes: 15.7 }],
      byDriver: [{ driverId: 4, driverName: "Ahmet", trips: 5 }],
      trips: [{ tripId: 11, businessDate: "2026-12-01", routeName: "PA", direction: "MORNING", driverName: "Ahmet", plannedStartTime: "07:30", startedTime: "07:32", delayMinutes: 2, status: "COMPLETED" }],
      truncated: true,
    });
    expect(n.summary).toEqual({ totalTrips: 9, startedCount: 6, cancelledCount: 2, notStartedCount: 1, onTimeCount: 3, lateCount: 2, avgDelayMinutes: 10 });
    expect(n.byRoute[0]).toEqual({ routeId: 1, routeName: "PA", trips: 6, started: 3, cancelled: 2, onTime: 2, late: 1, avgDelayMinutes: 15.7 });
    expect(n.byDriver[0]).toEqual({ driverId: 4, driverName: "Ahmet", trips: 5, started: 0, cancelled: 0, onTime: 0, late: 0, avgDelayMinutes: null });
    expect(n.trips[0].delayMinutes).toBe(2);
    expect(n.truncated).toBe(true);
  });

  it("negatif ve 0 gecikme korunur, eksikler null; truncated yalnız true ise true", () => {
    const n = normalizePunctuality({ trips: [{ tripId: 1, delayMinutes: -3 }, { tripId: 2, delayMinutes: 0 }, { tripId: 3 }], truncated: "true" });
    expect(n.trips.map((t) => t.delayMinutes)).toEqual([-3, 0, null]);
    expect(n.trips[2]).toMatchObject({ businessDate: null, routeName: "", direction: null, driverName: null, plannedStartTime: null, startedTime: null, status: null });
    expect(n.truncated).toBe(false);
    expect(normalizePunctuality(undefined).summary.avgDelayMinutes).toBeNull();
    expect(normalizePunctuality(undefined).byRoute).toEqual([]);
  });
});

describe("normalizeOccupancy", () => {
  it("null kapasite/oran/ortalama korunur", () => {
    const n = normalizeOccupancy({
      from: "2026-12-01",
      to: "2026-12-22",
      routes: [
        { routeId: 1, routeName: "OA", direction: "AFTERNOON", assigned: 3, capacity: 2, loadPercent: 150, trips: 0, avgBoarded: null, maxBoarded: null },
        { routeId: 2 },
      ],
    });
    expect(n.routes[0]).toEqual({ routeId: 1, routeName: "OA", direction: "AFTERNOON", assigned: 3, capacity: 2, loadPercent: 150, trips: 0, avgBoarded: null, maxBoarded: null });
    expect(n.routes[1]).toEqual({ routeId: 2, routeName: "", direction: null, assigned: 0, capacity: null, loadPercent: null, trips: 0, avgBoarded: null, maxBoarded: null });
    expect(normalizeOccupancy({ routes: "x" }).routes).toEqual([]);
  });
});

describe("normalizeMonthlySummary", () => {
  it("para metinleri ve en çok devamsızlık satırları", () => {
    const n = normalizeMonthlySummary({
      month: "2026-12",
      operations: { totalTrips: 5, completed: 2, cancelled: 1, onTime: 2, late: 1, avgDelayMinutes: 4, boarded: 7, absent: 9, attendanceRate: 0.3333 },
      finance: { charged: "1250.50", collected: "500.25", byMethod: [{ method: "CASH", amount: "400.00" }, { method: "CARD" }], receivableTotal: "-12.30" },
      topAbsentees: [{ studentId: 3, fullName: "Ahu", absent: 3, trips: 3, absenceRate: 1 }],
    });
    expect(n.month).toBe("2026-12");
    expect(n.operations).toEqual({ totalTrips: 5, completed: 2, cancelled: 1, onTime: 2, late: 1, avgDelayMinutes: 4, boarded: 7, absent: 9, attendanceRate: 0.3333 });
    expect(n.finance).toEqual({
      charged: "1250.50",
      collected: "500.25",
      byMethod: [{ method: "CASH", amount: "400.00" }, { method: "CARD", amount: "0.00" }],
      receivableTotal: "-12.30",
    });
    expect(n.topAbsentees[0]).toMatchObject({ studentId: 3, fullName: "Ahu", absent: 3, routeNames: [], noRecord: 0 });
  });

  it("boş yanıt", () => {
    const n = normalizeMonthlySummary({});
    expect(n.operations.avgDelayMinutes).toBeNull();
    expect(n.operations.attendanceRate).toBeNull();
    expect(n.finance).toEqual({ charged: "0.00", collected: "0.00", byMethod: [], receivableTotal: "0.00" });
    expect(n.topAbsentees).toEqual([]);
  });
});

describe("reportsService (§31 yolları)", () => {
  beforeEach(() => vi.clearAllMocks());

  it("JSON uçları doğru yolu çağırır ve normalize eder", async () => {
    http.get.mockResolvedValue({ totals: { students: 1 }, rows: [] });
    const r = await reportsService.attendance({ from: "2026-12-01", to: "2026-12-22", schoolId: "", routeId: "5" });
    expect(http.get).toHaveBeenCalledWith("/reports/attendance?from=2026-12-01&to=2026-12-22&routeId=5");
    expect(r.totals.trips).toBe(0);

    http.get.mockResolvedValue({});
    await reportsService.punctuality({ from: "2026-12-01", to: "2026-12-22", driverId: "2" });
    expect(http.get).toHaveBeenLastCalledWith("/reports/punctuality?from=2026-12-01&to=2026-12-22&driverId=2");
    await reportsService.occupancy({ from: "2026-12-01", to: "2026-12-22" });
    expect(http.get).toHaveBeenLastCalledWith("/reports/occupancy?from=2026-12-01&to=2026-12-22");
    const m = await reportsService.monthlySummary("2026-12");
    expect(http.get).toHaveBeenLastCalledWith("/reports/monthly-summary?month=2026-12");
    expect(m.finance.charged).toBe("0.00");
  });

  it("exportCsv format=csv ile indirir, yedek dosya adı verir", async () => {
    downloadFile.mockResolvedValue("rapor-aylik-2026-12.csv");
    await expect(reportsService.exportCsv("monthly", { month: "2026-12" })).resolves.toBe("rapor-aylik-2026-12.csv");
    expect(downloadFile).toHaveBeenCalledWith("/reports/monthly-summary?month=2026-12&format=csv", "rapor-aylik-2026-12.csv");

    await reportsService.exportCsv("occupancy", { from: "2026-12-01", to: "2026-12-22", routeId: "" });
    expect(downloadFile).toHaveBeenLastCalledWith(
      "/reports/occupancy?from=2026-12-01&to=2026-12-22&format=csv",
      "rapor-doluluk-2026-12-01_2026-12-22.csv"
    );
  });
});
