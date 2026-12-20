"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { assignmentsService } from "@/features/assignments/service/assignmentsService";
import { ASSIGNMENT_INVALIDATE } from "@/features/assignments/hooks/keys";
import { errorMessage } from "@/lib/http/apiError";

/**
 * Önerileri uygular: güzergâh başına bir `POST /api/assignments/bulk` `{ studentIds, routeId, validFrom }` (sırayla).
 * Bir güzergâhın isteği başarısız olursa o güzergâhın öğrencileri hata metniyle `skipped`'e eklenir, diğerleri
 * sürer. Sonunda pano + öneri (["assignments"]) ve güzergâh durakları yenilenir.
 * mutate({ groups, validFrom }) → { doneStudentIds, skipped: [{ studentId, fullName, reason }] }
 */
export function useApplySuggestions() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({ groups, validFrom }) => {
      const doneStudentIds = [];
      const skipped = [];
      for (const g of groups) {
        const ids = g.students.map((s) => s.studentId);
        if (!ids.length) continue;
        try {
          const res = await assignmentsService.bulk({ studentIds: ids, routeId: Number(g.routeId), validFrom });
          doneStudentIds.push(...(res?.doneStudentIds ?? []));
          (res?.skipped ?? []).forEach((s) =>
            skipped.push({ ...s, fullName: s.fullName ?? g.students.find((x) => x.studentId === s.studentId)?.fullName })
          );
        } catch (err) {
          const reason = errorMessage(err, "Atama yapılamadı.");
          g.students.forEach((s) => skipped.push({ studentId: s.studentId, fullName: s.fullName, reason }));
        }
      }
      return { doneStudentIds, skipped };
    },
    onSettled: () => Promise.all([...ASSIGNMENT_INVALIDATE, ["routes", "stops"]].map((queryKey) => qc.invalidateQueries({ queryKey }))),
  });
}
