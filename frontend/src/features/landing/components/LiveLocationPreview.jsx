"use client";

import { useEffect, useRef, useState } from "react";

// Uygulamada harita yaklaşık 15 sn'de bir yenilenir; önizleme hızlandırılmıştır. Koordinatlar SVG viewBox'ı içindedir
// (320×200) ve tamamen örnektir: gerçek bir adres ya da harita karosu değildir.
const STEPS = [
  { t: "07:49", x: 52, y: 150 },
  { t: "07:50", x: 132, y: 150 },
  { t: "07:51", x: 196, y: 118 },
];
const FINAL = STEPS.length - 1;
const STOP = { x: 238, y: 88 };
const SCHOOL = { x: 268, y: 34 };

const BUS_PATH =
  "M5 4.5A2.5 2.5 0 0 1 7.5 2h9A2.5 2.5 0 0 1 19 4.5V16a2 2 0 0 1-1 1.73V20a1 1 0 0 1-1 1h-1a1 1 0 0 1-1-1v-2H9v2a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-2.27A2 2 0 0 1 5 16V4.5ZM7 6v5h10V6H7Zm1 7.5a1.25 1.25 0 1 0 0 2.5 1.25 1.25 0 0 0 0-2.5Zm8 0a1.25 1.25 0 1 0 0 2.5 1.25 1.25 0 0 0 0-2.5Z";

/**
 * "Servis yoldayken" örnek harita paneli: aracın son konumu, velinin kendi durağı ve okul (uygulamadaki veli
 * haritasıyla aynı öğeler; durak–okul arasına çizgi çekilmez). Saf SVG/CSS — Leaflet ya da dış görsel yok.
 * Görünür alana girince üç yenileme bir kez oynar; hareket azaltma açıksa ya da IntersectionObserver yoksa son
 * durum sabit gösterilir.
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

        <div className="mockmap">
          <svg className="mockmap__svg" viewBox="0 0 320 200" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
            <rect width="320" height="200" fill="#ecefe5" />
            <path d="M232 0h88v58h-88z" fill="#dfe8d2" />
            <path d="M0 0h96v112H0z" fill="#e6e3d6" />
            <g fill="none" stroke="#fff" strokeLinecap="round">
              <path d="M0 150H320M132 0V200M196 0V200M0 64H320" strokeWidth="12" />
              <path d="M132 150 196 118 268 82" strokeWidth="9" />
              <path d="M40 0V112M0 112H132M238 64V200M268 0V82" strokeWidth="6" />
            </g>
            <path d="M0 150H320M132 0V200M196 0V200" fill="none" stroke="#d9d2c0" strokeWidth="1" strokeDasharray="6 8" />
          </svg>

          <span className="mockmap__pin mockmap__pin--school" style={{ left: `${(SCHOOL.x / 320) * 100}%`, top: `${(SCHOOL.y / 200) * 100}%` }} aria-hidden="true">
            <svg viewBox="0 0 24 24" width="15" height="15">
              <path fill="currentColor" d="M12 3 2 8.5l10 5.5 8-4.4V16h2V8.5L12 3Zm-6 9.2V16c0 1.7 2.7 3 6 3s6-1.3 6-3v-3.8l-6 3.3-6-3.3Z" />
            </svg>
          </span>
          <span className="mockmap__pin mockmap__pin--stop" style={{ left: `${(STOP.x / 320) * 100}%`, top: `${(STOP.y / 200) * 100}%` }} aria-hidden="true">
            ★
          </span>
          <span
            className="mockmap__bus"
            style={{ left: `${(s.x / 320) * 100}%`, top: `${(s.y / 200) * 100}%` }}
            aria-hidden="true"
            key={`m${tick}`}
          >
            <svg viewBox="0 0 24 24" width="18" height="18">
              <path fill="currentColor" d={BUS_PATH} />
            </svg>
          </span>

          <ul className="mockmap__legend">
            <li>
              <span className="mockmap__key mockmap__key--bus" aria-hidden="true" />
              Araç
            </li>
            <li>
              <span className="mockmap__key mockmap__key--stop" aria-hidden="true" />
              Durağınız
            </li>
            <li>
              <span className="mockmap__key mockmap__key--school" aria-hidden="true" />
              Okul
            </li>
          </ul>
        </div>

        <div className="locstrip">
          <div className="locstrip__row">
            <span className="badge badge--ok">
              <span className="live-dot" aria-hidden="true" /> Canlı
            </span>
            <b className="mono">
              Son konum:{" "}
              <span data-live="time" className={freshClass} key={`t${tick}`}>
                {s.t}
              </span>
            </b>
          </div>
          <div className="locstrip__row">
            <span>
              Güncellendi:{" "}
              <span data-live="ago" className={freshClass} key={`a${tick}`}>
                {step === 0 ? "14 sn önce" : "2 sn önce"}
              </span>
            </span>
            <span className="locstrip__link">Haritada aç ↗</span>
          </div>
        </div>
        <p className="phone__foot">Önizleme hızlandırılmıştır; uygulamada harita yaklaşık 15 saniyede bir yenilenir.</p>
      </div>
    </div>
  );
}
