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

// V23 (Sprint 4): güzergâhın okulu — Toplama (MORNING) okulda biter, Dağıtım (AFTERNOON) okuldan başlar.
describe("orderByProximity: okula bağlı sıralama (V23)", () => {
  // Doğu-batı hattı; okul batı ucunda (27.14). Girdi bilerek karışık.
  const school = { latitude: 38.388, longitude: 27.14 };
  const mixed = () => [s(1, 38.388, 27.19), s(2, 38.388, 27.15), s(3, 38.388, 27.17), s(4, 38.388, 27.16), s(5, 38.388, 27.18)];

  it("Dağıtım: yol okula en yakın duraktan başlar ve okuldan uzaklaşır", () => {
    const ordered = orderByProximity(mixed(), { school, direction: "AFTERNOON" });
    expect(ordered.map((x) => x.id)).toEqual([2, 4, 3, 5, 1]);
  });

  it("Toplama: aynı yol ters çevrilir, okula en yakın durakta biter", () => {
    const ordered = orderByProximity(mixed(), { school, direction: "MORNING" });
    expect(ordered.map((x) => x.id)).toEqual([1, 5, 3, 4, 2]);
  });

  it("yön verilmezse Toplama gibi davranır (okulda biter)", () => {
    expect(orderByProximity(mixed(), { school }).map((x) => x.id)).toEqual([1, 5, 3, 4, 2]);
  });

  it("okul doğu ucundaysa Dağıtım doğudan başlar — ilk durak sabit kalmaz", () => {
    const east = { latitude: 38.388, longitude: 27.2 };
    expect(orderByProximity(mixed(), { school: east, direction: "AFTERNOON" }).map((x) => x.id)).toEqual([1, 5, 3, 4, 2]);
    expect(orderByProximity(mixed(), { school: east, direction: "MORNING" }).map((x) => x.id)).toEqual([2, 4, 3, 5, 1]);
  });

  it("okul sonuçta yer almaz; aynı durak nesneleri döner", () => {
    const stops = mixed();
    const ordered = orderByProximity(stops, { school, direction: "AFTERNOON" });
    expect(ordered).toHaveLength(5);
    expect(ordered).not.toContain(school);
    for (const stop of ordered) expect(stops).toContain(stop);
  });

  it("okulla iki konumlu durak yeterlidir", () => {
    const two = [s(1, 38.388, 27.19), s(2, 38.388, 27.15)];
    expect(orderByProximity(two, { school, direction: "AFTERNOON" }).map((x) => x.id)).toEqual([2, 1]);
    expect(orderByProximity(two, { school, direction: "MORNING" }).map((x) => x.id)).toEqual([1, 2]);
    // Okulsuz eski kural: üçten az konumlu durakta sıra değişmez.
    expect(orderByProximity(two).map((x) => x.id)).toEqual([1, 2]);
  });

  it("okulla tek konumlu durakta sırayı değiştirmez", () => {
    const stops = [s(9, null, null), s(1, 38.388, 27.19)];
    expect(orderByProximity(stops, { school, direction: "AFTERNOON" }).map((x) => x.id)).toEqual([9, 1]);
  });

  it("konumu olmayan duraklar okullu sıralamada da mevcut sıralarıyla sona eklenir", () => {
    const stops = [s(8, null, null), s(1, 38.388, 27.19), s(2, 38.388, 27.15), s(9, null, null), s(3, 38.388, 27.17)];
    expect(orderByProximity(stops, { school, direction: "AFTERNOON" }).map((x) => x.id)).toEqual([2, 3, 1, 8, 9]);
    expect(orderByProximity(stops, { school, direction: "MORNING" }).map((x) => x.id)).toEqual([1, 3, 2, 8, 9]);
  });

  it("konumu olmayan okul (veya null okul) eski davranıştır: ilk durak sabit, üç durak gerekir", () => {
    const legacy = orderByProximity(mixed()).map((x) => x.id);
    expect(legacy).toEqual([1, 5, 3, 4, 2]);
    for (const noLoc of [null, { latitude: null, longitude: null }, { latitude: 38.388, longitude: null }]) {
      expect(orderByProximity(mixed(), { school: noLoc, direction: "AFTERNOON" }).map((x) => x.id)).toEqual(legacy);
    }
    const two = [s(1, 38.388, 27.19), s(2, 38.388, 27.15)];
    expect(orderByProximity(two, { school: { latitude: null, longitude: null }, direction: "AFTERNOON" }).map((x) => x.id)).toEqual([1, 2]);
  });

  it("2B dağılımda okuldan başlayan yol giriş sırasından kısa olur ve kesişmez", () => {
    // Okul güneybatıda; duraklar ızgara üzerinde karışık sırada.
    const sch = { latitude: 38.38, longitude: 27.1 };
    const grid = [s(1, 38.4, 27.13), s(2, 38.38, 27.11), s(3, 38.4, 27.11), s(4, 38.38, 27.13), s(5, 38.39, 27.12), s(6, 38.39, 27.14)];
    const out = orderByProximity(grid, { school: sch, direction: "AFTERNOON" });
    expect(pathLength([sch, ...out])).toBeLessThanOrEqual(pathLength([sch, ...grid]));
    expect(out[0].id).toBe(2); // okula en yakın durak
    const back = orderByProximity(grid, { school: sch, direction: "MORNING" });
    expect(back.map((x) => x.id)).toEqual([...out].reverse().map((x) => x.id));
  });
});
