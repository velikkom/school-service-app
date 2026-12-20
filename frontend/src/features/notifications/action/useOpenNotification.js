"use client";

import { useRouter } from "next/navigation";
import { safeInternalLink } from "../lib/categoryMeta";
import { useMarkRead } from "./useMarkRead";

/**
 * Bildirime tıklama: okunmamışsa okundu işaretler; yalnız uygulama içi (`/` ile başlayan) bağlantı varsa
 * o sayfaya gider. `onNavigate` (ör. zil panelini kapatmak) yönlendirmeden hemen önce çağrılır.
 */
export function useOpenNotification({ onNavigate } = {}) {
  const router = useRouter();
  const { markOne } = useMarkRead();

  const open = (n) => {
    if (!n) return;
    if (!n.read) markOne.mutate(n.id);
    const href = safeInternalLink(n.link);
    if (href) {
      onNavigate?.();
      router.push(href);
    }
  };

  return { open, markOne };
}
