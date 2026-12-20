"use client";

import { useId } from "react";
import Link from "next/link";
import { Button } from "primereact/button";
import { InputSwitch } from "primereact/inputswitch";
import PageMeta from "@/components/layout/PageMeta";
import Card from "@/components/ui/Card";
import Notice from "@/components/ui/Notice";
import StatusBadge from "@/components/ui/StatusBadge";
import ScreenState from "@/components/feedback/ScreenState";
import { usePushConfig } from "../hooks/usePushConfig";
import { usePushSubscription } from "../hooks/usePushSubscription";
import { usePreferences } from "../hooks/usePreferences";
import { useSavePreference } from "../action/useSavePreference";
import { DEVICE_STATE_META, UNSUPPORTED_REASON_TEXT, pushDeviceState } from "../lib/pushSupport";
import styles from "../style/push.module.scss";

export const SERVER_DISABLED_TEXT = "Anlık bildirim bu sunucuda yapılandırılmamış";
export const LOCKED_NOTE = "Önemli operasyon bildirimleri kapatılamaz";
export const IOS_HINT = UNSUPPORTED_REASON_TEXT["ios-home-screen"];

function deviceDescription(state, support) {
  switch (state) {
    case "on":
      return "Bu cihaz yeni bildirimleri uygulama kapalıyken de alır.";
    case "off":
      return "Açtığınızda tarayıcı bildirim izni ister. Uygulama içi bildirimler her durumda zilde görünür.";
    case "denied":
      return "Bu site için bildirim izni engellenmiş. Tarayıcı veya telefon ayarlarından izni açıp sayfayı yenileyin.";
    case "ios-home-screen":
      return IOS_HINT;
    case "server-disabled":
      return `${SERVER_DISABLED_TEXT}. Uygulama içi bildirimler zilde görünmeye devam eder.`;
    default:
      return UNSUPPORTED_REASON_TEXT[support?.reason] ?? "Bu tarayıcı anlık bildirimi desteklemiyor.";
  }
}

/** "Bu cihazda anlık bildirim" kartı: durum rozeti, açıklama ve aç/kapat düğmesi. */
function DeviceCard({ config, configError }) {
  const descId = useId();
  const device = usePushSubscription(config);
  const state = configError
    ? "unsupported"
    : pushDeviceState({ serverEnabled: config?.enabled, support: device.support, permission: device.permission, subscribed: device.subscribed });
  const meta = DEVICE_STATE_META[state];
  const loading = device.loading || !config;

  return (
    <Card title="Bu cihazda anlık bildirim" subtitle="Telefon veya bilgisayarınıza, uygulama kapalıyken de bildirim gönderilir.">
      <div className="stack" aria-busy={loading}>
        <div className={styles.deviceRow}>
          <span className={styles.deviceLabel}>Durum</span>
          {loading ? <span className="muted">Kontrol ediliyor…</span> : <StatusBadge tone={meta.tone} icon={meta.icon} label={meta.label} />}
        </div>
        {configError ? (
          <Notice tone="danger" title="Bildirim ayarı okunamadı">
            Sayfayı yenileyip tekrar deneyin.
          </Notice>
        ) : state === "server-disabled" ? (
          <Notice tone="muted" title={SERVER_DISABLED_TEXT}>
            Uygulama içi bildirimler zilde görünmeye devam eder.
          </Notice>
        ) : state === "ios-home-screen" ? (
          <Notice tone="warn" icon="pi-mobile" title="iPhone'da ana ekrana ekleyin">
            {IOS_HINT}
          </Notice>
        ) : null}
        {!loading && !configError && state !== "server-disabled" && state !== "ios-home-screen" && (
          <p id={descId} className={`muted ${styles.deviceDesc}`}>
            {deviceDescription(state, device.support)}
          </p>
        )}
        {!loading && (state === "off" || state === "on") && (
          <div>
            {state === "on" ? (
              <Button
                type="button"
                label="Bu cihazda kapat"
                icon="pi pi-bell-slash"
                className="p-button-secondary"
                loading={device.busy}
                disabled={device.busy}
                aria-describedby={descId}
                onClick={() => device.disable()}
              />
            ) : (
              <Button
                type="button"
                label="Bu cihazda aç"
                icon="pi pi-bell"
                loading={device.busy}
                disabled={device.busy}
                aria-describedby={descId}
                onClick={() => device.enable()}
              />
            )}
          </div>
        )}
      </div>
    </Card>
  );
}

function PreferenceRow({ row, onToggle, saving }) {
  const id = useId();
  const inputId = `${id}-switch`;
  const noteId = `${id}-note`;
  return (
    <li className={styles.prefRow}>
      <span className={`${styles.prefIcon} ${styles[`tone-${row.tone}`] ?? ""}`} aria-hidden="true">
        <i className={`pi ${row.icon}`} />
      </span>
      <div className={styles.prefText}>
        <label htmlFor={inputId} className={styles.prefLabel}>
          {row.label}
        </label>
        {row.locked && (
          <span id={noteId} className={styles.prefNote}>
            <i className="pi pi-lock" aria-hidden="true" /> {LOCKED_NOTE}
          </span>
        )}
      </div>
      <InputSwitch
        inputId={inputId}
        checked={row.pushEnabled}
        disabled={row.locked || saving}
        aria-describedby={row.locked ? noteId : undefined}
        onChange={(e) => { if (!row.locked) onToggle(row, Boolean(e.value)); }}
      />
    </li>
  );
}

/** Kategori bazlı anlık bildirim tercihleri (hesap geneli; tüm cihazlara uygulanır). Değişiklik hemen kaydedilir. */
function PreferencesCard({ serverEnabled }) {
  const prefs = usePreferences();
  const save = useSavePreference();
  const savingCategory = save.isPending ? save.variables?.category : null;

  return (
    <Card title="Bildirim türleri" subtitle="Hangi bildirimlerin anlık olarak gönderileceğini seçin. Tercihler tüm cihazlarınıza uygulanır.">
      {prefs.isPending ? (
        <ScreenState kind="loading" rows={4} bare />
      ) : prefs.isError ? (
        <ScreenState kind="error" error={prefs.error} onRetry={prefs.refetch} bare compact />
      ) : prefs.data.length === 0 ? (
        <ScreenState kind="empty" title="Tercih bulunamadı" bare compact />
      ) : (
        <div className="stack">
          {serverEnabled === false && <p className="muted text-sm">{SERVER_DISABLED_TEXT}; tercihler anlık bildirim açıldığında geçerli olur.</p>}
          <ul className={styles.prefList} aria-label="Bildirim türleri">
            {prefs.data.map((row) => (
              <PreferenceRow
                key={row.category}
                row={row}
                saving={savingCategory === row.category}
                onToggle={(r, pushEnabled) => save.mutate({ category: r.category, pushEnabled })}
              />
            ))}
          </ul>
          <p className="muted text-sm">Kapattığınız türler yine de uygulama içinde (zil) görünür.</p>
        </div>
      )}
    </Card>
  );
}

/** Profil → Bildirim ayarları (tüm roller, API §29). */
export default function NotificationSettingsScreen() {
  const config = usePushConfig();
  return (
    <>
      <PageMeta title="Bildirim ayarları" back="/profil" />
      <div className="grid-main">
        <div className="stack-lg">
          <PreferencesCard serverEnabled={config.data?.enabled} />
        </div>
        <div className="stack-lg">
          <DeviceCard config={config.data} configError={config.isError} />
          <Card title="Bildirim geçmişi">
            <Link href="/bildirimler" className={styles.link}>
              <i className="pi pi-bell" aria-hidden="true" /> Tüm bildirimleri gör
            </Link>
          </Card>
        </div>
      </div>
    </>
  );
}
