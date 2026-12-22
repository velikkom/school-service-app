"use client";

import Card from "@/components/ui/Card";
import Notice from "@/components/ui/Notice";
import StatusBadge from "@/components/ui/StatusBadge";
import { formatDate } from "@/lib/formatting/date";
import { usePunctualityReport } from "../hooks/useReports";
import { directionText, formatHm, formatRatio, onTimeRatio, onTimeTone } from "../lib/reportUtils";
import { DelayIndicator, ExportButton, MeterBar, ReportQuery, ReportTable, StatTiles } from "./ReportParts";

function groupColumns(nameField, nameHeader) {
  return [
    { field: nameField, header: nameHeader },
    { field: "trips", header: "Sefer", align: "right" },
    { field: "started", header: "Başlayan", align: "right" },
    { field: "cancelled", header: "İptal", align: "right" },
    { field: "onTime", header: "Zamanında", align: "right" },
    { field: "late", header: "Geç", align: "right" },
    {
      key: "onTimeRatio",
      field: "onTime",
      header: "Zamanında oranı",
      sortable: false,
      body: (r) => {
        const ratio = onTimeRatio(r.onTime, r.late);
        return <MeterBar percent={ratio === null ? 0 : ratio * 100} text={formatRatio(ratio)} tone={onTimeTone(ratio)} label="Zamanında oranı" />;
      },
    },
    { field: "avgDelayMinutes", header: "Ort. gecikme", body: (r) => <DelayIndicator minutes={r.avgDelayMinutes} /> },
  ];
}

const routeColumns = groupColumns("routeName", "Güzergâh");
const driverColumns = groupColumns("driverName", "Şoför");

const tripColumns = [
  { field: "businessDate", header: "Tarih", body: (r) => formatDate(r.businessDate) },
  { field: "routeName", header: "Güzergâh" },
  { field: "direction", header: "Yön", body: (r) => directionText(r.direction) },
  { field: "driverName", header: "Şoför", body: (r) => r.driverName || "—" },
  { field: "plannedStartTime", header: "Planlanan", body: (r) => <span className="mono">{formatHm(r.plannedStartTime)}</span> },
  { field: "startedTime", header: "Çıkış", body: (r) => <span className="mono">{formatHm(r.startedTime)}</span> },
  { field: "delayMinutes", header: "Gecikme", body: (r) => <DelayIndicator minutes={r.delayMinutes} /> },
  { field: "status", header: "Durum", body: (r) => (r.status ? <StatusBadge group="tripStatus" value={r.status} /> : "—") },
];

/** "Dakiklik" sekmesi (API §31 punctuality): sefer çıkış gecikmeleri. */
export default function PunctualityTab({ params, enabled, onExport, exporting }) {
  const query = usePunctualityReport(params, { enabled });
  return (
    <div className="stack-lg">
      <Card
        title="Dakiklik özeti"
        subtitle="Zamanında: planlanan saatten en çok 5 dk sonra çıkış"
        actions={<ExportButton onClick={() => onExport("punctuality", params)} loading={exporting} disabled={!enabled} />}
      >
        {enabled && (
          <ReportQuery query={query}>
            {(d) => (
              <StatTiles
                items={[
                  { label: "Toplam sefer", value: d.summary.totalTrips },
                  { label: "Başlayan", value: d.summary.startedCount },
                  { label: "İptal", value: d.summary.cancelledCount, tone: d.summary.cancelledCount > 0 ? "danger" : undefined },
                  { label: "Başlamadı", value: d.summary.notStartedCount },
                  { label: "Zamanında", value: d.summary.onTimeCount, tone: "ok" },
                  { label: "Geç", value: d.summary.lateCount, tone: d.summary.lateCount > 0 ? "warn" : undefined },
                  { label: "Ort. gecikme", value: <DelayIndicator minutes={d.summary.avgDelayMinutes} /> },
                  { label: "Zamanında oranı", value: formatRatio(onTimeRatio(d.summary.onTimeCount, d.summary.lateCount)) },
                ]}
              />
            )}
          </ReportQuery>
        )}
      </Card>

      {enabled && query.data && (
        <>
          <div className="stack-lg">
            <Card title="Güzergâha göre">
              <ReportTable rows={query.data.byRoute} columns={routeColumns} dataKey="routeId" ariaLabel="Güzergâha göre dakiklik" />
            </Card>
            <Card title="Şoföre göre">
              <ReportTable rows={query.data.byDriver} columns={driverColumns} dataKey="driverId" ariaLabel="Şoföre göre dakiklik" />
            </Card>
          </div>
          <Card title="Seferler" subtitle="Tarih ve planlanan saate göre">
            <div className="stack">
              {query.data.truncated && (
                <Notice tone="warn">Liste ilk 2000 seferle sınırlandı. Tamamı için aralığı daraltın veya Excel&apos;e aktarın.</Notice>
              )}
              <ReportTable rows={query.data.trips} columns={tripColumns} dataKey="tripId" ariaLabel="Sefer bazında dakiklik" emptyTitle="Sefer yok" />
            </div>
          </Card>
        </>
      )}
    </div>
  );
}
