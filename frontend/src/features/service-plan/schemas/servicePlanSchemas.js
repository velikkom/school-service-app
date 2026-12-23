import { z } from "zod";
import { WEEKDAYS } from "@/features/service-plan/lib/weekdays";

const ISO = /^\d{4}-\d{2}-\d{2}$/;
const id = (msg) => z.string().min(1, msg);

export const planSchema = z
  .object({
    routeId: id("Güzergâh seçin."),
    vehicleId: id("Araç seçin."),
    driverId: id("Şoför seçin."),
    hostessId: z.string().optional(),
    plannedStartTime: z.string().optional(),
    weekdays: z.array(z.enum(WEEKDAYS)).min(1, "En az bir gün seçin."),
    validFrom: z.string().regex(ISO, "Başlangıç tarihi seçin."),
    validTo: z.string().optional(),
  })
  .superRefine((v, ctx) => {
    if (v.validTo && !ISO.test(v.validTo)) ctx.addIssue({ code: "custom", path: ["validTo"], message: "Geçerli bir tarih seçin." });
    else if (v.validTo && v.validTo < v.validFrom) {
      ctx.addIssue({ code: "custom", path: ["validTo"], message: "Bitiş, başlangıçtan önce olamaz." });
    }
  });

export const bulkUpdateSchema = z
  .object({
    vehicleId: z.string().optional(),
    driverId: z.string().optional(),
    hostessId: z.string().optional(),
    plannedStartTime: z.string().optional(),
  })
  .superRefine((v, ctx) => {
    const hostessChange = v.hostessId && v.hostessId !== "__keep__";
    if (!v.vehicleId && !v.driverId && !hostessChange && !v.plannedStartTime) {
      ctx.addIssue({ code: "custom", path: ["vehicleId"], message: "Değiştirilecek en az bir alan seçin." });
    }
  });

/** Gün farkı (dahil): 2027-01-01..2027-01-01 → 1. */
const spanDays = (from, to) => Math.round((Date.parse(`${to}T12:00:00Z`) - Date.parse(`${from}T12:00:00Z`)) / 86_400_000) + 1;

export const holidaySchema = z
  .object({
    from: z.string().regex(ISO, "Tarih seçin."),
    to: z.string().optional(),
    name: z.string().trim().min(1, "Ad zorunludur.").max(100, "En fazla 100 karakter."),
  })
  .superRefine((v, ctx) => {
    if (!v.to) return;
    if (!ISO.test(v.to)) ctx.addIssue({ code: "custom", path: ["to"], message: "Geçerli bir tarih seçin." });
    else if (v.to < v.from) ctx.addIssue({ code: "custom", path: ["to"], message: "Bitiş, başlangıçtan önce olamaz." });
    else if (spanDays(v.from, v.to) > 60) ctx.addIssue({ code: "custom", path: ["to"], message: "En çok 60 gün eklenebilir." });
  });

/** Tek gün değişikliği (PATCH /api/trips/{id}). */
export const dayTripSchema = z.object({
  plannedStartTime: z.string().optional(),
  vehicleId: id("Araç seçin."),
  driverId: id("Şoför seçin."),
  hostessId: z.string().optional(),
});
