import { http } from "@/lib/http/client";
import { downloadFile } from "@/lib/http/download";
import { toQueryString as qs } from "@/lib/http/queryString";
import { buildReportPath, csvFallbackName } from "@/features/reports/lib/reportUtils";
import {
  normalizeAttendance,
  normalizeMonthlySummary,
  normalizeOccupancy,
  normalizePunctuality,
} from "@/features/reports/service/reportsMapping";

/** Raporlar (API §14 + §31) — sadece ADMIN. §31 yanıtları `reportsMapping` ile tek noktada normalize edilir. */
export const reportsService = {
  dailySummary: (date) => http.get(`/reports/operations/daily-summary${qs({ date })}`),
  collections: (from, to) => http.get(`/reports/finance/collections${qs({ from, to })}`),
  receivables: () => http.get("/reports/finance/receivables"),

  attendance: async (params) => normalizeAttendance(await http.get(buildReportPath("attendance", params))),
  punctuality: async (params) => normalizePunctuality(await http.get(buildReportPath("punctuality", params))),
  occupancy: async (params) => normalizeOccupancy(await http.get(buildReportPath("occupancy", params))),
  monthlySummary: async (month) => normalizeMonthlySummary(await http.get(buildReportPath("monthly", { month }))),

  /** Aynı uç `format=csv` ile; tarayıcı indirmesini başlatır, hata `ApiError` olarak fırlar. */
  exportCsv: (kind, params) => downloadFile(buildReportPath(kind, params, "csv"), csvFallbackName(kind, params)),
};
