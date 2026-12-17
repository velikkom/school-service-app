"use client";

import { useEffect, useRef, useState } from "react";
import "leaflet/dist/leaflet.css";
import styles from "./RouteMap.module.scss";

/** Konum verisi yokken haritanın açılacağı yer (İzmir merkez). */
export const DEFAULT_CENTER = [38.4237, 27.1428];

const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

export const hasPoint = (p) => p != null && p.lat != null && p.lng != null && !Number.isNaN(Number(p.lat)) && !Number.isNaN(Number(p.lng));

/**
 * Güzergâh haritası (V22) — Leaflet + OpenStreetMap karoları. SSR'de çalışmaz; Leaflet istemcide dinamik yüklenir.
 *
 * - `stops`: [{ id, lat, lng, seq, title, note, highlight }] — numaralı iğneler, sırayla çizgiyle birleşir.
 * - `vehicle`: { lat, lng, offline } — canlı araç işareti; `vehicles`: aynı biçimde birden çok araç (+ `label`).
 * - `onMapClick(lat, lng)`: verilirse haritaya tıklanınca çağrılır (yönetici durak konumu seçer).
 * - `onStopDrag(id, lat, lng)`: verilirse iğneler sürüklenebilir.
 * - `school`: { lat, lng, name } (V23) — okul işareti (ayrı renk, bina ikonu). `direction` MORNING (Toplama) ise
 *   çizgi son duraktan okula uzar; AFTERNOON (Dağıtım) ise okuldan ilk durağa başlar. Konumu yoksa yok sayılır.
 * - `onSchoolDrag(lat, lng)`: verilirse okul işareti sürüklenebilir (okul formu).
 *
 * Görünüm yalnız ilk veride (ya da `fitKey` değişince) noktalara sığdırılır; canlı güncellemede yakınlaştırma bozulmaz.
 */
export default function RouteMap({
  stops = [],
  vehicle = null,
  vehicles = [],
  school = null,
  direction,
  onMapClick,
  onStopDrag,
  onSchoolDrag,
  height = 360,
  fitKey,
  ariaLabel = "Güzergâh haritası",
}) {
  const box = useRef(null);
  const state = useRef({ L: null, map: null, layer: null, fitted: null });
  const handlers = useRef({ onMapClick, onStopDrag, onSchoolDrag });
  const [ready, setReady] = useState(0);

  useEffect(() => {
    handlers.current = { onMapClick, onStopDrag, onSchoolDrag };
  });

  useEffect(() => {
    let cancelled = false;
    let resizer = null;
    import("leaflet").then((mod) => {
      if (cancelled || !box.current || state.current.map) return;
      const L = mod.default ?? mod;
      const map = L.map(box.current, { zoomControl: true, attributionControl: true }).setView(DEFAULT_CENTER, 12);
      L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
        maxZoom: 19,
        attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
      }).addTo(map);
      map.on("click", (e) => handlers.current.onMapClick?.(round(e.latlng.lat), round(e.latlng.lng)));
      state.current = { L, map, layer: L.layerGroup().addTo(map), fitted: null, lastFit: null, userMoved: false };
      // Kullanıcı haritayı kendisi kaydırır/yakınlaştırırsa boyut değişiminde görünümü geri almayız.
      const markUser = () => {
        state.current.userMoved = true;
      };
      map.on("dragstart click", markUser);
      box.current.addEventListener("wheel", markUser, { passive: true });
      box.current.addEventListener("dblclick", markUser);
      map.zoomControl?.getContainer()?.addEventListener("click", markUser);
      // Dialog açılış animasyonu ya da sayfa geçişinde kap boyutu sonradan değişir: karolar eksik çizilmesin ve
      // ilk sığdırma küçük/yanlış boyutta yapıldıysa noktalara yeniden sığdırılsın.
      if (typeof ResizeObserver !== "undefined") {
        resizer = new ResizeObserver(() => {
          map.invalidateSize();
          const st = state.current;
          if (st.lastFit && !st.userMoved) fitTo(map, st.lastFit);
        });
        resizer.observe(box.current);
      }
      setReady((n) => n + 1);
    });
    const current = state;
    return () => {
      cancelled = true;
      resizer?.disconnect();
      current.current.map?.remove();
      current.current = { L: null, map: null, layer: null, fitted: null };
    };
  }, []);

  useEffect(() => {
    drawMap(
      state.current,
      { stops, vehicle, vehicles, school, direction, fitKey, draggable: Boolean(onStopDrag), schoolDraggable: Boolean(onSchoolDrag) },
      handlers
    );
  }, [ready, stops, vehicle, vehicles, school, direction, fitKey, onStopDrag, onSchoolDrag]);

  return <div ref={box} className={styles.map} style={{ height }} role="region" aria-label={ariaLabel} data-testid="route-map" />;
}

function drawMap(st, { stops, vehicle, vehicles, school, direction, fitKey, draggable, schoolDraggable }, handlers) {
  const { L, map, layer } = st;
  if (!L || !map) return;
  layer.clearLayers();
  const pts = stops.filter(hasPoint);
  const stopLine = pts.map((s) => [Number(s.lat), Number(s.lng)]);
  const schoolAt = hasPoint(school) ? [Number(school.lat), Number(school.lng)] : null;
  // Toplama okulda biter, Dağıtım okuldan başlar; yön bilinmiyorsa okul çizgiye bağlanmaz.
  const line =
    schoolAt && stopLine.length && direction === "MORNING"
      ? [...stopLine, schoolAt]
      : schoolAt && stopLine.length && direction === "AFTERNOON"
        ? [schoolAt, ...stopLine]
        : stopLine;
  if (line.length > 1) L.polyline(line, { color: "#0d6e5b", weight: 4, opacity: 0.7 }).addTo(layer);
  pts.forEach((s) => {
    const icon = L.divIcon({
      className: "",
      html: `<span class="${styles.pin} ${s.highlight ? styles.pinOn : ""}">${esc(s.seq ?? "")}</span>`,
      iconSize: [30, 30],
      iconAnchor: [15, 15],
    });
    const m = L.marker([Number(s.lat), Number(s.lng)], { icon, draggable, title: s.title });
    m.bindPopup(`<b>${esc(s.title)}</b>${s.note ? `<br/><i>${esc(s.note)}</i>` : ""}`);
    m.on("dragend", () => {
      const p = m.getLatLng();
      handlers.current.onStopDrag?.(s.id, round(p.lat), round(p.lng));
    });
    m.addTo(layer);
  });
  if (schoolAt) {
    const icon = L.divIcon({
      className: "",
      html: `<span class="${styles.school}" aria-hidden="true"><i class="pi pi-building"></i></span>`,
      iconSize: [34, 34],
      iconAnchor: [17, 17],
    });
    const name = school.name || "Okul";
    const m = L.marker(schoolAt, { icon, draggable: schoolDraggable, zIndexOffset: 500, title: name });
    m.bindPopup(`<b>${esc(name)}</b><br/><i>Okul</i>`);
    m.on("dragend", () => {
      const p = m.getLatLng();
      handlers.current.onSchoolDrag?.(round(p.lat), round(p.lng));
    });
    m.addTo(layer);
  }
  const buses = [...(hasPoint(vehicle) ? [vehicle] : []), ...vehicles.filter(hasPoint)];
  buses.forEach((v) => {
    const icon = L.divIcon({
      className: "",
      html: `<span class="${styles.bus} ${v.offline ? styles.busOff : ""}"><i class="pi pi-car"></i></span>`,
      iconSize: [36, 36],
      iconAnchor: [18, 18],
    });
    const m = L.marker([Number(v.lat), Number(v.lng)], { icon, zIndexOffset: 1000, title: v.label ?? "Servis aracı" });
    if (v.label) m.bindTooltip(esc(v.label), { direction: "top", offset: [0, -18] });
    m.addTo(layer);
  });
  const key = fitKey ?? "default";
  const all = [...stopLine, ...(schoolAt ? [schoolAt] : []), ...buses.map((v) => [Number(v.lat), Number(v.lng)])];
  if (st.fitted !== key && all.length) {
    fitTo(map, all);
    st.fitted = key;
    st.lastFit = all;
    st.userMoved = false;
  }
}

function fitTo(map, points) {
  if (points.length === 1) map.setView(points[0], 16);
  else map.fitBounds(points, { padding: [32, 32], maxZoom: 17 });
}

function round(v) {
  return Math.round(v * 1e6) / 1e6;
}
