"use client";

import { Suspense, useMemo, useState } from "react";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { Button } from "primereact/button";
import { InputText } from "primereact/inputtext";
import { InputTextarea } from "primereact/inputtextarea";
import { MultiSelect } from "primereact/multiselect";
import dynamic from "next/dynamic";
import Card from "@/components/ui/Card";
import PageMeta from "@/components/layout/PageMeta";
import AppDialog from "@/components/feedback/AppDialog";
import ScreenState, { QueryState } from "@/components/feedback/ScreenState";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import { errorMessage } from "@/lib/http/apiError";
import Field, { FormGrid } from "@/components/ui/Field";
import Notice from "@/components/ui/Notice";
import StatusBadge from "@/components/ui/StatusBadge";
import ManagementList, { ActiveBadge, MainCell } from "@/components/data/ManagementList";
import { useDialogParams } from "@/components/data/useListState";
import { runConfirmed, useEntityMutation } from "@/components/data/useEntityMutation";
import { formErrorText } from "@/components/data/formHelpers";
import { formatTime } from "@/lib/formatting/date";
import { toList } from "@/lib/http/page";
import { orderByProximity, pathLength } from "@/lib/stopOrder";
import { routesService } from "@/features/routes/service/routesService";
import { ROUTE_INVALIDATE, routeKeys } from "@/features/routes/hooks/keys";
import { mergeSchema, stopSchema, targetTimeLabel, toCoord } from "@/features/routes/schemas/routeSchema";
import { RouteFormDialog, hhmm } from "./RouteManagementScreen";

const RouteMap = dynamic(() => import("@/components/map/RouteMap"), { ssr: false, loading: () => <ScreenState kind="loading" rows={2} /> });
import styles from "../style/routes.module.scss";

const located_ = (s) => s.latitude != null && s.longitude != null;
const km = (m) => `${(m / 1000).toFixed(1)} km`;

/** Okul dahil yol uzunluğu: Toplamada son duraktan okula, Dağıtımda okuldan ilk durağa. */
const routeLength = (list, school, direction) => {
  const pts = list.filter(located_);
  if (!school) return pathLength(pts);
  return pathLength(direction === "AFTERNOON" ? [school, ...pts] : [...pts, school]);
};

const anchorText = (school, direction) =>
  !school ? "İlk durak başta kalır." : direction === "AFTERNOON" ? "Yol okuldan başlar (okula en yakın durak ilk olur)." : "Yol okulda biter (okula en yakın durak son olur).";

/**
 * /guzergahlar/[id] (ADMIN) — güzergâh bilgisi + duraklar. V20: öğrencinin evi kendi durağıdır; ev durakları
 * Öğrenci Atamaları'ndan atama yapılınca otomatik oluşur. Yönetici sırayı (yukarı/aşağı) ve saati düzenler;
 * okul kapısı gibi ortak duraklar elle eklenir. V22: duraklar haritada iğneyle işaretlenir (tıkla/sürükle), her
 * durağa şoföre tarif notu yazılır ve aynı apartman/siteden binenler "Tek durakta birleştir" ile ortak durağa alınır.
 */
export default function RouteDetailScreen({ id }) {
  return (
    <Suspense fallback={<ScreenState kind="loading" />}>
      <RouteDetail id={id} />
    </Suspense>
  );
}

function RouteDetail({ id }) {
  const routeQuery = useQuery({ queryKey: [...routeKeys.detail(), String(id)], queryFn: () => routesService.get(id) });
  const dlg = useDialogParams();
  const route = routeQuery.data;

  return (
    <>
      <PageMeta title={route?.name ?? "Güzergâh"} crumb="Yönetim / Güzergâhlar" back="/guzergahlar" />
      <QueryState query={routeQuery} forbiddenHome="/guzergahlar">
        {(r) => (
          <div className="stack-lg">
            <section className={styles.head}>
              <div className={styles.headText}>
                <h2 className={styles.headTitle}>{r.name}</h2>
                <div className="row">
                  <StatusBadge group="direction" value={r.direction} />
                  {r.targetTime && (
                    <span className="muted">
                      {targetTimeLabel(r.direction)}: <b className="mono">{hhmm(r.targetTime)}</b>
                    </span>
                  )}
                  <ActiveBadge value={r.isActive} />
                </div>
                <span className={styles.school}>
                  <i className="pi pi-building" aria-hidden="true" />{" "}
                  {r.schoolName ? (
                    <>
                      {r.schoolName}
                      {r.schoolLatitude == null && <span className="muted"> · okulun konumu işaretli değil</span>}
                    </>
                  ) : (
                    <span className="muted">Okul seçilmemiş</span>
                  )}
                </span>
              </div>
              <Button label="Düzenle" icon="pi pi-pencil" severity="secondary" outlined onClick={() => dlg.openEdit(r.id)} />
            </section>
            <StopsPanel route={r} />
          </div>
        )}
      </QueryState>
      <RouteFormDialog visible={Boolean(dlg.editId)} editId={dlg.editId} fromList={route && String(route.id) === dlg.editId ? route : undefined} onHide={dlg.close} />
    </>
  );
}

function StopsPanel({ route }) {
  const router = useRouter();
  const stopsQuery = useQuery({ queryKey: routeKeys.stops(route.id), queryFn: () => routesService.stops(route.id) });
  const [editing, setEditing] = useState(null); // null kapalı, {} yeni, stop düzenle
  const [picking, setPicking] = useState(null); // haritada konumu seçilecek durak
  const [merging, setMerging] = useState(false);
  const stops = useMemo(() => [...toList(stopsQuery.data)].sort((a, b) => a.sequenceNo - b.sequenceNo), [stopsQuery.data]);
  const nextSeq = stops.length ? Math.max(...stops.map((s) => s.sequenceNo)) + 1 : 1;
  const del = useEntityMutation((stopId) => routesService.deleteStop(route.id, stopId), [routeKeys.stops(route.id), ...ROUTE_INVALIDATE]);
  const reorder = useEntityMutation((ids) => routesService.reorderStops(route.id, ids), [routeKeys.stops(route.id)]);
  const homeCount = stops.filter((s) => s.kind === "HOME").length;
  const located = stops.filter((s) => s.latitude != null).length;
  // V23: güzergâhın okulu (konumu varsa) haritada işaretlenir ve sıralamada yolun ucu olur.
  const school =
    route.schoolLatitude != null && route.schoolLongitude != null
      ? { latitude: route.schoolLatitude, longitude: route.schoolLongitude, name: route.schoolName }
      : null;
  const mapSchool = school ? { lat: school.latitude, lng: school.longitude, name: school.name } : null;
  const minToOrder = school ? 2 : 3;
  const place = useEntityMutation(
    ({ stopId, latitude, longitude }) => routesService.updateStop(route.id, stopId, { latitude, longitude }),
    [routeKeys.stops(route.id)]
  );

  const setLocation = async (stopId, latitude, longitude) => {
    try {
      await place.mutateAsync({ stopId, latitude, longitude });
      toastSuccess("Durak konumu kaydedildi");
    } catch (err) {
      toastError("Konum kaydedilemedi", errorMessage(err, "Konum kaydedilemedi."));
    }
  };

  const onMapClick = picking
    ? (lat, lng) => {
        const id = picking.id;
        setPicking(null);
        setLocation(id, lat, lng);
      }
    : undefined;

  const move = async (index, delta) => {
    const ids = stops.map((s) => s.id);
    const target = index + delta;
    if (target < 0 || target >= ids.length) return;
    [ids[index], ids[target]] = [ids[target], ids[index]];
    try {
      await reorder.mutateAsync(ids);
    } catch (err) {
      toastError("Sıra değiştirilemedi", errorMessage(err, "Sıra değiştirilemedi."));
    }
  };

  const autoOrder = () => {
    const ordered = orderByProximity(stops, { school, direction: route.direction });
    if (ordered.every((s, i) => s.id === stops[i].id)) {
      toastSuccess("Sıra zaten en kısa yola göre");
      return;
    }
    runConfirmed(
      {
        title: "Konuma göre sırala",
        message: `Duraklar haritadaki konumlarına göre en kısa yol sırasına dizilecek (yaklaşık ${km(routeLength(stops, school, route.direction))} → ${km(routeLength(ordered, school, route.direction))}). ${anchorText(school, route.direction)} Planlanan saatler yeni sıraya göre baştan sona dağıtılır.`,
        acceptLabel: "Sırala",
        tone: "info",
        success: "Duraklar konuma göre sıralandı",
        failure: "Sıralanamadı",
      },
      () => reorder.mutateAsync(ordered.map((s) => s.id))
    );
  };

  const remove = (s) =>
    runConfirmed(
      {
        title: "Durağı sil",
        message: `“${s.name}” kalıcı olarak silinecek. Bu, sistemdeki tek gerçek silme işlemidir; durağa bağlı öğrenci ataması varsa silinemez (önce atamaları değiştirin).`,
        acceptLabel: "Sil",
        success: "Durak silindi",
        failure: "Durak silinemedi",
      },
      () => del.mutateAsync(s.id)
    );

  const query = { ...stopsQuery, data: stops };
  const mapStops = stops.map((s) => ({
    id: s.id,
    lat: s.latitude,
    lng: s.longitude,
    seq: s.sequenceNo,
    title: `${s.sequenceNo}. ${s.name}`,
    note: s.note,
    highlight: picking?.id === s.id,
  }));

  return (
    <>
      <Card
        title="Güzergâh haritası"
        subtitle={`${located}/${stops.length} durağın konumu işaretli`}
        footer={
          <span className="muted text-xs">
            İğneyi sürükleyerek konumu düzeltin. Konumu olmayan durak için listede “Haritada işaretle”ye basıp haritaya tıklayın.
          </span>
        }
      >
        {picking && (
          <Notice tone="info" title={`“${picking.name}” için konum seçiliyor`}>
            Haritada durağın yerine tıklayın.{" "}
            <Button label="Vazgeç" size="small" text onClick={() => setPicking(null)} />
          </Notice>
        )}
        {!school && (
          <p className="muted text-xs">
            {route.schoolId
              ? "Okulun konumu işaretli değil; Okullar ekranından işaretlenirse haritada ve sıralamada kullanılır."
              : "Güzergâha okul seçilirse (Düzenle) okul haritada gösterilir ve sıralama okula göre yapılır."}
          </p>
        )}
        <RouteMap stops={mapStops} school={mapSchool} direction={route.direction} onMapClick={onMapClick} onStopDrag={setLocation} fitKey={`route-${route.id}-${located > 0}`} />
      </Card>
      <ManagementList
        title="Duraklar"
        subtitle={`${stops.length} durak · ${homeCount} öğrenci evi · sırayı oklarla ya da “Konuma göre sırala” ile değiştirin`}
        ariaLabel="Duraklar"
        query={query}
        paginated={false}
        actions={
          <div className="row">
            <Button label="Konuma göre sırala" icon="pi pi-sort-amount-down" severity="secondary" outlined disabled={located < minToOrder || reorder.isPending} onClick={autoOrder} />
            <Button label="Tek durakta birleştir" icon="pi pi-sitemap" severity="secondary" outlined disabled={stops.length < 2} onClick={() => setMerging(true)} />
            <Button label="Ortak durak ekle" icon="pi pi-plus" severity="secondary" outlined onClick={() => setEditing({})} />
          </div>
        }
        emptyIcon="pi-map-marker"
        emptyTitle="Bu güzergâhta durak yok"
        emptyMessage="Öğrenci Atamaları'ndan bu güzergâha öğrenci atadığınızda her öğrencinin evi otomatik olarak durak olur. Okul kapısı gibi ortak bir nokta için “Ortak durak ekle”yi kullanın."
        emptyAction={<Button label="Öğrenci ata" icon="pi pi-directions" onClick={() => router.push("/atamalar?yeni=1")} />}
        columns={[
          { key: "seq", header: "Sıra", body: (s) => <span className={styles.seq}>{s.sequenceNo}</span> },
          {
            key: "name",
            header: "Durak",
            main: true,
            body: (s) => (
              <MainCell
                title={s.name}
                sub={
                  <>
                    {s.kind === "HOME" ? <span className={styles.homeTag}><i className="pi pi-home" aria-hidden="true" /> Ev · {s.addressText}</span> : "Ortak durak"}
                    {s.note && (
                      <span className={styles.note}>
                        <i className="pi pi-info-circle" aria-hidden="true" /> {s.note}
                      </span>
                    )}
                  </>
                }
              />
            ),
          },
          {
            key: "students",
            header: "Öğrenciler",
            body: (s) =>
              s.students?.length ? <span className={styles.students}>{s.students.map((x) => x.fullName).join(", ")}</span> : <span className="muted">—</span>,
          },
          { key: "time", header: "Planlanan saat", body: (s) => <span className="mono">{formatTime(s.plannedTime)}</span> },
        ]}
        rowActions={(s) => {
          const i = stops.findIndex((x) => x.id === s.id);
          return (
            <>
              <Button icon="pi pi-arrow-up" size="small" text aria-label={`${s.name} yukarı taşı`} disabled={i === 0 || reorder.isPending} onClick={() => move(i, -1)} />
              <Button icon="pi pi-arrow-down" size="small" text aria-label={`${s.name} aşağı taşı`} disabled={i === stops.length - 1 || reorder.isPending} onClick={() => move(i, 1)} />
              <Button
                icon="pi pi-map-marker"
                size="small"
                text
                severity={s.latitude == null ? "warning" : "secondary"}
                aria-label={`${s.name} haritada işaretle`}
                title={s.latitude == null ? "Haritada işaretle (konum yok)" : "Haritada yeniden işaretle"}
                onClick={() => setPicking(s)}
              />
              <Button label="Düzenle" icon="pi pi-pencil" size="small" text onClick={() => setEditing(s)} />
              {(s.kind !== "HOME" || !s.students?.length) && (
                <Button label="Sil" icon="pi pi-trash" size="small" text severity="danger" onClick={() => remove(s)} />
              )}
            </>
          );
        }}
        footnote="Ev durakları öğrenci atanınca oluşur, öğrenci ayrılınca kendiliğinden silinir. Aynı adresteki kardeşler aynı durağı paylaşır; aynı apartman ya da siteden binenleri “Tek durakta birleştir” ile ortak durağa alın."
      />
      {editing && <StopFormDialog routeId={route.id} stop={editing.id ? editing : null} nextSeq={nextSeq} onHide={() => setEditing(null)} />}
      {merging && <MergeStopsDialog routeId={route.id} stops={stops} onHide={() => setMerging(false)} />}
    </>
  );
}

function StopFormDialog({ routeId, stop, nextSeq, onHide }) {
  const isEdit = Boolean(stop);
  const [serverError, setServerError] = useState(null);
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors },
  } = useForm({
    resolver: zodResolver(stopSchema),
    defaultValues: stop
      ? {
          name: stop.name ?? "",
          sequenceNo: String(stop.sequenceNo ?? ""),
          plannedTime: formatTime(stop.plannedTime).replace("—", ""),
          latitude: stop.latitude == null ? "" : String(stop.latitude),
          longitude: stop.longitude == null ? "" : String(stop.longitude),
          note: stop.note ?? "",
        }
      : { name: "", sequenceNo: String(nextSeq), plannedTime: "", latitude: "", longitude: "", note: "" },
  });
  const save = useEntityMutation(
    (body) => (isEdit ? routesService.updateStop(routeId, stop.id, body) : routesService.createStop(routeId, body)),
    [routeKeys.stops(routeId)]
  );

  const onSubmit = handleSubmit(async (v) => {
    setServerError(null);
    const body = { name: v.name, sequenceNo: Number(v.sequenceNo), plannedTime: v.plannedTime.slice(0, 5), note: v.note };
    const lat = toCoord(v.latitude);
    if (lat != null) {
      body.latitude = lat;
      body.longitude = toCoord(v.longitude);
    } else if (isEdit && stop.latitude != null) {
      body.clearLocation = true;
    }
    try {
      await save.mutateAsync(body);
      toastSuccess(isEdit ? "Durak güncellendi" : "Durak eklendi");
      onHide();
    } catch (err) {
      setServerError(formErrorText(err, setError, "Durak kaydedilemedi."));
    }
  });

  return (
    <AppDialog
      visible
      onHide={onHide}
      title={isEdit ? "Durağı düzenle" : "Ortak durak ekle"}
      subtitle={isEdit ? stop.name : undefined}
      icon={isEdit ? "pi-pencil" : "pi-map-marker"}
      tone={isEdit ? "info" : "ok"}
      onSubmit={onSubmit}
      submitting={save.isPending}
      formId="stop-form"
    >
      {serverError && <Notice tone="danger" title="Kaydedilemedi">{serverError}</Notice>}
      {stop?.kind === "HOME" && (
        <Notice tone="info" title="Öğrenci evi">
          {stop.addressText} — adres öğrenci kaydından gelir; değiştirmek için öğrencinin adresini güncelleyin.
        </Notice>
      )}
      <FormGrid>
        <Field label="Durak adı" error={errors.name?.message} required full>
          <InputText {...register("name")} />
        </Field>
        <Field label="Sıra no" error={errors.sequenceNo?.message} required help="Aynı güzergâhta tekrar edemez.">
          <InputText inputMode="numeric" {...register("sequenceNo")} />
        </Field>
        <Field label="Planlanan saat" error={errors.plannedTime?.message} required>
          <InputText type="time" {...register("plannedTime")} />
        </Field>
        <Field label="Tarif notu" error={errors.note?.message} full help="Şoförün kolay bulması için, örn. “Çıtır Ekmek Fırını yanı”.">
          <InputTextarea rows={2} autoResize {...register("note")} />
        </Field>
        <Field label="Enlem" error={errors.latitude?.message} help="Haritadan işaretlemek daha kolaydır.">
          <InputText inputMode="decimal" {...register("latitude")} />
        </Field>
        <Field label="Boylam" error={errors.longitude?.message}>
          <InputText inputMode="decimal" {...register("longitude")} />
        </Field>
      </FormGrid>
    </AppDialog>
  );
}

/**
 * "Tek durakta birleştir" (V22): aynı apartman/siteden binen öğrencilerin durakları tek ortak durağa alınır. İlk
 * seçilen durak sırasını ve saatini korur; diğerlerindeki öğrenciler ona taşınır, boşalan duraklar silinir.
 */
function MergeStopsDialog({ routeId, stops, onHide }) {
  const [selected, setSelected] = useState([]);
  const [serverError, setServerError] = useState(null);
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors },
  } = useForm({ resolver: zodResolver(mergeSchema), defaultValues: { name: "", note: "" } });
  const merge = useEntityMutation((body) => routesService.mergeStops(routeId, body), [routeKeys.stops(routeId), ...ROUTE_INVALIDATE]);
  const options = stops.map((s) => ({
    value: s.id,
    label: `${s.sequenceNo}. ${s.name}${s.students?.length ? ` (${s.students.map((x) => x.fullName).join(", ")})` : ""}`,
  }));
  const ordered = stops.filter((s) => selected.includes(s.id));

  const onSubmit = handleSubmit(async (v) => {
    setServerError(null);
    if (ordered.length < 2) {
      setServerError("En az iki durak seçin.");
      return;
    }
    try {
      await merge.mutateAsync({ stopIds: ordered.map((s) => s.id), name: v.name, note: v.note });
      toastSuccess("Duraklar birleştirildi");
      onHide();
    } catch (err) {
      setServerError(formErrorText(err, setError, "Duraklar birleştirilemedi."));
    }
  });

  return (
    <AppDialog visible onHide={onHide} title="Tek durakta birleştir" icon="pi-sitemap" tone="info" onSubmit={onSubmit} submitting={merge.isPending} formId="merge-form" submitLabel="Birleştir">
      {serverError && <Notice tone="danger" title="Birleştirilemedi">{serverError}</Notice>}
      <Notice tone="info">
        Aynı apartman ya da siteden binen öğrencilerin duraklarını seçin. Sıradaki ilk durak yerini ve saatini korur; diğer
        duraklardaki öğrenciler oraya taşınır ve boşalan duraklar silinir.
      </Notice>
      <FormGrid>
        <Field label="Birleştirilecek duraklar" required full htmlFor="merge-stops">
          <MultiSelect
            inputId="merge-stops"
            value={selected}
            options={options}
            onChange={(e) => setSelected(e.value)}
            placeholder="Durak seçin"
            display="chip"
            filter
          />
        </Field>
        <Field label="Ortak durak adı" error={errors.name?.message} required full help="Örn. “Gül Sitesi önü”.">
          <InputText {...register("name")} />
        </Field>
        <Field label="Tarif notu" error={errors.note?.message} full help="Örn. “Çıtır Ekmek Fırını yanı”.">
          <InputTextarea rows={2} autoResize {...register("note")} />
        </Field>
      </FormGrid>
      {ordered.length > 0 && (
        <p className="muted text-xs">
          Ortak durak <b>{ordered[0].sequenceNo}. sıradaki</b> “{ordered[0].name}” yerine kurulur ({formatTime(ordered[0].plannedTime)}).
        </p>
      )}
    </AppDialog>
  );
}
