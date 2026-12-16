import { z } from "zod";

const TIME_RE = /^\d{2}:\d{2}(:\d{2})?$/;

/**
 * RouteCreateRequest (API §7): name*, direction* (MORNING = Toplama, AFTERNOON = Dağıtım), targetTime (V22,
 * isteğe bağlı "HH:mm": Toplamada okula varış, Dağıtımda okuldan çıkış). Güncelleme + isActive.
 */
export const routeSchema = z.object({
  name: z.string().trim().min(1, "Güzergâh adı zorunludur.").max(150, "Güzergâh adı en fazla 150 karakter olabilir."),
  direction: z.enum(["MORNING", "AFTERNOON"], { message: "Yön seçin." }),
  targetTime: z
    .string()
    .trim()
    .refine((v) => v === "" || TIME_RE.test(v), "Saat SS:DD biçiminde olmalıdır.")
    .default(""),
  isActive: z.boolean(),
});

/** Yöne göre hedef saat etiketi. */
export const targetTimeLabel = (direction) => (direction === "AFTERNOON" ? "Okuldan çıkış saati" : "Okula varış saati");

const coord = (min, max, label) =>
  z
    .string()
    .trim()
    .refine((v) => v === "" || (!Number.isNaN(Number(v.replace(",", "."))) && Math.abs(Number(v.replace(",", "."))) <= max && Number(v.replace(",", ".")) >= min), `${label} geçersiz.`)
    .default("");

/** StopCreateRequest: name*, sequenceNo* (>0), plannedTime* ("HH:mm"). Sıra no çakışması 409. */
export const stopSchema = z.object({
  name: z.string().trim().min(1, "Durak adı zorunludur.").max(150, "Durak adı en fazla 150 karakter olabilir."),
  sequenceNo: z
    .string()
    .trim()
    .min(1, "Sıra numarası zorunludur.")
    .refine((v) => /^\d+$/.test(v) && Number(v) > 0, "Sıra numarası pozitif bir tam sayı olmalıdır."),
  plannedTime: z
    .string()
    .trim()
    .min(1, "Planlanan saat zorunludur.")
    .refine((v) => TIME_RE.test(v), "Saat SS:DD biçiminde olmalıdır."),
  /** V22: haritadaki konum (ikisi birlikte) ve şoföre tarif notu. */
  latitude: coord(-90, 90, "Enlem"),
  longitude: coord(-180, 180, "Boylam"),
  note: z.string().trim().max(300, "Tarif notu en fazla 300 karakter olabilir.").default(""),
}).superRefine((v, ctx) => {
  if ((v.latitude === "") !== (v.longitude === "")) {
    ctx.addIssue({ code: "custom", path: ["latitude"], message: "Enlem ve boylam birlikte girilmelidir (haritaya tıklayarak seçebilirsiniz)." });
  }
});

/** "Tek durakta birleştir" (V22): ortak durak adı* ve tarif notu. */
export const mergeSchema = z.object({
  name: z.string().trim().min(1, "Durak adı zorunludur.").max(150, "Durak adı en fazla 150 karakter olabilir."),
  note: z.string().trim().max(300, "Tarif notu en fazla 300 karakter olabilir.").default(""),
});

export const toCoord = (v) => (v === "" || v == null ? null : Number(String(v).replace(",", ".")));
