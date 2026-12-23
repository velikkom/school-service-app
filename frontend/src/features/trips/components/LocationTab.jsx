"use client";

import { useEffect } from "react";
import { Button } from "primereact/button";
import Card from "@/components/ui/Card";
import Notice from "@/components/ui/Notice";
import StatusBadge from "@/components/ui/StatusBadge";
import LocationPanel from "@/components/ui/LocationPanel";
import { useLatestLocation } from "@/features/tracking/hooks/useLatestLocation";
import { formatClock } from "@/lib/formatting/date";
import { useLocationTracker } from "@/features/trips/hooks/useLocationTracker";
import { clearQueue, forgetShare } from "@/features/trips/lib/locationThrottle";
import TripRouteMap from "./TripRouteMap";
import styles from "@/features/trips/style/trips.module.scss";

/**
 * DRIVER sürekli konum paylaşımı (Sprint 5): watchPosition → POST /api/tracking/trips/{id}/locations,
 * çevrimdışı kuyruk → .../locations/batch. Mantık useLocationTracker içinde.
 */
function LocationShare({ trip, userId }) {
  const t = useLocationTracker(trip.id, userId);

  return (
    <Card
      title="Konum paylaşımı"
      subtitle="Konum hareket ettikçe en çok 15 sn arayla gönderilir. Paylaşım sırasında uygulama açık kalmalıdır."
      actions={
        t.sharing ? <StatusBadge tone="live" label="Açık" /> : <StatusBadge tone="muted" icon="pi-wifi" label="Kapalı" />
      }
    >
      <div className="stack">
        {!t.secure && (
          <Notice tone="danger" title="Güvenli bağlantı gerekli">
            Konum için güvenli bağlantı (HTTPS) gerekir.
          </Notice>
        )}
        {t.problem && (
          <Notice tone={t.problem.tone} title={t.problem.title}>
            {t.problem.text}
          </Notice>
        )}
        {t.sharing && (t.hidden || t.showIntro) && (
          <Notice tone="info">Ekran kapanırsa veya başka uygulamaya geçilirse gönderim durabilir; paylaşım sırasında ekranı açık tutun.</Notice>
        )}
        <div className={styles.shareRow}>
          {t.sharing ? (
            <Button type="button" icon="pi pi-stop-circle" label="Paylaşımı durdur" className="p-button-secondary" onClick={t.stop} />
          ) : (
            <Button type="button" icon="pi pi-wifi" label="Paylaşımı başlat" onClick={t.start} disabled={!t.secure} />
          )}
          <Button
            type="button"
            icon="pi pi-send"
            label="Şimdi gönder"
            outlined
            onClick={t.sendNow}
            loading={t.sendingNow}
            disabled={!t.secure}
          />
        </div>
        <span className={styles.meta}>
          {t.lastSentAt ? `Son gönderim: ${formatClock(t.lastSentAt)}` : "Henüz konum gönderilmedi."}
          {t.lastAccuracy != null && ` · Doğruluk ± ${Math.round(t.lastAccuracy)} m`}
        </span>
        {t.pendingCount > 0 && (
          <span className={styles.meta}>Bekleyen {t.pendingCount} konum (bağlantı gelince gönderilecek)</span>
        )}
      </div>
    </Card>
  );
}

/**
 * Saha sefer ekranı → Konum sekmesi. mode: driver | hostess. DRIVER paylaşır, HOSTESS yalnız görür. ETA ve iz geçmişi yoktur.
 * D/H için sefer yolda değilse latest 404 döner (API ref §8.2) → panel boş durum gösterir.
 */
/** userId: oturumdaki kullanıcı — çevrimdışı konum kuyruğu buna bağlanır (Sprint 13). */
export default function LocationTab({ trip, mode, userId = null }) {
  const inProgress = trip.status === "IN_PROGRESS";
  const canShare = mode === "driver";
  const latest = useLatestLocation(trip.id, { enabled: inProgress, live: inProgress });
  const state = latest.isPending && latest.fetchStatus !== "idle" ? "loading" : latest.isError ? "error" : undefined;
  const ended = trip.status === "COMPLETED" || trip.status === "CANCELLED";

  // Sefer bittiyse hatırlanan paylaşım ve gönderilemeyecek kuyruk (toplu uç 409 döner) temizlenir.
  useEffect(() => {
    if (canShare && ended) {
      forgetShare(trip.id);
      clearQueue(userId, trip.id);
    }
  }, [canShare, ended, trip.id, userId]);

  return (
    <div className="stack-lg">
      <TripRouteMap trip={trip} location={inProgress ? latest.data ?? null : null} />
      <LocationPanel location={latest.data ?? null} tripStatus={trip.status} state={state} onRetry={latest.refetch} compact />
      {canShare ? (
        inProgress ? (
          <LocationShare trip={trip} userId={userId} />
        ) : (
          <Notice tone="muted" title={trip.status === "PLANNED" ? "Sefer başlamadı" : "Sefer aktif değil"}>
            Konum yalnızca yoldaki seferde paylaşılır.
          </Notice>
        )
      ) : (
        <Notice tone="muted">Hostes rolü konumu yalnızca görüntüler; konumu şoför cihazı gönderir.</Notice>
      )}
    </div>
  );
}
