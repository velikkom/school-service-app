// @vitest-environment node
// Güvenlik denetimi Y-1 / D-3: kayıt talebinde şifre yoktur; şifre e-posta doğrulamada belirlenir ve
// backend PasswordPolicy ile aynı kurallara (10 karakter, 72 UTF-8 bayt) tabidir.
import { describe, expect, it } from "vitest";
import { registerRequestSchema, resetPasswordSchema, verifyEmailSchema } from "@/features/auth/schemas/authSchemas";

describe("auth şemaları", () => {
  it("kayıt talebi şifre alanı içermez (gönderilse de atılır)", () => {
    const parsed = registerRequestSchema.parse({ firstName: "Ada", lastName: "Test", email: "ada@example.test", password: "x" });
    expect(parsed).toEqual({ firstName: "Ada", lastName: "Test", email: "ada@example.test" });
  });

  it("doğrulama şifresi en az 10 karakter olmalı ve tekrarla eşleşmeli", () => {
    expect(verifyEmailSchema.safeParse({ password: "Kisa1!", passwordConfirm: "Kisa1!" }).success).toBe(false);
    expect(verifyEmailSchema.safeParse({ password: "Uzun-sifre-42", passwordConfirm: "Uzun-sifre-43" }).success).toBe(false);
    expect(verifyEmailSchema.safeParse({ password: "Uzun-sifre-42", passwordConfirm: "Uzun-sifre-42" }).success).toBe(true);
  });

  it("karakter ve UTF-8 bayt sınırları ayrı uygulanır", () => {
    const turkish10 = "ğüşıöçĞÜŞİ"; // 10 karakter, 20 bayt -> geçerli
    expect(resetPasswordSchema.safeParse({ newPassword: turkish10, confirm: turkish10 }).success).toBe(true);
    const tooManyBytes = "ğ".repeat(37); // 37 karakter, 74 bayt -> BCrypt sınırını aşar
    expect(resetPasswordSchema.safeParse({ newPassword: tooManyBytes, confirm: tooManyBytes }).success).toBe(false);
    const repeated = "a".repeat(12);
    expect(resetPasswordSchema.safeParse({ newPassword: repeated, confirm: repeated }).success).toBe(false);
  });
});
