"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { notificationsService } from "@/features/notifications/service/notificationsService";
import { toastError, toastInfo, toastSuccess } from "@/components/feedback/feedback";
import { errorMessage } from "@/lib/http/apiError";
import { notificationKeys } from "../hooks/keys";

/** Liste ve zil sayacını (`notificationKeys.all()` altındaki tüm sorgular) yeniler. */
function useRefreshNotifications() {
  const qc = useQueryClient();
  return () => qc.invalidateQueries({ queryKey: notificationKeys.all() });
}

/**
 * Okundu işaretleme. `markOne` tek kayıt; `markMany` verilen okunmamışları sırayla işaretler
 * (sayfadakiler). Sonrasında liste ve zil sayacı yenilenir.
 */
export function useMarkRead() {
  const refresh = useRefreshNotifications();

  const markOne = useMutation({
    mutationFn: (id) => notificationsService.markRead(id),
    onError: (err) => toastError("Bildirim güncellenemedi", errorMessage(err)),
    onSettled: refresh,
  });

  const markMany = useMutation({
    mutationFn: async (ids) => {
      let done = 0;
      for (const id of ids) {
        await notificationsService.markRead(id);
        done += 1;
      }
      return done;
    },
    onSuccess: (n) => toastSuccess(`${n} bildirim okundu işaretlendi`),
    onError: (err) => toastError("Bazı bildirimler işaretlenemedi", errorMessage(err)),
    onSettled: refresh,
  });

  return { markOne, markMany };
}

/** §28 `POST /notifications/read-all` → `{ updated }`; tüm okunmamışları tek istekte okundu yapar. */
export function useReadAll({ silent = false } = {}) {
  const refresh = useRefreshNotifications();
  return useMutation({
    mutationFn: () => notificationsService.readAll(),
    onSuccess: (resp) => {
      if (silent) return;
      const n = Number(resp?.updated ?? 0);
      if (n > 0) toastSuccess(`${n} bildirim okundu işaretlendi`);
      else toastInfo("Okunmamış bildirim yok");
    },
    onError: (err) => toastError("Bildirimler güncellenemedi", errorMessage(err)),
    onSettled: refresh,
  });
}
