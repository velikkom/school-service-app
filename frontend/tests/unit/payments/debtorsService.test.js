import { beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("@/lib/http/client", () => ({ http: { get: vi.fn(), post: vi.fn() } }));
vi.mock("@/lib/http/download", () => ({ downloadFile: vi.fn() }));
vi.mock("@/lib/formatting/date", () => ({ todayISO: () => "2026-12-23" }));

import { http } from "@/lib/http/client";
import { downloadFile } from "@/lib/http/download";
import { debtorsService } from "@/features/payments/service/debtorsService";

beforeEach(() => vi.clearAllMocks());

describe("debtorsService (API §32)", () => {
  it("list: süzgeçli GET + normalize", async () => {
    http.get.mockResolvedValue({ asOf: "2026-12-23", dueDay: null, totals: { students: 1, balance: "10.00", overdueAmount: "0.00" }, rows: [{ studentId: 3, fullName: "Ali", balance: "10.00", overdueAmount: "0.00", daysOverdue: null }] });
    const data = await debtorsService.list({ minDaysOverdue: "16", schoolId: "", q: " ali " });
    expect(http.get).toHaveBeenCalledWith("/billing/debtors?minDaysOverdue=16&q=ali");
    expect(data.dueDay).toBeNull();
    expect(data.rows[0]).toMatchObject({ studentId: 3, daysOverdue: null, daysValue: -1 });
  });

  it("remind: 200'den az → tek POST, kimlikler sayıya çevrilir", async () => {
    http.post.mockResolvedValue({ sent: [1], skipped: [{ studentId: 2, reason: "NO_PARENT" }], recipientCount: 1 });
    const result = await debtorsService.remind(["1", 2]);
    expect(http.post).toHaveBeenCalledTimes(1);
    expect(http.post).toHaveBeenCalledWith("/billing/debtors/reminders", { studentIds: [1, 2] });
    expect(result).toEqual({ sent: [1], skipped: [{ studentId: 2, reason: "NO_PARENT" }], recipientCount: 1 });
  });

  it("remind: 450 öğrenci → 200/200/50'lik sıralı üç POST, sonuçlar birleşir", async () => {
    const ids = Array.from({ length: 450 }, (_, i) => i + 1);
    http.post
      .mockResolvedValueOnce({ sent: [1], skipped: [], recipientCount: 2 })
      .mockResolvedValueOnce({ sent: [201], skipped: [{ studentId: 202, reason: "NO_DEBT" }], recipientCount: 1 })
      .mockResolvedValueOnce({ sent: [], skipped: [{ studentId: 450, reason: "ALREADY_SENT_TODAY" }], recipientCount: 0 });

    const result = await debtorsService.remind(ids);

    expect(http.post).toHaveBeenCalledTimes(3);
    const bodies = http.post.mock.calls.map(([, body]) => body.studentIds);
    expect(bodies.map((b) => b.length)).toEqual([200, 200, 50]);
    expect(bodies[0][0]).toBe(1);
    expect(bodies[1][0]).toBe(201);
    expect(bodies[2].at(-1)).toBe(450);
    expect(bodies.every((b) => b.length <= 200)).toBe(true);
    expect(result).toEqual({
      sent: [1, 201],
      skipped: [
        { studentId: 202, reason: "NO_DEBT" },
        { studentId: 450, reason: "ALREADY_SENT_TODAY" },
      ],
      recipientCount: 3,
    });
  });

  it("remind: bir parça hata verirse hata yükselir (sonraki parça gönderilmez)", async () => {
    const ids = Array.from({ length: 250 }, (_, i) => i + 1);
    http.post.mockRejectedValueOnce(Object.assign(new Error("boom"), { status: 500 }));
    await expect(debtorsService.remind(ids)).rejects.toThrow("boom");
    expect(http.post).toHaveBeenCalledTimes(1);
  });

  it("exportCsv: aynı uç format=csv ile, yedek dosya adıyla", async () => {
    downloadFile.mockResolvedValue("borclu-veliler-2026-12-23.csv");
    const name = await debtorsService.exportCsv({ minDaysOverdue: "30", schoolId: 4, q: "" });
    expect(downloadFile).toHaveBeenCalledWith("/billing/debtors?minDaysOverdue=30&schoolId=4&format=csv", "borclu-veliler-2026-12-23.csv");
    expect(name).toBe("borclu-veliler-2026-12-23.csv");
  });
});
