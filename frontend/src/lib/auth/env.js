import crypto from "node:crypto";

// Sunucu tarafı ortam değişkenleri (BFF). Bu dosya sadece route handler/middleware içinde kullanılır.
// Tarayıcıya hiçbir secret sızdırılmaz.

export const BACKEND_INTERNAL_URL =
  process.env.BACKEND_INTERNAL_URL || "http://localhost:8080";

export const JWT_ACCESS_TOKEN_TTL_MINUTES = Number(
  process.env.JWT_ACCESS_TOKEN_TTL_MINUTES || 15
);

export const JWT_REFRESH_TOKEN_TTL_DAYS = Number(
  process.env.JWT_REFRESH_TOKEN_TTL_DAYS || 1
);

export const IS_PRODUCTION = process.env.NODE_ENV === "production";

// Repoda yayımlanmış örnek değerlerin bilinen parçaları (küçük harf). Bu değerlerle imzalanan çerezler
// herkes tarafından üretilebileceği için hiçbir ortamda kabul edilmez (güvenlik denetimi O-2).
const PLACEHOLDER_MARKERS = ["replace_with", "replace-with", "change-me", "changeme", "dev-only-insecure", "placeholder"];
const MIN_SECRET_LENGTH = 32;

function secretProblem(name, value) {
  if (!value || !value.trim()) return `${name} tanımlı değil`;
  const lower = value.toLowerCase();
  if (PLACEHOLDER_MARKERS.some((m) => lower.includes(m))) return `${name} örnek/yer tutucu bir değer içeriyor`;
  if (value.length < MIN_SECRET_LENGTH) return `${name} en az ${MIN_SECRET_LENGTH} karakter olmalıdır`;
  if (new Set(value).size < 12) return `${name} düşük entropili görünüyor`;
  return null;
}

let ephemeralDevSecret = null;

/**
 * Çift-gönderim CSRF token'ını ve OAuth state/bağlama çerezlerini imzalayan sunucu-taraf sır.
 * Koda gömülü bir geri dönüş değeri YOKTUR:
 * - production: sır yoksa/geçersizse hata fırlatılır (ayrıca instrumentation.js açılışta durdurur);
 * - development/test: sır yoksa süreç başına RASTGELE, tahmin edilemez bir değer üretilir (yeniden
 *   başlatmada oturumların CSRF token'ları geçersiz olur; kalıcı oturum için .env.local doldurulmalı).
 */
export function getBffCookieSecret() {
  const value = process.env.BFF_COOKIE_SECRET;
  const problem = secretProblem("BFF_COOKIE_SECRET", value);
  if (!problem) return value;
  if (IS_PRODUCTION || (value && value.trim())) {
    // Tanımlı ama zayıf bir değer geliştirmede de kabul edilmez; yalnızca HİÇ tanımlanmamışsa geçici sır üretilir.
    throw new Error(`${problem}. Rastgele bir değer üretin (bkz. README "Sırları üretme").`);
  }
  if (!ephemeralDevSecret) {
    ephemeralDevSecret = crypto.randomUUID() + crypto.randomUUID();
    console.warn("[bff] BFF_COOKIE_SECRET tanımlı değil; bu geliştirme süreci için geçici rastgele bir sır üretildi.");
  }
  return ephemeralDevSecret;
}

/**
 * Sunucu açılışında (src/instrumentation.js) çağrılır. production'da eksik/zayıf sır varsa süreç
 * istek kabul etmeden durur. Değerler hiçbir zaman mesaja yazılmaz.
 */
export function assertServerSecrets() {
  const problems = [];
  const cookieProblem = secretProblem("BFF_COOKIE_SECRET", process.env.BFF_COOKIE_SECRET);
  if (cookieProblem && (IS_PRODUCTION || process.env.BFF_COOKIE_SECRET)) problems.push(cookieProblem);
  // INTERNAL_SERVICE_KEY production'da zorunludur: BFF istemci IP'sini backend'e bu anahtarla
  // kanıtlayarak iletir (hız sınırlama, güvenlik denetimi Y-2) ve sosyal giriş bu anahtara dayanır.
  const internal = process.env.INTERNAL_SERVICE_KEY;
  const internalProblem = secretProblem("INTERNAL_SERVICE_KEY", internal);
  if (internalProblem && (IS_PRODUCTION || internal)) problems.push(internalProblem);
  if (problems.length) {
    throw new Error(`BFF güvenli yapılandırma olmadan başlatılamaz: ${problems.join("; ")}.`);
  }
}

// Sosyal giriş (OAuth2) callback adreslerinin temel yolu — bkz. @/lib/oauthProviders,
// docs/SECURITY.md "Sosyal giriş". Sağlayıcı konsolunda TANIMLI redirect URI ile eşleşmelidir.
export const OAUTH_REDIRECT_BASE_URL =
  process.env.OAUTH_REDIRECT_BASE_URL || "http://localhost:3000";

// Backend'in SADECE BFF'ten (server-to-server) kabul ettiği POST /api/auth/social-login
// çağrısını imzalayan paylaşılan sır — bkz. docs/SECURITY.md "Sosyal giriş". Backend'deki
// app.security.internal-service-key İLE AYNI olmalıdır; boşsa backend bu uç noktayı HER ZAMAN
// reddeder (fail-closed), bu yüzden burada boş bırakılırsa sosyal giriş callback'i backend_error
// ile başarısız olur.
export const INTERNAL_SERVICE_KEY = process.env.INTERNAL_SERVICE_KEY || "";

// BFF'in önündeki güvenilen ters proxy sayısı (X-Forwarded-For zincirinde sağdan kaç adım içeri
// bakılacağı; bkz. lib/auth/clientIp.js). Geçersiz değer 0 kabul edilir.
const hops = Number.parseInt(process.env.TRUSTED_PROXY_HOPS ?? "0", 10);
export const TRUSTED_PROXY_HOPS = Number.isFinite(hops) && hops >= 0 && hops <= 5 ? hops : 0;
