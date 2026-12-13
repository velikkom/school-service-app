"use client";

import { useEffect, useRef, useState } from "react";

// Uygulamada konum ~15 sn'de bir yenilenir; önizleme hızlandırılmıştır. İşaret ortada kalır, harita zemini kayar.
const STEPS = [
  { t: "07:49", x: 0, y: 0 },
  { t: "07:50", x: -34, y: 18 },
  { t: "07:51", x: -58, y: 44 },
];
const FINAL = STEPS.length - 1;

/**
 * "Servis yoldayken" örnek konum paneli. Görünür alana girince üç yenileme bir kez oynar. Hareket azaltma açıksa
 * ya da IntersectionObserver yoksa son durum sabit gösterilir.
 */
export default function LiveLocationPreview() {
  const ref = useRef(null);
  // Sunucu çıktısı ve JS'siz görünüm: son durum.
  const [step, setStep] = useState(FINAL);
  const [tick, setTick] = useState(0);

  useEffect(() => {
    const el = ref.current;
    const reduce = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
    if (!el || reduce || !("IntersectionObserver" in window)) return undefined;
    const timers = [];
    setStep(0);
    const io = new IntersectionObserver(
      (entries) => {
        if (!entries.some((en) => en.isIntersecting)) return;
        io.disconnect();
        for (let i = 1; i <= FINAL; i += 1) {
          timers.push(
            setTimeout(() => {
              setStep(i);
              setTick((n) => n + 1);
            }, 900 + (i - 1) * 1600),
          );
        }
      },
      { threshold: 0.6 },
    );
    io.observe(el);
    return () => {
      io.disconnect();
      timers.forEach(clearTimeout);
    };
  }, []);

  const s = STEPS[step];
  const fresh = tick > 0;
  // tick değişince key yenilenir; "is-fresh" animasyonu her güncellemede baştan oynar.
  const freshClass = fresh ? "is-fresh" : undefined;

  return (
    <div
      ref={ref}
      className={`phone phone--inline live-demo${fresh ? " is-updating" : ""}`}
      role="group"
      aria-labelledby="konum-etiket"
    >
      <div className="phone__notch" aria-hidden="true" />
      <div className="phone__screen">
        <p className="sample-tag" id="konum-etiket">
          Örnek konum görünümü
        </p>
        <div className="phone__head">
          <span className="phone__title">Bugünkü Servis</span>
          <span className="chip chip--live">
            <span className="live-dot" aria-hidden="true" />
            Yolda
          </span>
        </div>
        <div className="locpanel">
          <div
            className="locpanel__map"
            aria-hidden="true"
            style={{ transform: `translate(${s.x}px, ${s.y}px)` }}
          />
          <div className="locpanel__marker" aria-hidden="true" key={`m${tick}`}>
            <svg viewBox="0 0 24 24" width="20" height="20">
              <path
                fill="currentColor"
                d="M5 4.5A2.5 2.5 0 0 1 7.5 2h9A2.5 2.5 0 0 1 19 4.5V16a2 2 0 0 1-1 1.73V20a1 1 0 0 1-1 1h-1a1 1 0 0 1-1-1v-2H9v2a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-2.27A2 2 0 0 1 5 16V4.5ZM7 6v5h10V6H7Zm1 7.5a1.25 1.25 0 1 0 0 2.5 1.25 1.25 0 0 0 0-2.5Zm8 0a1.25 1.25 0 1 0 0 2.5 1.25 1.25 0 0 0 0-2.5Z"
              />
            </svg>
          </div>
          <div className="locpanel__overlay">
            <span className="badge badge--live">
              <span className="live-dot" aria-hidden="true" />
              Son paylaşılan konum
            </span>
            <div className="locpanel__stamp">
              <b className="mono">
                Son konum:{" "}
                <span data-live="time" className={freshClass} key={`t${tick}`}>
                  {s.t}
                </span>
              </b>
              <span>
                Güncellendi:{" "}
                <span data-live="ago" className={freshClass} key={`a${tick}`}>
                  {step === 0 ? "14 sn önce" : "2 sn önce"}
                </span>
              </span>
            </div>
          </div>
          <div className="locpanel__foot">
            <span className="mono">Örnek koordinat</span>
            <span className="locpanel__link">Haritada aç ↗</span>
          </div>
        </div>
        <p className="phone__foot">Önizleme hızlandırılmıştır; uygulamada konum yaklaşık 15 saniyede bir yenilenir.</p>
      </div>
    </div>
  );
}
