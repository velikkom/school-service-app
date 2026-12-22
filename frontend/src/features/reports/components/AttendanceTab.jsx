"use client";

import Card from "@/components/ui/Card";
import { useAttendanceReport } from "../hooks/useReports";
import { absenceTone, formatRatio } from "../lib/reportUtils";
import { ExportButton, MeterBar, ReportQuery, ReportTable, StatTiles } from "./ReportParts";

export const attendanceColumns = [
  { field: "fullName", header: "Öğrenci" },
  { field: "schoolName", header: "Okul", body: (r) => r.schoolName || "—" },
  { field: "routeNames", header: "Güzergâh", sortable: false, body: (r) => (r.routeNames.length ? r.routeNames.join(", ") : "—") },
  { field: "trips", header: "Sefer", align: "right" },
  { field: "boarded", header: "Bindi", align: "right" },
  { field: "absent", header: "Gelmedi", align: "right" },
  { field: "noRecord", header: "Kayıt yok", align: "right" },
  {
    field: "absenceRate",
    header: "Devamsızlık",
    body: (r) => <MeterBar percent={Number(r.absenceRate) * 100} text={formatRatio(r.absenceRate)} tone={absenceTone(r.absenceRate)} label="Devamsızlık oranı" />,
  },
];

/** "Devam" sekmesi (API §31 attendance): öğrenci bazında biniş / devamsızlık. */
export default function AttendanceTab({ params, enabled, onExport, exporting }) {
  const query = useAttendanceReport(params, { enabled });
  return (
    <Card
      title="Öğrenci devamı"
      subtitle="Gerçekleşen seferlerin yolcu listesine göre"
      actions={<ExportButton onClick={() => onExport("attendance", params)} loading={exporting} disabled={!enabled} />}
    >
      {enabled && (
        <ReportQuery query={query}>
          {(d) => (
            <div className="stack-lg">
              <StatTiles
                items={[
                  { label: "Öğrenci", value: d.totals.students },
                  { label: "Sefer", value: d.totals.trips },
                  { label: "Biniş", value: d.totals.boarded, tone: "ok" },
                  { label: "Devamsızlık", value: d.totals.absent, tone: d.totals.absent > 0 ? "warn" : undefined },
                  { label: "Kayıt yok", value: d.totals.noRecord },
                  { label: "Devam oranı", value: formatRatio(d.totals.attendanceRate) },
                ]}
              />
              <ReportTable
                rows={d.rows}
                columns={attendanceColumns}
                dataKey="studentId"
                ariaLabel="Öğrenci devam tablosu"
                emptyTitle="Devam verisi yok"
                emptyMessage="Seçilen aralık ve filtrelerde sefere girmiş öğrenci bulunmuyor."
              />
            </div>
          )}
        </ReportQuery>
      )}
    </Card>
  );
}
