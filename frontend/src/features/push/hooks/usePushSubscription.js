"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { toastError, toastInfo, toastSuccess } from "@/components/feedback/feedback";
import { errorMessage } from "@/lib/http/apiError";
import { pushService } from "../service/pushService";
import { pushSupport } from "../lib/pushSupport";
import { ensureSubscription, readDeviceSubscription, registerWorker, requestBodyFor, requestPermission } from "../lib/pushDevice";

/** ApiError → sunucu mesajı; tarayıcı (DOMException) hataları İngilizce olduğundan Türkçe genel metin. */
function pushErrorText(err) {
  if (typeof err?.status === "number") return errorMessage(err);
  return "Tarayıcı bildirim aboneliğini tamamlayamadı. Sayfayı yenileyip tekrar deneyin.";
}

function currentPermission() {
  return typeof Notification === "undefined" ? "default" : Notification.permission;
}

/** Destek + izin + mevcut abonelik (service worker kaydetmez). Hata fırlatmaz. */
async function readDeviceSnapshot() {
  const support = pushSupport();
  const permission = currentPermission();
  if (!support.supported) return { support, permission, subscription: null };
  try {
    const { subscription } = await readDeviceSubscription();
    return { support, permission, subscription };
  } catch {
    return { support, permission, subscription: null };
  }
}

/**
 * Bu cihazın push durumu ve aç/kapat işlemleri (API §29).
 * @param {{ enabled?: boolean, publicKey?: string|null }} config `usePushConfig().data`
 * @returns {{ support, permission, subscribed, loading, busy, enable: () => Promise<boolean>, disable: () => Promise<boolean>, refresh }}
 *
 * - Açılışta mevcut kayıt/abonelik okunur (service worker kaydedilmez). Abonelik varsa ve izin verilmişse
 *   backend'e sessizce yeniden gönderilir (idempotent 200): aynı tarayıcıda hesap değiştiyse abonelik
 *   bu kullanıcıya taşınır.
 * - enable(): izin ister (kullanıcı hareketi içinde, önce), /sw.js kaydeder, abone olur, POST eder.
 *   POST başarısızsa yerel abonelik geri alınır.
 * - disable(): DELETE (en iyi çaba) + yerel abonelik iptali.
 */
export function usePushSubscription(config) {
  const serverEnabled = config?.enabled === true;
  const publicKey = config?.publicKey ?? null;
  const [support, setSupport] = useState({ supported: false, reason: "no-window" });
  const [permission, setPermission] = useState("default");
  const [subscribed, setSubscribed] = useState(false);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const synced = useRef(false);

  const apply = useCallback((snapshot) => {
    setSupport(snapshot.support);
    setPermission(snapshot.permission);
    setSubscribed(Boolean(snapshot.subscription));
    setLoading(false);
    return snapshot.subscription;
  }, []);

  const refresh = useCallback(async () => apply(await readDeviceSnapshot()), [apply]);

  useEffect(() => {
    let cancelled = false;
    readDeviceSnapshot().then((snapshot) => {
      if (cancelled) return;
      const subscription = apply(snapshot);
      if (!subscription || synced.current || !serverEnabled || snapshot.permission !== "granted") return;
      synced.current = true;
      const body = requestBodyFor(subscription);
      if (body) pushService.subscribe(body).catch(() => {});
    });
    return () => {
      cancelled = true;
    };
  }, [apply, serverEnabled]);

  const enable = useCallback(async () => {
    const s = pushSupport();
    if (!s.supported || !serverEnabled || !publicKey) return false;
    setBusy(true);
    try {
      const result = await requestPermission();
      setPermission(result);
      if (result !== "granted") {
        if (result === "denied") toastError("Bildirim izni reddedildi", "Tarayıcı ayarlarından bu site için bildirim iznini açabilirsiniz.");
        else toastInfo("Bildirim izni verilmedi");
        return false;
      }
      const registration = await registerWorker();
      const subscription = await ensureSubscription(registration, publicKey);
      const body = requestBodyFor(subscription);
      if (!body) throw new Error("Abonelik bilgisi eksik.");
      try {
        await pushService.subscribe(body);
      } catch (err) {
        await subscription.unsubscribe().catch(() => false);
        throw err;
      }
      synced.current = true;
      setSubscribed(true);
      toastSuccess("Anlık bildirim bu cihazda açıldı");
      return true;
    } catch (err) {
      toastError("Anlık bildirim açılamadı", pushErrorText(err));
      await refresh();
      return false;
    } finally {
      setBusy(false);
    }
  }, [publicKey, refresh, serverEnabled]);

  const disable = useCallback(async () => {
    if (!pushSupport().supported) return false;
    setBusy(true);
    try {
      const { subscription } = await readDeviceSubscription();
      if (subscription) {
        const endpoint = subscription.endpoint;
        // Sunucu kaydı silinemese bile yerel abonelik iptal edilir; push servisi 404/410 dönünce backend siler.
        await pushService.unsubscribe(endpoint).catch(() => {});
        await subscription.unsubscribe();
      }
      setSubscribed(false);
      toastSuccess("Anlık bildirim bu cihazda kapatıldı");
      return true;
    } catch (err) {
      toastError("Anlık bildirim kapatılamadı", pushErrorText(err));
      await refresh();
      return false;
    } finally {
      setBusy(false);
    }
  }, [refresh]);

  return { support, permission, subscribed, loading, busy, enable, disable, refresh };
}
