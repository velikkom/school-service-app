"use client";

import { useState } from "react";
import { Button } from "primereact/button";
import { InputSwitch } from "primereact/inputswitch";
import ReasonDialog from "@/components/feedback/ReasonDialog";
import ScreenState from "@/components/feedback/ScreenState";
import { toastSuccess } from "@/components/feedback/feedback";
import Notice from "@/components/ui/Notice";
import { useIsMobile } from "@/components/ui/useIsMobile";
import { labelOf } from "@/lib/formatting/labels";
import { formatDate, formatPeriod } from "@/lib/formatting/date";
import { CELL_KIND_LABELS, currentMonth, isSelectableCell, pruneSelection, shiftMonth, tripIndex } from "@/features/service-plan/lib/calendar";
import { summarizeBulk } from "@/features/service-plan/lib/results";
import { useServiceCalendar } from "@/features/service-plan/hooks/useServicePlanQueries";
import { useBulkCancelTrips } from "@/features/service-plan/action/useServicePlanActions";
import CalendarGrid from "./CalendarGrid";
import CalendarDayList, { routeKey } from "./CalendarDayList";
import DayTripDialog from "./DayTripDialog";
import ProjectedDayDialog from "./ProjectedDayDialog";
import BulkEditDialog from "./BulkEditDialog";
import ResultDialog from "./ResultDialog";
import styles from "../style/servicePlan.module.scss";

const LEGEND = ["plan", "modified", "manual", "cancelled", "projected"];

/** Toplu işlem sonucu: tam başarıda toast, atlanan varsa özet dialogu. */
function bulkResult(summary, calendar, verb) {
  const index = tripIndex(calendar);
  const skipped = summary.skipped.map((s) => {
    const t = index.get(s.tripId);
    return {
      key: String(s.tripId),
      label: t ? `${t.routeName} · ${labelOf("direction", t.direction).short} · ${formatDate(t.date)}` : `Sefer #${s.tripId}`,
      reason: s.reason,
    };
  });
  return {
    title: `Toplu ${verb}`,
    summary: `${summary.done} sefer ${verb === "iptal" ? "iptal edildi" : "değiştirildi"}, ${skipped.length} sefer atlandı.`,
    skippedTitle: "Atlanan seferler",
    skipped,
    note: summary.done ? "Etkilenen şoför, hostes, öğrenciler ve velileri tek bir özet bildirim aldı." : null,
  };
}

export default function CalendarTab() {
  const isMobile = useIsMobile();
  const [month, setMonth] = useState(currentMonth);
  const calendar = useServiceCalendar(month);
  const data = calendar.data;

  const [selectMode, setSelectMode] = useState(false);
  const [rawSelected, setSelected] = useState([]);
  const selected = pruneSelection(rawSelected, data);
  const [mobileRoute, setMobileRoute] = useState(null);

  const [dayTripId, setDayTripId] = useState(null);
  const [projected, setProjected] = useState(null);
  const [bulkEditOpen, setBulkEditOpen] = useState(false);
  const [bulkCancelOpen, setBulkCancelOpen] = useState(false);
  const [result, setResult] = useState(null);
  const bulkCancel = useBulkCancelTrips();

  const changeMonth = (delta) => {
    setMonth((m) => shiftMonth(m, delta));
    setSelected([]);
  };

  const toggleSelectMode = (on) => {
    setSelectMode(on);
    if (!on) setSelected([]);
  };

  const onCellClick = (cell, route) => {
    if (selectMode) {
      if (!isSelectableCell(cell)) return;
      setSelected((ids) => (ids.includes(cell.tripId) ? ids.filter((x) => x !== cell.tripId) : [...ids, cell.tripId]));
      return;
    }
    if (cell.kind === "TRIP" && cell.tripId != null) setDayTripId(cell.tripId);
    else if (cell.kind === "PROJECTED") setProjected({ cell, route });
  };

  const finishBulk = (summary, verb) => {
    setSelected([]);
    if (!summary.skipped.length) {
      toastSuccess(
        `${summary.done} sefer ${verb === "iptal" ? "iptal edildi" : "değiştirildi"}`,
        "Şoför, hostes, öğrenciler ve velileri bilgilendirildi."
      );
    } else {
      setResult(bulkResult(summary, data, verb));
    }
  };

  const routes = data?.routes ?? [];

  return (
    <div className="stack">
      <div className={styles.toolbar}>
        <div className={styles.monthNav}>
          <Button type="button" icon="pi pi-chevron-left" text rounded aria-label="Önceki ay" onClick={() => changeMonth(-1)} />
          <span className={styles.monthLabel} aria-live="polite">
            {formatPeriod(month)}
          </span>
          <Button type="button" icon="pi pi-chevron-right" text rounded aria-label="Sonraki ay" onClick={() => changeMonth(1)} />
          {month !== currentMonth() && (
            <Button type="button" label="Bu ay" text onClick={() => {
                setMonth(currentMonth());
                setSelected([]);
              }}
            />
          )}
        </div>
        <label className={styles.toolbarGroup}>
          <InputSwitch checked={selectMode} onChange={(e) => toggleSelectMode(Boolean(e.value))} aria-label="Çoklu seçim" />
          <span>Çoklu seçim</span>
        </label>
      </div>

      <Notice tone="info">
        Bir güne tıklayarak yalnız o günü değiştirebilir veya iptal edebilirsiniz; plan aynı kalır. Değişiklikler şoföre, hostese,
        velilere ve öğrencilere bildirim olarak gider.
      </Notice>

      {selectMode && (
        <div className={styles.selectionBar} role="status">
          <b>{selected.length} sefer seçildi</b>
          <span className="muted text-sm">Yalnız “Planlandı” durumundaki seferler seçilebilir.</span>
          <span className={styles.toolbarGroup}>
            <Button type="button" label="Seçilenleri değiştir" icon="pi pi-pencil" disabled={!selected.length} onClick={() => setBulkEditOpen(true)} />
            <Button
              type="button"
              label="Seçilenleri iptal et"
              icon="pi pi-ban"
              severity="danger"
              outlined
              disabled={!selected.length}
              onClick={() => setBulkCancelOpen(true)}
            />
            {selected.length > 0 && <Button type="button" label="Seçimi temizle" text onClick={() => setSelected([])} />}
          </span>
        </div>
      )}

      {calendar.isPending ? (
        <ScreenState kind="loading" rows={6} />
      ) : calendar.isError ? (
        <ScreenState kind="error" error={calendar.error} onRetry={() => calendar.refetch()} />
      ) : !routes.length ? (
        <ScreenState kind="empty" icon="pi-calendar" title="Bu ay gösterilecek güzergâh yok" message="Aktif güzergâh ekleyin, ardından “Planlar” sekmesinden servis planı girin." />
      ) : isMobile ? (
        <CalendarDayList
          calendar={data}
          routeValue={mobileRoute ?? routeKey(routes[0])}
          onRouteChange={setMobileRoute}
          selectMode={selectMode}
          selectedIds={selected}
          onCellClick={onCellClick}
        />
      ) : (
        <CalendarGrid calendar={data} selectMode={selectMode} selectedIds={selected} onCellClick={onCellClick} />
      )}

      <ul className={styles.legend} aria-label="Takvim açıklaması">
        {LEGEND.map((k) => (
          <li key={k} className={styles.legendItem}>
            <span className={`${styles.swatch} ${styles[`swatch_${k}`]}`} aria-hidden="true" />
            {CELL_KIND_LABELS[k]}
          </li>
        ))}
        <li className={styles.legendItem}>
          <span className={`${styles.swatch} ${styles.swatch_holiday}`} aria-hidden="true" />
          Tatil
        </li>
      </ul>

      {dayTripId != null && <DayTripDialog tripId={dayTripId} onHide={() => setDayTripId(null)} />}
      {projected && (
        <ProjectedDayDialog
          cell={projected.cell}
          route={projected.route}
          onHide={() => setProjected(null)}
          onCreated={(trip) => {
            setProjected(null);
            if (trip?.id != null) setDayTripId(trip.id);
          }}
        />
      )}
      {bulkEditOpen && (
        <BulkEditDialog
          tripIds={selected}
          onHide={() => setBulkEditOpen(false)}
          onDone={(summary) => {
            setBulkEditOpen(false);
            finishBulk(summary, "değişiklik");
          }}
        />
      )}
      <ReasonDialog
        visible={bulkCancelOpen}
        onHide={() => setBulkCancelOpen(false)}
        title="Seçilenleri iptal et"
        subtitle={`${selected.length} sefer seçildi`}
        icon="pi-ban"
        label="İptal gerekçesi"
        required={false}
        placeholder="Örn. okul tatili"
        confirmLabel="Seferleri iptal et"
        warning={{
          tone: "danger",
          title: "Bu işlem geri alınamaz",
          text: "Etkilenen şoför, hostes, öğrenciler ve velileri tarih listesiyle tek bir özet bildirim alır. İptal edilemeyen seferler atlanır.",
        }}
        submitting={bulkCancel.isPending}
        onConfirm={async (reason) => {
          try {
            const resp = await bulkCancel.mutateAsync({ tripIds: selected, reason: reason || undefined });
            setBulkCancelOpen(false);
            finishBulk(summarizeBulk(resp), "iptal");
          } catch {
            // toast mutasyonda
          }
        }}
      />
      <ResultDialog result={result} onHide={() => setResult(null)} />
    </div>
  );
}
