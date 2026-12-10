/* ServisFlow veli landing prototipi — küçük, bağımlılıksız etkileşimler. */
(function () {
  "use strict";

  /* 1) Veli girişi bağlantısı: sahte form yok; çalışan yerel frontend'in mevcut /login akışına gider.
   *    Öncelik: ?frontend=http://localhost:PORT (yalnız localhost) → localhost:3000 veya localhost:3101
   *    (README'deki ikinci/temiz klon portu) hangisi yanıt verirse. Hiçbiri yoksa varsayılan 3000. */
  var DEFAULT_ORIGIN = "http://localhost:3000";
  var CANDIDATES = ["http://localhost:3000", "http://localhost:3101"];
  // .js-login → /login; data-app-path="/sifremi-unuttum" gibi bağlantılar da aynı yerel frontend'e gider.
  var loginLinks = Array.prototype.slice.call(document.querySelectorAll(".js-login, [data-app-path]"));

  function isLocalOrigin(value) {
    try {
      var u = new URL(value);
      return (u.protocol === "http:" || u.protocol === "https:") && (u.hostname === "localhost" || u.hostname === "127.0.0.1");
    } catch (e) {
      return false;
    }
  }
  function setLoginOrigin(origin) {
    loginLinks.forEach(function (a) { a.href = origin.replace(/\/$/, "") + (a.getAttribute("data-app-path") || "/login"); });
    document.documentElement.setAttribute("data-login-origin", origin);
  }
  function probe(origin) {
    // no-cors: yanıt opak döner ama sunucu ayaktaysa istek başarıyla sonuçlanır.
    var ctrl = "AbortController" in window ? new AbortController() : null;
    var timer = setTimeout(function () { if (ctrl) ctrl.abort(); }, 1500);
    return fetch(origin + "/login", { mode: "no-cors", cache: "no-store", signal: ctrl ? ctrl.signal : undefined })
      .then(function () { clearTimeout(timer); return origin; })
      .catch(function () { clearTimeout(timer); return null; });
  }

  var param = new URLSearchParams(location.search).get("frontend");
  if (param && isLocalOrigin(param)) {
    setLoginOrigin(new URL(param).origin);
  } else {
    setLoginOrigin(DEFAULT_ORIGIN);
    if (window.fetch) {
      Promise.all(CANDIDATES.map(probe)).then(function (results) {
        var found = results.filter(Boolean)[0];
        if (found) setLoginOrigin(found);
      });
    }
  }

  /* 2) Mobil menü: aç/kapat, Esc ile kapat ve odağı düğmeye döndür, bağlantı seçilince kapat. */
  var toggle = document.querySelector(".nav__toggle");
  var links = document.getElementById("nav-links");
  function setOpen(open, returnFocus) {
    toggle.setAttribute("aria-expanded", String(open));
    links.classList.toggle("is-open", open);
    if (!open && returnFocus) toggle.focus();
  }
  if (toggle && links) {
    toggle.addEventListener("click", function () { setOpen(toggle.getAttribute("aria-expanded") !== "true"); });
    links.addEventListener("click", function (e) { if (e.target.closest("a")) setOpen(false); });
    document.addEventListener("keydown", function (e) {
      if (e.key === "Escape" && toggle.getAttribute("aria-expanded") === "true") setOpen(false, true);
    });
    document.addEventListener("click", function (e) {
      if (toggle.getAttribute("aria-expanded") === "true" && !e.target.closest(".nav")) setOpen(false);
    });
    window.matchMedia("(min-width: 721px)").addEventListener("change", function (m) { if (m.matches) setOpen(false); });
  }

  /* 3) Bölüm bağlantıları: hedef bölüme kaydırıp klavye odağını da oraya taşı. */
  document.querySelectorAll('a[href^="#"]').forEach(function (a) {
    a.addEventListener("click", function () {
      var target = document.getElementById(a.getAttribute("href").slice(1));
      if (target && target.hasAttribute("tabindex")) setTimeout(function () { target.focus({ preventScroll: true }); }, 0);
    });
  });

  /* 4) Telefon önizlemesi: kayıtlar görünür alana girince bir kez sırayla belirir.
   *    prefers-reduced-motion etkinse CSS kayıtları baştan sabit ve görünür bırakır. */
  /* 5) Son konum örneği: görünür alana girince üç yenileme bir kez oynar (uygulamada ~15 sn; burada hızlandırılmış).
   *    Harita zemini kayar, işaret uygulamadaki gibi ortada kalır; saat ve "Güncellendi" metni yenilenir.
   *    Hareket azaltma etkinse HTML'deki son durum sabit kalır. */
  var demo = document.querySelector(".live-demo");
  var reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (demo && !reduce) {
    var map = demo.querySelector(".locpanel__map");
    var timeEl = demo.querySelector('[data-live="time"]');
    var agoEl = demo.querySelector('[data-live="ago"]');
    var steps = [
      { t: "07.49", x: 0, y: 0 },
      { t: "07.50", x: -34, y: 18 },
      { t: "07.51", x: -58, y: 44 }
    ];
    var apply = function (s, fresh) {
      map.style.transform = "translate(" + s.x + "px," + s.y + "px)";
      timeEl.textContent = s.t;
      agoEl.textContent = fresh ? "2 sn önce" : "14 sn önce";
      if (fresh) {
        [timeEl, agoEl].forEach(function (el) { el.classList.remove("is-fresh"); void el.offsetWidth; el.classList.add("is-fresh"); });
        demo.classList.remove("is-updating"); void demo.offsetWidth; demo.classList.add("is-updating");
      }
    };
    apply(steps[0], false);
    var runDemo = function () {
      steps.slice(1).forEach(function (s, i) { setTimeout(function () { apply(s, true); }, 900 + i * 1600); });
    };
    if ("IntersectionObserver" in window) {
      var io2 = new IntersectionObserver(function (entries) {
        if (entries.some(function (en) { return en.isIntersecting; })) { runDemo(); io2.disconnect(); }
      }, { threshold: 0.6 });
      io2.observe(demo);
    } else {
      runDemo();
    }
  }

  var phone = document.querySelector(".phone");
  if (phone) {
    var play = function () { phone.classList.add("is-played"); };
    if ("IntersectionObserver" in window) {
      var io = new IntersectionObserver(function (entries) {
        if (entries.some(function (en) { return en.isIntersecting; })) { play(); io.disconnect(); }
      }, { threshold: 0.5 });
      io.observe(phone);
    } else {
      play();
    }
  }
})();
