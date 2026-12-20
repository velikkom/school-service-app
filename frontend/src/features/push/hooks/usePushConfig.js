"use client";

import { useQuery } from "@tanstack/react-query";
import { pushService } from "../service/pushService";
import { pushKeys } from "./keys";

/** `GET /api/push/config` → `{ enabled, publicKey }` (eksik alanlar güvenli varsayılana çekilir). */
export function usePushConfig() {
  return useQuery({
    queryKey: pushKeys.config(),
    queryFn: pushService.config,
    staleTime: 5 * 60_000,
    select: (resp) => ({ enabled: resp?.enabled === true && Boolean(resp?.publicKey), publicKey: resp?.publicKey ?? null }),
  });
}
