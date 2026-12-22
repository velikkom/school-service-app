"use client";

import { DataTable } from "primereact/datatable";
import { Column } from "primereact/column";
import { Button } from "primereact/button";
import { InputText } from "primereact/inputtext";
import ScreenState from "@/components/feedback/ScreenState";
import { barWidth, delayLabel, delayStatus, formatDelay } from "../lib/reportUtils";
import styles from "../style/reports.module.scss";

/** Rapor sekmeleri (`role="tablist"`); seçili sekme URL'de (`?tab=`). */
export function ReportTabs({ tabs, current, onChange }) {
  return (
    <div className={styles.tabs} role="tablist" aria-label="Rapor sekmeleri">
      {tabs.map((t) => (
        <button
          key={t.key}
          type="button"
          role="tab"
          id={`rep-tab-${t.key}`}
          aria-selected={current === t.key}
          aria-controls={`rep-panel-${t.key}`}
          className={`${styles.tab} ${current === t.key ? styles.tabOn : ""}`}
          onClick={() => onChange(t.key)}
        >
          {t.icon && <i className={`pi ${t.icon}`} aria-hidden="true" />}
          {t.label}
        </button>
      ))}
    </div>
  );
}

/** Sorgu durumları: yükleniyor / 403 / hata; veri varsa children(data). */
export function ReportQuery({ query, rows = 3, children }) {
  if (query.isPending && !query.data) return <ScreenState kind="loading" rows={rows} bare />;
  if (query.isError && !query.data) {
    if (query.error?.status === 403) return <ScreenState kind="forbidden" homeHref="/dashboard" bare compact />;
    return <ScreenState kind="error" error={query.error} onRetry={query.refetch} bare compact />;
  }
  if (!query.data) return null;
  return children(query.data);
}

/** Özet kutucukları: [{ label, value, hint, tone }] */
export function StatTiles({ items }) {
  return (
    <div className={styles.tiles}>
      {items.map((it) => (
        <div key={it.label} className={`${styles.tile} ${it.tone ? styles[`tile_${it.tone}`] : ""}`}>
          <span className={styles.tileLabel}>{it.label}</span>
          <span className={styles.tileValue}>{it.value ?? "—"}</span>
          {it.hint && <span className={styles.tileHint}>{it.hint}</span>}
        </div>
      ))}
    </div>
  );
}

/**
 * Yatay çubuk göstergesi: metin değeri her zaman yanında (yalnız renge dayanmaz).
 * percent 0–100 (sıkıştırılır); tone: ok | warn | danger | none
 */
export function MeterBar({ percent, text, tone = "ok", label }) {
  return (
    <div className={styles.meter}>
      <div
        className={styles.meterTrack}
        role="img"
        aria-label={label ? `${label}: ${text}` : text}
      >
        <div className={`${styles.meterFill} ${styles[`fill_${tone}`] ?? ""}`} style={{ width: `${barWidth(percent)}%` }} />
      </div>
      <span className={styles.meterText}>{text}</span>
    </div>
  );
}

/** Gecikme göstergesi: ikon + metin + renk (zamanında / geç / hesaplanamadı). */
export function DelayIndicator({ minutes }) {
  const status = delayStatus(minutes);
  const icon = { onTime: "pi-check-circle", late: "pi-clock", none: "pi-minus-circle" }[status];
  return (
    <span className={`${styles.delay} ${styles[`delay_${status}`]}`}>
      <i className={`pi ${icon}`} aria-hidden="true" />
      <span>{formatDelay(minutes)}</span>
      <span className="sr-only">({delayLabel(minutes)})</span>
    </span>
  );
}

/** "Excel'e aktar" düğmesi. */
export function ExportButton({ onClick, loading, disabled }) {
  return (
    <Button
      type="button"
      label="Excel'e aktar"
      icon="pi pi-file-excel"
      outlined
      size="small"
      onClick={onClick}
      loading={loading}
      disabled={disabled || loading}
    />
  );
}

/**
 * Sıralanabilir rapor tablosu; mobilde satırlar yığın görünümüne geçer.
 * columns: [{ field, header, body?, sortable?, align?, sortField? }]
 */
export function ReportTable({ rows, columns, dataKey, ariaLabel, emptyTitle = "Kayıt yok", emptyMessage, sortField, sortOrder }) {
  if (!rows.length) {
    return <ScreenState kind="empty" icon="pi-chart-bar" title={emptyTitle} message={emptyMessage ?? "Seçilen aralıkta veri bulunmuyor."} bare compact />;
  }
  return (
    <DataTable
      value={rows}
      dataKey={dataKey}
      responsiveLayout="stack"
      breakpoint="899px"
      sortField={sortField}
      sortOrder={sortOrder}
      removableSort
      aria-label={ariaLabel}
      className={styles.table}
      emptyMessage="Kayıt yok"
      size="small"
      cellMemo={false}
    >
      {columns.map((c) => (
        <Column
          key={c.key ?? c.field}
          field={c.field}
          sortField={c.sortField}
          header={c.header}
          body={c.body}
          sortable={c.sortable !== false}
          className={c.align === "right" ? styles.right : undefined}
          headerClassName={c.align === "right" ? styles.right : undefined}
        />
      ))}
    </DataTable>
  );
}

/** Etiketli tarih / ay alanı (yerel `input type=date|month`). */
export function DateInput({ id, label, value, onChange, max, min, type = "date" }) {
  return (
    <div className={styles.dateField}>
      <label htmlFor={id}>{label}</label>
      <InputText id={id} type={type} value={value} max={max} min={min} onChange={(e) => onChange(e.target.value)} />
    </div>
  );
}
