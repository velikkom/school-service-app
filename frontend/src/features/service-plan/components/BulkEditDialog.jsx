"use client";

import { useMemo, useState } from "react";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { InputText } from "primereact/inputtext";
import AppDialog from "@/components/feedback/AppDialog";
import Field, { FormGrid } from "@/components/ui/Field";
import Notice from "@/components/ui/Notice";
import { errorMessage } from "@/lib/http/apiError";
import { bulkUpdateSchema } from "@/features/service-plan/schemas/servicePlanSchemas";
import { BULK_KEEP, BULK_REMOVE_HOSTESS, buildBulkUpdate } from "@/features/service-plan/lib/planForm";
import { summarizeBulk } from "@/features/service-plan/lib/results";
import { usePlanLookups } from "@/features/service-plan/hooks/useServicePlanQueries";
import { useBulkUpdateTrips } from "@/features/service-plan/action/useServicePlanActions";
import { SelectField } from "./FormParts";

/** Seçili seferlerde toplu değişiklik (POST /api/trips/bulk-update). Boş alan = değişmez. */
export default function BulkEditDialog({ tripIds, onHide, onDone }) {
  const lookups = usePlanLookups();
  const bulk = useBulkUpdateTrips();
  const [serverError, setServerError] = useState(null);
  const options = useMemo(() => {
    const d = lookups.data ?? { vehicles: [], drivers: [], hostesses: [] };
    return {
      vehicles: d.vehicles,
      drivers: d.drivers,
      hostesses: [{ value: BULK_KEEP, label: "Değiştirme" }, { value: BULK_REMOVE_HOSTESS, label: "Hostesi kaldır" }, ...d.hostesses],
    };
  }, [lookups.data]);
  const {
    control,
    register,
    handleSubmit,
    formState: { errors },
  } = useForm({
    resolver: zodResolver(bulkUpdateSchema),
    defaultValues: { vehicleId: "", driverId: "", hostessId: BULK_KEEP, plannedStartTime: "" },
  });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    const body = buildBulkUpdate(tripIds, v);
    if (!body) return;
    try {
      const resp = await bulk.mutateAsync(body);
      onDone(summarizeBulk(resp));
    } catch (err) {
      setServerError(err);
    }
  });

  return (
    <AppDialog
      visible
      onHide={onHide}
      title="Seçilenleri değiştir"
      subtitle={`${tripIds.length} sefer seçildi. Doldurduğunuz alanlar her seferde ayrı ayrı uygulanır.`}
      icon="pi-pencil"
      tone="info"
      wide
      submitLabel="Değişiklikleri uygula"
      onSubmit={submit}
      submitting={bulk.isPending}
      formId="bulk-edit-form"
    >
      {lookups.isError && <Notice tone="danger" title="Seçim listeleri yüklenemedi">{errorMessage(lookups.error)}</Notice>}
      {serverError && <Notice tone="danger" title="Uygulanamadı">{errorMessage(serverError, "Toplu değişiklik yapılamadı.")}</Notice>}
      <FormGrid>
        <SelectField control={control} name="vehicleId" label="Araç" filter showClear options={options.vehicles} placeholder="Değiştirme" error={errors.vehicleId?.message} />
        <SelectField control={control} name="driverId" label="Şoför" filter showClear options={options.drivers} placeholder="Değiştirme" />
        <SelectField control={control} name="hostessId" label="Hostes" options={options.hostesses} />
        <Field label="Planlanan çıkış" help="Boş bırakılırsa değişmez">
          <InputText type="time" {...register("plannedStartTime")} />
        </Field>
      </FormGrid>
      <Notice tone="info">
        Etkilenen şoför, hostes, öğrenciler ve velileri tarih listesiyle tek bir özet bildirim alır. Çakışan veya artık
        değiştirilemeyen seferler atlanır ve size listelenir.
      </Notice>
    </AppDialog>
  );
}
