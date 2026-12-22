"use client";

import Card from "@/components/ui/Card";
import { useOccupancyReport } from "../hooks/useReports";
import { directionText, formatNumber, formatPercent, loadTone, occupancySummary } from "../lib/reportUtils";
import { ExportButton, MeterBar, ReportQuery, ReportTable, StatTiles } from "./ReportParts";

const LOAD_HINT = { ok: "", warn: " (yüksek)", danger: " (kapasite dolu/aşıldı)", none: "" };

const columns = [
  { field: "routeName", header: "Güzergâh" },
  { field: "direction", header: "Yön", body: (r) => directionText(r.direction) },
  { field: "assigned", header: "Atanan", align: "right" },
  { field: "capacity", header: "Kapasite", align: "right", body: (r) => r.capacity ?? "—" },
  {
    field: "loadPercent",
    header: "Doluluk",
    body: (r) =>
      r.loadPercent == null ? (
        <span className="muted text-sm">Kapasite bilinmiyor</span>
      ) : (
        <MeterBar percent={r.loadPercent} text={`${formatPercent(r.loadPercent)}${LOAD_HINT[loadTone(r.loadPercent)]}`} tone={loadTone(r.loadPercent)} label="Doluluk" />
      ),
  },
  { field: "trips", header: "Sefer", align: "right" },
  { field: "avgBoarded", header: "Ort. biniş", align: "right", body: (r) => formatNumber(r.avgBoarded, 1) },
  { field: "maxBoarded", header: "En çok biniş", align: "right", body: (r) => r.maxBoarded ?? "—" },
];

/** "Doluluk" sekmesi (API §31 occupancy): güzergâh × yön doluluk ve binişler. */
export default function OccupancyTab({ params, enabled, onExport, exporting }) {
  const query = useOccupancyReport(params, { enabled });
  return (
    <Card
      title="Araç doluluğu"
      subtitle={`Atama sayısı bitiş tarihine (${params.to || "—"}) göre`}
      actions={<ExportButton onClick={() => onExport("occupancy", params)} loading={exporting} disabled={!enabled} />}
    >
      {enabled && (
        <ReportQuery query={query}>
          {(d) => {
            const s = occupancySummary(d.routes);
            return (
              <div className="stack-lg">
                <StatTiles
                  items={[
                    { label: "Güzergâh (yön)", value: s.routes },
                    { label: "Atanan öğrenci", value: s.assigned },
                    { label: "Genel doluluk", value: formatPercent(s.overall), hint: s.unknown ? `${s.unknown} güzergâhta kapasite yok` : undefined },
                    { label: "%85 ve üzeri", value: s.high, tone: s.high > 0 ? "warn" : undefined },
                  ]}
                />
                <ReportTable
                  rows={d.routes}
                  columns={columns}
                  ariaLabel="Güzergâh doluluk tablosu"
                  emptyTitle="Aktif güzergâh yok"
                  emptyMessage="Filtreye uyan aktif güzergâh bulunmuyor."
                />
              </div>
            );
          }}
        </ReportQuery>
      )}
    </Card>
  );
}
