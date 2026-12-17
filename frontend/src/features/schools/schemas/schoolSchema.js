import { z } from "zod";
import { phoneSchema } from "@/lib/formatting/phone";

const coord = (min, max, label) => z.number({ message: `${label} geçersiz.` }).min(min, `${label} geçersiz.`).max(max, `${label} geçersiz.`).nullable();

/**
 * SchoolCreateRequest (API §20): name* (benzersiz, 409), address?, phone?; V23 latitude/longitude (ikisi birlikte,
 * haritadan seçilir). Güncelleme + isActive; konum kaldırılırsa clearLocation.
 */
export const schoolSchema = z
  .object({
    name: z.string().trim().min(1, "Okul adı zorunludur.").max(200, "Okul adı en fazla 200 karakter olabilir."),
    address: z.string().trim().max(255, "Adres en fazla 255 karakter olabilir."),
    phone: phoneSchema,
    isActive: z.boolean(),
    latitude: coord(-90, 90, "Enlem").default(null),
    longitude: coord(-180, 180, "Boylam").default(null),
  })
  .superRefine((v, ctx) => {
    if ((v.latitude == null) !== (v.longitude == null)) {
      ctx.addIssue({ code: "custom", path: ["latitude"], message: "Enlem ve boylam birlikte olmalıdır (haritaya tıklayarak seçin)." });
    }
  });

export const SCHOOL_DEFAULTS = { name: "", address: "", phone: "", isActive: true, latitude: null, longitude: null };

/** Kayıt → form değerleri. */
export const schoolToForm = (record, phoneFormValue) => ({
  name: record.name ?? "",
  address: record.address ?? "",
  phone: phoneFormValue(record.phone),
  isActive: Boolean(record.isActive),
  latitude: record.latitude ?? null,
  longitude: record.longitude ?? null,
});

/**
 * Form → istek gövdesi. Yeni kayıtta konum yalnız işaretlendiyse gönderilir; düzenlemede konum değiştiyse
 * latitude/longitude, temizlendiyse `clearLocation: true` (V23) gönderilir.
 */
export function schoolToBody(v, record = null) {
  const body = { name: v.name, address: v.address || undefined, phone: v.phone || undefined };
  const located = v.latitude != null && v.longitude != null;
  if (!record) {
    if (located) Object.assign(body, { latitude: v.latitude, longitude: v.longitude });
    return body;
  }
  body.isActive = v.isActive;
  const had = record.latitude != null && record.longitude != null;
  if (located && (!had || record.latitude !== v.latitude || record.longitude !== v.longitude)) {
    Object.assign(body, { latitude: v.latitude, longitude: v.longitude });
  } else if (!located && had) {
    body.clearLocation = true;
  }
  return body;
}
