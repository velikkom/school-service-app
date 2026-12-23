"use client";

import { useMemo, useState } from "react";
import Link from "next/link";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { DataTable } from "primereact/datatable";
import { Column } from "primereact/column";
import { Button } from "primereact/button";
import ScreenState from "@/components/feedback/ScreenState";
import { confirmAction, toastError, toastInfo, toastSuccess } from "@/components/feedback/feedback";
import { SearchFilter, SelectFilter } from "@/components/data/ListFilters";
import { useLookup } from "@/components/data/useListState";
import Notice from "@/components/ui/Notice";
import { formatPeriod, formatRelativeDateTime, formatDate, todayISO } from "@/lib/formatting/date";
import { formatMoney } from "@/lib/formatting/money";
import { formatPhone } from "@/lib/formatting/phone";
import { errorMessage } from "@/lib/http/apiError";
import { schoolsService } from "@/features/schools/service/schoolsService";
import { debtorsService } from "@/features/payments/service/debtorsService";
import { paymentKeys } from "@/features/payments/hooks/keys";
import { overdueLabel, overdueTone, overdueToneText, relativeDays, summarizeReminderResult, telHref } from "@/features/payments/lib/debtors";
import styles from "../style/payments.module.scss";
import { dayOfMonthText } from "@/lib/formatting/dayOfMonth";

const MIN_DAYS_OPTIONS = [
  { value: "1", label: "Gecikmede (1+ gün)" },
  { value: "16", label: "15 günü aşan" },
  { value: "30", label: "30+ gün" },
  { value: "60", label: "60+ gün" },
];

const TONE_ICON = { none: "pi-minus-circle", neutral: "pi-check-circle", warn: "pi-clock", danger: "pi-exclamation-triangle" };

function OverdueIndicator({ days }) {
  const tone = overdueTone(days);
  return (
    <span className={`${styles.overdue} ${styles[`overdue_${tone}`]}`}>
      <i className={`pi ${TONE_ICON[tone]}`} aria-hidden="true" />
      <span>{overdueLabel(days)}</span>
      <span className="sr-only">({overdueToneText(days)})</span>
    </span>
  );
}

function ParentsCell({ parents }) {
  if (!parents.length) return <span className="muted">Veli yok</span>;
  return (
    <ul className={styles.parentList}>
      {parents.map((p) => {
        const href = telHref(p.phone);
        return (
          <li key={p.parentId ?? p.fullName}>
            <span>{p.fullName || "Adsız veli"}</span>
            {href ? (
              <a href={href} className={styles.tel} aria-label={`${p.fullName || "Veli"} telefonunu ara: ${formatPhone(p.phone)}`}>
                <i className="pi pi-phone" aria-hidden="true" />
                {formatPhone(p.phone)}
              </a>
            ) : (
              <span className="muted text-xs">Telefon yok</span>
            )}
          </li>
        );
      })}
    </ul>
  );
}

function LastReminderCell({ value }) {
  if (!value) return <span className="muted">Gönderilmedi</span>;
  const rel = relativeDays(value, todayISO(), (v) => todayISO(new Date(v)));
  return (
    <span className={styles.stackCell}>
      <span>{formatRelativeDateTime(value)}</span>
      {rel && rel !== "bugün" && <span className="muted text-xs">{rel}</span>}
    </span>
  );
}

function Tiles({ data }) {
  const items = [
    { label: "Borçlu öğrenci", value: data.totals.students },
    { label: "Toplam bakiye", value: formatMoney(data.totals.balance) },
    { label: "Geciken tutar", value: formatMoney(data.totals.overdueAmount), tone: Number(data.totals.overdueAmount) > 0 ? "danger" : undefined },
    { label: "Son ödeme günü", value: data.dueDay ? `Her ayın ${dayOfMonthText(data.dueDay)}` : "Tanımlı değil", small: true },
  ];
  return (
    <div className={styles.tiles}>
      {items.map((it) => (
        <div key={it.label} className={`${styles.tile} ${it.tone ? styles[`tile_${it.tone}`] : ""}`}>
          <span className={styles.tileLabel}>{it.label}</span>
          <span className={`${styles.tileValue} ${it.small ? styles.tileValueSmall : ""}`}>{it.value ?? "—"}</span>
        </div>
      ))}
    </div>
  );
}

/** ADMIN "Borçlu veliler" (API §32): liste, filtreler, tekil/toplu hatırlatma, Excel'e aktar. */
export default function DebtorsTab() {
  const qc = useQueryClient();
  const [minDays, setMinDays] = useState("");
  const [schoolId, setSchoolId] = useState("");
  const [q, setQ] = useState("");
  const [selectedIds, setSelectedIds] = useState([]);
  const [exporting, setExporting] = useState(false);
  const [busyId, setBusyId] = useState(null);

  const params = useMemo(() => ({ minDaysOverdue: minDays, schoolId, q }), [minDays, schoolId, q]);
  const isFiltered = Boolean(minDays || schoolId || q);
  const query = useQuery({ queryKey: paymentKeys.debtors(params), queryFn: () => debtorsService.list(params), placeholderData: keepPreviousData });
  const schools = useLookup(["schools"], () => schoolsService.list({ size: 100, sort: "name,asc" }), { label: (s) => s.name });

  const data = query.data;
  const rows = useMemo(() => data?.rows ?? [], [data]);
  const byId = useMemo(() => new Map(rows.map((r) => [String(r.studentId), r])), [rows]);
  const selection = selectedIds.map((id) => byId.get(String(id))).filter(Boolean);
  const nameOf = (id) => byId.get(String(id))?.fullName ?? `Öğrenci #${id}`;

  const remind = useMutation({
    mutationFn: (ids) => debtorsService.remind(ids),
    onSuccess: () => qc.invalidateQueries({ queryKey: ["billing", "debtors"] }),
  });

  const send = async (ids) => {
    try {
      const result = await remind.mutateAsync(ids);
      const t = summarizeReminderResult(result, nameOf);
      (t.severity === "success" ? toastSuccess : toastInfo)(t.summary, t.detail);
      setSelectedIds((cur) => cur.filter((id) => !ids.map(String).includes(String(id))));
    } catch (err) {
      toastError("Hatırlatma gönderilemedi", errorMessage(err, "Hatırlatma gönderilemedi."));
    }
  };

  const remindOne = async (row) => {
    setBusyId(row.studentId);
    try {
      await send([row.studentId]);
    } finally {
      setBusyId(null);
    }
  };

  const remindSelected = async () => {
    const ids = selection.map((r) => r.studentId);
    if (!ids.length) return;
    const ok = await confirmAction({
      title: "Seçilenlere hatırlat",
      message: `${ids.length} öğrencinin velilerine ödeme hatırlatması gönderilecek. Bildirimde tutar yazmaz; aynı öğrenciye günde en çok bir kez gider.`,
      acceptLabel: "Hatırlatma gönder",
      tone: "info",
    });
    if (ok) await send(ids);
  };

  const exportCsv = async () => {
    setExporting(true);
    try {
      const name = await debtorsService.exportCsv(params);
      toastSuccess("Dosya indirildi", name);
    } catch (err) {
      toastError("Dosya indirilemedi", errorMessage(err, "Liste dışa aktarılamadı."));
    } finally {
      setExporting(false);
    }
  };

  let body;
  if (query.isPending && !data) {
    body = <ScreenState kind="loading" bare rows={4} title="Liste yükleniyor" />;
  } else if (query.isError && !data) {
    body =
      query.error?.status === 403 ? (
        <ScreenState kind="forbidden" bare homeHref="/dashboard" />
      ) : (
        <ScreenState kind="error" bare error={query.error} onRetry={() => query.refetch()} />
      );
  } else if (!rows.length) {
    body = isFiltered ? (
      <ScreenState kind="empty" bare compact icon="pi-filter-slash" title="Filtreye uyan kayıt yok" message="Filtreleri değiştirip tekrar deneyin." />
    ) : (
      <ScreenState kind="empty" bare icon="pi-check-circle" title="Borçlu veli yok" message="Bakiyesi olan öğrenci bulunmuyor." />
    );
  } else {
    body = (
      <DataTable
        value={rows}
        dataKey="studentId"
        selectionMode="checkbox"
        selection={selection}
        onSelectionChange={(e) => setSelectedIds((e.value ?? []).map((r) => r.studentId))}
        responsiveLayout="stack"
        breakpoint="899px"
        removableSort
        loading={Boolean(query.isFetching && query.isPlaceholderData)}
        aria-label="Borçlu veliler"
        className={styles.table}
        emptyMessage="Kayıt yok"
        size="small"
        cellMemo={false}
      >
        <Column selectionMode="multiple" headerStyle={{ width: "3rem" }} />
        <Column
          field="fullName"
          header="Öğrenci"
          sortable
          body={(r) => (
            <Link href={`/ogrenciler/${r.studentId}?tab=finans`} className={styles.studentLink}>
              {r.fullName || `Öğrenci #${r.studentId}`}
            </Link>
          )}
        />
        <Column field="schoolName" header="Okul" sortable body={(r) => r.schoolName || "—"} />
        <Column field="parents" header="Veliler" body={(r) => <ParentsCell parents={r.parents} />} />
        <Column field="balanceValue" header="Bakiye" sortable className={styles.right} headerClassName={styles.right} body={(r) => <b className="mono">{formatMoney(r.balance)}</b>} />
        <Column field="overdueValue" header="Geciken tutar" sortable className={styles.right} headerClassName={styles.right} body={(r) => <span className="mono">{formatMoney(r.overdueAmount)}</span>} />
        <Column
          field="unpaidCount"
          header="Ödenmemiş dönemler"
          sortable
          body={(r) =>
            r.unpaidPeriods.length ? (
              <span className={styles.stackCell}>
                <span>{r.unpaidPeriods.length} dönem</span>
                <span className="muted text-xs">{r.unpaidPeriods.map(formatPeriod).join(", ")}</span>
              </span>
            ) : (
              "—"
            )
          }
        />
        <Column
          field="daysValue"
          header="Gecikme"
          sortable
          body={(r) => (
            <span className={styles.stackCell}>
              <OverdueIndicator days={r.daysOverdue} />
              {r.dueDate && r.daysOverdue > 0 && <span className="muted text-xs">Son gün {formatDate(r.dueDate)}</span>}
            </span>
          )}
        />
        <Column field="lastReminderValue" header="Son hatırlatma" sortable body={(r) => <LastReminderCell value={r.lastReminderAt} />} />
        <Column
          header="İşlemler"
          className={styles.actionsCell}
          body={(r) => (
            <Button
              type="button"
              label="Hatırlat"
              icon="pi pi-bell"
              size="small"
              text
              loading={busyId === r.studentId}
              disabled={remind.isPending || !r.parents.length}
              aria-label={r.parents.length ? `${r.fullName} için velilere hatırlatma gönder` : `${r.fullName}: velisi yok, hatırlatma gönderilemez`}
              onClick={() => remindOne(r)}
            />
          )}
        />
      </DataTable>
    );
  }

  return (
    <div className="stack-lg">
      {data && !data.dueDay && (
        <Notice tone="warn" title="Son ödeme günü ayarlanmadığı için gecikme hesaplanmıyor" action={<Link href="/ayarlar#odeme-hatirlatmalari">Ayarlara git</Link>}>
          Otomatik hatırlatmalar da kapalı. Kurum Ayarları → Ödeme hatırlatmaları bölümünden son ödeme gününü belirleyin.
        </Notice>
      )}
      {data && <Tiles data={data} />}

      <section className={styles.card} aria-label="Borçlu veliler listesi">
        <div className={styles.toolbar}>
          <div className={styles.filters} role="group" aria-label="Borçlu veli filtreleri">
            <SelectFilter label="Gecikme" value={minDays} onChange={setMinDays} options={MIN_DAYS_OPTIONS} placeholder="Tümü" />
            <SelectFilter label="Okul" value={schoolId} onChange={setSchoolId} options={schools.options} filter loading={schools.query.isPending} placeholder="Tüm okullar" />
            <SearchFilter label="Ara" placeholder="Öğrenci veya veli adı" value={q} onChange={setQ} />
          </div>
          <div className={styles.actions}>
            <Button
              type="button"
              label={selection.length ? `Seçilenlere hatırlat (${selection.length})` : "Seçilenlere hatırlat"}
              icon="pi pi-send"
              size="small"
              onClick={remindSelected}
              disabled={!selection.length || remind.isPending}
              loading={remind.isPending && busyId === null}
            />
            <Button type="button" label="Excel'e aktar" icon="pi pi-file-excel" outlined size="small" onClick={exportCsv} loading={exporting} disabled={exporting} />
          </div>
        </div>
        <div className={styles.body}>{body}</div>
        <footer className={styles.foot}>
          Gecikme: 1–15 gün uyarı, 15 günü aşan kırmızı. Elle hatırlatma aynı öğrenciye günde bir kez gider; bildirimde tutar yazmaz.
          {data?.asOf && <> Hesaplama tarihi: {formatDate(data.asOf)}.</>}
        </footer>
      </section>
    </div>
  );
}
