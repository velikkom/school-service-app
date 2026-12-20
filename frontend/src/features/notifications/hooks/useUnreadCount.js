"use client";

import { useQuery } from "@tanstack/react-query";
import { notificationsService } from "@/features/notifications/service/notificationsService";
import { notificationKeys } from "./keys";
import { notificationPolling } from "./refresh";

/**
 * Zil sayacı: `GET /api/notifications/unread-count` (API.md §28) — okunmamış IN_APP sayısı.
 * 30 sn'de bir ve pencere odağa geldiğinde yenilenir.
 */
export function useUnreadCount({ enabled = true } = {}) {
  return useQuery({
    queryKey: notificationKeys.unread(),
    enabled,
    ...notificationPolling,
    queryFn: async () => {
      const res = await notificationsService.unreadCount();
      return Number(res?.count ?? 0);
    },
  });
}
