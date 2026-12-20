"use client";

import { useMemo, useState } from "react";
import { Checkbox } from "primereact/checkbox";
import { Dropdown } from "primereact/dropdown";
import AppDialog from "@/components/feedback/AppDialog";
import ScreenState from "@/components/feedback/ScreenState";
import Notice from "@/components/ui/Notice";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import { formatDate } from "@/lib/formatting/date";
import { labelOf } from "@/lib/formatting/labels";
import { useAssignmentSuggestions } from "@/features/assignments/hooks/useAssignmentSuggestions";
import { useApplySuggestions } from "@/features/assignments/action/useApplySuggestions";
import {
  NO_LOCATION_HINT,
  candidateOptions,
  candidatesOf,
  chosenRouteId,
  groupByRoute,
  loadText,
  placeText,
  splitSuggestions,
  suggestionReason,
} from "@/features/assignments/hooks/suggestionModel";
import styles from "../style/suggestions.module.scss";

/**
 * "Otomatik öner" penceresi (Sprint 7, API §8): panonun yön + tarihindeki atanmamış öğrenciler için önerilen
 * güzergâh, gerekçe ve doluluk. Yönetici onay kutularıyla seçer, gerekirse alternatif güzergâhı seçer;
 * "Seçilenleri ata" güzergâh başına bir toplu atama yapar (geçerlilik başlangıcı = panonun tarihi).
 */
export default function SuggestionDialog({ visible, onHide, direction, date }) {
  const query = useAssignmentSuggestions(direction, date, visible);
  const apply = useApplySuggestions();
  const [overrides, setOverrides] = useState({});
  const [unchecked, setUnchecked] = useState(() => new Set());
  const [result, setResult] = useState(null);

  const { withBest, without } = useMemo(() => splitSuggestions(query.data ?? []), [query.data]);
  const isSelected = (r) => !unchecked.has(r.studentId);
  const selectedCount = withBest.filter(isSelected).length;
  const allChecked = withBest.length > 0 && selectedCount === withBest.length;

  const toggle = (id, on) =>
    setUnchecked((cur) => {
      const next = new Set(cur);
      if (on) next.delete(id);
      else next.add(id);
      return next;
    });
  const toggleAll = (on) => setUnchecked(on ? new Set() : new Set(withBest.map((r) => r.studentId)));

  const close = () => {
    if (apply.isPending) return;
    setResult(null);
    setOverrides({});
    setUnchecked(new Set());
    onHide?.();
  };

  const onSubmit = async () => {
    const groups = groupByRoute(withBest, overrides, isSelected);
    if (!groups.length) return;
    try {
      const res = await apply.mutateAsync({ groups, validFrom: date });
      const done = res.doneStudentIds.length;
      setResult({ done, skipped: res.skipped });
      setUnchecked(new Set());
      setOverrides({});
      if (done) toastSuccess(`${done} öğrenci atandı`, res.skipped.length ? `${res.skipped.length} öğrenci atlandı.` : undefined);
      else toastError("Atama yapılamadı", "Seçilen öğrencilerin hiçbiri atanamadı; gerekçeler pencerede.");
    } catch (err) {
      toastError("Atama yapılamadı", err?.message);
    }
  };

  const directionLabel = labelOf("direction", direction).short;

  return (
    <AppDialog
      visible={visible}
      onHide={close}
      title="Otomatik atama önerisi"
      subtitle={`${directionLabel} · ${formatDate(date)} itibarıyla`}
      icon="pi-sparkles"
      tone="info"
      wide
      formId="assignment-suggestions"
      onSubmit={onSubmit}
      submitting={apply.isPending}
      submitDisabled={selectedCount === 0 || query.isFetching}
      submitLabel={`Seçilenleri ata (${selectedCount})`}
      submitIcon="pi-check"
      cancelLabel="Kapat"
    >
      {result && (
        <div className="stack" aria-live="polite">
          {result.done > 0 && <Notice tone="ok" title={`${result.done} öğrenci atandı`} />}
          {result.skipped.length > 0 && (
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
        </div>
      )}

      {query.isError ? (
        <ScreenState kind="error" bare compact error={query.error} onRetry={() => query.refetch()} />
      ) : query.isPending ? (
        <ScreenState kind="loading" bare rows={3} title="Öneriler hazırlanıyor" />
      ) : withBest.length + without.length === 0 ? (
        <ScreenState kind="empty" bare compact icon="pi-check-circle" title="Atanmamış öğrenci yok" message="Bu yön ve tarihte tüm aktif öğrencilerin servisi var." />
      ) : (
        <>
          <p className={styles.intro}>
            Sistem yalnız öneri yapar; seçtiğiniz öğrenciler ev durağıyla önerilen güzergâha atanır. Konumu girilmiş öğrencilerde en yakın durağa,
            diğerlerinde aynı mahalledeki öğrencilere bakılır.
          </p>

          {withBest.length > 0 ? (
            <section aria-label="Önerilen atamalar">
              <div className={styles.listHead}>
                <Checkbox inputId="sug-all" checked={allChecked} onChange={(e) => toggleAll(Boolean(e.checked))} disabled={apply.isPending} />
                <label htmlFor="sug-all">
                  Tümünü seç <span className="muted">({withBest.length} öneri)</span>
                </label>
              </div>
              <ul className={styles.list}>
                {withBest.map((r) => (
                  <SuggestionRow
                    key={r.studentId}
                    row={r}
                    checked={isSelected(r)}
                    routeId={chosenRouteId(r, overrides)}
                    disabled={apply.isPending}
                    onCheck={(on) => toggle(r.studentId, on)}
                    onRoute={(routeId) => setOverrides((cur) => ({ ...cur, [r.studentId]: routeId }))}
                  />
                ))}
              </ul>
            </section>
          ) : (
            <Notice tone="muted" title="Önerilebilecek öğrenci yok">
              Atanmamış öğrencilerin hiçbiri için uygun güzergâh bulunamadı; nedenleri aşağıda.
            </Notice>
          )}

          {without.length > 0 && (
            <details className={styles.without} open={withBest.length === 0}>
              <summary>Önerisi olmayanlar ({without.length})</summary>
              <ul className={styles.withoutList}>
                {without.map((r) => (
                  <li key={r.studentId}>
                    <div className={styles.who}>
                      <b>{r.fullName}</b>
                      <span>{placeText(r) || "Okul ve mahalle belirtilmedi"}</span>
                    </div>
                    <span className={styles.note}>{r.note || "Uygun güzergâh bulunamadı"}</span>
                  </li>
                ))}
              </ul>
            </details>
          )}
        </>
      )}
    </AppDialog>
  );
}

function SuggestionRow({ row, checked, routeId, disabled, onCheck, onRoute }) {
  const options = candidateOptions(row);
  const chosen = candidatesOf(row).find((c) => c.routeId === routeId) ?? row.best;
  const inputId = `sug-${row.studentId}`;
  const full = chosen?.capacity != null && (chosen.load ?? 0) >= chosen.capacity;
  return (
    <li className={[styles.row, checked ? "" : styles.off].join(" ")}>
      <Checkbox inputId={inputId} checked={checked} onChange={(e) => onCheck(Boolean(e.checked))} disabled={disabled} />
      <label htmlFor={inputId} className={styles.who}>
        <b>{row.fullName}</b>
        <span>
          {placeText(row) || "Okul ve mahalle belirtilmedi"}
          {row.hasAddress && !row.hasLocation && (
            <span className={styles.noLocation} title={NO_LOCATION_HINT}>
              <i className="pi pi-map-marker" aria-hidden="true" /> Konum yok
              <span className="sr-only">: {NO_LOCATION_HINT}</span>
            </span>
          )}
        </span>
      </label>
      <Dropdown
        value={chosen?.routeId}
        options={options}
        onChange={(e) => e.value != null && onRoute(e.value)}
        disabled={disabled || options.length < 2}
        className={styles.route}
        aria-label={`${row.fullName} için güzergâh`}
        valueTemplate={(o) => (o ? <RouteOption c={o.candidate} /> : "Güzergâh seçin")}
        itemTemplate={(o) => <RouteOption c={o.candidate} withLoad />}
      />
      <span className={[styles.load, full ? styles.full : ""].join(" ")} title="Doluluk (atanmış / kapasite)">
        <span className="sr-only">Doluluk: </span>
        {loadText(chosen)}
      </span>
    </li>
  );
}

function RouteOption({ c, withLoad = false }) {
  if (!c) return null;
  return (
    <span className={styles.option}>
      <b>{c.routeName}</b>
      <span className={styles.reason}>
        {suggestionReason(c)}
        {withLoad && ` · Doluluk ${loadText(c)}`}
      </span>
    </span>
  );
}
