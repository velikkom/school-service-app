import { z } from "zod";

/** Plaka: boşluklar tekleştirilir, büyük harf (Türkçe). Sunucu da normalize eder; benzersizdir (409). */
export function normalizePlate(v) {
  return String(v ?? "")
    .trim()
    .replace(/\s+/g, " ")
    .toLocaleUpperCase("tr");
}

export const RENTED = "RENTED_WITH_DRIVER";

/**
 * VehicleCreateRequest (API ref §5): plate*, capacity* (>0 tam sayı), model?, ownershipType (COMPANY |
 * RENTED_WITH_DRIVER), assignedDriverId? — şoförüyle kiralık araçta şoför zorunlu. Güncelleme + isActive.
 */
export const vehicleSchema = z
  .object({
    plate: z
      .string()
      .trim()
      .min(1, "Plaka zorunludur.")
      .max(20, "Plaka en fazla 20 karakter olabilir.")
      .refine((v) => /^[0-9A-Za-zÇĞİÖŞÜçğıöşü ]+$/.test(v), "Plaka yalnızca harf, rakam ve boşluk içerebilir."),
    capacity: z
      .string()
      .trim()
      .min(1, "Kapasite zorunludur.")
      .refine((v) => /^\d+$/.test(v) && Number(v) > 0, "Kapasite pozitif bir tam sayı olmalıdır."),
    model: z.string().trim().max(100, "Model en fazla 100 karakter olabilir."),
    isActive: z.boolean(),
    ownershipType: z.enum(["COMPANY", RENTED]).default("COMPANY"),
    /** Sabit şoför (Driver id, string); "" = atanmamış. */
    assignedDriverId: z.string().default(""),
  })
  .superRefine((v, ctx) => {
    if (v.ownershipType === RENTED && !v.assignedDriverId) {
      ctx.addIssue({ code: "custom", path: ["assignedDriverId"], message: "Şoförüyle kiralık araçta şoför zorunludur." });
    }
  });

export const VEHICLE_DEFAULTS = { plate: "", capacity: "", model: "", isActive: true, ownershipType: "COMPANY", assignedDriverId: "" };

/** Form değerinden sabit şoför alanlarını üretir: yeni kayıtta yalnız seçiliyse, düzenlemede yalnız değiştiyse. */
export function assignedDriverBody(value, current) {
  const next = value || "";
  const prev = current == null ? "" : String(current);
  if (next === prev) return {};
  return next ? { assignedDriverId: Number(next) } : { removeAssignedDriver: true };
}
