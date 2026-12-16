import { describe, it, expect } from "vitest";
import { nextStop, pendingAt } from "@/features/trips/lib/routeProgress";

const stops = [
  { id: 2, sequenceNo: 2 },
  { id: 1, sequenceNo: 1 },
  { id: 3, sequenceNo: 3 },
];

describe("güzergâh ilerlemesi", () => {
  it("Toplamada ilk binmemiş öğrencinin durağı sıradaki duraktır", () => {
    const roster = [
      { stopId: 1, status: "BOARDED" },
      { stopId: 2, status: "ABSENT" },
      { stopId: 3, status: "NONE" },
    ];
    expect(nextStop(stops, roster, "MORNING").id).toBe(3);
  });

  it("Dağıtımda indirilmemiş öğrencinin durağı bekler", () => {
    const roster = [
      { stopId: 1, status: "DROPPED_OFF" },
      { stopId: 2, status: "BOARDED" },
    ];
    expect(nextStop(stops, roster, "AFTERNOON").id).toBe(2);
    expect(pendingAt("AFTERNOON", "ABSENT")).toBe(false);
  });

  it("roster yoksa ilk durak, herkes tamamsa durak yok", () => {
    expect(nextStop(stops, [], "MORNING").id).toBe(1);
    expect(nextStop(stops, [{ stopId: 1, status: "BOARDED" }], "MORNING")).toBeNull();
  });
});
