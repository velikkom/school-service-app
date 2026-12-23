"use client";

import { useId } from "react";
import { Dropdown } from "primereact/dropdown";
import Field from "@/components/ui/Field";
import { labelOf } from "@/lib/formatting/labels";
import { formatTime, todayISO } from "@/lib/formatting/date";
import { routeDays } from "@/features/service-plan/lib/calendar";
import CalendarCell from "./CalendarCell";
import styles from "../style/servicePlan.module.scss";

export const routeKey = (r) => `${r.routeId}-${r.direction}`;

/** Mobil: seçilen güzergâh için gün gün liste (ızgara yerine). */
export default function CalendarDayList({ calendar, routeValue, onRouteChange, selectMode, selectedIds, onCellClick }) {
  const id = useId();
  const routes = calendar?.routes ?? [];
  const route = routes.find((r) => routeKey(r) === routeValue) ?? routes[0];
  const selected = new Set(selectedIds);
  const today = todayISO();
  const options = routes.map((r) => ({
    value: routeKey(r),
    label: `${r.routeName} · ${labelOf("direction", r.direction).short}${r.targetTime ? ` ${formatTime(r.targetTime)}` : ""}`,
  }));

  if (!route) return null;
  const days = routeDays(calendar.days, route);

  return (
    <div className="stack">
      <Field label="Güzergâh" htmlFor={id}>
        <Dropdown inputId={id} value={routeKey(route)} options={options} onChange={(e) => onRouteChange(e.value)} filter emptyFilterMessage="Sonuç yok" />
      </Field>
      <p className="muted text-sm">{labelOf("direction", route.direction).label}</p>
      <ul className={styles.dayList}>
        {days.map((d) => (
          <li key={d.date} className={`${styles.dayRow} ${d.holiday ? styles.dayRow_holiday : ""} ${d.date === today ? styles.today : ""}`}>
            <span className={styles.dayRowDate}>
              {d.day}
              <small>{d.weekdayShort}</small>
            </span>
            <div className={styles.dayRowBody}>
              {d.holiday && (
                <span className="text-sm">
                  <i className="pi pi-sun" aria-hidden="true" /> Tatil: {d.holiday.name}
                </span>
              )}
              {d.cells.map((c, i) => (
                <CalendarCell
                  key={c.tripId ?? `p-${c.servicePlanId}-${i}`}
                  cell={c}
                  routeName={route.routeName}
                  selectMode={selectMode}
                  selected={c.tripId != null && selected.has(c.tripId)}
                  onClick={(cell) => onCellClick(cell, route)}
                />
              ))}
              {!d.holiday && !d.cells.length && <span className="muted text-sm">Sefer yok</span>}
            </div>
          </li>
        ))}
      </ul>
    </div>
  );
}
