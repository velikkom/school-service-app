"use client";

import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { toList } from "@/lib/http/page";
import { servicePlanService } from "@/features/service-plan/service/servicePlanService";
import { tripsService } from "@/features/trips/service/tripsService";
import { routesService } from "@/features/routes/service/routesService";
import { vehiclesService } from "@/features/vehicles/service/vehiclesService";
import { driversService } from "@/features/drivers/service/driversService";
import { hostessesService } from "@/features/hostesses/service/hostessesService";
import { usersService } from "@/features/users/service/usersService";
import { staffOptions } from "@/features/trips/lib/fieldUtils";
import { externalKeys, servicePlanKeys } from "./keys";

export function useServicePlans(params) {
  return useQuery({
    queryKey: servicePlanKeys.list(params),
    queryFn: () => servicePlanService.list(params),
    select: toList,
    placeholderData: keepPreviousData,
  });
}

export function useServiceCalendar(month) {
  return useQuery({
    queryKey: servicePlanKeys.calendar(month),
    queryFn: () => servicePlanService.calendar(month),
    placeholderData: keepPreviousData,
  });
}

export function useServiceHolidays(year) {
  return useQuery({
    queryKey: servicePlanKeys.holidays(year),
    queryFn: () => servicePlanService.holidays(year),
    select: toList,
    placeholderData: keepPreviousData,
  });
}

/** Günlük düzenleyici için seferin tamamı (araç/şoför/hostes id'leri takvim hücresinde yok). */
export function useTripDetail(tripId, { enabled = true } = {}) {
  return useQuery({
    queryKey: externalKeys.tripDetail(tripId),
    queryFn: () => tripsService.get(tripId),
    enabled: enabled && tripId != null,
  });
}

/**
 * Form seçenekleri: aktif güzergâh, araç, şoför, hostes. Değerler string id; araçta sabit şoför bilgisi
 * (`assignedDriverId`) önerme için taşınır.
 */
export function usePlanLookups({ enabled = true } = {}) {
  return useQuery({
    queryKey: servicePlanKeys.lookups(),
    enabled,
    staleTime: 5 * 60_000,
    queryFn: async () => {
      const [routes, vehicles, drivers, hostesses, driverUsers, hostessUsers] = await Promise.all([
        routesService.list({ isActive: true, size: 100, sort: "name,asc" }),
        vehiclesService.list({ isActive: true, size: 100, sort: "plate,asc" }),
        driversService.list({ isActive: true, size: 100 }),
        hostessesService.list({ isActive: true, size: 100 }),
        usersService.list({ role: "DRIVER", size: 100 }),
        usersService.list({ role: "HOSTESS", size: 100 }),
      ]);
      return {
        routes: toList(routes).map((r) => ({
          value: String(r.id),
          label: r.name,
          direction: r.direction,
          targetTime: r.targetTime,
        })),
        vehicles: toList(vehicles).map((v) => ({
          value: String(v.id),
          label: `${v.plate} · ${v.capacity} kişi`,
          assignedDriverId: v.assignedDriverId != null ? String(v.assignedDriverId) : "",
        })),
        drivers: staffOptions(toList(drivers), toList(driverUsers)).map((o) => ({ ...o, value: String(o.value) })),
        hostesses: staffOptions(toList(hostesses), toList(hostessUsers)).map((o) => ({ ...o, value: String(o.value) })),
      };
    },
  });
}
