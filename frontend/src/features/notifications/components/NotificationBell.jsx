"use client";

import { useRef, useState } from "react";
import Link from "next/link";
import { OverlayPanel } from "primereact/overlaypanel";
import { Button } from "primereact/button";
import { useUnreadCount } from "../hooks/useUnreadCount";
import { useRecentNotifications } from "../hooks/useNotificationList";
import { useReadAll } from "../action/useMarkRead";
import { useOpenNotification } from "../action/useOpenNotification";
import NotificationItem from "./NotificationItem";
import styles from "../style/notifications.module.scss";

/** Zil rozeti metni (99+ sınırı). */
export function unreadBadgeText(count) {
  const n = Number(count) || 0;
  if (n <= 0) return "";
  return n > 99 ? "99+" : String(n);
}

/**
 * Üst çubuk zili: tıklanınca son bildirimleri kategori simgeleriyle gösteren panel açılır.
 * Bağlantılı bildirime tıklamak okundu işaretler ve ilgili sayfaya gider; "Tümünü okundu say" tek istek.
 * `className`/`dotClassName`: kabuğun düğme ve rozet stilleri.
 */
export default function NotificationBell({ className, dotClassName }) {
  const panel = useRef(null);
  const trigger = useRef(null);
  const heading = useRef(null);
  const [open, setOpen] = useState(false);
  const unread = useUnreadCount().data ?? 0;
  const recent = useRecentNotifications({ enabled: open });
  const readAll = useReadAll();
  const close = () => panel.current?.hide();
  const { open: openItem, markOne } = useOpenNotification({ onNavigate: close });

  const items = recent.data ?? [];
  const badge = unreadBadgeText(unread);

  return (
    <>
      <button
        type="button"
        ref={trigger}
        className={className}
        aria-label={`Bildirimler${unread ? `, ${unread} okunmamış` : ""}`}
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={(e) => panel.current?.toggle(e)}
      >
        <i className="pi pi-bell" aria-hidden="true" />
        {badge && <span className={dotClassName}>{badge}</span>}
      </button>
      <OverlayPanel
        ref={panel}
        className={styles.bellPanel}
        onShow={() => {
          setOpen(true);
          heading.current?.focus();
        }}
        onHide={() => {
          setOpen(false);
          // Odak paneldeyse (Esc/kapama) zile döner; dışarı tıklanıp başka öğeye geçildiyse dokunulmaz.
          const active = typeof document !== "undefined" ? document.activeElement : null;
          const panelEl = panel.current?.getElement?.();
          if (!active || active === document.body || (panelEl && panelEl.contains(active))) trigger.current?.focus();
        }}
        aria-label="Son bildirimler"
        role="dialog"
      >
        <div className={styles.bellHead}>
          <h2 ref={heading} tabIndex={-1}>
            Bildirimler
          </h2>
          <Button
            type="button"
            label="Tümünü okundu say"
            icon="pi pi-check"
            size="small"
            text
            disabled={!unread || readAll.isPending}
            loading={readAll.isPending}
            onClick={() => readAll.mutate()}
          />
        </div>
        <div className={styles.bellList} aria-busy={recent.isFetching}>
          {recent.isPending ? (
            <div className={styles.bellEmpty}>Yükleniyor…</div>
          ) : recent.isError ? (
            <div className={styles.bellEmpty} role="alert">
              Bildirimler yüklenemedi.{" "}
              <Button type="button" label="Tekrar dene" size="small" link onClick={() => recent.refetch()} />
            </div>
          ) : items.length === 0 ? (
            <div className={styles.bellEmpty}>Henüz bildiriminiz yok.</div>
          ) : (
            <ul className={styles.list}>
              {items.map((n) => (
                <li key={n.id}>
                  <NotificationItem n={n} compact onOpen={openItem} busy={markOne.isPending && markOne.variables === n.id} />
                </li>
              ))}
            </ul>
          )}
        </div>
        <div className={styles.bellFoot}>
          <Link href="/bildirimler" onClick={close}>
            Tüm bildirimleri gör
          </Link>
          <Link href="/profil/bildirimler" onClick={close}>
            <i className="pi pi-cog" aria-hidden="true" /> Ayarlar
          </Link>
        </div>
      </OverlayPanel>
    </>
  );
}
