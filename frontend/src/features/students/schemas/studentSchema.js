import { z } from "zod";
import { phoneSchema } from "@/lib/formatting/phone";

const coord = (min, max, label) => z.number({ message: `${label} geçersiz.` }).min(min, `${label} geçersiz.`).max(max, `${label} geçersiz.`).nullable();

/** StudentCreate/UpdateRequest (API ref §4.4): fullName*, birthDate*, tcNo? (11 hane), schoolId?, grade?,
 * V20: city?, district?, neighborhood?, addressLine? — ev adresi öğrencinin servis durağıdır.
 * V24 (Sprint 7): latitude/longitude — evin konumu, haritadan seçilir, ikisi birlikte. */
export const studentSchema = z
  .object({
    fullName: z.string().trim().min(1, "Ad soyad zorunludur.").max(150, "Ad soyad en fazla 150 karakter olabilir."),
    birthDate: z
      .string()
      .trim()
      .min(1, "Doğum tarihi zorunludur.")
      .refine((v) => /^\d{4}-\d{2}-\d{2}$/.test(v), "Geçerli bir tarih girin."),
    tcNo: z
      .string()
      .trim()
      .refine((v) => v === "" || /^\d{11}$/.test(v), "T.C. kimlik numarası 11 haneli olmalıdır."),
    schoolId: z.string(),
    grade: z.string().trim().max(50, "Sınıf en fazla 50 karakter olabilir."),
    city: z.string().trim().max(100, "İl en fazla 100 karakter olabilir.").optional(),
    district: z.string().trim().max(100, "İlçe en fazla 100 karakter olabilir.").optional(),
    neighborhood: z.string().trim().max(100, "Mahalle en fazla 100 karakter olabilir.").optional(),
    addressLine: z.string().trim().max(300, "Adres en fazla 300 karakter olabilir.").optional(),
    latitude: coord(-90, 90, "Enlem").default(null),
    longitude: coord(-180, 180, "Boylam").default(null),
  })
  .superRefine((v, ctx) => {
    if ((v.latitude == null) !== (v.longitude == null)) {
      ctx.addIssue({ code: "custom", path: ["latitude"], message: "Enlem ve boylam birlikte olmalıdır (haritaya tıklayarak seçin)." });
    }
  });

export const STUDENT_DEFAULTS = {
  fullName: "",
  birthDate: "",
  tcNo: "",
  schoolId: "",
  grade: "",
  city: "",
  district: "",
  neighborhood: "",
  addressLine: "",
  latitude: null,
  longitude: null,
};

export function studentToForm(s) {
  if (!s) return STUDENT_DEFAULTS;
  return {
    fullName: s.fullName ?? "",
    birthDate: s.birthDate ?? "",
    tcNo: s.tcNo ?? "",
    schoolId: s.schoolId != null ? String(s.schoolId) : "",
    grade: s.grade ?? "",
    city: s.city ?? "",
    district: s.district ?? "",
    neighborhood: s.neighborhood ?? "",
    addressLine: s.addressLine ?? "",
    latitude: s.latitude ?? null,
    longitude: s.longitude ?? null,
  };
}

/**
 * Form → istek gövdesi. Yeni kayıtta evin konumu yalnız işaretlendiyse gönderilir; düzenlemede (`record` verilince)
 * konum değiştiyse latitude/longitude, temizlendiyse `clearLocation: true` (V24) gönderilir.
 */
export function studentToBody(v, record = null) {
  const body = {
    fullName: v.fullName.trim(),
    birthDate: v.birthDate,
    tcNo: v.tcNo || undefined,
    schoolId: v.schoolId ? Number(v.schoolId) : undefined,
    grade: v.grade || undefined,
    // Boş adres alanı gönderilmez (PATCH: null = değişmez).
    city: v.city?.trim() || undefined,
    district: v.district?.trim() || undefined,
    neighborhood: v.neighborhood?.trim() || undefined,
    addressLine: v.addressLine?.trim() || undefined,
  };
  const located = v.latitude != null && v.longitude != null;
  const had = record != null && record.latitude != null && record.longitude != null;
  if (located && (!had || record.latitude !== v.latitude || record.longitude !== v.longitude)) {
    Object.assign(body, { latitude: v.latitude, longitude: v.longitude });
  } else if (!located && had) {
    body.clearLocation = true;
  }
  return body;
}

/** Veli–öğrenci bağı yakınlık seçenekleri ortak etiketlerden gelir. */
export { RELATION_OPTIONS, relationLabel } from "@/lib/formatting/labels";

/** POST /parent-student-links: parentId*, studentId*, relationType*. Tekrar eden çift 409. */
export const linkSchema = z.object({
  parentId: z.string().min(1, "Veli seçin."),
  studentId: z.string().min(1, "Öğrenci seçin."),
  relationType: z.string().trim().min(1, "Yakınlık seçin."),
});

/**
 * Sprint 3 — STUDENT hesabı bağlama (API §3 "Öğrenci hesabı bağı"). accountMode "new": önce
 * POST /users (role=STUDENT), ardından PUT /students/{id}/account.
 */
export const studentAccountSchema = z
  .object({
      accountMode: z.enum(["existing", "new"]),
      userId: z.string(),
      fullName: z.string().trim(),
      email: z.string().trim(),
      phone: phoneSchema,
  })
  .superRefine((v, ctx) => {
    if (v.accountMode === "existing" && !v.userId) ctx.addIssue({ code: "custom", path: ["userId"], message: "Öğrenci hesabı seçin." });
    if (v.accountMode === "new") {
      if (!v.fullName) ctx.addIssue({ code: "custom", path: ["fullName"], message: "Ad soyad zorunludur." });
      if (!v.email) ctx.addIssue({ code: "custom", path: ["email"], message: "E-posta zorunludur." });
      else if (!z.email().safeParse(v.email).success) ctx.addIssue({ code: "custom", path: ["email"], message: "Geçerli bir e-posta adresi girin." });
    }
  });
