"use client";

import { useQuery } from "@tanstack/react-query";
import { pushService } from "../service/pushService";
import { toPreferenceRows } from "../lib/preferences";
import { pushKeys } from "./keys";

/** Bildirim tercihleri: ham liste önbellekte, ekrana `toPreferenceRows` ile sıralı/etiketli satırlar. */
export function usePreferences() {
  return useQuery({
    queryKey: pushKeys.preferences(),
    queryFn: pushService.getPreferences,
    select: toPreferenceRows,
  });
}
