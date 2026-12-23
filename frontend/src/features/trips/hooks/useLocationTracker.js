"use client";

import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import { errorMessage } from "@/lib/http/apiError";
import { isFutureRecordedAtError, restampIso, toServerTime } from "@/lib/time/serverClock";
import { useSendLocation, useSendLocationBatch } from "@/features/trips/action/useTripActions";
import {
  BATCH_SIZE,
  MAX_INTERVAL_MS,
  QUEUE_MAX,
  clearQueue,
  enqueuePoint,
  forgetShare,
  isAccurateFix,
  isNetworkFailure,
  isShareRemembered,
  pickBetterFix,
  purgeLegacyQueues,
  readQueue,
  rememberShare,
  removeFromQueue,
  restampQueue,
  shouldSend,
  shouldSendFallback,
} from "@/features/trips/lib/locationThrottle";

const WATCH_OPTIONS = { enableHighAccuracy: true, maximumAge: 5_000, timeout: 20_000 };
const ONCE_OPTIONS = { enableHighAccuracy: true, maximumAge: 5_000, timeout: 12_000 };

const PROBLEMS = {
  denied: {
    tone: "danger",
    title: "Konum izni reddedildi",
    text: "Tarayıcı ayarlarından bu site için konum iznini açın, sonra tekrar deneyin.",
  },
  unsupported: { tone: "danger", title: "Konum desteklenmiyor", text: "Bu cihaz veya tarayıcı konum paylaşımını desteklemiyor." },
  noFix: { tone: "warn", title: "Konum alınamadı", text: "GPS sinyali zayıf olabilir. Paylaşım açıksa tekrar denenecek." },
  offline: {
    tone: "warn",
    title: "Bağlantı yok",
    text: "Konumlar cihazda biriktiriliyor; bağlantı gelince gönderilecek.",
  },
  ended: { tone: "warn", title: "Paylaşım durdu", text: "Sefer artık yolda değil; konum paylaşımı kapatıldı." },
};

const hasGeo = () => typeof navigator !== "undefined" && !!navigator.geolocation;
const isOnline = () => typeof navigator === "undefined" || navigator.onLine !== false;
const isSecure = () => typeof window === "undefined" || window.isSecureContext !== false;
const isHidden = () => typeof document !== "undefined" && document.visibilityState === "hidden";

const noopSubscribe = () => () => {};
function subscribeVisibility(cb) {
  document.addEventListener("visibilitychange", cb);
  return () => document.removeEventListener("visibilitychange", cb);
}

function toFix(pos) {
  const c = pos.coords;
  return {
    lat: c.latitude,
    lng: c.longitude,
    accuracy: Number.isFinite(c.accuracy) ? c.accuracy : null,
    timestamp: Number.isFinite(pos.timestamp) ? pos.timestamp : Date.now(),
  };
}

/**
 * DRIVER sürekli konum paylaşımı (Sprint 5): watchPosition + gönderim kısıtı, çevrimdışı localStorage
 * kuyruğu ve toplu gönderim, Wake Lock, sefer bazında hatırlanan paylaşım (ssp.locshare.<tripId>) ile sayfa
 * yeniden açılınca otomatik devam.
 *
 * Sprint 13: kuyruk oturumdaki kullanıcıya (userId parametresi) bağlıdır (ssp.locq.<userId>.<tripId>; kullanıcı bilinmiyorsa
 * kuyruğa alınmaz); recordedAt sunucu saatine göre damgalanır, "recordedAt gelecekte olamaz" (400) alan nokta/
 * parça bir kez yeniden damgalanıp tekrar gönderilir.
 */
export function useLocationTracker(tripId, userId = null) {
  const sendOne = useSendLocation(tripId);
  const sendBatch = useSendLocationBatch(tripId);

  const [sharing, setSharing] = useState(false);
  const [problem, setProblem] = useState(null); // { tone, title, text }
  const [lastSentAt, setLastSentAt] = useState(null); // ISO
  const [lastAccuracy, setLastAccuracy] = useState(null); // m
  const [pendingCount, setPendingCount] = useState(0);
  const [showIntro, setShowIntro] = useState(false);
  const [sendingNow, setSendingNow] = useState(false);
  const secure = useSyncExternalStore(noopSubscribe, isSecure, () => true);
  const hidden = useSyncExternalStore(subscribeVisibility, isHidden, () => false);

  const sharingRef = useRef(false);
  const mountedRef = useRef(true);
  const watchId = useRef(null);
  const heartbeat = useRef(null);
  const wakeLock = useRef(null);
  const busy = useRef(false);
  const flushing = useRef(false);
  const prevSent = useRef(null); // { lat, lng, at }
  const windowStart = useRef(0);
  const bestBad = useRef(null);

  // TanStack Query v5'te mutateAsync kararlı bir referanstır.
  const postOne = sendOne.mutateAsync;
  const postBatch = sendBatch.mutateAsync;

  const setProblemSafe = useCallback((v) => {
    if (mountedRef.current) setProblem(v);
  }, []);

  // ---- Wake Lock ----
  const acquireWakeLock = useCallback(async () => {
    try {
      if (typeof navigator === "undefined" || !navigator.wakeLock?.request) return;
      if (wakeLock.current && !wakeLock.current.released) return;
      if (isHidden()) return;
      const lock = await navigator.wakeLock.request("screen");
      if (!sharingRef.current || !mountedRef.current) {
        lock.release().catch(() => {});
        return;
      }
      wakeLock.current = lock;
    } catch {
      // Desteklenmiyor / reddedildi: sessizce geç.
    }
  }, []);

  const releaseWakeLock = useCallback(() => {
    const lock = wakeLock.current;
    wakeLock.current = null;
    if (lock && !lock.released) lock.release().catch(() => {});
  }, []);

  // ---- durdurma ----
  const halt = useCallback(
    ({ forget = false, clear = false } = {}) => {
      sharingRef.current = false;
      if (watchId.current != null && hasGeo()) navigator.geolocation.clearWatch(watchId.current);
      watchId.current = null;
      if (heartbeat.current) clearInterval(heartbeat.current);
      heartbeat.current = null;
      releaseWakeLock();
      bestBad.current = null;
      if (forget) forgetShare(tripId);
      if (clear) {
        clearQueue(userId, tripId);
        if (mountedRef.current) setPendingCount(0);
      }
      if (mountedRef.current) {
        setSharing(false);
        setShowIntro(false);
      }
    },
    [tripId, userId, releaseWakeLock]
  );

  /** 409/403/404: paylaşım biter, hatırlanan durum ve kuyruk silinir. true → işlem durdu. */
  const handleFatal = useCallback(
    (err) => {
      const status = err?.status;
      if (status === 409) {
        halt({ forget: true, clear: true });
        setProblemSafe(PROBLEMS.ended);
        return true;
      }
      if (status === 403 || status === 404) {
        halt({ forget: true, clear: true });
        setProblemSafe({ tone: "danger", title: "Konum gönderilemedi", text: errorMessage(err, "Konum gönderilemedi.") });
        return true;
      }
      return false;
    },
    [halt, setProblemSafe]
  );

  // ---- kuyruk boşaltma ----
  const flush = useCallback(async () => {
    if (flushing.current) return;
    if (!isOnline()) {
      if (mountedRef.current) setPendingCount(readQueue(userId, tripId).length);
      return;
    }
    flushing.current = true;
    let restamped = false; // saat kayması düzeltmesi bu turda en çok bir kez
    try {
      // Depolama yazılamazsa aynı parça tekrar okunur: döngü en çok kuyruk kapasitesi kadar döner.
      for (let round = 0; round <= QUEUE_MAX / BATCH_SIZE; round += 1) {
        const queue = readQueue(userId, tripId);
        if (!queue.length) break;
        const part = queue.slice(0, BATCH_SIZE);
        try {
          await postBatch(part);
          removeFromQueue(userId, tripId, part);
        } catch (err) {
          if (handleFatal(err)) return;
          if (!restamped && isFutureRecordedAtError(err)) {
            // Telefon saati ileride: kuyruk güncel sunucu saat farkıyla yeniden damgalanır, parça tekrar denenir.
            restamped = true;
            restampQueue(userId, tripId, restampIso);
            continue;
          }
          if (err?.status === 400) {
            removeFromQueue(userId, tripId, part); // geçersiz parça atılır
            continue;
          }
          break; // ağ/sunucu hatası: sonra tekrar
        }
      }
    } finally {
      flushing.current = false;
      if (mountedRef.current) setPendingCount(readQueue(userId, tripId).length);
    }
  }, [tripId, userId, handleFatal, postBatch]);

  // ---- tek nokta gönderimi (ya da kuyruğa alma) ----
  const dispatch = useCallback(
    async (fix) => {
      if (busy.current) return false;
      busy.current = true;
      const now = Date.now();
      prevSent.current = { lat: fix.lat, lng: fix.lng, at: now };
      windowStart.current = now;
      bestBad.current = null;
      // Sunucu saatine göre (telefon saati kayık olabilir); konum anı "şimdi"den ileri olamaz.
      let point = { lat: fix.lat, lng: fix.lng, recordedAt: new Date(toServerTime(Math.min(fix.timestamp ?? now, now))).toISOString() };
      try {
        if (!isOnline()) {
          const n = enqueuePoint(userId, tripId, point);
          if (mountedRef.current) setPendingCount(n);
          setProblemSafe(PROBLEMS.offline);
          return false;
        }
        try {
          await postOne(point);
        } catch (err) {
          if (!isFutureRecordedAtError(err)) throw err;
          // 400 yanıtının Date başlığıyla saat farkı öğrenildi: bir kez yeniden damgalanıp tekrar gönderilir.
          point = { ...point, recordedAt: restampIso(point.recordedAt) };
          await postOne(point);
        }
        if (mountedRef.current) {
          setLastSentAt(point.recordedAt);
          setProblem(null);
        }
        if (readQueue(userId, tripId).length) flush();
        return true;
      } catch (err) {
        if (handleFatal(err)) return false;
        if (isNetworkFailure(err, isOnline())) {
          const n = enqueuePoint(userId, tripId, point);
          if (mountedRef.current) setPendingCount(n);
          setProblemSafe(PROBLEMS.offline);
        } else {
          setProblemSafe({ tone: "danger", title: "Konum gönderilemedi", text: errorMessage(err, "Konum gönderilemedi.") });
        }
        return false;
      } finally {
        busy.current = false;
      }
    },
    [tripId, userId, flush, handleFatal, postOne, setProblemSafe]
  );

  // ---- konum geldi ----
  const onFix = useCallback(
    (pos) => {
      if (!sharingRef.current) return;
      const fix = toFix(pos);
      const now = Date.now();
      if (mountedRef.current) setLastAccuracy(fix.accuracy);
      if (isAccurateFix(fix)) {
        if (shouldSend(prevSent.current, fix, now)) dispatch(fix);
        return;
      }
      bestBad.current = pickBetterFix(bestBad.current, fix);
      if (shouldSendFallback(windowStart.current, bestBad.current, now)) dispatch(bestBad.current);
    },
    [dispatch]
  );

  const onGeoError = useCallback(
    (err) => {
      if (err?.code === 1) {
        halt({ forget: true });
        setProblemSafe(PROBLEMS.denied);
      } else if (sharingRef.current) {
        setProblemSafe(PROBLEMS.noFix);
      }
    },
    [halt, setProblemSafe]
  );

  // ---- başlat ----
  const start = useCallback(
    ({ auto = false } = {}) => {
      if (sharingRef.current || !isSecure()) return;
      if (!hasGeo()) {
        if (auto) forgetShare(tripId);
        setProblemSafe(PROBLEMS.unsupported);
        return;
      }
      sharingRef.current = true;
      prevSent.current = null;
      bestBad.current = null;
      windowStart.current = Date.now();
      rememberShare(tripId);
      setSharing(true);
      setProblem(null);
      if (!auto) setShowIntro(true);
      acquireWakeLock();
      watchId.current = navigator.geolocation.watchPosition(onFix, onGeoError, WATCH_OPTIONS);
      // Araç dururken tarayıcı yeni konum üretmeyebilir: 15 sn gönderim yoksa tek okuma istenir.
      heartbeat.current = setInterval(() => {
        if (!sharingRef.current || busy.current) return;
        const last = prevSent.current?.at ?? windowStart.current;
        if (Date.now() - last < MAX_INTERVAL_MS) return;
        navigator.geolocation.getCurrentPosition(onFix, () => {}, ONCE_OPTIONS);
      }, 5_000);
    },
    [tripId, acquireWakeLock, onFix, onGeoError, setProblemSafe]
  );

  const stop = useCallback(() => {
    halt({ forget: true });
  }, [halt]);

  /** "Şimdi gönder": kısıtı atlayıp tek konum okur ve gönderir. */
  const sendNow = useCallback(async () => {
    if (busy.current || !isSecure()) return;
    if (!hasGeo()) {
      setProblemSafe(PROBLEMS.unsupported);
      return;
    }
    setSendingNow(true);
    try {
      const pos = await new Promise((resolve, reject) =>
        navigator.geolocation.getCurrentPosition(resolve, reject, ONCE_OPTIONS)
      );
      const fix = toFix(pos);
      if (mountedRef.current) setLastAccuracy(fix.accuracy);
      await dispatch(fix);
    } catch (err) {
      if (err?.code === 1) {
        halt({ forget: true });
        setProblemSafe(PROBLEMS.denied);
      } else {
        setProblemSafe(PROBLEMS.noFix);
      }
    } finally {
      if (mountedRef.current) setSendingNow(false);
    }
  }, [dispatch, halt, setProblemSafe]);

  // ---- yaşam döngüsü ----
  useEffect(() => {
    mountedRef.current = true;
    // Hatırlanan paylaşım bir sonraki turda sürdürülür (etki gövdesinde doğrudan setState yok; StrictMode'un
    // çift kurulumunda ilk zamanlayıcı temizlenir).
    const resume = setTimeout(() => {
      purgeLegacyQueues(); // kullanıcıya bağlı olmayan eski kuyruk (ssp.locq.<tripId>) gönderilmez, silinir
      if (isShareRemembered(tripId)) start({ auto: true });
      flush(); // bekleyen sayısını da günceller
    }, 0);

    const onOnline = () => flush();
    const onVisibility = () => {
      if (!isHidden() && sharingRef.current) {
        acquireWakeLock();
        flush();
      }
    };
    window.addEventListener("online", onOnline);
    document.addEventListener("visibilitychange", onVisibility);
    return () => {
      clearTimeout(resume);
      window.removeEventListener("online", onOnline);
      document.removeEventListener("visibilitychange", onVisibility);
      mountedRef.current = false;
      // Unmount paylaşım tercihini silmez (sayfa yeniden açılınca sürer); yalnız izleyiciler kapanır.
      sharingRef.current = false;
      if (watchId.current != null && hasGeo()) navigator.geolocation.clearWatch(watchId.current);
      watchId.current = null;
      if (heartbeat.current) clearInterval(heartbeat.current);
      heartbeat.current = null;
      releaseWakeLock();
    };
    // Yalnız sefer ya da oturumdaki kullanıcı değişince yeniden kurulur.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tripId, userId]);

  return {
    sharing,
    problem,
    lastSentAt,
    lastAccuracy,
    pendingCount,
    hidden,
    showIntro,
    secure,
    sendingNow,
    start: () => start(),
    stop,
    sendNow,
  };
}
