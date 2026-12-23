"use client";

import { useMemo, useState } from "react";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { Button } from "primereact/button";
import { InputText } from "primereact/inputtext";
import Link from "next/link";
import AppDialog from "@/components/feedback/AppDialog";
import ReasonDialog from "@/components/feedback/ReasonDialog";
import ScreenState from "@/components/feedback/ScreenState";
import Field, { FormGrid } from "@/components/ui/Field";
import Notice from "@/components/ui/Notice";
import StatusBadge from "@/components/ui/StatusBadge";
import { labelOf } from "@/lib/formatting/labels";
import { formatLongDate, formatTime } from "@/lib/formatting/date";
import { errorMessage, isConflict } from "@/lib/http/apiError";
import { applyServerFieldErrors } from "@/lib/http/applyServerErrors";
import { buildTripPatch } from "@/features/trips/lib/fieldUtils";
import { dayTripSchema } from "@/features/service-plan/schemas/servicePlanSchemas";
import { NO_HOSTESS } from "@/features/service-plan/lib/planForm";
import { usePlanLookups, useTripDetail } from "@/features/service-plan/hooks/useServicePlanQueries";
import { useCancelDayTrip, useUpdateDayTrip } from "@/features/service-plan/action/useServicePlanActions";
import { SelectField } from "./FormParts";
import { crewOptions, suggestDriver } from "./crewOptions";
import styles from "../style/servicePlan.module.scss";

const CANCELLABLE = ["PLANNED", "IN_PROGRESS"];

/** Bir günün seferini düzenle / iptal et. Sefer ayrıntısı (id'ler) GET /api/trips/{id} ile alınır. */
export default function DayTripDialog({ tripId, onHide }) {
  const trip = useTripDetail(tripId);
  if (!trip.data) {
    return (
      <AppDialog visible onHide={onHide} title="Günlük sefer" icon="pi-car" cancelLabel="Kapat">
        {trip.isError ? <ScreenState kind="error" error={trip.error} onRetry={() => trip.refetch()} bare /> : <ScreenState kind="loading" rows={3} bare />}
      </AppDialog>
    );
  }
  return <DayTripEditor key={`${trip.data.id}-${trip.data.version}`} trip={trip.data} onHide={onHide} />;
}

function DayTripEditor({ trip, onHide }) {
  const editable = trip.status === "PLANNED";
  const lookups = usePlanLookups({ enabled: editable });
  const options = useMemo(() => crewOptions(lookups.data, trip), [lookups.data, trip]);
  const update = useUpdateDayTrip();
  const cancel = useCancelDayTrip();
  const [serverError, setServerError] = useState(null);
  const [cancelOpen, setCancelOpen] = useState(false);
  const {
    control,
    register,
    handleSubmit,
    setError,
    setValue,
    getValues,
    formState: { errors },
  } = useForm({
    resolver: zodResolver(dayTripSchema),
    defaultValues: {
      plannedStartTime: trip.plannedStartTime ? formatTime(trip.plannedStartTime) : "",
      vehicleId: trip.vehicleId != null ? String(trip.vehicleId) : "",
      driverId: trip.driverId != null ? String(trip.driverId) : "",
      hostessId: trip.hostessId != null ? String(trip.hostessId) : NO_HOSTESS,
    },
  });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    const body = buildTripPatch(trip, v);
    if (!Object.keys(body).length) {
      onHide();
      return;
    }
    try {
      await update.mutateAsync({ tripId: trip.id, body });
      onHide();
    } catch (err) {
      if (!applyServerFieldErrors(err, setError)) setServerError(err);
    }
  });

  const subtitle = `${trip.routeName} · ${labelOf("direction", trip.direction).short} · ${formatLongDate(trip.businessDate)}`;

  return (
    <>
      <AppDialog
        visible={!cancelOpen}
        onHide={onHide}
        title="Bu günün seferi"
        subtitle={subtitle}
        icon="pi-pencil"
        tone="info"
        wide
        submitLabel="Bu günü kaydet"
        onSubmit={editable ? submit : undefined}
        submitting={update.isPending}
        cancelLabel={editable ? "Vazgeç" : "Kapat"}
        formId="day-trip-form"
      >
        <div className="row">
          <StatusBadge group="tripStatus" value={trip.status} />
          {trip.servicePlanId != null ? (
            trip.manuallyModified ? (
              <StatusBadge tone="warn" icon="pi-pencil" label="Bu gün elle değiştirildi" />
            ) : (
              <StatusBadge tone="ok" icon="pi-calendar" label="Plandan" />
            )
          ) : (
            <StatusBadge tone="info" icon="pi-user-edit" label="Plan dışı sefer" />
          )}
        </div>
        {!editable && (
          <Notice tone="muted" title="Bu sefer düzenlenemez">
            Yalnız “Planlandı” durumundaki sefer değiştirilebilir.{" "}
            <Link href={`/seferler/${trip.id}`}>Sefer ayrıntısına git</Link>
          </Notice>
        )}
        {trip.status === "CANCELLED" && trip.cancellationReason && <Notice tone="danger" title="İptal gerekçesi">{trip.cancellationReason}</Notice>}
        {serverError && (
          <Notice tone="danger" title={isConflict(serverError) ? "Çakışma" : "Kaydedilemedi"}>
            {errorMessage(serverError, "Sefer kaydedilemedi.")}
          </Notice>
        )}
        {editable && lookups.isError && <Notice tone="danger" title="Seçim listeleri yüklenemedi">{errorMessage(lookups.error)}</Notice>}
        {editable && (
          <FormGrid>
            <Field label="Planlanan çıkış" error={errors.plannedStartTime?.message} help="Europe/Istanbul">
              <InputText type="time" {...register("plannedStartTime")} />
            </Field>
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
            <SelectField control={control} name="driverId" label="Şoför" required filter options={options.drivers} error={errors.driverId?.message} />
            <SelectField
              control={control}
              name="hostessId"
              label="Hostes"
              options={options.hostesses}
              placeholder="Hostes yok"
              help="“Hostes yok” seçilirse bu gün hostes kaldırılır"
              error={errors.hostessId?.message}
            />
          </FormGrid>
        )}
        {editable && (
          <Notice tone="info">
            Değişiklik yalnız bu günü etkiler; plan aynı kalır. Şoför, hostes, öğrenciler ve velileri bildirim alır.
          </Notice>
        )}
        {CANCELLABLE.includes(trip.status) && (
          <div className={styles.dialogActions}>
            <span className="muted text-sm">Bu gün servis yapılmayacaksa</span>
            <Button type="button" label="Bu günü iptal et" icon="pi pi-ban" severity="danger" outlined onClick={() => setCancelOpen(true)} />
          </div>
        )}
      </AppDialog>

      <ReasonDialog
        visible={cancelOpen}
        onHide={() => setCancelOpen(false)}
        title="Bu günü iptal et"
        subtitle={subtitle}
        icon="pi-ban"
        label="İptal gerekçesi"
        required={false}
        placeholder="Örn. okul erken kapanıyor"
        confirmLabel="Seferi iptal et"
        warning={{
          tone: "danger",
          title: "Bu işlem geri alınamaz",
          text: "Şoför, hostes, öğrenciler ve velileri iptal bildirimi alır. Plan diğer günler için aynı kalır.",
        }}
        submitting={cancel.isPending}
        onConfirm={async (reason) => {
          try {
            await cancel.mutateAsync({ tripId: trip.id, reason });
            setCancelOpen(false);
            onHide();
          } catch {
            // toast mutasyonda
          }
        }}
      />
    </>
  );
}
