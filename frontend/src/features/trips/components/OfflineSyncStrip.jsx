"use client";

import { useState } from "react";
import { Button } from "primereact/button";
import Notice from "@/components/ui/Notice";
import { confirmAction } from "@/components/feedback/feedback";
import { formatClock } from "@/lib/formatting/date";
import { TYPE_LABELS } from "@/features/trips/lib/attendanceOutbox";
import { useLocationPendingCount, useOnlineStatus } from "@/features/trips/hooks/useAttendanceOutbox";
import styles from "@/features/trips/style/trips.module.scss";

/** "2 yoklama, 1 konum" — sıfır olan parça yazılmaz. */
function breakdown(att, loc) {
  const parts = [];
  if (att) parts.push(`${att} yoklama`);
  if (loc) parts.push(`${loc} konum`);
  return parts.join(", ");
}

/**
 * Saha sefer ekranı bağlantı şeridi (Sprint 10, API §30): çevrimdışı durumu ve telefonda bekleyen kayıt
 * sayısını (yoklama kuyruğu + Sprint 5 konum kuyruğu) tek yerde gösterir; gönderilemeyen yoklama kayıtları
 * gerekçesiyle listelenir ve kaldırılabilir. outbox: useAttendanceOutbox(tripId) sonucu.
 */
export default function OfflineSyncStrip({ tripId, outbox }) {
  const online = useOnlineStatus();
  const locationCount = useLocationPendingCount(tripId);
  const [sending, setSending] = useState(false);
  const attCount = outbox.pending.length;
  const total = attCount + locationCount;
  const failed = outbox.failed;

  const sendNow = async () => {
    setSending(true);
    try {
      await outbox.flushNow();
    } finally {
      setSending(false);
    }
  };

  const remove = async (item) => {
    const ok = await confirmAction({
      title: "Kaydı kaldır",
      message: `${item.studentName ?? "Öğrenci"} için ${TYPE_LABELS[item.type].toLocaleLowerCase("tr")} kaydı telefondan silinecek ve gönderilmeyecek. Gerekirse yöneticiden düzeltme isteyin.`,
      acceptLabel: "Kaldır",
      tone: "danger",
    });
    if (ok) outbox.dismiss(item.clientEventId);
  };

  const show = !online || total > 0;

  return (
    <>
      {/* Canlı bölge her zaman DOM'da kalır; ekran okuyucu sayaç değişimini duyurur. */}
      <div role="status" aria-live="polite" aria-atomic="true" className={show ? undefined : "sr-only"} data-testid="offline-sync-strip">
        {show &&
          (online ? (
            <Notice
              tone="info"
              icon="pi-cloud-upload"
              title={`${total} kayıt telefonda bekliyor`}
              action={
                attCount > 0 ? (
                  <Button type="button" icon="pi pi-send" label="Şimdi gönder" size="small" outlined loading={sending} onClick={sendNow} />
                ) : undefined
              }
            >
              {breakdown(attCount, locationCount)} · sırayla gönderiliyor.
            </Notice>
          ) : (
            <Notice tone="warn" icon="pi-wifi" title="Bağlantı yok">
              {total > 0
                ? `${total} kayıt telefonda bekliyor (${breakdown(attCount, locationCount)}). Bağlantı gelince sırayla gönderilecek.`
                : "Yoklama işaretlemeye devam edebilirsiniz; kayıtlar telefonda tutulur ve bağlantı gelince gönderilir."}
            </Notice>
          ))}
      </div>

      {failed.length > 0 && (
        <Notice tone="danger" title={`${failed.length} yoklama kaydı gönderilemedi`}>
          <ul className={styles.failedList}>
            {failed.map((it) => (
              <li key={it.clientEventId} className={styles.failedItem}>
                <div className={styles.grow}>
                  <b>
                    {it.studentName ?? `Öğrenci #${it.studentId}`} · {TYPE_LABELS[it.type]} · {formatClock(it.recordedAt)}
                  </b>
                  <div className="text-xs">{it.error?.message || "Sunucu kaydı kabul etmedi."}</div>
                </div>
                <Button type="button" icon="pi pi-times" label="Kaldır" size="small" text severity="danger" onClick={() => remove(it)} />
              </li>
            ))}
          </ul>
        </Notice>
      )}
    </>
  );
}
