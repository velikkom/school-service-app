import { describe, it, expect } from "vitest";
import { orderByProximity, pathLength } from "@/lib/stopOrder";

const s = (id, latitude, longitude) => ({ id, latitude, longitude });

describe("orderByProximity", () => {
  it("zikzak sırayı düz bir hatta dizer, ilk durak başta kalır", () => {
    // Doğu-batı hattında 5 durak, karışık sırada.
    const stops = [s(1, 38.388, 27.15), s(2, 38.388, 27.19), s(3, 38.388, 27.16), s(4, 38.388, 27.18), s(5, 38.388, 27.17)];
    const ordered = orderByProximity(stops);
    expect(ordered.map((x) => x.id)).toEqual([1, 3, 5, 4, 2]);
    expect(pathLength(ordered)).toBeLessThan(pathLength(stops));
  });

  it("konumu olmayan durakları mevcut sıralarıyla sona ekler", () => {
    const stops = [s(1, 38.38, 27.15), s(9, null, null), s(2, 38.38, 27.17), s(3, 38.38, 27.16), s(8, null, null)];
    expect(orderByProximity(stops).map((x) => x.id)).toEqual([1, 3, 2, 9, 8]);
  });

  it("üçten az konumlu durakta sırayı değiştirmez", () => {
    const stops = [s(1, 38.38, 27.15), s(2, 38.38, 27.17), s(3, null, null)];
    expect(orderByProximity(stops).map((x) => x.id)).toEqual([1, 2, 3]);
  });
});
