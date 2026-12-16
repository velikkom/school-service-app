"use client";

import { useMemo } from "react";
import { useLookup } from "@/components/data/useListState";
import { driversService } from "@/features/drivers/service/driversService";
import { usersService } from "@/features/users/service/usersService";
import { staffOptions } from "@/features/trips/lib/fieldUtils";

/**
 * Şoför seçenekleri (DriverResponse ad içermez; ad kullanıcı hesabından eşlenir). Pasif şoförler seçenek
 * olarak sunulmaz ama `nameOf` ile adları gösterilebilir (mevcut atama pasif bir şoföre ait olabilir).
 */
export function useDriverOptions() {
  const drivers = useLookup(["drivers"], () => driversService.list({ size: 100 }));
  const users = useLookup(["users", "DRIVER"], () => usersService.list({ role: "DRIVER", size: 100, sort: "fullName,asc" }));
  return useMemo(() => {
    const all = staffOptions(drivers.items, users.items).map((o) => ({ ...o, value: String(o.value) }));
    const activeIds = new Set(drivers.items.filter((d) => d.isActive).map((d) => String(d.id)));
    const names = new Map(all.map((o) => [o.value, o.label]));
    return {
      options: all.filter((o) => activeIds.has(o.value)),
      nameOf: (id) => (id == null ? null : names.get(String(id)) ?? `Şoför #${id}`),
      loading: drivers.query.isPending || users.query.isPending,
    };
  }, [drivers.items, users.items, drivers.query.isPending, users.query.isPending]);
}
