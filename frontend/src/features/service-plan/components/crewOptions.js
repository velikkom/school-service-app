import { NO_HOSTESS } from "@/features/service-plan/lib/planForm";

/**
 * Lookup listelerine mevcut (pasif/listede olmayan) atamayı adıyla ekler; hostes listesinin başına "Hostes yok".
 * current: { vehicleId, vehiclePlate, driverId, driverFullName, hostessId, hostessFullName } (sefer veya plan).
 */
export function crewOptions(lookups, current) {
  const data = lookups ?? { vehicles: [], drivers: [], hostesses: [] };
  const vehicles = [...data.vehicles];
  const drivers = [...data.drivers];
  const hostesses = [...data.hostesses];
  if (current) {
    const add = (list, id, label) => {
      if (id != null && !list.some((o) => o.value === String(id))) list.unshift({ value: String(id), label });
    };
    add(vehicles, current.vehicleId, current.vehiclePlate ?? `Araç #${current.vehicleId}`);
    add(drivers, current.driverId, current.driverFullName ?? `Şoför #${current.driverId}`);
    add(hostesses, current.hostessId, current.hostessFullName ?? `Hostes #${current.hostessId}`);
  }
  return { vehicles, drivers, hostesses: [{ value: NO_HOSTESS, label: "Hostes yok" }, ...hostesses] };
}

/** Araç seçilince, şoför boşsa veya önceki aracın sabit şoförüyse yeni aracın sabit şoförü önerilir. */
export function suggestDriver(vehicles, drivers, nextVehicleId, prevVehicleId, currentDriverId) {
  const next = vehicles.find((o) => o.value === nextVehicleId);
  const prev = vehicles.find((o) => o.value === prevVehicleId);
  if (!next?.assignedDriverId || !drivers.some((o) => o.value === next.assignedDriverId)) return null;
  if (!currentDriverId || currentDriverId === prev?.assignedDriverId) return next.assignedDriverId;
  return null;
}
