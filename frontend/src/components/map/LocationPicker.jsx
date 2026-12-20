"use client";

import { useId } from "react";
import dynamic from "next/dynamic";
import { Button } from "primereact/button";
import ScreenState from "@/components/feedback/ScreenState";
import styles from "./LocationPicker.module.scss";

const RouteMap = dynamic(() => import("@/components/map/RouteMap"), { ssr: false, loading: () => <ScreenState kind="loading" rows={2} /> });

const HOME_PIN_ID = "home";
// RouteMap'in hasPoint'i statik import edilmez (Leaflet paketini dinamik yüklemenin dışına çekerdi).
const hasPoint = (p) => p != null && p.lat != null && p.lng != null;

/**
 * Haritadan konum seçici (okul formu V23, öğrenci evi V24): tıkla = iğne koy, sürükle = düzelt, "Konumu temizle".
 * Enlem/boylam salt-okunur gösterilir. `onChange(lat, lng)` ikisini birlikte verir (temizlemede `null, null`);
 * çağıran ikisini birlikte yazıp birlikte doğrulamalıdır.
 *
 * - `pin`: "school" → okul işareti (bina ikonu, sürüklenebilir); "home" → "Ev" yazılı iğne (sürüklenebilir).
 * - `reference`: { lat, lng, name } — yalnız "home" için, sürüklenemeyen okul işareti; harita açılışta buna
 *   (ve varsa eve) sığdırılır. Konum yoksa harita varsayılan merkezde açılır.
 * - `label`, `help`, `error`: alan başlığı, yardım ve hata metni (hata varken yardım gizlenir).
 */
export default function LocationPicker({
  latitude,
  longitude,
  onChange,
  pin = "school",
  pinName,
  reference = null,
  label,
  help,
  error,
  emptyText = "Konum işaretlenmedi — haritada yerine tıklayın.",
  fitKey,
  ariaLabel,
  labelId,
}) {
  const autoId = useId();
  const headingId = labelId ?? `loc-${autoId}`;
  const located = latitude != null && longitude != null;
  const point = located ? { lat: latitude, lng: longitude } : null;
  const mapProps =
    pin === "home"
      ? {
          school: hasPoint(reference) ? reference : null,
          stops: point ? [{ id: HOME_PIN_ID, ...point, seq: "Ev", title: pinName || "Ev", highlight: true }] : [],
          onStopDrag: (_id, lat, lng) => onChange(lat, lng),
        }
      : {
          school: point ? { ...point, name: pinName || "Okul" } : null,
          onSchoolDrag: (lat, lng) => onChange(lat, lng),
        };

  return (
    <div className={styles.field} role="group" aria-labelledby={headingId}>
      {label && (
        <span id={headingId} className={styles.label}>
          {label}
        </span>
      )}
      <div className="stack">
        <RouteMap {...mapProps} onMapClick={(lat, lng) => onChange(lat, lng)} height={280} fitKey={fitKey} ariaLabel={ariaLabel ?? label} />
        <div className={styles.coords}>
          <span className="text-sm" aria-live="polite">
            {located ? (
              <>
                <i className="pi pi-map-marker" aria-hidden="true" /> Enlem <b className="mono">{latitude}</b> · Boylam <b className="mono">{longitude}</b>
              </>
            ) : (
              <span className="muted">{emptyText}</span>
            )}
          </span>
          {located && <Button type="button" label="Konumu temizle" icon="pi pi-times" size="small" text severity="secondary" onClick={() => onChange(null, null)} />}
        </div>
      </div>
      {error ? (
        <span className={styles.error} role="alert">
          {error}
        </span>
      ) : (
        help && <span className={styles.help}>{help}</span>
      )}
    </div>
  );
}
