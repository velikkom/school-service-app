"use client";

import { useCallback, useEffect, useMemo, useRef, useSyncExternalStore } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { useAuth } from "@/providers/AuthProvider";
import { tripsService } from "@/features/trips/service/tripsService";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import { errorMessage } from "@/lib/http/apiError";
import { externalKeys, tripKeys } from "@/features/trips/hooks/keys";
import { readQueue } from "@/features/trips/lib/locationThrottle";
import {
  OUTBOX_MAX,
  TYPE_LABELS,
  applyOutboxToRows,
  applySentToRows,
  createItem,
  dismissFailed,
  enqueueItem,
  failedItems,
  listOutboxTripIds,
  parseOutbox,
  pendingItems,
  readRaw,
  requestBody,
  subscribeOutbox,
} from "@/features/trips/lib/attendanceOutbox";
import { flushOutbox } from "@/features/trips/lib/attendanceFlush";

const RETRY_TICK_MS = 15_000;
const LOCATION_POLL_MS = 2_000;

const SUCCESS_LABELS = { BOARDING: "Biniş kaydedildi", DROPOFF: "İniş kaydedildi", ABSENCE: "Devamsızlık kaydedildi" };

function subscribeStore(cb) {
  const off = subscribeOutbox(cb);
  window.addEventListener("storage", cb); // diğer sekmelerdeki yazımlar
  return () => {
    off();
    window.removeEventListener("storage", cb);
  };
}

function subscribeOnline(cb) {
  window.addEventListener("online", cb);
  window.addEventListener("offline", cb);
  return () => {
    window.removeEventListener("online", cb);
    window.removeEventListener("offline", cb);
  };
}
const getOnline = () => typeof navigator === "undefined" || navigator.onLine !== false;

/** Tarayıcının çevrim içi durumu (navigator.onLine + online/offline olayları). */
export function useOnlineStatus() {
  return useSyncExternalStore(subscribeOnline, getOnline, () => true);
}

/**
 * Oturumdaki kullanıcının konum kuyruğunun (ssp.locq.<userId>.<tripId>) bekleyen nokta sayısı. Konum kuyruğu kendi modülünde yazılır
 * ve değişiklik olayı yaymaz; sayaç 2 sn'de bir (ve online/offline/storage olaylarında) depodan okunur.
 */
export function useLocationPendingCount(tripId) {
  const userId = useAuth().user?.id ?? null;
  const subscribe = useCallback((cb) => {
    const t = setInterval(cb, LOCATION_POLL_MS);
    window.addEventListener("storage", cb);
    const off = subscribeOnline(cb);
    return () => {
      clearInterval(t);
      window.removeEventListener("storage", cb);
      off();
    };
  }, []);
  return useSyncExternalStore(
    subscribe,
    () => (tripId == null || userId == null ? 0 : readQueue(userId, tripId).length),
    () => 0
  );
}

/**
 * Bir seferin kuyruğunu gönderen fonksiyon. Başarılı kayıt roster önbelleğine hemen uygulanır (titreme olmaz),
 * ardından ilgili sorgular yenilenir. Kalıcı hatalar toast + "gönderilemedi" listesi.
 */
export function useOutboxFlusher() {
  const qc = useQueryClient();
  const { user } = useAuth();
  const userIdRef = useRef(user?.id ?? null);
  useEffect(() => {
    userIdRef.current = user?.id ?? null;
  }, [user?.id]);

  return useCallback(
    async (tripId, { force = false } = {}) => {
      const userId = userIdRef.current;
      if (userId == null || tripId == null) return { sent: [], failed: [], stoppedBy: null };
      const res = await flushOutbox({
        userId,
        tripId,
        force,
        send: (item) => tripsService.recordAttendanceEvent(item.tripId ?? tripId, item.type, requestBody(item)),
        onSent: (item) => qc.setQueryData(tripKeys.roster(tripId), (rows) => applySentToRows(rows, item)),
        onFailed: (item, err) =>
          toastError(
            "Yoklama kaydı gönderilemedi",
            `${item.studentName ?? `Öğrenci #${item.studentId}`} · ${TYPE_LABELS[item.type]}: ${errorMessage(err, "Kayıt gönderilemedi.")}`
          ),
      });
      if (res.sent.length) {
        if (res.sent.length === 1) toastSuccess(SUCCESS_LABELS[res.sent[0].type], res.sent[0].studentName);
        else toastSuccess(`${res.sent.length} yoklama kaydı gönderildi`);
      }
      if (res.sent.length || res.failed.length) {
        await Promise.all([
          qc.invalidateQueries({ queryKey: tripKeys.roster(tripId) }),
          qc.invalidateQueries({ queryKey: tripKeys.detail(tripId) }),
          qc.invalidateQueries({ queryKey: tripKeys.lists() }),
          qc.invalidateQueries({ queryKey: ["trips", "mine"] }),
          qc.invalidateQueries({ queryKey: externalKeys.attendance() }),
          qc.invalidateQueries({ queryKey: externalKeys.dailyService() }),
        ]);
      }
      return res;
    },
    [qc]
  );
}

/**
 * Sefer ekranındaki bağlantısız yoklama kuyruğu (API §30). Yalnız oturumdaki kullanıcının bu sefere ait
 * kuyruğunu okur (anahtar ssp.attq.<userId>.<tripId>; ayrıntı: lib/attendanceOutbox.js).
 */
export function useAttendanceOutbox(tripId) {
  const { user } = useAuth();
  const userId = user?.id ?? null;
  const flushTrip = useOutboxFlusher();
  const qc = useQueryClient();

  // Ham JSON metni anlık görüntü olarak kullanılır (metin değerle karşılaştırılır → gereksiz render yok).
  const raw = useSyncExternalStore(
    subscribeStore,
    () => readRaw(userId, tripId) ?? "",
    () => ""
  );
  const items = useMemo(() => parseOutbox(raw), [raw]);
  const pending = useMemo(() => pendingItems(items), [items]);
  const failed = useMemo(() => failedItems(items), [items]);

  const flushNow = useCallback((opts) => flushTrip(tripId, { force: true, ...opts }), [flushTrip, tripId]);

  /** Kaydı kuyruğa yazar ve hemen göndermeyi dener. true → kayıt alındı (kuyrukta ya da gönderiliyor). */
  const enqueue = useCallback(
    ({ type, studentId, studentName, reason }) => {
      if (userId == null) {
        toastError("Yoklama kaydedilemedi", "Oturum bilgisi bekleniyor, tekrar deneyin.");
        return false;
      }
      const item = createItem({ type, tripId, studentId, studentName, reason });
      const res = enqueueItem(userId, tripId, item);
      if (res.ok) {
        flushTrip(tripId, { force: true });
        return true;
      }
      if (res.reason === "duplicate") return true;
      if (res.reason === "full") {
        toastError("Telefonda yer kalmadı", `${OUTBOX_MAX} kayıt gönderilmeyi bekliyor. Bağlantı gelince tekrar deneyin.`);
        return false;
      }
      // Depoya yazılamıyor (gizli sekme / kota): bağlantısız koruma olmadan doğrudan gönderilir.
      tripsService
        .recordAttendanceEvent(tripId, type, requestBody(item))
        .then(() => {
          toastSuccess(SUCCESS_LABELS[type], studentName);
          qc.setQueryData(tripKeys.roster(tripId), (rows) => applySentToRows(rows, item));
          qc.invalidateQueries({ queryKey: tripKeys.roster(tripId) });
          qc.invalidateQueries({ queryKey: externalKeys.attendance() });
        })
        .catch((err) => toastError(errorMessage(err, "Yoklama kaydedilemedi.")));
      return true;
    },
    [userId, tripId, flushTrip, qc]
  );

  const dismiss = useCallback(
    (clientEventId) => {
      if (userId != null) dismissFailed(userId, tripId, clientEventId);
    },
    [userId, tripId]
  );

  const overlay = useCallback((rows) => applyOutboxToRows(rows, items), [items]);

  return { items, pending, failed, enqueue, dismiss, flushNow, overlay };
}

/**
 * Uygulama genelinde (DRIVER/HOSTESS) kuyruk gönderimi: oturumdaki kullanıcının TÜM seferlerinin kuyrukları,
 * açılışta, bağlantı gelince, sayfa görünür olunca (backoff yok sayılır) ve 15 sn'de bir (backoff'a uyarak)
 * gönderilir. Böylece kayıt hangi sayfada olunursa olsun gider; sefer ekranı açık olmak zorunda değildir.
 */
export function useAttendanceOutboxSync() {
  const { user } = useAuth();
  const userId = user?.id ?? null;
  const flushTrip = useOutboxFlusher();

  useEffect(() => {
    if (userId == null) return undefined;
    let cancelled = false;
    let running = false;
    const flushAll = async (force) => {
      if (running || cancelled || !getOnline()) return;
      running = true;
      try {
        for (const tripId of listOutboxTripIds(userId)) {
          if (cancelled) break;
          await flushTrip(tripId, { force });
        }
      } catch {
        // gönderim hataları flushOutbox içinde sınıflandırılır; burada yalnız döngü korunur
      } finally {
        running = false;
      }
    };
    const start = setTimeout(() => flushAll(true), 0);
    const tick = setInterval(() => flushAll(false), RETRY_TICK_MS);
    const onOnline = () => flushAll(true);
    const onVisible = () => {
      if (document.visibilityState === "visible") flushAll(true);
    };
    window.addEventListener("online", onOnline);
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      cancelled = true;
      clearTimeout(start);
      clearInterval(tick);
      window.removeEventListener("online", onOnline);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [userId, flushTrip]);
}
