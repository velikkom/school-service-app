// Güvenlik başlıkları (güvenlik denetimi O-5). Next.js inline betikleri nonce'suz kullandığı için
// script-src 'unsafe-inline' gerekir (bkz. node_modules/next/dist/docs/01-app/02-guides/
// content-security-policy.md "Without Nonces"); CSP yine de çerçeveleme, form hedefi, base-uri, eklenti
// ve bağlantı hedeflerini kısıtlar. HSTS ve upgrade-insecure-requests yalnızca HTTPS arkasında anlamlıdır.
const isDev = process.env.NODE_ENV === "development";
const httpsOnly = process.env.HTTPS_ONLY === "true";
const csp = [
  "default-src 'self'",
  `script-src 'self' 'unsafe-inline'${isDev ? " 'unsafe-eval'" : ""}`,
  "style-src 'self' 'unsafe-inline'",
  // Harita karoları (V22 güzergâh/canlı takip haritası, Leaflet + OpenStreetMap).
  "img-src 'self' blob: data: https://tile.openstreetmap.org",
  "font-src 'self' data:",
  // Adres formu il/ilçe verisini tarayıcıdan bu servisten okur (features/enrollment/service/addressLookupService.js).
  `connect-src 'self' https://api.turkiyeapi.dev${isDev ? " ws: wss:" : ""}`,
  "object-src 'none'",
  "base-uri 'self'",
  "form-action 'self'",
  "frame-ancestors 'none'",
  ...(httpsOnly ? ["upgrade-insecure-requests"] : []),
].join("; ");

const securityHeaders = [
  { key: "Content-Security-Policy", value: csp },
  { key: "X-Frame-Options", value: "DENY" },
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=(self), payment=(), usb=()" },
  { key: "Cross-Origin-Opener-Policy", value: "same-origin" },
  ...(httpsOnly || process.env.NODE_ENV === "production"
    ? [{ key: "Strict-Transport-Security", value: "max-age=31536000; includeSubDomains" }]
    : []),
];

/** @type {import('next').NextConfig} */
const nextConfig = {
  // Uygulama oturum çerezine bağlı, tamamen dinamik; deneysel önbellek özellikleri kapalı.
  reactStrictMode: true,
  poweredByHeader: false,
  // Sprint 3: izole E2E sunucusu (scripts/e2e.ps1) gunluk `next dev` ile ayni anda calisabilsin diye ayri
  // derleme klasoru kullanir. Ortam degiskeni yoksa Next.js varsayilani (.next) gecerlidir.
  ...(process.env.NEXT_DIST_DIR ? { distDir: process.env.NEXT_DIST_DIR } : {}),
  // Sprint 5: telefondan yerel ağ IP'si ile `next dev` açılabilsin (scripts/dev-https.ps1). Virgülle ayrılmış
  // ana makine adları; değişken yoksa Next.js varsayılanı geçerlidir.
  ...(process.env.DEV_ALLOWED_ORIGINS
    ? {
        allowedDevOrigins: process.env.DEV_ALLOWED_ORIGINS.split(",")
          .map((h) => h.trim())
          .filter(Boolean),
      }
    : {}),
  async headers() {
    return [
      { source: "/:path*", headers: securityHeaders },
      // BFF yanıtları kişisel veri içerir: hiçbir ara katmanda/tarayıcıda saklanmaz (route handler'lar da ayrıca ekler).
      { source: "/api/:path*", headers: [{ key: "Cache-Control", value: "no-store, max-age=0" }, { key: "Pragma", value: "no-cache" }] },
    ];
  },
  sassOptions: {
    // Ortak SCSS token'ları "@use 'tokens' as *;" ile her modülden erişilebilir.
    loadPaths: ["./src/styles"],
  },
};

export default nextConfig;
