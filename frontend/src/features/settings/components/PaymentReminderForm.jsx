"use client";

import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { Button } from "primereact/button";
import { InputText } from "primereact/inputtext";
import { toastError, toastInfo, toastSuccess } from "@/components/feedback/feedback";
import Field, { FormGrid } from "@/components/ui/Field";
import Notice from "@/components/ui/Notice";
import { errorMessage } from "@/lib/http/apiError";
import { applyServerFieldErrors } from "@/lib/http/applyServerErrors";
import { useUpdateSettings } from "../hooks/useSettings";
import {
  DUE_DAY_MAX,
  DUE_DAY_MIN,
  REMINDER_DAYS_DEFAULT,
  REMINDER_DAYS_MAX,
  REMINDER_DAYS_MIN,
  buildReminderPatch,
  paymentReminderSchema,
  reminderSettingsToForm,
  reminderSummary,
} from "../lib/paymentReminders";
import styles from "../style/settings.module.scss";

/**
 * "Ödeme hatırlatmaları" (API §32): son ödeme günü (boş = kapalı → PATCH'te 0) ve kaç gün önce
 * hatırlatılacağı. Kurum bilgileri formundan bağımsız kaydedilir (yalnız değişen alanlar).
 */
export default function PaymentReminderForm({ settings }) {
  const update = useUpdateSettings();
  const qc = useQueryClient();
  const {
    register,
    handleSubmit,
    reset,
    setError,
    formState: { errors, isDirty },
  } = useForm({ resolver: zodResolver(paymentReminderSchema), defaultValues: reminderSettingsToForm(settings) });

  const submit = handleSubmit(async (values) => {
    const patch = buildReminderPatch(values, settings);
    if (Object.keys(patch).length === 0) {
      toastInfo("Değişiklik yok");
      return;
    }
    try {
      const saved = await update.mutateAsync(patch);
      reset(reminderSettingsToForm(saved));
      // Borçlu listesindeki gecikme hesabı son ödeme gününe bağlı.
      qc.invalidateQueries({ queryKey: ["billing", "debtors"] });
      toastSuccess("Ödeme hatırlatma ayarları kaydedildi", reminderSummary(saved));
    } catch (err) {
      if (!applyServerFieldErrors(err, setError)) toastError("Ayarlar kaydedilemedi", errorMessage(err));
    }
  });

  const enabled = settings?.paymentDueDay != null && Number(settings.paymentDueDay) > 0;

  return (
    <form noValidate onSubmit={submit} className="stack-lg" aria-label="Ödeme hatırlatmaları">
      <Notice tone={enabled ? "ok" : "muted"} title={enabled ? "Otomatik hatırlatmalar açık" : "Otomatik hatırlatmalar kapalı"}>
        {reminderSummary(settings)}
      </Notice>
      <FormGrid>
        <Field
          label="Son ödeme günü (ayın kaçı)"
          error={errors.paymentDueDay?.message}
          help={`${DUE_DAY_MIN}–${DUE_DAY_MAX} arası. Boş bırakılırsa hatırlatmalar kapanır ve gecikme hesaplanmaz.`}
        >
          <InputText inputMode="numeric" autoComplete="off" placeholder="Kapalı" maxLength={2} {...register("paymentDueDay")} />
        </Field>
        <Field
          label="Kaç gün önce hatırlatılsın"
          required
          error={errors.reminderDaysBefore?.message}
          help={`${REMINDER_DAYS_MIN}–${REMINDER_DAYS_MAX} gün (varsayılan ${REMINDER_DAYS_DEFAULT}). 0: yalnız son ödeme günü.`}
        >
          <InputText inputMode="numeric" autoComplete="off" maxLength={2} {...register("reminderDaysBefore")} />
        </Field>
      </FormGrid>
      <div className={styles.helpBox}>
        <b>Velilere ne gider?</b>
        <ul>
          <li>Son ödeme gününe yaklaşırken bir kez “Servis ücreti hatırlatması”.</li>
          <li>Son ödeme günü geçtiyse ve dönem ödenmediyse bir kez “Ödeme gecikti” bildirimi.</li>
          <li>Bildirimler uygulama içinde ve telefonda görünür; metinde öğrencinin adı ve dönem yer alır, <b>tutar ve adres yazılmaz</b>.</li>
          <li>Borçlu veliler listesinden elle de hatırlatma gönderebilirsiniz (aynı öğrenciye günde bir kez).</li>
        </ul>
      </div>
      <div className={styles.actions}>
        <Button type="submit" label="Kaydet" icon="pi pi-check" loading={update.isPending} disabled={update.isPending || !isDirty} />
        <Button
          type="button"
          label="Değişiklikleri geri al"
          className="p-button-secondary"
          disabled={!isDirty || update.isPending}
          onClick={() => reset(reminderSettingsToForm(settings))}
        />
      </div>
    </form>
  );
}
