"use client";

import { labelOf } from "@/lib/formatting/labels";
import { formatTime, todayISO } from "@/lib/formatting/date";
import { cellsByDate, dayHeader, visibleCells } from "@/features/service-plan/lib/calendar";
import { WEEKDAY_LONG } from "@/features/service-plan/lib/weekdays";
import CalendarCell from "./CalendarCell";
import styles from "../style/servicePlan.module.scss";

/**
 * Masaüstü aylık ızgara: satır = güzergâh, sütun = ayın günleri. Yatay kaydırma kendi kartında (sayfa taşmaz);
 * güzergâh sütunu ve gün başlıkları yapışkan.
 */
export default function CalendarGrid({ calendar, selectMode, selectedIds, onCellClick }) {
  const days = (calendar?.days ?? []).map(dayHeader);
  const today = todayISO();
  const selected = new Set(selectedIds);

  const colClass = (d) =>
    [d.holiday ? styles.holiday : d.weekend ? styles.weekend : "", d.date === today ? styles.today : ""].filter(Boolean).join(" ");

  return (
    <div className={styles.gridWrap} tabIndex={0} role="region" aria-label="Aylık servis takvimi (yatay kaydırılabilir)">
      <table className={styles.grid}>
        <thead>
          <tr>
            <th scope="col" className={styles.cornerHead}>
              Güzergâh
            </th>
            {days.map((d) => (
              <th
                key={d.date}
                scope="col"
                className={`${styles.dayHead} ${colClass(d)}`}
                title={d.holiday ? `Tatil: ${d.holiday.name}` : WEEKDAY_LONG[d.weekday]}
              >
                <span className={styles.dayNum}>{d.day}</span>
                <span className={styles.dayWd}>{d.weekdayShort}</span>
                {d.holiday && (
                  <span className={styles.holidayMark}>
                    Tatil<span className="sr-only">: {d.holiday.name}</span>
                  </span>
                )}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {(calendar?.routes ?? []).map((route) => {
            const byDate = cellsByDate(route.cells);
            const dir = labelOf("direction", route.direction);
            return (
              <tr key={`${route.routeId}-${route.direction}`}>
                <th scope="row" className={styles.routeHead} title={route.routeName}>
                  <span className={styles.routeName}>{route.routeName}</span>
                  <span className={styles.routeMeta}>{dir.label}</span>
                  {route.targetTime && <span className={styles.routeMeta}>Hedef saat {formatTime(route.targetTime)}</span>}
                </th>
                {days.map((d) => {
                  const cells = visibleCells(byDate.get(d.date));
                  return (
                    <td key={d.date} className={`${styles.dayCell} ${colClass(d)}`} title={d.holiday ? `Tatil: ${d.holiday.name}` : undefined}>
                      {cells.length > 0 && (
                        <div className={styles.cellStack}>
                          {cells.map((c, i) => (
                            <CalendarCell
                              key={c.tripId ?? `p-${c.servicePlanId}-${i}`}
                              cell={c}
                              routeName={route.routeName}
                              selectMode={selectMode}
                              selected={c.tripId != null && selected.has(c.tripId)}
                              onClick={(cell) => onCellClick(cell, route)}
                            />
                          ))}
                        </div>
                      )}
                    </td>
                  );
                })}
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
