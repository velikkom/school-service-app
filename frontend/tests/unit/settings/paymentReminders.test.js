import { describe, expect, it } from "vitest";
import {
  REMINDER_DAYS_DEFAULT,
  buildReminderPatch,
  dayOfMonthText,
  paymentReminderSchema,
  reminderSettingsToForm,
  reminderSummary,
} from "@/features/settings/lib/paymentReminders";

const parse = (values) => paymentReminderSchema.safeParse(values);
const errorsOf = (values) => {
  const r = parse(values);
  return r.success ? {} : Object.fromEntries(r.error.issues.map((i) => [i.path[0], i.message]));
};

describe("paymentReminderSchema (§32: gün 1–28 ya da boş, hatırlatma 0–10)", () => {
  it.each([
    ["", "3"],
    ["1", "0"],
    ["28", "10"],
    [" 15 ", " 3 "],
  ])("geçerli: gün=%j önce=%j", (paymentDueDay, reminderDaysBefore) => {
    expect(parse({ paymentDueDay, reminderDaysBefore }).success).toBe(true);
  });

  it.each([["0"], ["29"], ["-1"], ["1.5"], ["abc"]])("geçersiz gün %j", (paymentDueDay) => {
    expect(errorsOf({ paymentDueDay, reminderDaysBefore: "3" }).paymentDueDay).toBeTruthy();
  });

  it("gün aralık dışı → aralık mesajı; sayı değil → tam sayı mesajı", () => {
    expect(errorsOf({ paymentDueDay: "29", reminderDaysBefore: "3" }).paymentDueDay).toBe("Son ödeme günü 1–28 arasında olmalıdır.");
    expect(errorsOf({ paymentDueDay: "x", reminderDaysBefore: "3" }).paymentDueDay).toBe("Tam sayı girin ya da boş bırakın.");
  });

  it.each([["11"], ["-1"], ["2.5"], ["x"]])("geçersiz hatırlatma %j", (reminderDaysBefore) => {
    expect(errorsOf({ paymentDueDay: "10", reminderDaysBefore }).reminderDaysBefore).toBeTruthy();
  });

  it("hatırlatma zorunlu", () => {
    expect(errorsOf({ paymentDueDay: "10", reminderDaysBefore: "" }).reminderDaysBefore).toBe("Gün sayısı zorunludur.");
    expect(errorsOf({ paymentDueDay: "10", reminderDaysBefore: "11" }).reminderDaysBefore).toBe("0–10 gün arasında olmalıdır.");
  });
});

describe("reminderSettingsToForm", () => {
  it("null gün → boş; hatırlatma yoksa varsayılan 3", () => {
    expect(reminderSettingsToForm({ paymentDueDay: null, reminderDaysBefore: null })).toEqual({ paymentDueDay: "", reminderDaysBefore: "3" });
    expect(reminderSettingsToForm(undefined)).toEqual({ paymentDueDay: "", reminderDaysBefore: String(REMINDER_DAYS_DEFAULT) });
    expect(reminderSettingsToForm({ paymentDueDay: 0, reminderDaysBefore: 0 })).toEqual({ paymentDueDay: "", reminderDaysBefore: "0" });
    expect(reminderSettingsToForm({ paymentDueDay: 15, reminderDaysBefore: 5 })).toEqual({ paymentDueDay: "15", reminderDaysBefore: "5" });
  });
});

describe("buildReminderPatch", () => {
  const original = { paymentDueDay: 10, reminderDaysBefore: 3 };

  it("değişiklik yoksa boş gövde", () => {
    expect(buildReminderPatch({ paymentDueDay: "10", reminderDaysBefore: "3" }, original)).toEqual({});
  });

  it("gün boşaltılırsa paymentDueDay: 0 (kapat)", () => {
    expect(buildReminderPatch({ paymentDueDay: "", reminderDaysBefore: "3" }, original)).toEqual({ paymentDueDay: 0 });
    expect(buildReminderPatch({ paymentDueDay: "  ", reminderDaysBefore: "3" }, original)).toEqual({ paymentDueDay: 0 });
  });

  it("zaten kapalıyken boş bırakmak bir şey göndermez", () => {
    expect(buildReminderPatch({ paymentDueDay: "", reminderDaysBefore: "3" }, { paymentDueDay: null, reminderDaysBefore: 3 })).toEqual({});
  });

  it("yalnız değişen alanlar sayı olarak", () => {
    expect(buildReminderPatch({ paymentDueDay: "15", reminderDaysBefore: "3" }, original)).toEqual({ paymentDueDay: 15 });
    expect(buildReminderPatch({ paymentDueDay: "10", reminderDaysBefore: "0" }, original)).toEqual({ reminderDaysBefore: 0 });
    expect(buildReminderPatch({ paymentDueDay: "5", reminderDaysBefore: "7" }, { paymentDueDay: null, reminderDaysBefore: 3 })).toEqual({ paymentDueDay: 5, reminderDaysBefore: 7 });
  });

  it("sunucu reminderDaysBefore döndürmediyse ilk kayıtta gönderilir", () => {
    expect(buildReminderPatch({ paymentDueDay: "10", reminderDaysBefore: "3" }, { paymentDueDay: 10 })).toEqual({ reminderDaysBefore: 3 });
  });

  it("gönderilmeyen alanlar patch'e girmez", () => {
    expect(buildReminderPatch({}, original)).toEqual({});
    expect(buildReminderPatch({ reminderDaysBefore: "" }, original)).toEqual({});
  });
});

describe("dayOfMonthText (Türkçe iyelik eki)", () => {
  it.each([
    [1, "1'i"], [2, "2'si"], [3, "3'ü"], [4, "4'ü"], [5, "5'i"], [6, "6'sı"], [7, "7'si"], [8, "8'i"], [9, "9'u"],
    [10, "10'u"], [11, "11'i"], [15, "15'i"], [20, "20'si"], [23, "23'ü"], [26, "26'sı"], [28, "28'i"],
  ])("%i → %s", (day, text) => {
    expect(dayOfMonthText(day)).toBe(text);
  });

  it("geçersiz", () => {
    expect(dayOfMonthText(0)).toBe("0");
    expect(dayOfMonthText(null)).toBe("");
  });
});

describe("reminderSummary", () => {
  it("kapalı / açık / 0 gün", () => {
    expect(reminderSummary({ paymentDueDay: null })).toBe("Kapalı — son ödeme günü tanımlı değil.");
    expect(reminderSummary({ paymentDueDay: 10, reminderDaysBefore: 3 })).toBe("Açık — her ayın 10'u son ödeme günü; hatırlatma son ödeme gününden 3 gün önce başlar.");
    expect(reminderSummary({ paymentDueDay: 6, reminderDaysBefore: 0 })).toBe("Açık — her ayın 6'sı son ödeme günü; hatırlatma son ödeme günü başlar.");
  });
});
