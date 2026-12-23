"use client";

import { Suspense } from "react";
import PageMeta from "@/components/layout/PageMeta";
import ScreenState from "@/components/feedback/ScreenState";
import { useServicePlanTab } from "@/features/service-plan/hooks/useServicePlanTab";
import CalendarTab from "./CalendarTab";
import PlansTab from "./PlansTab";
import HolidaysTab from "./HolidaysTab";
import styles from "../style/servicePlan.module.scss";

const TABS = [
  { key: "takvim", label: "Aylık takvim", icon: "pi-calendar" },
  { key: "planlar", label: "Planlar", icon: "pi-list" },
  { key: "tatiller", label: "Tatiller", icon: "pi-sun" },
];
const TAB_KEYS = TABS.map((t) => t.key);

function Tabs({ current, onChange }) {
  return (
    <div className={styles.tabs} role="tablist" aria-label="Servis planı sekmeleri">
      {TABS.map((t) => (
        <button
          key={t.key}
          type="button"
          role="tab"
          id={`sp-tab-${t.key}`}
          aria-selected={current === t.key}
          aria-controls={`sp-panel-${t.key}`}
          className={`${styles.tab} ${current === t.key ? styles.tabOn : ""}`}
          onClick={() => onChange(t.key)}
        >
          <i className={`pi ${t.icon}`} aria-hidden="true" />
          {t.label}
        </button>
      ))}
    </div>
  );
}

function Body() {
  const [tab, setTab] = useServicePlanTab(TAB_KEYS, "takvim");
  return (
    <div className="stack-lg">
      <Tabs current={tab} onChange={setTab} />
      <div role="tabpanel" id={`sp-panel-${tab}`} aria-labelledby={`sp-tab-${tab}`} className={styles.panel}>
        {tab === "planlar" ? <PlansTab /> : tab === "tatiller" ? <HolidaysTab /> : <CalendarTab />}
      </div>
    </div>
  );
}

/** ADMIN "Servis planı": aylık takvim + günlük değişiklik, kalıcı planlar, tatil takvimi (API §33). */
export default function ServicePlanScreen() {
  return (
    <>
      <PageMeta title="Servis planı" subtitle="Seferler plandan otomatik oluşturulur" crumb="Operasyon" />
      <Suspense fallback={<ScreenState kind="loading" />}>
        <Body />
      </Suspense>
    </>
  );
}
