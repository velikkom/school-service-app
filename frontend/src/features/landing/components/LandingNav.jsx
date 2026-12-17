"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";

/**
 * Landing üst menüsü. Mobilde aç/kapat; Esc ile kapanır ve odak düğmeye döner, bağlantı seçilince ya da
 * menü dışına tıklanınca kapanır, masaüstü genişliğine geçince kapanır.
 */
export default function LandingNav() {
  const [open, setOpen] = useState(false);
  const navRef = useRef(null);
  const toggleRef = useRef(null);

  useEffect(() => {
    if (!open) return undefined;
    const onKey = (e) => {
      if (e.key === "Escape") {
        setOpen(false);
        toggleRef.current?.focus();
      }
    };
    const onClick = (e) => {
      if (navRef.current && !navRef.current.contains(e.target)) setOpen(false);
    };
    const mq = window.matchMedia?.("(min-width: 721px)");
    const onWide = (m) => m.matches && setOpen(false);
    document.addEventListener("keydown", onKey);
    document.addEventListener("click", onClick);
    mq?.addEventListener("change", onWide);
    return () => {
      document.removeEventListener("keydown", onKey);
      document.removeEventListener("click", onClick);
      mq?.removeEventListener("change", onWide);
    };
  }, [open]);

  return (
    <nav className="nav" aria-label="Ana menü" ref={navRef}>
      <button
        ref={toggleRef}
        className="nav__toggle"
        type="button"
        aria-expanded={open}
        aria-controls="nav-links"
        onClick={() => setOpen((v) => !v)}
      >
        <span className="nav__toggle-icon" aria-hidden="true" />
        Menü
      </button>
      <ul className={`nav__links${open ? " is-open" : ""}`} id="nav-links">
        <li>
          <a href="#nasil-calisir" onClick={() => setOpen(false)}>
            Nasıl çalışır?
          </a>
        </li>
        <li>
          <a href="#sss" onClick={() => setOpen(false)}>
            Sık sorulan sorular
          </a>
        </li>
        {/* Dar ekranda üst çubukta yer yok: "Kayıt ol" menünün içinde gösterilir. */}
        <li className="nav__links-register">
          <Link href="/kayit-talebi" onClick={() => setOpen(false)}>
            Kayıt ol
          </Link>
        </li>
      </ul>
      <Link className="btn btn--outline btn--sm nav__register" href="/kayit-talebi">
        Kayıt ol
      </Link>
      <Link className="btn btn--navy btn--sm" href="/login">
        Giriş
      </Link>
    </nav>
  );
}
