"use client";

import { Suspense, useState } from "react";
import PageMeta from "@/components/layout/PageMeta";
import ScreenState from "@/components/feedback/ScreenState";
import { SelectFilter } from "@/components/data/ListFilters";
import { useLookup } from "@/components/data/useListState";
import { todayISO } from "@/lib/formatting/date";
import { schoolsService } from "@/features/schools/service/schoolsService";
import { routesService } from "@/features/routes/service/routesService";
import { useDriverOptions } from "@/features/drivers/hooks/useDriverOptions";
import { useCsvExport, useReportTab } from "../hooks/useReportActions";
import { currentMonth, defaultMonthRange, isValidMonth, validateRange } from "../lib/reportUtils";
import AttendanceTab from "./AttendanceTab";
import MonthlyTab from "./MonthlyTab";
import OccupancyTab from "./OccupancyTab";
import OverviewTab from "./OverviewTab";
import PunctualityTab from "./PunctualityTab";
import { DateInput, ReportTabs } from "./ReportParts";
import styles from "../style/reports.module.scss";

const TABS = [
  { key: "ozet", label: "Günlük özet", icon: "pi-calendar" },
  { key: "devam", label: "Devam", icon: "pi-users" },
  { key: "dakiklik", label: "Dakiklik", icon: "pi-clock" },
  { key: "doluluk", label: "Doluluk", icon: "pi-car" },
  { key: "aylik", label: "Aylık özet", icon: "pi-chart-bar" },
];
const TAB_KEYS = TABS.map((t) => t.key);

/** Sekmeye göre gösterilen filtreler (API §31 parametreleri). */
const TAB_FILTERS = {
  devam: ["school", "route"],
  dakiklik: ["route", "driver"],
  doluluk: ["route"],
};

function SchoolSelect({ value, onChange }) {
  const schools = useLookup(["schools"], () => schoolsService.list({ size: 100, sort: "name,asc" }), { label: (s) => s.name });
  return <SelectFilter label="Okul" value={value} onChange={onChange} options={schools.options} filter loading={schools.query.isPending} placeholder="Tüm okullar" />;
}

function RouteSelect({ value, onChange }) {
  const routes = useLookup(["routes"], () => routesService.list({ size: 100, sort: "name,asc" }), { label: (r) => r.name });
  return <SelectFilter label="Güzergâh" value={value} onChange={onChange} options={routes.options} filter loading={routes.query.isPending} placeholder="Tüm güzergâhlar" />;
}

function DriverSelect({ value, onChange }) {
  const drivers = useDriverOptions();
  return <SelectFilter label="Şoför" value={value} onChange={onChange} options={drivers.options} filter loading={drivers.loading} placeholder="Tüm şoförler" />;
}

function ReportsContent() {
  const [tab, setTab] = useReportTab(TAB_KEYS, "ozet");
  const initial = defaultMonthRange();
  const [from, setFrom] = useState(initial.from);
  const [to, setTo] = useState(initial.to);
  const [schoolId, setSchoolId] = useState("");
  const [routeId, setRouteId] = useState("");
  const [driverId, setDriverId] = useState("");
  const [month, setMonth] = useState(currentMonth());
  const { run: exportCsv, busy } = useCsvExport();

  const rangeError = validateRange(from, to);
  const monthError = isValidMonth(month) ? null : "Geçerli bir ay seçin.";
  const filters = TAB_FILTERS[tab] ?? [];
  const today = todayISO();
  const common = { onExport: exportCsv };

  return (
    <div className="stack-lg">
      <ReportTabs tabs={TABS} current={tab} onChange={setTab} />

      {filters.length > 0 && (
        <div className={styles.filterBar} role="group" aria-label="Rapor filtreleri">
          <DateInput id="rep-range-from" label="Başlangıç" value={from} onChange={setFrom} max={to || undefined} />
          <DateInput id="rep-range-to" label="Bitiş" value={to} onChange={setTo} min={from || undefined} />
          {filters.includes("school") && <SchoolSelect value={schoolId} onChange={setSchoolId} />}
          {filters.includes("route") && <RouteSelect value={routeId} onChange={setRouteId} />}
          {filters.includes("driver") && <DriverSelect value={driverId} onChange={setDriverId} />}
          <button
            type="button"
            className={styles.linkBtn}
            onClick={() => {
              const r = defaultMonthRange();
              setFrom(r.from);
              setTo(r.to);
            }}
          >
            Bu ay
          </button>
          {rangeError && (
            <span className={styles.error} role="alert">
              {rangeError}
            </span>
          )}
        </div>
      )}

      {tab === "aylik" && (
        <div className={styles.filterBar} role="group" aria-label="Rapor filtreleri">
          <DateInput id="rep-month" label="Ay" type="month" value={month} onChange={setMonth} max={today.slice(0, 7)} />
          {monthError && (
            <span className={styles.error} role="alert">
              {monthError}
            </span>
          )}
        </div>
      )}

      <div role="tabpanel" id={`rep-panel-${tab}`} aria-labelledby={`rep-tab-${tab}`}>
        {tab === "ozet" && <OverviewTab />}
        {tab === "devam" && <AttendanceTab {...common} params={{ from, to, schoolId, routeId }} enabled={!rangeError} exporting={busy === "attendance"} />}
        {tab === "dakiklik" && <PunctualityTab {...common} params={{ from, to, routeId, driverId }} enabled={!rangeError} exporting={busy === "punctuality"} />}
        {tab === "doluluk" && <OccupancyTab {...common} params={{ from, to, routeId }} enabled={!rangeError} exporting={busy === "occupancy"} />}
        {tab === "aylik" && <MonthlyTab {...common} month={month} enabled={!monthError} exporting={busy === "monthly"} />}
      </div>
    </div>
  );
}

/** ADMIN "Raporlar": günlük özet + tahsilat (§14) ve devam / dakiklik / doluluk / aylık özet (§31) sekmeleri. */
export default function ReportsScreen() {
  return (
    <>
      <PageMeta title="Raporlar" />
      <Suspense fallback={<ScreenState kind="loading" rows={3} />}>
        <ReportsContent />
      </Suspense>
    </>
  );
}
