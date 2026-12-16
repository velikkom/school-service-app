import { describe, it, expect } from "vitest";
import { useState } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { formatPhone, formatPhoneInput, isValidPhone, nationalDigits, phoneSchema, requiredPhoneSchema } from "@/lib/formatting/phone";
import PhoneInput from "@/components/ui/PhoneInput";

describe("Türkiye telefon kuralı", () => {
  it.each([
    ["05321234567", "5321234567"],
    ["0 532 123 45 67", "5321234567"],
    ["+90 532 123 45 67", "5321234567"],
    ["+905321234567", "5321234567"],
    ["00905321234567", "5321234567"],
    ["905321234567", "5321234567"],
    ["5321234567", "5321234567"],
    ["0 (258) 123-45.67", "2581234567"],
  ])("%s → %s", (input, national) => {
    expect(nationalDigits(input)).toBe(national);
    expect(isValidPhone(input)).toBe(true);
  });

  it.each(["0555", "0532 123 45 6", "0532 123 45 678", "+90 0532 123 45 67", "0 032 123 45 67", "abc"])("geçersiz: %s", (v) => {
    expect(isValidPhone(v)).toBe(false);
  });

  it("gösterim yurt içi biçimde, boşluklu", () => {
    expect(formatPhone("05321234567")).toBe("0 532 123 45 67");
    expect(formatPhone("+90 258 123 45 67")).toBe("0 258 123 45 67");
    expect(formatPhone(null)).toBe("—");
    expect(formatPhone("", null)).toBeNull();
    expect(formatPhone("eski-değer")).toBe("eski-değer");
  });

  it("yazarken biçimlendirir; +90 ile baştaki 0 atılır", () => {
    expect(formatPhoneInput("5")).toBe("0 5");
    expect(formatPhoneInput("05321")).toBe("0 532 1");
    expect(formatPhoneInput("053212345678999")).toBe("0 532 123 45 67");
    expect(formatPhoneInput("0532-123.45.67")).toBe("0 532 123 45 67");
    expect(formatPhoneInput("+")).toBe("+");
    expect(formatPhoneInput("+90")).toBe("+90");
    expect(formatPhoneInput("+9005321234567")).toBe("+90 532 123 45 67");
    expect(formatPhoneInput("+90 532 1234567")).toBe("+90 532 123 45 67");
    expect(formatPhoneInput("905321234567")).toBe("+90 532 123 45 67");
    expect(formatPhoneInput("")).toBe("");
  });

  it("zod: isteğe bağlı alan boş kabul eder, zorunlu alan etmez", () => {
    expect(phoneSchema.safeParse("").success).toBe(true);
    expect(phoneSchema.safeParse("0 532 123 45").success).toBe(false);
    expect(requiredPhoneSchema().safeParse("").success).toBe(false);
    expect(requiredPhoneSchema().safeParse("0 532 123 45 67").success).toBe(true);
  });
});

function Harness() {
  const [v, setV] = useState("");
  return (
    <>
      <label htmlFor="tel">Telefon</label>
      <PhoneInput id="tel" value={v} onChange={(e) => setV(e.target.value)} />
    </>
  );
}

describe("PhoneInput", () => {
  it("yazılan rakamları 0 5XX XXX XX XX biçimine çevirir", async () => {
    const user = userEvent.setup();
    render(<Harness />);
    const input = screen.getByLabelText("Telefon");
    await user.type(input, "5321234567");
    expect(input).toHaveValue("0 532 123 45 67");
    await user.type(input, "9");
    expect(input).toHaveValue("0 532 123 45 67");
  });

  it("+90 ile yazılınca baştaki 0 olmadan biçimlendirir", async () => {
    const user = userEvent.setup();
    render(<Harness />);
    const input = screen.getByLabelText("Telefon");
    await user.type(input, "+905321234567");
    expect(input).toHaveValue("+90 532 123 45 67");
  });

  it("boşluğun hemen ardından geri silme önceki rakamı siler", async () => {
    const user = userEvent.setup();
    render(<Harness />);
    const input = screen.getByLabelText("Telefon");
    await user.type(input, "05321");
    expect(input).toHaveValue("0 532 1");
    await user.type(input, "{backspace}{backspace}");
    expect(input).toHaveValue("0 53");
  });
});
