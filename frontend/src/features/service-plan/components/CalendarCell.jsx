"use client";

import { cellTitle, classifyCell, isSelectableCell, shortName } from "@/features/service-plan/lib/calendar";
import styles from "../style/servicePlan.module.scss";

const FLAG = {
  modified: "pi-pencil",
  manual: "pi-user-edit",
  cancelled: "pi-ban",
  projected: "pi-calendar",
};

const STATUS_FLAG = { IN_PROGRESS: "pi-wifi", COMPLETED: "pi-check" };

/**
 * Takvim hücresi (TRIP/PROJECTED). Çoklu seçim modunda yalnız planlı gerçek seferler seçilebilir; diğerleri devre dışı.
 * Durum hem renk hem ikon hem de erişilebilir metinle (aria-label) verilir.
 */
export default function CalendarCell({ cell, routeName, selectMode, selected, onClick }) {
  const kind = classifyCell(cell);
  const selectable = isSelectableCell(cell);
  const disabled = selectMode && !selectable;
  const flag = selectMode && selected ? "pi-check-circle" : FLAG[kind] ?? STATUS_FLAG[cell.status];
  const time = cell.plannedStartTime ? String(cell.plannedStartTime).slice(0, 5) : null;
  const name = shortName(cell.driverFullName) || "Şoför yok";
  const label = cellTitle(cell, routeName);
  const cls = [
    styles.cell,
    styles[`cell_${kind}`],
    selectMode && selectable ? styles.cellSelectable : "",
    disabled ? styles.cellDisabled : "",
    selected ? styles.cellSelected : "",
  ]
    .filter(Boolean)
    .join(" ");

  return (
    <button
      type="button"
      className={cls}
      title={label}
      aria-label={label}
      aria-pressed={selectMode ? Boolean(selected) : undefined}
      disabled={disabled}
      onClick={() => onClick?.(cell)}
    >
      {flag && <i className={`pi ${flag} ${styles.cellFlag}`} aria-hidden="true" />}
      <span className={styles.cellName}>
        {kind === "cancelled" ? "İptal" : name}
      </span>
      <span className={styles.cellPlate}>
        {[time, cell.vehiclePlate].filter(Boolean).join(" · ") || "—"}
      </span>
    </button>
  );
}
