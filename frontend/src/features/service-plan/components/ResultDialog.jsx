"use client";

import AppDialog from "@/components/feedback/AppDialog";
import Notice from "@/components/ui/Notice";
import styles from "../style/servicePlan.module.scss";

/**
 * İşlem sonucu özeti (kısmi başarı). result: { title, tone, summary, skippedTitle, skipped: [{ key, label, reason }] }.
 */
export default function ResultDialog({ result, onHide }) {
  if (!result) return null;
  const skipped = result.skipped ?? [];
  return (
    <AppDialog
      visible
      onHide={onHide}
      title={result.title}
      subtitle={result.summary}
      icon={skipped.length ? "pi-exclamation-triangle" : "pi-check-circle"}
      tone={skipped.length ? "warn" : "ok"}
      cancelLabel="Kapat"
    >
      {result.note && <Notice tone="info">{result.note}</Notice>}
      {skipped.length > 0 && (
        <div className="stack">
          <b>{result.skippedTitle ?? `${skipped.length} kayıt atlandı`}</b>
          <ul className={styles.skipList}>
            {skipped.map((s) => (
              <li key={s.key}>
                <span className={styles.skipLabel}>{s.label}</span>
                <span className="muted text-sm">{s.reason || "Neden belirtilmedi"}</span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </AppDialog>
  );
}
