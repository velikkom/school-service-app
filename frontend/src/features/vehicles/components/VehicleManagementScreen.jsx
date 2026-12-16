"use client";

import { Suspense, useState } from "react";
import { Controller, useForm, useWatch } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { Button } from "primereact/button";
import { InputText } from "primereact/inputtext";
import { InputSwitch } from "primereact/inputswitch";
import { Dropdown } from "primereact/dropdown";
import PageMeta from "@/components/layout/PageMeta";
import AppDialog from "@/components/feedback/AppDialog";
import ScreenState from "@/components/feedback/ScreenState";
import { toastSuccess } from "@/components/feedback/feedback";
import Field, { FormGrid } from "@/components/ui/Field";
import Notice from "@/components/ui/Notice";
import VehiclePlate from "@/components/ui/VehiclePlate";
import ManagementList, { ActiveBadge, MainCell } from "@/components/data/ManagementList";
import RecordGate from "@/components/data/RecordGate";
import { ActiveFilter, SearchFilter } from "@/components/data/ListFilters";
import { useDialogParams, useListQuery, useListState } from "@/components/data/useListState";
import { runConfirmed, useEntityMutation, useRecord } from "@/components/data/useEntityMutation";
import { formErrorText } from "@/components/data/formHelpers";
import { toList } from "@/lib/http/page";
import { vehiclesService } from "@/features/vehicles/service/vehiclesService";
import { VEHICLE_INVALIDATE, vehicleKeys } from "@/features/vehicles/hooks/keys";
import { RENTED, VEHICLE_DEFAULTS, assignedDriverBody, normalizePlate, vehicleSchema } from "@/features/vehicles/schemas/vehicleSchema";
import { useDriverOptions } from "@/features/drivers/hooks/useDriverOptions";
import StatusBadge from "@/components/ui/StatusBadge";
import { optionsOf } from "@/lib/formatting/labels";

/** /araclar (ADMIN) — araç listesi, yeni/düzenle dialogu, pasife alma. Plaka benzersiz (409). */
export default function VehicleManagementScreen() {
  return (
    <>
      <PageMeta title="Araçlar" crumb="Yönetim" />
      <Suspense fallback={<ScreenState kind="loading" />}>
        <VehicleList />
      </Suspense>
    </>
  );
}

function VehicleList() {
  const list = useListState({ q: "", isActive: "" });
  const query = useListQuery(vehicleKeys.list(), vehiclesService.list, list.params);
  const dlg = useDialogParams();
  const drivers = useDriverOptions();
  const rows = toList(query.data);
  const fromList = dlg.editId ? rows.find((r) => String(r.id) === dlg.editId) : undefined;
  const toggle = useEntityMutation(({ id, isActive }) => vehiclesService.update(id, { isActive }), VEHICLE_INVALIDATE);

  const setActive = (row, isActive) =>
    runConfirmed(
      isActive
        ? { title: "Aracı aktifleştir", message: `${row.plate} yeniden sefere atanabilir.`, acceptLabel: "Aktifleştir", tone: "info", success: "Araç aktifleştirildi" }
        : {
            title: "Aracı pasife al",
            message: `${row.plate} silinmez; listelerde pasif görünür ve yeni seferlerde seçilemez.`,
            acceptLabel: "Pasife al",
            success: "Araç pasife alındı",
          },
      () => toggle.mutateAsync({ id: row.id, isActive })
    );

  return (
    <>
      <ManagementList
        ariaLabel="Araçlar"
        query={query}
        page={list.page}
        size={list.size}
        onPage={list.onPage}
        isFiltered={list.isFiltered}
        filters={
          <>
            <SearchFilter label="Plaka ara" placeholder="Örn. 34 ABC 123" value={list.filters.q} onChange={(v) => list.setFilter("q", v)} />
            <ActiveFilter value={list.filters.isActive} onChange={(v) => list.setFilter("isActive", v)} />
          </>
        }
        actions={<Button label="Yeni araç" icon="pi pi-plus" onClick={dlg.openNew} />}
        emptyIcon="pi-car"
        emptyMessage="İlk aracı “Yeni araç” ile ekleyin."
        emptyAction={<Button label="Yeni araç" icon="pi pi-plus" onClick={dlg.openNew} />}
        columns={[
          { key: "plate", header: "Plaka", main: true, body: (v) => <VehiclePlate plate={v.plate} /> },
          { key: "model", header: "Model", body: (v) => <MainCell title={v.model || "Model belirtilmedi"} /> },
          { key: "capacity", header: "Kapasite", body: (v) => <span className="mono">{v.capacity} kişi</span> },
          { key: "ownership", header: "Tür", body: (v) => <StatusBadge group="vehicleOwnership" value={v.ownershipType ?? "COMPANY"} /> },
          { key: "driver", header: "Sabit şoför", body: (v) => drivers.nameOf(v.assignedDriverId) ?? <span className="muted">Atanmadı</span> },
          { key: "status", header: "Durum", body: (v) => <ActiveBadge value={v.isActive} /> },
        ]}
        rowActions={(v) => (
          <>
            <Button label="Düzenle" icon="pi pi-pencil" size="small" text onClick={() => dlg.openEdit(v.id)} />
            {v.isActive ? (
              <Button label="Pasife al" size="small" text severity="danger" onClick={() => setActive(v, false)} />
            ) : (
              <Button label="Aktifleştir" size="small" text onClick={() => setActive(v, true)} />
            )}
          </>
        )}
        footnote="Araçlar silinmez; kullanım dışı araçları pasife alın. Plaka sistemde benzersizdir. Şirket aracında sabit şoför yeni seferde önerilir; şoförüyle kiralık aracın şoförü seferde otomatik gelir (gerekirse o sefer için yedek yazılır)."
      />
      <VehicleFormDialog
        visible={dlg.isNew || Boolean(dlg.editId)}
        editId={dlg.editId}
        fromList={fromList}
        onHide={dlg.close}
        drivers={drivers}
      />
    </>
  );
}

function VehicleFormDialog({ visible, editId, fromList, onHide, drivers }) {
  const { record, isLoading, error } = useRecord(vehicleKeys.detail(), vehiclesService.get, editId, fromList);
  return (
    <RecordGate visible={visible} onHide={onHide} title="Aracı düzenle" isLoading={isLoading} error={error}>
      <VehicleForm key={editId ?? "new"} record={editId ? record : null} editId={editId} onHide={onHide} drivers={drivers} />
    </RecordGate>
  );
}

const NO_DRIVERS = { options: [], nameOf: () => null, loading: false };

export function VehicleForm({ record, editId, onHide, drivers = NO_DRIVERS }) {
  const isEdit = Boolean(editId);
  const [serverError, setServerError] = useState(null);
  const {
    register,
    control,
    handleSubmit,
    setError,
    formState: { errors },
  } = useForm({
    resolver: zodResolver(vehicleSchema),
    defaultValues: record
      ? {
          plate: record.plate ?? "",
          capacity: record.capacity != null ? String(record.capacity) : "",
          model: record.model ?? "",
          isActive: Boolean(record.isActive),
          ownershipType: record.ownershipType ?? "COMPANY",
          assignedDriverId: record.assignedDriverId != null ? String(record.assignedDriverId) : "",
        }
      : VEHICLE_DEFAULTS,
  });
  const rented = useWatch({ control, name: "ownershipType" }) === RENTED;
  const save = useEntityMutation((body) => (isEdit ? vehiclesService.update(editId, body) : vehiclesService.create(body)), VEHICLE_INVALIDATE);

  const onSubmit = handleSubmit(async (v) => {
    setServerError(null);
    const body = { plate: normalizePlate(v.plate), capacity: Number(v.capacity), model: v.model || undefined };
    if (isEdit) body.isActive = v.isActive;
    if (!isEdit || v.ownershipType !== (record?.ownershipType ?? "COMPANY")) body.ownershipType = v.ownershipType;
    Object.assign(body, assignedDriverBody(v.assignedDriverId, isEdit ? record?.assignedDriverId : null));
    try {
      await save.mutateAsync(body);
      toastSuccess(isEdit ? "Araç güncellendi" : "Araç eklendi");
      onHide();
    } catch (err) {
      setServerError(formErrorText(err, setError));
    }
  });

  return (
    <AppDialog
      visible
      onHide={onHide}
      title={isEdit ? "Aracı düzenle" : "Yeni araç"}
      subtitle={isEdit ? record?.plate : undefined}
      icon={isEdit ? "pi-pencil" : "pi-car"}
      tone={isEdit ? "info" : "ok"}
      onSubmit={onSubmit}
      submitting={save.isPending}
      formId="vehicle-form"
    >
      {serverError && <Notice tone="danger" title="Kaydedilemedi">{serverError}</Notice>}
      <FormGrid>
        <Field label="Plaka" error={errors.plate?.message} required help="Boşluk ve büyük/küçük harf düzenlenir; plaka benzersizdir.">
          <InputText autoCapitalize="characters" {...register("plate")} />
        </Field>
        <Field label="Kapasite (kişi)" error={errors.capacity?.message} required>
          <InputText inputMode="numeric" {...register("capacity")} />
        </Field>
        <Field label="Model" error={errors.model?.message}>
          <InputText {...register("model")} />
        </Field>
        <Field label="Tür" htmlFor="vehicle-ownership" required>
          <Controller
            name="ownershipType"
            control={control}
            render={({ field }) => (
              <Dropdown inputId="vehicle-ownership" value={field.value} onChange={(e) => field.onChange(e.value)} options={optionsOf("vehicleOwnership")} />
            )}
          />
        </Field>
        <Field
          label={rented ? "Şoför" : "Sabit şoför"}
          htmlFor="vehicle-driver"
          required={rented}
          error={errors.assignedDriverId?.message}
          help={
            rented
              ? "Zorunlu. Bu şoför başka araca atanamaz. Seferde otomatik gelir; gelemezse o sefer için yedek şoför yazılabilir."
              : "İsteğe bağlı. Bir şirket şoförüne birden çok araç atanabilir."
          }
        >
          <Controller
            name="assignedDriverId"
            control={control}
            render={({ field }) => {
              const current = record?.assignedDriverId != null ? String(record.assignedDriverId) : "";
              // Mevcut atama pasif bir şoföre aitse de adıyla görünsün.
              const options =
                current && !drivers.options.some((o) => o.value === current)
                  ? [{ value: current, label: `${drivers.nameOf(current)} (pasif)` }, ...drivers.options]
                  : drivers.options;
              return (
                <Dropdown
                  inputId="vehicle-driver"
                  value={field.value || null}
                  onChange={(e) => field.onChange(e.value ?? "")}
                  options={options}
                  placeholder={drivers.loading ? "Yükleniyor…" : "Atanmadı"}
                  showClear={!rented}
                  filter
                  emptyMessage="Aktif şoför yok"
                  emptyFilterMessage="Sonuç yok"
                />
              );
            }}
          />
        </Field>
        {isEdit && (
          <Field label="Aktif" htmlFor="vehicle-active" help="Pasif araç yeni seferlerde seçilemez.">
            <Controller
              name="isActive"
              control={control}
              render={({ field }) => <InputSwitch inputId="vehicle-active" checked={field.value} onChange={(e) => field.onChange(e.value)} />}
            />
          </Field>
        )}
      </FormGrid>
    </AppDialog>
  );
}
