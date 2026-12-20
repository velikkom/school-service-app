"use client";

import { useState } from "react";
import Link from "next/link";
import { Button } from "primereact/button";
import { Paginator } from "primereact/paginator";
import { SelectButton } from "primereact/selectbutton";
import PageMeta from "@/components/layout/PageMeta";
import ScreenState from "@/components/feedback/ScreenState";
import Card from "@/components/ui/Card";
import Notice from "@/components/ui/Notice";
import { useAuth } from "@/providers/AuthProvider";
import { NOTIFICATION_PAGE_SIZE, UNREAD_WINDOW, useNotificationList } from "../hooks/useNotificationList";
import { useUnreadCount } from "../hooks/useUnreadCount";
import { useReadAll } from "../action/useMarkRead";
import { useOpenNotification } from "../action/useOpenNotification";
import { categoryFilterOptions } from "../lib/categoryMeta";
import NotificationItem from "./NotificationItem";
import styles from "../style/notifications.module.scss";

const CATEGORY_OPTIONS = categoryFilterOptions();

function CategoryFilter({ value, onChange }) {
  return (
    <div className={styles.catFilter} role="group" aria-label="Kategoriye göre süz">
      {CATEGORY_OPTIONS.map((o) => {
        const active = value === o.value;
        return (
          <button
            key={o.value}
            type="button"
            className={active ? `${styles.chip} ${styles.chipActive}` : styles.chip}
            aria-pressed={active}
            onClick={() => onChange(o.value)}
          >
            {o.icon && <i className={`pi ${o.icon}`} aria-hidden="true" />}
            {o.label}
          </button>
        );
      })}
    </div>
  );
}

/**
 * Bildirimler (tüm roller): Tümü / Okunmamış + kategori süzgeci, yalnız uygulama içi kanal.
 * Satıra tıklamak okundu işaretler; uygulama içi bağlantı varsa ilgili sayfaya gider.
 */
export default function NotificationsScreen() {
  const { role } = useAuth();
  const [filter, setFilter] = useState("all");
  const [category, setCategory] = useState("ALL");
  const [page, setPage] = useState(0);
  const query = useNotificationList({ filter, page, category });
  const unreadCount = useUnreadCount();
  const readAll = useReadAll();
  const { open, markOne } = useOpenNotification();

  const items = query.data?.items ?? [];
  const meta = query.data?.meta;
  const windowed = query.data?.windowed ?? (filter === "unread" || category !== "ALL");
  const hasUnread = (unreadCount.data ?? 0) > 0 || items.some((n) => !n.read);
  const unreadLabel = unreadCount.data ? `Okunmamış (${unreadCount.data})` : "Okunmamış";

  const options = [
    { value: "all", label: "Tümü" },
    { value: "unread", label: unreadLabel },
  ];

  return (
    <>
      <PageMeta title="Bildirimler" />
      <div className={`stack-lg ${styles.wrap}`}>
        {role === "ADMIN" && (
          <Notice tone="muted" icon="pi-megaphone">
            Toplu duyuru göndermek için <Link href="/bildirimler/toplu">Toplu Bildirim</Link> ekranını kullanın.
          </Notice>
        )}
        <Card
          padded={false}
          footer={
            !windowed && meta && meta.totalPages > 1 ? (
              <div className={styles.pager}>
                <Paginator
                  first={page * NOTIFICATION_PAGE_SIZE}
                  rows={NOTIFICATION_PAGE_SIZE}
                  totalRecords={meta.totalElements}
                  onPageChange={(e) => setPage(e.page)}
                  template="PrevPageLink CurrentPageReport NextPageLink"
                  currentPageReportTemplate="{currentPage} / {totalPages}"
                />
              </div>
            ) : windowed ? (
              <span className="text-xs muted">
                Son {UNREAD_WINDOW} bildirim içinden {filter === "unread" ? "okunmamışlar" : "seçilen kategori"} gösterilir.
              </span>
            ) : null
          }
        >
          <div className={styles.head}>
            <SelectButton
              className={styles.segment}
              value={filter}
              options={options}
              onChange={(e) => {
                if (!e.value) return;
                setFilter(e.value);
                setPage(0);
              }}
              allowEmpty={false}
              aria-label="Bildirim filtresi"
            />
            <Button
              type="button"
              label="Tümünü okundu say"
              icon="pi pi-check"
              size="small"
              text
              disabled={!hasUnread || readAll.isPending}
              loading={readAll.isPending}
              onClick={() => readAll.mutate()}
            />
          </div>
          <CategoryFilter
            value={category}
            onChange={(c) => {
              setCategory(c);
              setPage(0);
            }}
          />
          {query.isPending && !query.data ? (
            <ScreenState kind="loading" rows={4} bare />
          ) : query.isError && !query.data ? (
            <ScreenState kind="error" error={query.error} onRetry={query.refetch} bare />
          ) : items.length === 0 ? (
            <ScreenState
              kind="empty"
              icon="pi-bell"
              title={filter === "unread" ? "Okunmamış bildirim yok" : category !== "ALL" ? "Bu kategoride bildirim yok" : "Bildiriminiz yok"}
              message={filter === "unread" ? "Yeni bildirimler burada görünür." : "Sefer, talep ve ödeme gelişmeleri burada listelenir."}
              bare
            />
          ) : (
            <ul className={styles.list} aria-busy={query.isFetching}>
              {items.map((n) => (
                <li key={n.id}>
                  <NotificationItem n={n} busy={markOne.isPending && markOne.variables === n.id} onOpen={open} />
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>
    </>
  );
}
