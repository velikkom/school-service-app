"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import { errorMessage } from "@/lib/http/apiError";
import { categoryMeta } from "@/features/notifications/lib/categoryMeta";
import { pushService } from "../service/pushService";
import { applyPreferenceChange } from "../lib/preferences";
import { pushKeys } from "../hooks/keys";

/**
 * Tek kategori tercihini hemen kaydeder: `PUT /api/notification-preferences { items: [{ category, pushEnabled }] }`.
 * İyimser güncelleme; hata olursa eski liste geri yüklenir ve toast gösterilir. Yanıt (güncel liste) önbelleğe yazılır.
 * mutate({ category, pushEnabled })
 */
export function useSavePreference() {
  const qc = useQueryClient();
  const key = pushKeys.preferences();
  return useMutation({
    mutationFn: ({ category, pushEnabled }) => pushService.savePreferences([{ category, pushEnabled: Boolean(pushEnabled) }]),
    onMutate: async ({ category, pushEnabled }) => {
      await qc.cancelQueries({ queryKey: key });
      const previous = qc.getQueryData(key);
      qc.setQueryData(key, (old) => applyPreferenceChange(old, category, pushEnabled));
      return { previous };
    },
    onError: (err, _vars, ctx) => {
      if (ctx && ctx.previous !== undefined) qc.setQueryData(key, ctx.previous);
      toastError("Tercih kaydedilemedi", errorMessage(err));
    },
    onSuccess: (resp, { category, pushEnabled }) => {
      if (Array.isArray(resp)) qc.setQueryData(key, resp);
      toastSuccess(`${categoryMeta(category).label}: anlık bildirim ${pushEnabled ? "açık" : "kapalı"}`);
    },
    onSettled: () => qc.invalidateQueries({ queryKey: key }),
  });
}
