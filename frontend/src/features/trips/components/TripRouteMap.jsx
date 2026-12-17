"use client";

import dynamic from "next/dynamic";
import { useQuery } from "@tanstack/react-query";
import Card from "@/components/ui/Card";
import Notice from "@/components/ui/Notice";
import ScreenState from "@/components/feedback/ScreenState";
import { routesService } from "@/features/routes/service/routesService";
import { routeKeys } from "@/features/routes/hooks/keys";
import { useRoster } from "@/features/trips/hooks/useTripQueries";
import { nextStop, pendingAt, rosterByStop } from "@/features/trips/lib/routeProgress";
import { formatTime } from "@/lib/formatting/date";
import { toList } from "@/lib/http/page";
import styles from "@/features/trips/style/trips.module.scss";

const RouteMap = dynamic(() => import("@/components/map/RouteMap"), { ssr: false, loading: () => <ScreenState kind="loading" rows={2} /> });

/**
 * Seferin güzergâh haritası (V22): numaralı duraklar + yoldaysa aracın son konumu + "Sıradaki durak" kartı (tarif notu
 * ve o duraktaki öğrenciler). ADMIN, DRIVER ve HOSTESS görür (durak listesi uç noktası rol kapsamlıdır).
 */
export default function TripRouteMap({ trip, location }) {
  const stopsQuery = useQuery({ queryKey: routeKeys.stops(trip.routeId), queryFn: () => routesService.stops(trip.routeId), enabled: Boolean(trip.routeId) });
  // V23: güzergâhın okulu (Toplama okulda biter, Dağıtım okuldan başlar). Gelmezse harita okulsuz çizilir.
  const routeQuery = useQuery({
    queryKey: [...routeKeys.detail(), String(trip.routeId)],
    queryFn: () => routesService.get(trip.routeId),
    enabled: Boolean(trip.routeId),
    staleTime: 60_000,
  });
  const open = trip.status === "PLANNED" || trip.status === "IN_PROGRESS";
  const roster = useRoster(trip.id, { enabled: open, live: trip.status === "IN_PROGRESS" });
  const stops = [...toList(stopsQuery.data)].sort((a, b) => a.sequenceNo - b.sequenceNo);
  const byStop = rosterByStop(roster.data);
  const next = open ? nextStop(stops, roster.data, trip.direction) : null;
  const missing = stops.filter((s) => s.latitude == null).length;

  if (stopsQuery.isPending) return <ScreenState kind="loading" rows={2} />;
  if (stopsQuery.isError) return <ScreenState kind="error" error={stopsQuery.error} onRetry={stopsQuery.refetch} />;

  const mapStops = stops.map((s) => ({
    id: s.id,
    lat: s.latitude,
    lng: s.longitude,
    seq: s.sequenceNo,
    title: `${s.sequenceNo}. ${s.name} · ${formatTime(s.plannedTime)}`,
    note: s.note,
    highlight: next?.id === s.id,
  }));
  const route = routeQuery.data;
  const school =
    route?.schoolLatitude != null && route?.schoolLongitude != null ? { lat: route.schoolLatitude, lng: route.schoolLongitude, name: route.schoolName } : null;
  const vehicle = location ? { lat: location.lat, lng: location.lng, offline: location.isOffline } : null;
  const nextRows = next ? byStop.get(next.id) ?? [] : [];

  return (
    <div className="stack-lg">
      {next && (
        <Card title="Sıradaki durak" subtitle={`${next.sequenceNo}. durak · ${formatTime(next.plannedTime)}`}>
          <div className="stack" aria-label="Sıradaki durak">
            <b className={styles.nextStopName}>{next.name}</b>
            {next.note && (
              <span className={styles.nextStopNote}>
                <i className="pi pi-info-circle" aria-hidden="true" /> {next.note}
              </span>
            )}
            {next.kind === "HOME" && next.addressText && <span className="muted text-xs">{next.addressText}</span>}
            {nextRows.length > 0 && (
              <span className="text-sm">
                {trip.direction === "AFTERNOON" ? "İnecek" : "Binecek"}:{" "}
                {nextRows
                  .filter((r) => pendingAt(trip.direction, r.status))
                  .map((r) => r.studentFullName)
                  .join(", ")}
              </span>
            )}
          </div>
        </Card>
      )}
      <Card title="Güzergâh haritası" subtitle={`${stops.length} durak${route?.schoolName ? ` · ${route.schoolName}` : ""}`}>
        {missing > 0 && (
          <Notice tone="warn">
            {missing} durağın konumu işaretlenmemiş; bu duraklar haritada görünmez. Yönetici güzergâh ekranından işaretleyebilir.
          </Notice>
        )}
        <RouteMap stops={mapStops} vehicle={vehicle} school={school} direction={trip.direction} fitKey={`trip-${trip.id}`} />
        <ol className={styles.stopList} aria-label="Durak sırası">
          {stops.map((s) => (
            <li key={s.id} className={next?.id === s.id ? styles.stopNext : undefined}>
              <span className="mono">{formatTime(s.plannedTime)}</span> <b>{s.name}</b>
              {s.note && <span className="muted"> — {s.note}</span>}
              {byStop.get(s.id)?.length ? <span className="muted text-xs"> · {byStop.get(s.id).length} öğrenci</span> : null}
            </li>
          ))}
        </ol>
      </Card>
    </div>
  );
}
