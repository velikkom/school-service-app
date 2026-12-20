"use client";

import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { notificationsService } from "@/features/notifications/service/notificationsService";
import { pageMeta, toList } from "@/lib/http/page";
import { filterByCategory } from "../lib/categoryMeta";
import { notificationKeys } from "./keys";
import { notificationPolling } from "./refresh";

export const NOTIFICATION_PAGE_SIZE = 20;
/**
 * "Okunmamış" ve kategori görünümleri sayfasız: son N bildirim içinden süzülür (API'de okunmamış/kategori
 * filtresi yok).
 */
export const UNREAD_WINDOW = 100;

/** API liste yanıtı IN_APP + EMAIL satırlarını birlikte döndürür (F-13); ekranda yalnız IN_APP. */
export function onlyInApp(list) {
  return (Array.isArray(list) ? list : []).filter((n) => n.channel === "IN_APP");
}

/** Pencere (son N kayıt) modunda mı? Okunmamış filtresi veya bir kategori seçiliyse evet. */
export function isWindowedView({ filter, category }) {
  return filter === "unread" || (!!category && category !== "ALL");
}

export function useNotificationList({ filter, page, category = "ALL" }) {
  const windowed = isWindowedView({ filter, category });
  const params = windowed
    ? { page: 0, size: UNREAD_WINDOW, sort: "createdAt,desc" }
    : { page, size: NOTIFICATION_PAGE_SIZE, sort: "createdAt,desc" };
  return useQuery({
    queryKey: notificationKeys.list({ filter, category, page: windowed ? 0 : page }),
    queryFn: () => notificationsService.list(params),
    select: (resp) => {
      let items = onlyInApp(toList(resp));
      if (filter === "unread") items = items.filter((n) => !n.read);
      items = filterByCategory(items, category);
      return { items, meta: pageMeta(resp), windowed };
    },
    placeholderData: keepPreviousData,
    ...notificationPolling,
  });
}

/** Zil paneli için son birkaç uygulama içi bildirim. */
export const BELL_PREVIEW_SIZE = 8;

export function useRecentNotifications({ enabled = true } = {}) {
  return useQuery({
    queryKey: notificationKeys.list({ view: "bell" }),
    enabled,
    queryFn: () => notificationsService.list({ page: 0, size: 20, sort: "createdAt,desc" }),
    select: (resp) => onlyInApp(toList(resp)).slice(0, BELL_PREVIEW_SIZE),
    ...notificationPolling,
  });
}
