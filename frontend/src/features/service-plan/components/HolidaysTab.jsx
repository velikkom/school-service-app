"use client";

import { useState } from "react";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { Button } from "primereact/button";
import { DataTable } from "primereact/datatable";
import { Column } from "primereact/column";
import { InputText } from "primereact/inputtext";
import ScreenState from "@/components/feedback/ScreenState";
import { confirmAction, toastInfo, toastSuccess } from "@/components/feedback/feedback";
import Card from "@/components/ui/Card";
import Field, { FormGrid } from "@/components/ui/Field";
import Notice from "@/components/ui/Notice";
import { formatDate, formatLongDate, todayISO } from "@/lib/formatting/date";
import { errorMessage } from "@/lib/http/apiError";
import { applyServerFieldErrors } from "@/lib/http/applyServerErrors";
import { holidaySchema } from "@/features/service-plan/schemas/servicePlanSchemas";
import { summarizeHolidays } from "@/features/service-plan/lib/results";
import { useServiceHolidays } from "@/features/service-plan/hooks/useServicePlanQueries";
import { useAddHolidays, useDeleteHoliday } from "@/features/service-plan/action/useServicePlanActions";
import styles from "../style/servicePlan.module.scss";

function HolidayForm() {
  const add = useAddHolidays();
  const [serverError, setServerError] = useState(null);
  const {
    register,
    handleSubmit,
    reset,
    setError,
    formState: { errors },
  } = useForm({ resolver: zodResolver(holidaySchema), defaultValues: { from: "", to: "", name: "" } });

  const submit = handleSubmit(async (v) => {
    setServerError(null);
    try {
      const s = summarizeHolidays(await add.mutateAsync({ from: v.from, to: v.to || undefined, name: v.name.trim() }));
      reset();
      const skipped = s.skippedDates.length ? ` ${s.skippedDates.length} gün zaten tatildi: ${s.skippedDates.map(formatDate).join(", ")}.` : "";
      if (s.created) toastSuccess(`${s.created} tatil günü eklendi`, `O günlerin seferleri kaldırıldı; etkilenen aileler ve personel bilgilendirildi.${skipped}`);
      else toastInfo("Yeni tatil günü eklenmedi", skipped.trim() || undefined);
    } catch (err) {
      if (!applyServerFieldErrors(err, setError)) setServerError(err);
    }
  });

  return (
    <Card title="Tatil ekle" subtitle="Tek gün için yalnız başlangıcı girin; aralık en çok 60 gün.">
      <form className="stack" onSubmit={submit} noValidate>
        {serverError && <Notice tone="danger" title="Eklenemedi">{errorMessage(serverError, "Tatil eklenemedi.")}</Notice>}
        <FormGrid>
          <Field label="Başlangıç" required error={errors.from?.message}>
            <InputText type="date" {...register("from")} />
          </Field>
          <Field label="Bitiş" error={errors.to?.message} help="İsteğe bağlı">
            <InputText type="date" {...register("to")} />
          </Field>
          <Field label="Ad" required error={errors.name?.message} full>
            <InputText placeholder="Örn. Yılbaşı, Yarıyıl tatili" maxLength={100} {...register("name")} />
          </Field>
        </FormGrid>
        <Notice tone="warn">
          Tatil günlerinde plandan oluşturulmuş seferler (elle değiştirilmiş olanlar dahil) kaldırılır. Etkilenen öğrenci, veli, şoför ve
          hostese kişi başı tek bir özet bildirim gider.
        </Notice>
        <div>
          <Button type="submit" label="Tatil ekle" icon="pi pi-plus" loading={add.isPending} disabled={add.isPending} />
        </div>
      </form>
    </Card>
  );
}

export default function HolidaysTab() {
  const [year, setYear] = useState(() => Number(todayISO().slice(0, 4)));
  const holidays = useServiceHolidays(year);
  const remove = useDeleteHoliday();
  const rows = holidays.data ?? [];

  const onDelete = async (h) => {
    const ok = await confirmAction({
      title: "Tatili sil",
      message: `${formatLongDate(h.date)} (${h.name}) tatil olmaktan çıkarılacak. Gün 14 günlük ufuk içindeyse plana uyan seferler hemen yeniden oluşturulur.`,
      acceptLabel: "Tatili sil",
      tone: "danger",
    });
    if (!ok) return;
    try {
      await remove.mutateAsync(h.id);
    } catch {
      // toast mutasyonda
    }
  };

  return (
    <div className="stack">
      <HolidayForm />
      <Card
        title="Tatil takvimi"
        actions={
          <span className={styles.yearNav}>
            <Button type="button" icon="pi pi-chevron-left" text rounded aria-label="Önceki yıl" onClick={() => setYear((y) => y - 1)} />
            <span aria-live="polite">{year}</span>
            <Button type="button" icon="pi pi-chevron-right" text rounded aria-label="Sonraki yıl" onClick={() => setYear((y) => y + 1)} />
          </span>
        }
      >
        {holidays.isPending ? (
          <ScreenState kind="loading" rows={3} bare />
        ) : holidays.isError ? (
          <ScreenState kind="error" error={holidays.error} onRetry={() => holidays.refetch()} bare />
        ) : !rows.length ? (
          <ScreenState kind="empty" icon="pi-sun" title={`${year} için tatil yok`} message="Resmî tatilleri ve okul tatillerini ekleyin; o günlerde sefer oluşturulmaz." bare />
        ) : (
          <DataTable value={rows} dataKey="id" responsiveLayout="stack" breakpoint="899px" className={styles.table} aria-label={`${year} tatilleri`}>
            <Column header="Tarih" body={(h) => formatLongDate(h.date)} />
            <Column header="Ad" field="name" />
            <Column
              header={<span className="sr-only">İşlemler</span>}
              body={(h) => (
                <span className={styles.rowActions}>
                  <Button
                    type="button"
                    icon="pi pi-trash"
                    text
                    severity="danger"
                    aria-label={`${formatDate(h.date)} ${h.name} tatilini sil`}
                    disabled={remove.isPending}
                    onClick={() => onDelete(h)}
                  />
                </span>
              )}
            />
          </DataTable>
        )}
      </Card>
    </div>
  );
}
