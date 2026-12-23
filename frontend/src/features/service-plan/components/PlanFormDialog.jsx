"use client";

import { useMemo, useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { InputText } from "primereact/inputtext";
import AppDialog from "@/components/feedback/AppDialog";
import Field, { FormGrid } from "@/components/ui/Field";
import Notice from "@/components/ui/Notice";
import { labelOf } from "@/lib/formatting/labels";
import { formatTime, todayISO } from "@/lib/formatting/date";
import { errorMessage, isConflict } from "@/lib/http/apiError";
import { applyServerFieldErrors } from "@/lib/http/applyServerErrors";
import { planSchema } from "@/features/service-plan/schemas/servicePlanSchemas";
import { buildPlanCreate, buildPlanPatch, planDefaults, planToForm } from "@/features/service-plan/lib/planForm";
import { summarizePlanResult } from "@/features/service-plan/lib/results";
import { usePlanLookups } from "@/features/service-plan/hooks/useServicePlanQueries";
import { useSavePlan } from "@/features/service-plan/action/useServicePlanActions";
import { SelectField, WeekdayToggles } from "./FormParts";
import { crewOptions, suggestDriver } from "./crewOptions";

/**
 * Plan oluştur / düzenle. Düzenlemede güzergâh değiştirilemez (sözleşme `400`). Kayıt sonrası sefer sayıları
 * `onSaved(summary, isNew)` ile üst bileşene verilir.
 */
export default function PlanFormDialog({ plan, onHide, onSaved }) {
  const isNew = !plan;
  const lookups = usePlanLookups();
  const save = useSavePlan();
  const [serverError, setServerError] = useState(null);
  const options = useMemo(() => {
    const crew = crewOptions(lookups.data, plan);
    const routes = (lookups.data?.routes ?? []).map((r) => ({
      ...r,
      label: `${r.label} · ${labelOf("direction", r.direction).short}${r.targetTime ? ` · ${formatTime(r.targetTime)}` : ""}`,
    }));
    if (plan && !routes.some((r) => r.value === String(plan.routeId))) {
      routes.unshift({ value: String(plan.routeId), label: plan.routeName, direction: plan.direction, targetTime: plan.targetTime });
    }
    return { ...crew, routes };
  }, [lookups.data, plan]);

  const {
    control,
    register,
    handleSubmit,
    setError,
    setValue,
    getValues,
    formState: { errors },
  } = useForm({
    resolver: zodResolver(planSchema),
    defaultValues: plan ? planToForm(plan) : planDefaults(todayISO()),
  });
  const routeId = useWatch({ control, name: "routeId" });
  const route = options.routes.find((r) => r.value === routeId);

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    let body;
    if (isNew) body = buildPlanCreate(v);
    else {
      body = buildPlanPatch(plan, v);
      if (!Object.keys(body).length) {
        onHide();
        return;
      }
    }
    try {
      const resp = await save.mutateAsync({ id: plan?.id, body });
      onSaved(summarizePlanResult(resp), isNew);
    } catch (err) {
      if (!applyServerFieldErrors(err, setError)) setServerError(err);
    }
  });

  return (
    <AppDialog
      visible
      onHide={onHide}
      title={isNew ? "Yeni servis planı" : "Planı düzenle"}
      subtitle="Seferler plandan otomatik oluşturulur; her gün tek tek açmanız gerekmez."
      icon="pi-calendar-plus"
      tone="ok"
      wide
      submitLabel={isNew ? "Planı oluştur" : "Değişiklikleri kaydet"}
      submitIcon="pi-check"
      onSubmit={submit}
      submitting={save.isPending}
      formId="service-plan-form"
    >
      {lookups.isError && <Notice tone="danger" title="Seçim listeleri yüklenemedi">{errorMessage(lookups.error)}</Notice>}
      {serverError && (
        <Notice tone="danger" title={isConflict(serverError) ? "Çakışma" : "Kaydedilemedi"}>
          {errorMessage(serverError, "Plan kaydedilemedi.")}
        </Notice>
      )}
      <FormGrid>
        <SelectField
          control={control}
          name="routeId"
          label="Güzergâh"
          required
          full
          filter
          disabled={!isNew}
          options={options.routes}
          error={errors.routeId?.message}
          help={
            route
              ? `${labelOf("direction", route.direction).label}${route.targetTime ? ` · hedef saat ${formatTime(route.targetTime)}` : ""}${isNew ? "" : " · güzergâh değiştirilemez"}`
              : "Yön ve hedef saat güzergâhtan gelir."
          }
        />
        <SelectField
          control={control}
          name="vehicleId"
          label="Araç"
          required
          filter
          options={options.vehicles}
          error={errors.vehicleId?.message}
          onValueChange={(next, prev) => {
            const d = suggestDriver(options.vehicles, options.drivers, next, prev, getValues("driverId"));
            if (d) setValue("driverId", d, { shouldValidate: true });
          }}
        />
        <SelectField
          control={control}
          name="driverId"
          label="Şoför"
          required
          filter
          options={options.drivers}
          error={errors.driverId?.message}
          help="Aracın sabit şoförü varsa otomatik gelir."
        />
        <SelectField control={control} name="hostessId" label="Hostes" options={options.hostesses} placeholder="Hostes yok" error={errors.hostessId?.message} />
        <Field label="Planlanan çıkış" error={errors.plannedStartTime?.message} help={isNew ? "İsteğe bağlı · Europe/Istanbul" : "Boş bırakılırsa mevcut saat korunur"}>
          <InputText type="time" {...register("plannedStartTime")} />
        </Field>
        <WeekdayToggles control={control} name="weekdays" error={errors.weekdays?.message} />
        <Field label="Başlangıç" required error={errors.validFrom?.message} help="Seferler bugünden itibaren oluşturulur">
          <InputText type="date" {...register("validFrom")} />
        </Field>
        <Field label="Bitiş" error={errors.validTo?.message} help="Boş = süresiz">
          <InputText type="date" {...register("validTo")} />
        </Field>
      </FormGrid>
      <Notice tone="info">
        {isNew
          ? "Plan kaydedilince önümüzdeki 14 günün seferleri hemen oluşturulur; şoför ve hostes bildirim alır. Tatil günleri atlanır."
          : "Araç, şoför, hostes veya saat değişirse bugünden itibaren bu plandan oluşturulmuş ve elle değiştirilmemiş seferler güncellenir; personel, öğrenciler ve velileri bildirim alır. Elle değiştirilmiş günler korunur."}
      </Notice>
    </AppDialog>
  );
}
