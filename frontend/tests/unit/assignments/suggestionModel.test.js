import { describe, it, expect } from "vitest";
import {
  NO_LOCATION_HINT,
  candidateOptions,
  candidatesOf,
  chosenRouteId,
  formatDistance,
  groupByRoute,
  loadText,
  placeText,
  splitSuggestions,
  suggestionReason,
} from "@/features/assignments/hooks/suggestionModel";

// Sprint 7 (V24) — otomatik atama önerisi saf yardımcıları (docs/API.md §8 "Otomatik atama önerisi").

const dist = (over = {}) => ({ routeId: 1, routeName: "Hat A", basis: "DISTANCE", distanceMeters: 350, nearestStopName: "Çamlık Sitesi kapısı", load: 12, capacity: 16, ...over });
const nb = (over = {}) => ({ routeId: 2, routeName: "Hat B", basis: "NEIGHBORHOOD", sameNeighborhoodCount: 4, load: 3, capacity: null, ...over });
const row = (over = {}) => ({
  studentId: 10,
  fullName: "Ada Yılmaz",
  schoolName: "Ege Koleji",
  district: "Bornova",
  neighborhood: "Çamlık",
  hasAddress: true,
  hasLocation: true,
  best: dist(),
  alternatives: [nb()],
  ...over,
});

describe("formatDistance", () => {
  it("1 km altı 10 m'ye yuvarlanır", () => {
    expect(formatDistance(350)).toBe("350 m");
    expect(formatDistance(354)).toBe("350 m");
    expect(formatDistance(356)).toBe("360 m");
    expect(formatDistance(0)).toBe("0 m");
    expect(formatDistance(4)).toBe("0 m");
    expect(formatDistance("120")).toBe("120 m");
  });

  it("negatif değer 0 m olur", () => {
    expect(formatDistance(-25)).toBe("0 m");
  });

  it("1 km ve üstü bir ondalıkla, Türkçe virgülle km", () => {
    expect(formatDistance(1000)).toBe("1 km");
    expect(formatDistance(1200)).toBe("1,2 km");
    expect(formatDistance(1249)).toBe("1,2 km");
    expect(formatDistance(2999)).toBe("3 km");
    expect(formatDistance(12345)).toBe("12,3 km");
  });

  it("boş/geçersiz değer boş metin", () => {
    expect(formatDistance(null)).toBe("");
    expect(formatDistance(undefined)).toBe("");
    expect(formatDistance("abc")).toBe("");
    expect(formatDistance(NaN)).toBe("");
  });
});

describe("suggestionReason", () => {
  it("DISTANCE: en yakın durak mesafesi ve adı", () => {
    expect(suggestionReason(dist())).toBe("En yakın durak 350 m · Çamlık Sitesi kapısı");
    expect(suggestionReason(dist({ distanceMeters: 1500 }))).toBe("En yakın durak 1,5 km · Çamlık Sitesi kapısı");
  });

  it("DISTANCE: eksik alanlar atlanır", () => {
    expect(suggestionReason(dist({ nearestStopName: null }))).toBe("En yakın durak 350 m");
    expect(suggestionReason(dist({ distanceMeters: null, nearestStopName: "" }))).toBe("En yakın durak");
    expect(suggestionReason(dist({ distanceMeters: null }))).toBe("En yakın durak · Çamlık Sitesi kapısı");
  });

  it("NEIGHBORHOOD: aynı mahalleden öğrenci sayısı", () => {
    expect(suggestionReason(nb())).toBe("Aynı mahalleden 4 öğrenci");
    expect(suggestionReason(nb({ sameNeighborhoodCount: null }))).toBe("Aynı mahalleden 0 öğrenci");
  });

  it("bilinmeyen basis / boş aday boş metin", () => {
    expect(suggestionReason({ basis: "OTHER" })).toBe("");
    expect(suggestionReason(null)).toBe("");
    expect(suggestionReason(undefined)).toBe("");
  });
});

describe("loadText", () => {
  it("kapasite biliniyorsa yük/kapasite, değilse yalnız yük", () => {
    expect(loadText(dist())).toBe("12/16");
    expect(loadText(nb())).toBe("3");
    expect(loadText({ load: 0, capacity: 0 })).toBe("0/0");
    expect(loadText({ capacity: 16 })).toBe("0/16");
    expect(loadText({})).toBe("0");
    expect(loadText(null)).toBe("");
  });
});

describe("candidatesOf / candidateOptions", () => {
  it("önce best, sonra alternatifler", () => {
    const r = row({ alternatives: [nb(), dist({ routeId: 3, routeName: "Hat C", distanceMeters: 900 })] });
    expect(candidatesOf(r).map((c) => c.routeId)).toEqual([1, 2, 3]);
  });

  it("aynı güzergâh bir kez, routeId'siz/boş aday atlanır", () => {
    const r = row({ alternatives: [dist({ distanceMeters: 999 }), null, { routeName: "Kimliksiz" }, nb(), nb()] });
    const list = candidatesOf(r);
    expect(list.map((c) => c.routeId)).toEqual([1, 2]);
    expect(list[0].distanceMeters).toBe(350); // best'in kendisi kalır
  });

  it("best yoksa ya da satır yoksa", () => {
    expect(candidatesOf(row({ best: null, alternatives: [] }))).toEqual([]);
    expect(candidatesOf(row({ best: null, alternatives: undefined }))).toEqual([]);
    expect(candidatesOf(null)).toEqual([]);
    expect(candidatesOf(undefined)).toEqual([]);
  });

  it("dropdown seçenekleri: değer routeId, etiket ad + gerekçe, aday nesnesi", () => {
    const opts = candidateOptions(row());
    expect(opts).toEqual([
      { value: 1, label: "Hat A · En yakın durak 350 m · Çamlık Sitesi kapısı", candidate: dist() },
      { value: 2, label: "Hat B · Aynı mahalleden 4 öğrenci", candidate: nb() },
    ]);
    expect(candidateOptions(row({ best: null, alternatives: [] }))).toEqual([]);
  });
});

describe("splitSuggestions", () => {
  it("önerisi olanlar / olmayanlar, sıra korunur", () => {
    const a = row({ studentId: 1 });
    const b = row({ studentId: 2, best: null, alternatives: [], note: "Adres yok" });
    const c = row({ studentId: 3 });
    const { withBest, without } = splitSuggestions([a, b, c]);
    expect(withBest.map((r) => r.studentId)).toEqual([1, 3]);
    expect(without.map((r) => r.studentId)).toEqual([2]);
  });

  it("varsayılan boş liste", () => {
    expect(splitSuggestions()).toEqual({ withBest: [], without: [] });
    expect(splitSuggestions([])).toEqual({ withBest: [], without: [] });
  });
});

describe("chosenRouteId", () => {
  it("kullanıcı seçimi > best > null", () => {
    expect(chosenRouteId(row(), {})).toBe(1);
    expect(chosenRouteId(row())).toBe(1);
    expect(chosenRouteId(row(), { 10: 2 })).toBe(2);
    expect(chosenRouteId(row(), { 99: 2 })).toBe(1);
    expect(chosenRouteId(row({ best: null }), {})).toBeNull();
  });
});

describe("groupByRoute", () => {
  const r1 = row({ studentId: 1, fullName: "Bir" });
  const r2 = row({ studentId: 2, fullName: "İki" });
  const r3 = row({ studentId: 3, fullName: "Üç", best: nb(), alternatives: [dist()] });
  const none = row({ studentId: 4, fullName: "Yok", best: null, alternatives: [] });

  it("güzergâh başına bir grup, ilk görülen sırayla", () => {
    expect(groupByRoute([r3, r1, none, r2])).toEqual([
      { routeId: 2, routeName: "Hat B", students: [{ studentId: 3, fullName: "Üç" }] },
      {
        routeId: 1,
        routeName: "Hat A",
        students: [
          { studentId: 1, fullName: "Bir" },
          { studentId: 2, fullName: "İki" },
        ],
      },
    ]);
  });

  it("kullanıcının seçtiği alternatif güzergâha gruplar", () => {
    const groups = groupByRoute([r1, r2, r3], { 2: 2 });
    expect(groups).toEqual([
      { routeId: 1, routeName: "Hat A", students: [{ studentId: 1, fullName: "Bir" }] },
      {
        routeId: 2,
        routeName: "Hat B",
        students: [
          { studentId: 2, fullName: "İki" },
          { studentId: 3, fullName: "Üç" },
        ],
      },
    ]);
  });

  it("seçili olmayan ve önerisi olmayan satırlar atlanır", () => {
    const groups = groupByRoute([r1, r2, none], {}, (r) => r.studentId !== 2);
    expect(groups).toEqual([{ routeId: 1, routeName: "Hat A", students: [{ studentId: 1, fullName: "Bir" }] }]);
    expect(groupByRoute([r1, r2], {}, () => false)).toEqual([]);
    expect(groupByRoute([none])).toEqual([]);
    expect(groupByRoute([])).toEqual([]);
  });

  it("aday listesinde olmayan seçim: güzergâh adı boş kalır", () => {
    expect(groupByRoute([r1], { 1: 77 })).toEqual([{ routeId: 77, routeName: "", students: [{ studentId: 1, fullName: "Bir" }] }]);
  });
});

describe("placeText", () => {
  it("okul · mahalle, ilçe", () => {
    expect(placeText(row())).toBe("Ege Koleji · Çamlık, Bornova");
    expect(placeText(row({ schoolName: null }))).toBe("Çamlık, Bornova");
    expect(placeText(row({ neighborhood: null }))).toBe("Ege Koleji · Bornova");
    expect(placeText(row({ district: "", neighborhood: "" }))).toBe("Ege Koleji");
    expect(placeText(row({ schoolName: null, district: null, neighborhood: null }))).toBe("");
  });
});

describe("NO_LOCATION_HINT", () => {
  it("mahalleye göre öneri açıklaması", () => {
    expect(NO_LOCATION_HINT).toMatch(/mahalle/);
  });
});
