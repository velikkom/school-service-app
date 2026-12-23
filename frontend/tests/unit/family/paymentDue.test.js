import { describe, expect, it } from "vitest";
import { dayOfMonthText, dueDayText, overdueDaysText, paymentDueInfo } from "@/features/family/lib/paymentDue";

describe("paymentDueInfo (ekstre §32 ek alanları)", () => {
  it("gecikme var", () => {
    expect(paymentDueInfo({ paymentDueDay: 10, overdueAmount: "1600.00", daysOverdue: 38 })).toEqual({
      dueDay: 10,
      overdueAmount: "1600.00",
      daysOverdue: 38,
      isOverdue: true,
    });
  });

  it("gecikme yok (0.00)", () => {
    expect(paymentDueInfo({ paymentDueDay: 10, overdueAmount: "0.00", daysOverdue: 0 })).toEqual({ dueDay: 10, overdueAmount: "0.00", daysOverdue: 0, isOverdue: false });
  });

  it("gün ayarı yok", () => {
    expect(paymentDueInfo({ paymentDueDay: null, overdueAmount: "0.00", daysOverdue: 0 }).dueDay).toBeNull();
  });

  it("eski yanıt (alanlar yok) → uyarı yok", () => {
    expect(paymentDueInfo({ currentBalance: "100.00" })).toEqual({ dueDay: null, overdueAmount: null, daysOverdue: null, isOverdue: false });
    expect(paymentDueInfo(null).isOverdue).toBe(false);
  });
});

describe("dueDayText / overdueDaysText / dayOfMonthText", () => {
  it("dueDayText", () => {
    expect(dueDayText(5)).toBe("Son ödeme günü: her ayın 5'i");
    expect(dueDayText(20)).toBe("Son ödeme günü: her ayın 20'si");
    expect(dueDayText(null)).toBeNull();
    expect(dueDayText(0)).toBeNull();
  });

  it("overdueDaysText", () => {
    expect(overdueDaysText(12)).toBe("12 gündür gecikmede");
    expect(overdueDaysText(0)).toBeNull();
    expect(overdueDaysText(null)).toBeNull();
  });

  it("dayOfMonthText settings kopyasıyla aynı sonuç", () => {
    expect([1, 3, 6, 9, 10, 20, 26].map(dayOfMonthText)).toEqual(["1'i", "3'ü", "6'sı", "9'u", "10'u", "20'si", "26'sı"]);
  });
});
