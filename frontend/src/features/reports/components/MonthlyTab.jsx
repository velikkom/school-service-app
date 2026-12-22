"use client";

import Card from "@/components/ui/Card";
import { formatPeriod } from "@/lib/formatting/date";
import { formatMoney } from "@/lib/formatting/money";
import { PAYMENT_METHOD_LABELS } from "@/lib/formatting/labels";
import { methodBreakdown, useMonthlySummaryReport } from "../hooks/useReports";
import { formatRatio, onTimeRatio } from "../lib/reportUtils";
import { attendanceColumns } from "./AttendanceTab";
import { DelayIndicator, ExportButton, MeterBar, ReportQuery, ReportTable, StatTiles } from "./ReportParts";
import styles from "../style/reports.module.scss";

const METHODS = Object.keys(PAYMENT_METHOD_LABELS);

/** "Aylık özet" sekmesi (API §31 monthly-summary): operasyon, finans, en çok devamsızlık yapanlar. */
export default function MonthlyTab({ month, enabled, onExport, exporting }) {
  const query = useMonthlySummaryReport(month, { enabled });
  return (
    <div className="stack-lg">
      <Card
        title="Operasyon"
        subtitle={month ? formatPeriod(month) : undefined}
        actions={<ExportButton onClick={() => onExport("monthly", { month })} loading={exporting} disabled={!enabled} />}
      >
        {enabled && (
          <ReportQuery query={query}>
            {(d) => (
              <StatTiles
                items={[
                  { label: "Toplam sefer", value: d.operations.totalTrips },
                  { label: "Tamamlanan", value: d.operations.completed },
                  { label: "İptal", value: d.operations.cancelled, tone: d.operations.cancelled > 0 ? "danger" : undefined },
                  { label: "Zamanında / geç", value: `${d.operations.onTime} / ${d.operations.late}`, hint: `Zamanında oranı ${formatRatio(onTimeRatio(d.operations.onTime, d.operations.late))}` },
                  { label: "Ort. gecikme", value: <DelayIndicator minutes={d.operations.avgDelayMinutes} /> },
                  { label: "Biniş", value: d.operations.boarded, tone: "ok" },
                  { label: "Devamsızlık", value: d.operations.absent, tone: d.operations.absent > 0 ? "warn" : undefined },
                  { label: "Devam oranı", value: formatRatio(d.operations.attendanceRate) },
                ]}
              />
            )}
          </ReportQuery>
        )}
      </Card>

      {enabled && query.data && (
        <div className="grid-2">
          <Card title="Finans" footer={<span className="text-xs muted">Alacak, rapor anındaki toplam alacaktır (tüm dönemler).</span>}>
            <div className="stack-lg">
              <div className={styles.money3}>
                {[
                  ["Tahakkuk (bu ay)", query.data.finance.charged],
                  ["Tahsilat (bu ay)", query.data.finance.collected],
                  ["Toplam alacak", query.data.finance.receivableTotal],
                ].map(([label, value]) => (
                  <div key={label} className={styles.stat}>
                    <span className={styles.statLabel}>{label}</span>
                    <span className={styles.statMoney}>{formatMoney(value)}</span>
                  </div>
                ))}
              </div>
              <div className="stack">
                {methodBreakdown({ totalCollected: query.data.finance.collected, byMethod: query.data.finance.byMethod }, METHODS).map((m) => (
                  <div key={m.method} className={styles.bar}>
                    <div className={styles.barHead}>
                      <span>{PAYMENT_METHOD_LABELS[m.method]}</span>
                      <b className="mono">{formatMoney(m.amount)}</b>
                    </div>
                    <MeterBar percent={m.pct} text={`%${m.pct}`} label={PAYMENT_METHOD_LABELS[m.method]} />
                  </div>
                ))}
              </div>
            </div>
          </Card>
          <Card title="En çok devamsızlık" subtitle="En fazla 5 öğrenci">
            <ReportTable
              rows={query.data.topAbsentees}
              columns={attendanceColumns.filter((c) => ["fullName", "schoolName", "trips", "absent", "absenceRate"].includes(c.field))}
              dataKey="studentId"
              ariaLabel="En çok devamsızlık yapan öğrenciler"
              emptyTitle="Devamsızlık yok"
              emptyMessage="Bu ay devamsızlık kaydı bulunmuyor."
            />
          </Card>
        </div>
      )}
    </div>
  );
}
