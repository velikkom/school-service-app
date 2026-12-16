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
 *
 * Görünüm yalnız ilk veride (ya da `fitKey` değişince) noktalara sığdırılır; canlı güncellemede yakınlaştırma bozulmaz.
 */
export default function RouteMap({ stops = [], vehicle = null, vehicles = [], onMapClick, onStopDrag, height = 360, fitKey, ariaLabel = "Güzergâh haritası" }) {
  const box = useRef(null);
  const state = useRef({ L: null, map: null, layer: null, fitted: null });
  const handlers = useRef({ onMapClick, onStopDrag });
  const [ready, setReady] = useState(0);

  useEffect(() => {
    handlers.current = { onMapClick, onStopDrag };
  });

  useEffect(() => {
    let cancelled = false;
    import("leaflet").then((mod) => {
      if (cancelled || !box.current || state.current.map) return;
      const L = mod.default ?? mod;
      const map = L.map(box.current, { zoomControl: true, attributionControl: true }).setView(DEFAULT_CENTER, 12);
      L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
        maxZoom: 19,
        attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
      }).addTo(map);
      map.on("click", (e) => handlers.current.onMapClick?.(round(e.latlng.lat), round(e.latlng.lng)));
      state.current = { L, map, layer: L.layerGroup().addTo(map), fitted: null };
      setReady((n) => n + 1);
    });
    const current = state;
    return () => {
      cancelled = true;
      current.current.map?.remove();
      current.current = { L: null, map: null, layer: null, fitted: null };
    };
  }, []);

  useEffect(() => {
    drawMap(state.current, { stops, vehicle, vehicles, fitKey, draggable: Boolean(onStopDrag) }, handlers);
  }, [ready, stops, vehicle, vehicles, fitKey, onStopDrag]);

  return <div ref={box} className={styles.map} style={{ height }} role="region" aria-label={ariaLabel} data-testid="route-map" />;
}

function drawMap(st, { stops, vehicle, vehicles, fitKey, draggable }, handlers) {
  const { L, map, layer } = st;
  if (!L || !map) return;
  layer.clearLayers();
  const pts = stops.filter(hasPoint);
  const line = pts.map((s) => [Number(s.lat), Number(s.lng)]);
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
  const all = [...line, ...buses.map((v) => [Number(v.lat), Number(v.lng)])];
  if (st.fitted !== key && all.length) {
    if (all.length === 1) map.setView(all[0], 16);
    else map.fitBounds(all, { padding: [32, 32], maxZoom: 17 });
    st.fitted = key;
  }
}

function round(v) {
  return Math.round(v * 1e6) / 1e6;
}
