"use client";

import { useQuery } from "@tanstack/react-query";
import { assignmentsService } from "@/features/assignments/service/assignmentsService";
import { assignmentKeys } from "@/features/assignments/hooks/keys";

/** GET /api/assignments/suggestions — yalnız `enabled` iken (öneri penceresi açıkken) çekilir. */
export function useAssignmentSuggestions(direction, date, enabled = true) {
  return useQuery({
    queryKey: assignmentKeys.suggestions(direction, date),
    queryFn: () => assignmentsService.suggestions({ direction, date }),
    enabled: Boolean(enabled && direction && date),
  });
}
