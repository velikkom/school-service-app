"use client";

import { useId } from "react";
import { formatRelativeDateTime } from "@/lib/formatting/date";
import { categoryMeta, safeInternalLink } from "../lib/categoryMeta";
import styles from "../style/notifications.module.scss";

/** Okunmamış/bağlantılı bildirim düğmesinin ekran okuyucu etiketi (kategori, başlık, eylem). */
export function notificationActionLabel(n) {
  const href = safeInternalLink(n?.link);
  const head = `${categoryMeta(n?.category).label}: ${n?.title ?? ""}`;
  if (href && !n.read) return `${head} — aç ve okundu işaretle`;
  if (href) return `${head} — aç`;
  return `${head} — okundu işaretle`;
}

/**
 * Tek bildirim satırı (sayfa ve zil paneli ortak). Okunmamış veya bağlantılı ise düğme; tıklanınca
 * `onOpen(n)` çağrılır. `compact`: zil paneli yoğunluğu.
 */
export default function NotificationItem({ n, onOpen, busy = false, compact = false }) {
  const bodyId = useId();
  const meta = categoryMeta(n.category);
  const href = safeInternalLink(n.link);
  const time = formatRelativeDateTime(n.createdAt);
  const content = (
    <>
      <span className={`${styles.icon} ${styles[`tone-${meta.tone}`] || ""}`} aria-hidden="true" title={meta.label}>
        <i className={`pi ${meta.icon}`} />
      </span>
      <span className={styles.body}>
        <span className={styles.cat}>{meta.label}</span>
        <span className={styles.title}>{n.title}</span>
        <span id={bodyId} className={compact ? `${styles.text} ${styles.clamp}` : styles.text}>{n.body}</span>
        <span className={compact ? styles.timeInline : styles.timeMobile}>{time}</span>
        {!n.read && !compact && (
          <span className={styles.dot}>{href ? "Okunmadı · açmak için dokunun" : "Okunmadı · okundu işaretlemek için dokunun"}</span>
        )}
      </span>
      {!compact && <span className={styles.time}>{time}</span>}
      {href && <i className={`pi pi-angle-right ${styles.chev}`} aria-hidden="true" />}
      {compact && !n.read && <span className={styles.unreadDot} aria-hidden="true" />}
    </>
  );
  const cls = [styles.item, compact ? styles.compact : "", n.read ? "" : styles.unread].filter(Boolean).join(" ");
  if (n.read && !href) return <div className={cls}>{content}</div>;
  return (
    <button type="button" className={cls} onClick={() => onOpen(n)} disabled={busy} aria-label={notificationActionLabel(n)} aria-describedby={bodyId}>
      {content}
    </button>
  );
}
