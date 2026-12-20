"use client";

import { useMemo, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { DataTable } from "primereact/datatable";
import { Column } from "primereact/column";
import { Button } from "primereact/button";
import { Dropdown } from "primereact/dropdown";
import { InputText } from "primereact/inputtext";
import { Checkbox } from "primereact/checkbox";
import { SelectButton } from "primereact/selectbutton";
import ScreenState from "@/components/feedback/ScreenState";
import Notice from "@/components/ui/Notice";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import { useEntityMutation } from "@/components/data/useEntityMutation";
import { useLookup } from "@/components/data/useListState";
import { errorMessage } from "@/lib/http/apiError";
import { todayISO } from "@/lib/formatting/date";
import { optionsOf } from "@/lib/formatting/labels";
import { assignmentsService } from "@/features/assignments/service/assignmentsService";
import { routesService } from "@/features/routes/service/routesService";
import { ASSIGNMENT_INVALIDATE, assignmentKeys } from "@/features/assignments/hooks/keys";
import { NO_LOCATION_HINT } from "@/features/assignments/hooks/suggestionModel";
import SuggestionDialog from "./SuggestionDialog";
import styles from "../style/board.module.scss";

const DIRECTION_OPTIONS = optionsOf("direction");
const DRAG_TYPE = "application/x-ssp-students";
const UNASSIGNED = "none";

const norm = (v) => (v ?? "").toLocaleLowerCase("tr-TR").trim();
const groupKeyOf = (r) => (r.hasAddress ? [r.district, r.neighborhood].filter(Boolean).join(" / ") || "Mahalle belirtilmemiş" : "Adresi olmayanlar");

/**
 * /atamalar "Atama panosu" (ADMIN, 2026-12-14): tüm aktif öğrenciler adresleriyle, aynı mahalledekiler yan
 * yana. Çoklu seçip sağdaki güzergâh kartına sürükleyerek ya da üstteki çubuktan atanır. Toplama ve dağıtım ayrı
 * yönetilir; atama her zaman öğrencinin ev durağıyla yapılır (API §8 "Atama panosu").
 */
export default function AssignmentBoard() {
  const [direction, setDirection] = useState("MORNING");
  const [date, setDate] = useState(todayISO());
  const [q, setQ] = useState("");
  const [school, setSchool] = useState("");
  const [onlyUnassigned, setOnlyUnassigned] = useState(false);
  const [routeFilter, setRouteFilter] = useState("");
  const [selected, setSelected] = useState([]);
  const [target, setTarget] = useState("");
  const [result, setResult] = useState(null);
  const [dragOver, setDragOver] = useState(null);
  const [suggestOpen, setSuggestOpen] = useState(false);

  const board = useQuery({
    queryKey: assignmentKeys.board(direction, date),
    queryFn: () => assignmentsService.board({ direction, date }),
    enabled: Boolean(date),
  });
  const routes = useLookup(["routes"], () => routesService.list({ size: 100, sort: "name,asc" }), { label: (r) => r.name });
  const rows = useMemo(() => (board.data ?? []).map((r) => ({ ...r, groupKey: groupKeyOf(r) })), [board.data]);
  const directionRoutes = routes.items.filter((r) => r.direction === direction && r.isActive);

  const schoolOptions = useMemo(
    () => [...new Set(rows.map((r) => r.schoolName).filter(Boolean))].sort((a, b) => a.localeCompare(b, "tr")).map((s) => ({ value: s, label: s })),
    [rows]
  );

  const visible = useMemo(() => {
    const needle = norm(q);
    return rows.filter((r) => {
      if (onlyUnassigned && r.routeId) return false;
      if (school && r.schoolName !== school) return false;
      if (routeFilter === UNASSIGNED && r.routeId) return false;
      if (routeFilter && routeFilter !== UNASSIGNED && String(r.routeId) !== routeFilter) return false;
      if (!needle) return true;
      return [r.fullName, r.addressLine, r.neighborhood, r.district, r.schoolName].some((v) => norm(v).includes(needle));
    });
  }, [rows, q, school, onlyUnassigned, routeFilter]);

  const counts = useMemo(() => {
    const m = new Map();
    rows.forEach((r) => m.set(r.routeId ? String(r.routeId) : UNASSIGNED, (m.get(r.routeId ? String(r.routeId) : UNASSIGNED) ?? 0) + 1));
    return m;
  }, [rows]);

  const invalidate = [...ASSIGNMENT_INVALIDATE, ["routes", "stops"]];
  const assign = useEntityMutation((body) => assignmentsService.bulk(body), invalidate);
  const remove = useEntityMutation((body) => assignmentsService.bulkRemove(body), invalidate);
  const busy = assign.isPending || remove.isPending;

  const report = (res, verb) => {
    const done = res?.doneStudentIds?.length ?? 0;
    const skipped = res?.skipped ?? [];
    if (done) toastSuccess(`${done} öğrenci ${verb}`);
    setResult(skipped.length ? { verb, skipped } : null);
    setSelected([]);
  };

  const assignTo = async (routeId, ids) => {
    if (!ids.length || !routeId) return;
    try {
      report(await assign.mutateAsync({ studentIds: ids, routeId: Number(routeId), validFrom: date }), "atandı");
    } catch (err) {
      toastError("Atama yapılamadı", errorMessage(err, "Atama yapılamadı."));
    }
  };
  const removeFromService = async (ids) => {
    if (!ids.length) return;
    try {
      report(await remove.mutateAsync({ studentIds: ids, direction, date }), "servisten çıkarıldı");
    } catch (err) {
      toastError("Servisten çıkarılamadı", errorMessage(err, "İşlem yapılamadı."));
    }
  };

  const selectedIds = selected.map((r) => r.studentId);
  const dragIds = (row) => (selectedIds.includes(row.studentId) ? selectedIds : [row.studentId]);
  const onDragStart = (e, row) => {
    const ids = dragIds(row);
    e.dataTransfer.setData(DRAG_TYPE, JSON.stringify(ids));
    e.dataTransfer.setData("text/plain", `${ids.length} öğrenci`);
    e.dataTransfer.effectAllowed = "move";
  };
  const dropProps = (key, onIds) => ({
    onDragOver: (e) => {
      if (!e.dataTransfer.types.includes(DRAG_TYPE)) return;
      e.preventDefault();
      setDragOver(key);
    },
    onDragLeave: () => setDragOver((k) => (k === key ? null : k)),
    onDrop: (e) => {
      e.preventDefault();
      setDragOver(null);
      try {
        onIds(JSON.parse(e.dataTransfer.getData(DRAG_TYPE) || "[]"));
      } catch {
        // geçersiz sürükleme verisi
      }
    },
  });

  const selectGroup = (key) => {
    const inGroup = visible.filter((r) => r.groupKey === key);
    const allSelected = inGroup.every((r) => selectedIds.includes(r.studentId));
    setSelected((cur) =>
      allSelected ? cur.filter((r) => r.groupKey !== key) : [...cur, ...inGroup.filter((r) => !cur.some((c) => c.studentId === r.studentId))]
    );
  };

  const routeOptions = directionRoutes.map((r) => ({ value: String(r.id), label: r.name }));

  return (
    <div className={styles.board}>
      <section className={styles.main} aria-label="Öğrenciler">
        <div className={styles.toolbar}>
          <SelectButton
            value={direction}
            options={DIRECTION_OPTIONS}
            optionLabel="label"
            optionValue="value"
            allowEmpty={false}
            aria-label="Yön"
            onChange={(e) => {
              setDirection(e.value);
              setSelected([]);
              setRouteFilter("");
              setTarget("");
              setResult(null);
            }}
          />
          <label className={styles.inline}>
            <span>Geçerlilik başlangıcı</span>
            <InputText type="date" value={date} onChange={(e) => setDate(e.target.value)} aria-label="Geçerlilik başlangıcı" />
          </label>
          <span className={styles.search}>
            <i className="pi pi-search" aria-hidden="true" />
            <InputText value={q} onChange={(e) => setQ(e.target.value)} placeholder="Ad, adres, mahalle ara" aria-label="Öğrenci ara" />
          </span>
          <Dropdown value={school} options={schoolOptions} onChange={(e) => setSchool(e.value ?? "")} placeholder="Tüm okullar" showClear aria-label="Okul" />
          <label className={styles.inline}>
            <Checkbox inputId="only-unassigned" checked={onlyUnassigned} onChange={(e) => setOnlyUnassigned(Boolean(e.checked))} />
            <span>Sadece servisi olmayanlar</span>
          </label>
          <Button
            label="Otomatik öner"
            icon="pi pi-sparkles"
            outlined
            onClick={() => setSuggestOpen(true)}
            disabled={!date}
            aria-label={`Otomatik öner: ${direction === "MORNING" ? "Toplama" : "Dağıtım"}, seçili tarih`}
          />
        </div>

        <div className={[styles.selectionBar, selected.length ? styles.active : ""].join(" ")} aria-live="polite">
          <strong>{selected.length ? `${selected.length} öğrenci seçili` : "Öğrenci seçin ya da mahalle başlığından topluca seçin"}</strong>
          <Dropdown
            value={target}
            options={routeOptions}
            onChange={(e) => setTarget(e.value ?? "")}
            placeholder={routeOptions.length ? "Güzergâh seçin" : "Bu yönde aktif güzergâh yok"}
            disabled={!selected.length}
            inputId="board-target"
            aria-label="Atanacak güzergâh"
          />
          <Button label="Seçilenleri ata" icon="pi pi-check" disabled={!selected.length || !target || busy} loading={assign.isPending} onClick={() => assignTo(target, selectedIds)} />
          <Button
            label="Servisten çıkar"
            icon="pi pi-times"
            severity="danger"
            outlined
            disabled={!selected.some((r) => r.routeId) || busy}
            loading={remove.isPending}
            onClick={() => removeFromService(selected.filter((r) => r.routeId).map((r) => r.studentId))}
          />
          {selected.length > 0 && <Button label="Seçimi temizle" text onClick={() => setSelected([])} />}
        </div>

        {result && (
          <Notice tone="warn" title={`${result.skipped.length} öğrenci atlandı`}>
            <ul className={styles.skipped}>
              {result.skipped.map((s) => (
                <li key={s.studentId}>
                  <b>{s.fullName ?? `Öğrenci #${s.studentId}`}</b>: {s.reason}
                </li>
              ))}
            </ul>
          </Notice>
        )}

        {board.isError ? (
          <ScreenState kind="error" bare error={board.error} onRetry={() => board.refetch()} />
        ) : board.isPending ? (
          <ScreenState kind="loading" bare />
        ) : rows.length === 0 ? (
          <ScreenState kind="empty" bare icon="pi-users" title="Aktif öğrenci yok" message="Öğrenciler eklendikçe burada mahallelerine göre listelenir." />
        ) : (
          <DataTable
            value={visible}
            dataKey="studentId"
            selectionMode="checkbox"
            selection={selected}
            onSelectionChange={(e) => setSelected(e.value)}
            rowGroupMode="subheader"
            groupRowsBy="groupKey"
            rowGroupHeaderTemplate={(r) => {
              const n = visible.filter((x) => x.groupKey === r.groupKey).length;
              return (
                <div className={styles.groupHead}>
                  <i className={`pi ${r.hasAddress ? "pi-map-marker" : "pi-exclamation-triangle"}`} aria-hidden="true" />
                  <span className={styles.groupTitle}>{r.groupKey}</span>
                  <span className={styles.groupCount}>{n} öğrenci</span>
                  <Button label="Mahalledekileri seç" size="small" text onClick={() => selectGroup(r.groupKey)} />
                </div>
              );
            }}
            emptyMessage="Filtreye uyan öğrenci yok"
            className={styles.table}
            cellMemo={false}
            aria-label="Öğrenciler"
          >
            <Column selectionMode="multiple" headerStyle={{ width: "3rem" }} />
            <Column
              header=""
              style={{ width: "2.5rem" }}
              body={(r) => (
                <span
                  className={styles.handle}
                  draggable={r.hasAddress}
                  onDragStart={(e) => onDragStart(e, r)}
                  title={r.hasAddress ? "Güzergâh kartına sürükleyin" : "Adres yok"}
                  aria-hidden="true"
                >
                  <i className="pi pi-bars" />
                </span>
              )}
            />
            <Column
              header="Öğrenci"
              body={(r) => (
                <div className={styles.who}>
                  <b>{r.fullName}</b>
                  <span>{[r.schoolName, r.grade].filter(Boolean).join(" · ") || "Okul belirtilmedi"}</span>
                </div>
              )}
            />
            <Column
              header="Adres"
              body={(r) =>
                r.hasAddress ? (
                  <span className={styles.address}>
                    {r.addressLine}
                    {!r.hasLocation && (
                      <span className={styles.noLocation} title={NO_LOCATION_HINT}>
                        <i className="pi pi-map-marker" aria-hidden="true" /> Konum yok
                        <span className="sr-only">: {NO_LOCATION_HINT}</span>
                      </span>
                    )}
                  </span>
                ) : (
                  <span className={styles.noAddress}>Adres yok — öğrenci kaydından girin</span>
                )
              }
            />
            <Column
              header="Servis"
              body={(r) =>
                r.routeId ? (
                  <span className={styles.routeTag}>
                    <i className="pi pi-directions" aria-hidden="true" /> {r.routeName}
                  </span>
                ) : (
                  <span className={styles.unassignedTag}>Servisi yok</span>
                )
              }
            />
          </DataTable>
        )}
      </section>

      <aside className={styles.side} aria-label="Güzergâhlar">
        <h3 className={styles.sideTitle}>{direction === "MORNING" ? "Toplama" : "Dağıtım"} güzergâhları</h3>
        <p className={styles.sideHint}>Seçili öğrencileri bir karta sürükleyin. Karta tıklamak listeyi o güzergâha süzer.</p>
        <button
          type="button"
          className={[styles.routeCard, styles.unassignedCard, dragOver === UNASSIGNED ? styles.over : "", routeFilter === UNASSIGNED ? styles.current : ""].join(" ")}
          onClick={() => setRouteFilter((f) => (f === UNASSIGNED ? "" : UNASSIGNED))}
          {...dropProps(UNASSIGNED, (ids) => removeFromService(ids.filter((id) => rows.find((r) => r.studentId === id)?.routeId)))}
        >
          <span className={styles.cardName}>Servisi olmayanlar</span>
          <span className={styles.cardCount}>{counts.get(UNASSIGNED) ?? 0}</span>
          <span className={styles.cardHint}>Buraya bırakmak servisten çıkarır</span>
        </button>
        {directionRoutes.length === 0 && <p className={styles.sideHint}>Bu yönde aktif güzergâh yok. Önce Güzergâhlar sayfasından ekleyin.</p>}
        {directionRoutes.map((r) => {
          const key = String(r.id);
          return (
            <button
              type="button"
              key={r.id}
              className={[styles.routeCard, dragOver === key ? styles.over : "", routeFilter === key ? styles.current : ""].join(" ")}
              onClick={() => setRouteFilter((f) => (f === key ? "" : key))}
              aria-label={`${r.name}: ${counts.get(key) ?? 0} öğrenci`}
              {...dropProps(key, (ids) => assignTo(key, ids))}
            >
              <span className={styles.cardName}>{r.name}</span>
              <span className={styles.cardCount}>{counts.get(key) ?? 0}</span>
              <span className={styles.cardHint}>öğrenci</span>
            </button>
          );
        })}
      </aside>
      <SuggestionDialog visible={suggestOpen} onHide={() => setSuggestOpen(false)} direction={direction} date={date} />
    </div>
  );
}
