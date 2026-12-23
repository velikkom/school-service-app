import { beforeEach, describe, expect, it } from "vitest";
import { clearUserFieldQueues, countUserPendingFieldItems, pendingLogoutWarning } from "@/features/trips/lib/userQueues";
import { writeOutbox } from "@/features/trips/lib/attendanceOutbox";
import { writeQueue } from "@/features/trips/lib/locationThrottle";

let seq = 0;
function att(extra = {}) {
  seq += 1;
  return {
    clientEventId: `00000000-0000-4000-8000-${String(seq).padStart(12, "0")}`,
    type: "BOARDING",
    tripId: 7,
    studentId: seq,
    recordedAt: "2026-12-21T06:30:00.000Z",
    state: "pending",
    attempts: 0,
    nextAttemptAt: null,
    ...extra,
  };
}
const pt = (i) => ({ lat: 38 + i / 1000, lng: 27, recordedAt: `2026-12-21T06:30:${String(i).padStart(2, "0")}.000Z` });

beforeEach(() => {
  localStorage.clear();
  seq = 0;
});

describe("countUserPendingFieldItems", () => {
  it("kullanıcının tüm seferlerindeki bekleyen yoklama ve konum kayıtlarını sayar; 'gönderilemedi' sayılmaz", () => {
    writeOutbox(3, 7, [att(), att(), att({ state: "failed", error: { status: 400, message: "x" } })]);
    writeOutbox(3, 8, [att({ tripId: 8 })]);
    writeQueue(3, 7, [pt(1), pt(2)]);
    writeQueue(3, 9, [pt(3)]);
    expect(countUserPendingFieldItems(3)).toEqual({ attendance: 3, locations: 3 });
  });

  it("başka kullanıcıların (önek çakışanlar dahil) ve eski biçimli kuyruklar sayılmaz", () => {
    writeOutbox(33, 7, [att()]);
    writeOutbox(4, 7, [att()]);
    writeQueue(33, 7, [pt(1)]);
    writeQueue(4, 7, [pt(2)]);
    localStorage.setItem("ssp.locq.3", JSON.stringify([pt(3)])); // eski anahtar: sefer 3
    localStorage.setItem("ssp.locq.7", JSON.stringify([pt(4)]));
    expect(countUserPendingFieldItems(3)).toEqual({ attendance: 0, locations: 0 });
  });

  it("kullanıcı ya da depo yoksa sıfır; depo hatası fırlatmaz", () => {
    writeQueue(3, 7, [pt(1)]);
    expect(countUserPendingFieldItems(null)).toEqual({ attendance: 0, locations: 0 });
    expect(countUserPendingFieldItems(undefined)).toEqual({ attendance: 0, locations: 0 });
    expect(countUserPendingFieldItems(3, null)).toEqual({ attendance: 0, locations: 0 });
    const bad = {
      get length() {
        throw new Error("denied");
      },
      key: () => {
        throw new Error("denied");
      },
      getItem: () => {
        throw new Error("denied");
      },
    };
    expect(() => countUserPendingFieldItems(3, bad)).not.toThrow();
    expect(countUserPendingFieldItems(3, bad)).toEqual({ attendance: 0, locations: 0 });
  });
});

describe("pendingLogoutWarning", () => {
  it("bekleyen yoksa null", () => {
    expect(pendingLogoutWarning({ attendance: 0, locations: 0 })).toBeNull();
  });

  it("yoklama bekliyorsa yoklama sayısıyla uyarı (danger, 'Yine de çıkış yap' / 'Vazgeç')", () => {
    const w = pendingLogoutWarning({ attendance: 2, locations: 5 });
    expect(w).toMatchObject({
      title: "Gönderilmemiş kayıtlar var",
      acceptLabel: "Yine de çıkış yap",
      rejectLabel: "Vazgeç",
      tone: "danger",
    });
    expect(w.message).toContain("2 yoklama kaydı");
    expect(w.message).toContain("silinir");
  });

  it("yalnız konum bekliyorsa konum sayısıyla uyarı", () => {
    const w = pendingLogoutWarning({ attendance: 0, locations: 4 });
    expect(w.message).toContain("4 konum kaydı");
  });
});

describe("clearUserFieldQueues", () => {
  it("yalnız o kullanıcının yoklama/konum kuyruklarını + eski konum kuyruklarını + tüm paylaşım tercihlerini siler", () => {
    writeOutbox(3, 7, [att()]);
    writeOutbox(3, 8, [att({ tripId: 8 })]);
    writeQueue(3, 7, [pt(1)]);
    writeQueue(3, 9, [pt(2)]);
    // dokunulmaması gerekenler
    writeOutbox(33, 7, [att()]);
    writeOutbox(4, 7, [att()]);
    writeQueue(33, 7, [pt(3)]);
    writeQueue(4, 7, [pt(4)]);
    localStorage.setItem("ssp.other", "x");
    // silinmesi gereken ortak/eski anahtarlar
    localStorage.setItem("ssp.locq.7", JSON.stringify([pt(5)]));
    localStorage.setItem("ssp.locshare.7", "1");
    localStorage.setItem("ssp.locshare.9", "1");

    clearUserFieldQueues(3);

    const keys = Object.keys(localStorage).sort();
    expect(keys).toEqual(["ssp.attq.33.7", "ssp.attq.4.7", "ssp.locq.33.7", "ssp.locq.4.7", "ssp.other"].sort());
    expect(countUserPendingFieldItems(3)).toEqual({ attendance: 0, locations: 0 });
    expect(countUserPendingFieldItems(4)).toEqual({ attendance: 1, locations: 1 });
  });

  it("kullanıcı bilinmiyorsa kullanıcı kuyruklarına dokunmaz; eski kuyruk ve paylaşım tercihleri yine silinir", () => {
    writeOutbox(3, 7, [att()]);
    writeQueue(3, 7, [pt(1)]);
    localStorage.setItem("ssp.locq.7", "[]");
    localStorage.setItem("ssp.locshare.7", "1");
    clearUserFieldQueues(null);
    expect(Object.keys(localStorage).sort()).toEqual(["ssp.attq.3.7", "ssp.locq.3.7"]);
  });

  it("depo yoksa ya da fırlatıyorsa hata vermez", () => {
    expect(() => clearUserFieldQueues(3, null)).not.toThrow();
    const bad = {
      get length() {
        throw new Error("denied");
      },
      key: () => {
        throw new Error("denied");
      },
      removeItem: () => {
        throw new Error("denied");
      },
    };
    expect(() => clearUserFieldQueues(3, bad)).not.toThrow();
  });
});
