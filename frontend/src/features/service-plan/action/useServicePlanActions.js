"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import { errorMessage } from "@/lib/http/apiError";
import { servicePlanService } from "@/features/service-plan/service/servicePlanService";
import { tripsService } from "@/features/trips/service/tripsService";
import { externalKeys, servicePlanKeys } from "@/features/service-plan/hooks/keys";

/** Plan/sefer değişikliği takvimi, plan listesini ve sefer listelerini etkiler. */
function useInvalidateAll() {
  const qc = useQueryClient();
  return () =>
    Promise.all([
      qc.invalidateQueries({ queryKey: servicePlanKeys.all() }),
      qc.invalidateQueries({ queryKey: externalKeys.trips() }),
      qc.invalidateQueries({ queryKey: externalKeys.dailyService() }),
    ]);
}

const failWith = (fallback) => (err) => toastError(errorMessage(err, fallback));

/** Plan oluştur/güncelle: { id?, body }. Hata satır içinde gösterilir (409 çakışma metni). */
export function useSavePlan() {
  const invalidate = useInvalidateAll();
  return useMutation({
    mutationFn: ({ id, body }) => (id ? servicePlanService.update(id, body) : servicePlanService.create(body)),
    onSuccess: () => invalidate(),
  });
}

export function useEndPlan() {
  const invalidate = useInvalidateAll();
  return useMutation({
    mutationFn: (id) => servicePlanService.end(id),
    onSuccess: () => invalidate(),
    onError: failWith("Plan bitirilemedi."),
  });
}

export function useGenerateTrips() {
  const invalidate = useInvalidateAll();
  return useMutation({
    mutationFn: () => servicePlanService.generate(),
    onSuccess: () => invalidate(),
    onError: failWith("Seferler oluşturulamadı."),
  });
}

/** Plandan tek gün seferi oluştur: { planId, date } → TripResponse. */
export function useCreatePlanTrip() {
  const invalidate = useInvalidateAll();
  return useMutation({
    mutationFn: ({ planId, date }) => servicePlanService.createTrip(planId, date),
    onSuccess: () => {
      toastSuccess("Sefer oluşturuldu", "Bu gün artık düzenlenebilir.");
      return invalidate();
    },
    onError: failWith("Sefer oluşturulamadı."),
  });
}

/** Tek gün değişikliği: { tripId, body } (PATCH /api/trips/{id}). */
export function useUpdateDayTrip() {
  const invalidate = useInvalidateAll();
  return useMutation({
    mutationFn: ({ tripId, body }) => tripsService.update(tripId, body),
    onSuccess: () => {
      toastSuccess("Bu günün seferi güncellendi", "Şoför, hostes, veliler ve öğrenciler bilgilendirildi.");
      return invalidate();
    },
  });
}

/** Tek gün iptali: { tripId, reason }. */
export function useCancelDayTrip() {
  const invalidate = useInvalidateAll();
  return useMutation({
    mutationFn: ({ tripId, reason }) => tripsService.cancel(tripId, reason || undefined),
    onSuccess: () => {
      toastSuccess("Sefer iptal edildi", "Şoför, hostes, veliler ve öğrenciler bilgilendirildi.");
      return invalidate();
    },
    onError: failWith("Sefer iptal edilemedi."),
  });
}

export function useBulkUpdateTrips() {
  const invalidate = useInvalidateAll();
  return useMutation({
    mutationFn: (body) => servicePlanService.bulkUpdateTrips(body),
    onSuccess: () => invalidate(),
  });
}

export function useBulkCancelTrips() {
  const invalidate = useInvalidateAll();
  return useMutation({
    mutationFn: (body) => servicePlanService.bulkCancelTrips(body),
    onSuccess: () => invalidate(),
    onError: failWith("Seferler iptal edilemedi."),
  });
}

/** Tatil ekleme/silme: tatil listesi + takvim + seferler. */
function useInvalidateHolidays() {
  const qc = useQueryClient();
  const invalidateAll = useInvalidateAll();
  return () => Promise.all([qc.invalidateQueries({ queryKey: servicePlanKeys.holidaysAll() }), invalidateAll()]);
}

export function useAddHolidays() {
  const invalidate = useInvalidateHolidays();
  return useMutation({
    mutationFn: (body) => servicePlanService.addHolidays(body),
    onSuccess: () => invalidate(),
  });
}

export function useDeleteHoliday() {
  const invalidate = useInvalidateHolidays();
  return useMutation({
    mutationFn: (id) => servicePlanService.deleteHoliday(id),
    onSuccess: () => {
      toastSuccess("Tatil silindi", "O gün plana uyan seferler yeniden oluşturulur.");
      return invalidate();
    },
    onError: failWith("Tatil silinemedi."),
  });
}
