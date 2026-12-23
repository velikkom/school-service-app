"use client";

import AppDialog from "@/components/feedback/AppDialog";
import { DefinitionList } from "@/components/ui/Card";
import Notice from "@/components/ui/Notice";
import VehiclePlate from "@/components/ui/VehiclePlate";
import { labelOf } from "@/lib/formatting/labels";
import { formatLongDate, formatTime } from "@/lib/formatting/date";
import { useCreatePlanTrip } from "@/features/service-plan/action/useServicePlanActions";

/**
 * Plandan öngörülen (henüz oluşturulmamış) gün: değiştirmek için önce sefer oluşturulur
 * (POST /api/service-plans/{planId}/trips), sonra düzenleyici açılır.
 */
export default function ProjectedDayDialog({ cell, route, onHide, onCreated }) {
  const create = useCreatePlanTrip();
  const submit = async () => {
    try {
      const trip = await create.mutateAsync({ planId: cell.servicePlanId, date: cell.date });
      onCreated?.(trip);
    } catch {
      // toast mutasyonda
    }
  };

  return (
    <AppDialog
      visible
      onHide={onHide}
      title="Plandan öngörülen gün"
      subtitle={`${route.routeName} · ${labelOf("direction", route.direction).short} · ${formatLongDate(cell.date)}`}
      icon="pi-calendar"
      tone="info"
      submitLabel="Bu gün için seferi oluştur"
      submitIcon="pi-plus"
      onSubmit={submit}
      submitting={create.isPending}
      submitDisabled={cell.servicePlanId == null}
      formId="projected-day-form"
    >
      <Notice tone="info">
        Bu gün için sefer henüz oluşturulmadı; sistem seferleri 14 gün öncesinden otomatik açar. Bu günü şimdi değiştirmek
        istiyorsanız seferi oluşturun, ardından düzenleyin.
      </Notice>
      <DefinitionList
        items={[
          ["Planlanan çıkış", cell.plannedStartTime ? formatTime(cell.plannedStartTime) : "—"],
          ["Araç", <VehiclePlate key="p" plate={cell.vehiclePlate} />],
          ["Şoför", cell.driverFullName ?? "—"],
          ["Hostes", cell.hostessFullName ?? "Hostes yok"],
        ]}
      />
    </AppDialog>
  );
}
