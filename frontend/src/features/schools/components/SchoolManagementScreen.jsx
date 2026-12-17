"use client";

import { Suspense, useState } from "react";
import dynamic from "next/dynamic";
import { Controller, useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { Button } from "primereact/button";
import { InputText } from "primereact/inputtext";
import { InputSwitch } from "primereact/inputswitch";
import PageMeta from "@/components/layout/PageMeta";
import AppDialog from "@/components/feedback/AppDialog";
import ScreenState from "@/components/feedback/ScreenState";
import RecordGate from "@/components/data/RecordGate";
import { toastSuccess } from "@/components/feedback/feedback";
import Field, { FormGrid } from "@/components/ui/Field";
import Notice from "@/components/ui/Notice";
import ManagementList, { ActiveBadge, MainCell } from "@/components/data/ManagementList";
import { ActiveFilter, SearchFilter } from "@/components/data/ListFilters";
import { useDialogParams, useListQuery, useListState } from "@/components/data/useListState";
import { runConfirmed, useEntityMutation, useRecord } from "@/components/data/useEntityMutation";
import { formErrorText } from "@/components/data/formHelpers";
import { toList } from "@/lib/http/page";
import { schoolsService } from "@/features/schools/service/schoolsService";
import { SCHOOL_INVALIDATE, schoolKeys } from "@/features/schools/hooks/keys";
import { SCHOOL_DEFAULTS, schoolSchema, schoolToBody, schoolToForm } from "@/features/schools/schemas/schoolSchema";
import StatusBadge from "@/components/ui/StatusBadge";
import styles from "../style/schools.module.scss";

const RouteMap = dynamic(() => import("@/components/map/RouteMap"), { ssr: false, loading: () => <ScreenState kind="loading" rows={2} /> });

const hasLocation = (s) => s?.latitude != null && s?.longitude != null;
import PhoneInput from "@/components/ui/PhoneInput";
import { formatPhone, phoneFormValue } from "@/lib/formatting/phone";

/** /okullar (ADMIN) — okul listesi + yeni/düzenle dialogu, pasife alma. */
export default function SchoolManagementScreen() {
  return (
    <>
      <PageMeta title="Okullar" crumb="Yönetim" />
      <Suspense fallback={<ScreenState kind="loading" />}>
        <SchoolList />
      </Suspense>
    </>
  );
}

function SchoolList() {
  const list = useListState({ q: "", isActive: "" });
  const query = useListQuery(schoolKeys.list(), schoolsService.list, list.params);
  const dlg = useDialogParams();
  const rows = toList(query.data);
  const fromList = dlg.editId ? rows.find((r) => String(r.id) === dlg.editId) : undefined;
  const toggle = useEntityMutation(({ id, isActive }) => schoolsService.update(id, { isActive }), SCHOOL_INVALIDATE);

  const setActive = (row, isActive) =>
    runConfirmed(
      isActive
        ? { title: "Okulu aktifleştir", message: `${row.name} yeniden seçilebilir olacak.`, acceptLabel: "Aktifleştir", tone: "info", success: "Okul aktifleştirildi" }
        : {
            title: "Okulu pasife al",
            message: `${row.name} silinmez; pasif okullar veli başvuru sihirbazında ve yeni kayıtlarda seçilemez.`,
            acceptLabel: "Pasife al",
            success: "Okul pasife alındı",
          },
      () => toggle.mutateAsync({ id: row.id, isActive })
    );

  return (
    <>
      <ManagementList
        ariaLabel="Okullar"
        query={query}
        page={list.page}
        size={list.size}
        onPage={list.onPage}
        isFiltered={list.isFiltered}
        filters={
          <>
            <SearchFilter label="Ara" placeholder="Okul adı" value={list.filters.q} onChange={(v) => list.setFilter("q", v)} />
            <ActiveFilter value={list.filters.isActive} onChange={(v) => list.setFilter("isActive", v)} />
          </>
        }
        actions={<Button label="Yeni okul" icon="pi pi-plus" onClick={dlg.openNew} />}
        emptyIcon="pi-building"
        emptyMessage="İlk okulu “Yeni okul” ile ekleyin."
        emptyAction={<Button label="Yeni okul" icon="pi pi-plus" onClick={dlg.openNew} />}
        columns={[
          { key: "name", header: "Okul", main: true, body: (s) => <MainCell title={s.name} sub={s.address} /> },
          { key: "phone", header: "Telefon", body: (s) => formatPhone(s.phone) },
          {
            key: "location",
            header: "Konum",
            body: (s) =>
              hasLocation(s) ? (
                <StatusBadge tone="ok" icon="pi-map-marker" label="Konum var" />
              ) : (
                <StatusBadge tone="muted" icon="pi-map-marker" label="Konum yok" />
              ),
          },
          {
            key: "status",
            header: "Durum",
            body: (s) => (
              <div className="stack" style={{ gap: 2 }}>
                <ActiveBadge value={s.isActive} />
                {!s.isActive && <span className="text-xs muted">Veli sihirbazında görünmez</span>}
              </div>
            ),
          },
        ]}
        rowActions={(s) => (
          <>
            <Button label="Düzenle" icon="pi pi-pencil" size="small" text onClick={() => dlg.openEdit(s.id)} />
            {s.isActive ? (
              <Button label="Pasife al" size="small" text severity="danger" onClick={() => setActive(s, false)} />
            ) : (
              <Button label="Aktifleştir" size="small" text onClick={() => setActive(s, true)} />
            )}
          </>
        )}
        footnote="Okullar silinmez; kapatmak için pasife alın."
      />
      <SchoolFormDialog visible={dlg.isNew || Boolean(dlg.editId)} editId={dlg.editId} fromList={fromList} onHide={dlg.close} />
    </>
  );
}

function SchoolFormDialog({ visible, editId, fromList, onHide }) {
  const { record, isLoading, error } = useRecord(schoolKeys.detail(), schoolsService.get, editId, fromList);
  return (
    <RecordGate visible={visible} onHide={onHide} title="Okulu düzenle" isLoading={isLoading} error={error}>
      <SchoolForm key={editId ?? "new"} record={editId ? record : null} editId={editId} onHide={onHide} />
    </RecordGate>
  );
}

function SchoolForm({ record, editId, onHide }) {
  const isEdit = Boolean(editId);
  const [serverError, setServerError] = useState(null);
  const {
    register,
    control,
    handleSubmit,
    setError,
    setValue,
    trigger,
    formState: { errors },
  } = useForm({
    resolver: zodResolver(schoolSchema),
    defaultValues: record ? schoolToForm(record, phoneFormValue) : SCHOOL_DEFAULTS,
  });
  const [latitude, longitude, name] = useWatch({ control, name: ["latitude", "longitude", "name"] });
  const save = useEntityMutation((body) => (isEdit ? schoolsService.update(editId, body) : schoolsService.create(body)), SCHOOL_INVALIDATE);

  const onSubmit = handleSubmit(async (v) => {
    setServerError(null);
    const body = schoolToBody(v, isEdit ? record : null);
    try {
      await save.mutateAsync(body);
      toastSuccess(isEdit ? "Okul güncellendi" : "Okul eklendi");
      onHide();
    } catch (err) {
      setServerError(formErrorText(err, setError));
    }
  });

  return (
    <AppDialog
      visible
      onHide={onHide}
      title={isEdit ? "Okulu düzenle" : "Yeni okul"}
      subtitle={isEdit ? record?.name : undefined}
      icon={isEdit ? "pi-pencil" : "pi-building"}
      tone={isEdit ? "info" : "ok"}
      onSubmit={onSubmit}
      submitting={save.isPending}
      formId="school-form"
      wide
    >
      {serverError && <Notice tone="danger" title="Kaydedilemedi">{serverError}</Notice>}
      <FormGrid>
        <Field label="Okul adı" error={errors.name?.message} required full>
          <InputText {...register("name")} />
        </Field>
        <Field label="Adres" error={errors.address?.message} full>
          <InputText {...register("address")} />
        </Field>
        <Field label="Telefon" error={errors.phone?.message}>
          <PhoneInput {...register("phone")} />
        </Field>
        {isEdit && (
          <Field label="Aktif" htmlFor="school-active" help="Pasif okul veli sihirbazında görünmez.">
            <Controller
              name="isActive"
              control={control}
              render={({ field }) => <InputSwitch inputId="school-active" checked={field.value} onChange={(e) => field.onChange(e.value)} />}
            />
          </Field>
        )}
        <div className={styles.locationField} role="group" aria-labelledby="school-location-label">
          <span id="school-location-label" className={styles.locationLabel}>
            Okulun konumu
          </span>
          <SchoolLocationPicker
            latitude={latitude}
            longitude={longitude}
            name={name}
            fitKey={`school-${editId ?? "new"}`}
            onChange={(lat, lng) => {
              // İkisi birlikte yazılıp birlikte doğrulanır; tek tek doğrulamak "birlikte olmalı" hatasını enlem
              // alanında asılı bırakıyordu (boylam henüz yazılmamışken çalışan doğrulamadan).
              setValue("latitude", lat, { shouldDirty: true });
              setValue("longitude", lng, { shouldDirty: true });
              trigger(["latitude", "longitude"]);
            }}
          />
          {errors.latitude?.message ? (
            <span className={styles.error} role="alert">
              {errors.latitude.message}
            </span>
          ) : (
            <span className={styles.help}>
              Haritaya tıklayarak okulu işaretleyin, iğneyi sürükleyerek düzeltin. Toplama güzergâhları okulda biter, Dağıtım okuldan başlar.
            </span>
          )}
        </div>
      </FormGrid>
    </AppDialog>
  );
}

/** Okul konumu seçici (V23): tıkla = iğne koy, sürükle = düzelt, "Konumu temizle". Enlem/boylam salt-okunur gösterilir. */
function SchoolLocationPicker({ latitude, longitude, name, fitKey, onChange }) {
  const located = latitude != null && longitude != null;
  const school = located ? { lat: latitude, lng: longitude, name: name || "Okul" } : null;
  return (
    <div className="stack">
      <RouteMap
        school={school}
        onMapClick={(lat, lng) => onChange(lat, lng)}
        onSchoolDrag={(lat, lng) => onChange(lat, lng)}
        height={280}
        fitKey={fitKey}
        ariaLabel="Okulun konumu"
      />
      <div className={styles.coords}>
        <span className="text-sm" aria-live="polite">
          {located ? (
            <>
              <i className="pi pi-map-marker" aria-hidden="true" /> Enlem <b className="mono">{latitude}</b> · Boylam <b className="mono">{longitude}</b>
            </>
          ) : (
            <span className="muted">Konum işaretlenmedi — haritada okulun yerine tıklayın.</span>
          )}
        </span>
        {located && <Button type="button" label="Konumu temizle" icon="pi pi-times" size="small" text severity="secondary" onClick={() => onChange(null, null)} />}
      </div>
    </div>
  );
}
