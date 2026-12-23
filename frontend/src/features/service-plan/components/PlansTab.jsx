"use client";

import { useState } from "react";
import { Button } from "primereact/button";
import { DataTable } from "primereact/datatable";
import { Column } from "primereact/column";
import { Dropdown } from "primereact/dropdown";
import ScreenState from "@/components/feedback/ScreenState";
import { confirmAction, toastSuccess } from "@/components/feedback/feedback";
import StatusBadge from "@/components/ui/StatusBadge";
import VehiclePlate from "@/components/ui/VehiclePlate";
import { labelOf } from "@/lib/formatting/labels";
import { formatDate, formatTime, todayISO } from "@/lib/formatting/date";
import { formatWeekdays } from "@/features/service-plan/lib/weekdays";
import { planPhase, planRangeText } from "@/features/service-plan/lib/planForm";
import { planResultText, summarizeGenerate, summarizePlanResult } from "@/features/service-plan/lib/results";
import { useServicePlans } from "@/features/service-plan/hooks/useServicePlanQueries";
import { useEndPlan, useGenerateTrips } from "@/features/service-plan/action/useServicePlanActions";
import PlanFormDialog from "./PlanFormDialog";
import ResultDialog from "./ResultDialog";
import styles from "../style/servicePlan.module.scss";

const FILTERS = [
  { value: "all", label: "Tüm planlar" },
  { value: "today", label: "Bugün geçerli olanlar" },
];

const PHASE = {
  active: { tone: "ok", icon: "pi-check-circle", label: "Geçerli" },
  future: { tone: "info", icon: "pi-clock", label: "İleride başlıyor" },
  ended: { tone: "muted", icon: "pi-stop-circle", label: "Bitti" },
};

const skippedRows = (skipped) =>
  skipped.map((s, i) => ({
    key: `${s.planId ?? ""}-${s.date ?? ""}-${s.tripId ?? ""}-${i}`,
    label: [s.routeName, s.date ? formatDate(s.date) : null].filter(Boolean).join(" · ") || "Gün",
    reason: s.reason,
  }));

export default function PlansTab() {
  const [filter, setFilter] = useState("all");
  const today = todayISO();
  const plans = useServicePlans(filter === "today" ? { activeOn: today } : {});
  const [editing, setEditing] = useState(null); // null | "new" | plan
  const [result, setResult] = useState(null);
  const endPlan = useEndPlan();
  const generate = useGenerateTrips();

  const showPlanResult = (summary, title) => {
    if (summary.skipped.length) {
      setResult({ title, summary: planResultText(summary), skippedTitle: "Atlanan günler (çakışma)", skipped: skippedRows(summary.skipped) });
    } else {
      toastSuccess(title, summary.hasCounts ? planResultText(summary) : undefined);
    }
  };

  const onEnd = async (plan) => {
    const future = plan.validFrom > today;
    const ok = await confirmAction({
      title: "Planı bitir",
      message: `${plan.routeName} planı ${
        future ? "henüz başlamadığı için silinecek" : "dün itibarıyla bitirilecek"
      }. Bugünden itibaren bu plandan oluşturulmuş ve elle değiştirilmemiş planlı seferler kaldırılır; elle değiştirilmiş günler korunur.`,
      acceptLabel: "Planı bitir",
      tone: "danger",
    });
    if (!ok) return;
    try {
      const resp = await endPlan.mutateAsync(plan.id);
      showPlanResult(summarizePlanResult(resp), "Plan bitirildi");
    } catch {
      // toast mutasyonda
    }
  };

  const onGenerate = async () => {
    try {
      const s = summarizeGenerate(await generate.mutateAsync());
      const summary = `${s.created} sefer oluşturuldu${s.skipped.length ? `, ${s.skipped.length} gün atlandı` : ""}.`;
      if (s.skipped.length) setResult({ title: "Seferler oluşturuldu", summary, skippedTitle: "Atlanan günler", skipped: skippedRows(s.skipped) });
      else toastSuccess("Seferler oluşturuldu", summary);
    } catch {
      // toast mutasyonda
    }
  };

  const rows = plans.data ?? [];

  return (
    <div className="stack">
      <div className={styles.toolbar}>
        <div className={styles.toolbarGroup}>
          <Dropdown value={filter} options={FILTERS} onChange={(e) => setFilter(e.value)} aria-label="Plan filtresi" />
        </div>
        <div className={styles.toolbarGroup}>
          <Button
            type="button"
            label="Seferleri şimdi oluştur"
            icon="pi pi-refresh"
            outlined
            loading={generate.isPending}
            onClick={onGenerate}
            tooltip="Önümüzdeki 14 günün eksik seferlerini plandan oluşturur (her gece otomatik yapılır)."
            tooltipOptions={{ position: "bottom" }}
          />
          <Button type="button" label="Yeni plan" icon="pi pi-plus" onClick={() => setEditing("new")} />
        </div>
      </div>

      {plans.isPending ? (
        <ScreenState kind="loading" rows={5} />
      ) : plans.isError ? (
        <ScreenState kind="error" error={plans.error} onRetry={() => plans.refetch()} />
      ) : !rows.length ? (
        <ScreenState
          kind="empty"
          icon="pi-calendar-plus"
          title="Henüz servis planı yok"
          message="Her güzergâh için bir kez plan girin; seferler her gün otomatik oluşturulsun."
          action={<Button type="button" label="Yeni plan" icon="pi pi-plus" onClick={() => setEditing("new")} />}
        />
      ) : (
        <DataTable value={rows} dataKey="id" responsiveLayout="stack" breakpoint="899px" className={styles.table} aria-label="Servis planları" emptyMessage="Kayıt yok">
          <Column
            header="Güzergâh"
            body={(p) => (
              <span className={styles.stackCell}>
                <b>{p.routeName}</b>
                <span className="muted text-sm">
                  {labelOf("direction", p.direction).label}
                  {p.targetTime ? ` · hedef ${formatTime(p.targetTime)}` : ""}
                </span>
              </span>
            )}
          />
          <Column header="Araç" body={(p) => <VehiclePlate plate={p.vehiclePlate} />} />
          <Column header="Şoför" body={(p) => p.driverFullName ?? "—"} />
          <Column header="Hostes" body={(p) => p.hostessFullName ?? <span className="muted">Hostes yok</span>} />
          <Column header="Çıkış" body={(p) => (p.plannedStartTime ? formatTime(p.plannedStartTime) : "—")} />
          <Column header="Günler" body={(p) => formatWeekdays(p.weekdays)} />
          <Column
            header="Geçerlilik"
            body={(p) => {
              const ph = PHASE[planPhase(p, today)];
              return (
                <span className={styles.stackCell}>
                  <span>{planRangeText(p, formatDate)}</span>
                  <StatusBadge tone={ph.tone} icon={ph.icon} label={ph.label} />
                </span>
              );
            }}
          />
          <Column
            header={<span className="sr-only">İşlemler</span>}
            body={(p) => (
              <span className={styles.rowActions}>
                <Button type="button" icon="pi pi-pencil" text aria-label={`${p.routeName} planını düzenle`} onClick={() => setEditing(p)} />
                {planPhase(p, today) !== "ended" && (
                  <Button
                    type="button"
                    icon="pi pi-stop-circle"
                    text
                    severity="danger"
                    aria-label={`${p.routeName} planını bitir`}
                    disabled={endPlan.isPending}
                    onClick={() => onEnd(p)}
                  />
                )}
              </span>
            )}
          />
        </DataTable>
      )}

      {editing && (
        <PlanFormDialog
          plan={editing === "new" ? null : editing}
          onHide={() => setEditing(null)}
          onSaved={(summary, isNew) => {
            setEditing(null);
            showPlanResult(summary, isNew ? "Plan oluşturuldu" : "Plan güncellendi");
          }}
        />
      )}
      <ResultDialog result={result} onHide={() => setResult(null)} />
    </div>
  );
}
