import { z } from "zod";

const email = z.string().trim().min(1, "E-posta zorunludur.").email("Geçerli bir e-posta adresi girin.");
// Backend PasswordPolicy ile aynı (güvenlik denetimi D-3): en az 10 karakter (Unicode kod noktası), en fazla
// 72 UTF-8 bayt (BCrypt sınırı; Türkçe karakterler 2 bayt sayılır), tek karakter tekrarı olamaz.
export const PASSWORD_HELP = "En az 10 karakter. Türkçe karakterler 2 bayt sayılır, en fazla 72 bayt.";
const utf8Bytes = (s) => new TextEncoder().encode(s).length;
const newPassword = z
  .string()
  .refine((v) => Array.from(v).length >= 10, "Şifre en az 10 karakter olmalıdır.")
  .refine((v) => utf8Bytes(v) <= 72, "Şifre en fazla 72 bayt olabilir (Türkçe karakterler 2 bayt sayılır).")
  .refine((v) => v.length === 0 || !/^(.)\1*$/u.test(v), "Şifre tek bir karakterin tekrarından oluşamaz.");

export const loginSchema = z.object({
  email,
  password: z.string().min(1, "Şifre zorunludur."),
  rememberMe: z.boolean().optional(),
});

export const forgotPasswordSchema = z.object({ email });

export const resetPasswordSchema = z
  .object({ newPassword, confirm: z.string().min(1, "Şifre tekrarı zorunludur.") })
  .refine((v) => v.newPassword === v.confirm, { path: ["confirm"], message: "Şifreler eşleşmiyor." });

export const changePasswordSchema = z
  .object({
    currentPassword: z.string().min(1, "Mevcut şifre zorunludur."),
    newPassword,
    confirm: z.string().min(1, "Şifre tekrarı zorunludur."),
  })
  .refine((v) => v.newPassword === v.confirm, { path: ["confirm"], message: "Şifreler eşleşmiyor." })
  .refine((v) => v.newPassword !== v.currentPassword, { path: ["newPassword"], message: "Yeni şifre mevcut şifreyle aynı olamaz." });

export const registerRequestSchema = z.object({
    firstName: z.string().trim().min(1, "Ad zorunludur.").max(100),
    lastName: z.string().trim().min(1, "Soyad zorunludur.").max(100),
    email,
  });

// Güvenlik denetimi Y-1: şifre kayıt talebinde DEĞİL, e-posta sahipliği kanıtlandıktan sonra doğrulama
// sayfasında belirlenir (doğrulanmamış bir talebe başkasının şifre yazması engellenir).
export const verifyEmailSchema = z
  .object({ password: newPassword, passwordConfirm: z.string().min(1, "Şifre tekrarı zorunludur.") })
  .refine((v) => v.password === v.passwordConfirm, { path: ["passwordConfirm"], message: "Şifreler eşleşmiyor." });
