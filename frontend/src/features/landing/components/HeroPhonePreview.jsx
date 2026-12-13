"use client";

import { useEffect, useRef, useState } from "react";

/**
 * İlk ekrandaki telefon önizlemesi (örnek "Bugünkü Servis" kartı). Görünür alana girince biniş ve iniş kayıtları
 * bir kez sırayla belirir. Gizleme/animasyon yalnızca CSS'te `scripting: enabled` ve hareket azaltma kapalıyken
 * uygulanır; aksi halde kayıtlar baştan görünür.
 */
export default function HeroPhonePreview() {
  const ref = useRef(null);
  const [played, setPlayed] = useState(false);

  useEffect(() => {
    const el = ref.current;
    if (!el || !("IntersectionObserver" in window)) {
      setPlayed(true);
      return undefined;
    }
    const io = new IntersectionObserver(
      (entries) => {
        if (entries.some((en) => en.isIntersecting)) {
          setPlayed(true);
          io.disconnect();
        }
      },
      { threshold: 0.5 },
    );
    io.observe(el);
    return () => io.disconnect();
  }, []);

  return (
    <div ref={ref} className={`phone${played ? " is-played" : ""}`} role="group" aria-labelledby="phone-etiket">
      <div className="phone__notch" aria-hidden="true" />
      <div className="phone__screen">
        <p className="sample-tag" id="phone-etiket">
          Örnek servis kaydı
        </p>
        <div className="phone__head">
          <span className="phone__title">Bugünkü Servis</span>
          <span className="phone__date">Pazartesi</span>
        </div>
        <div className="trip">
          <div className="trip__top">
            <span className="chip chip--muted">
              <svg aria-hidden="true" viewBox="0 0 24 24" width="14" height="14">
                <circle cx="12" cy="12" r="4" fill="currentColor" />
                <path
                  stroke="currentColor"
                  strokeWidth="2"
                  strokeLinecap="round"
                  d="M12 2v2m0 16v2M2 12h2m16 0h2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"
                />
              </svg>
              Gidiş (sabah)
            </span>
          </div>
          <div className="trip__stop">
            <svg aria-hidden="true" viewBox="0 0 24 24" width="16" height="16">
              <path
                fill="currentColor"
                d="M12 2a7 7 0 0 0-7 7c0 5 7 13 7 13s7-8 7-13a7 7 0 0 0-7-7Zm0 9.5A2.5 2.5 0 1 1 12 6.5a2.5 2.5 0 0 1 0 5Z"
              />
            </svg>
            <span>
              <b>Durağınız</b> · durakta planlanan saat <span className="mono">07:40</span>
            </span>
          </div>
        </div>

        <ol className="records" aria-label="Örnek biniş ve iniş kayıtları">
          <li className="record record--board">
            <span className="record__icon" aria-hidden="true">
              <svg viewBox="0 0 24 24" width="16" height="16">
                <path
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.4"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  d="M12 19V5m-6 6 6-6 6 6"
                />
              </svg>
            </span>
            <span className="record__text">
              <span className="mono">07:42</span> · <span className="nobr">Servise bindi</span>
            </span>
            <span className="badge badge--ok">Bindi</span>
          </li>
          <li className="record record--drop">
            <span className="record__icon" aria-hidden="true">
              <svg viewBox="0 0 24 24" width="16" height="16">
                <path
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2.4"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  d="M12 5v14m-6-6 6 6 6-6"
                />
              </svg>
            </span>
            <span className="record__text">
              <span className="mono">08:06</span> · <span className="nobr">Okulda indi</span>
            </span>
            <span className="badge badge--info">İndi</span>
          </li>
        </ol>
        <p className="phone__foot">
          Saatli kayıtlar <b>Yoklama Geçmişi</b> ekranında da listelenir.
        </p>
      </div>
    </div>
  );
}
