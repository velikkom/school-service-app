import { apiErrorResponse } from "@/lib/auth/serverApiError";
import { OAUTH_REDIRECT_BASE_URL } from "@/lib/auth/env";

/**
 * Oturum ÖNCESİ BFF POST uçları (login, şifremi unuttum, şifre sıfırlama, kayıt talebi, e-posta
 * doğrulama) için CSRF koruması (güvenlik denetimi O-1, "login CSRF"). Bu uçlarda henüz CSRF çerezi
 * olmadığından double-submit kullanılamaz; bunun yerine:
 *  1. Gövde `application/json` olmalı: HTML formu ve `text/plain` gibi "basit" çapraz kaynaklı
 *     istekler reddedilir (JSON, tarayıcıda CORS ön kontrolü gerektirir).
 *  2. Tarayıcı `Sec-Fetch-Site` gönderiyorsa yalnızca `same-origin` (ve kullanıcı eylemi `none`) kabul edilir.
 *  3. `Origin` gönderiliyorsa uygulamanın kendi origin'i (isteğin origin'i veya
 *     OAUTH_REDIRECT_BASE_URL / BFF_ALLOWED_ORIGINS) olmalıdır.
 * Origin ve Sec-Fetch-Site göndermeyen tarayıcı dışı istemciler (curl, sunucudan sunucuya) CSRF
 * aracı olamayacağı için engellenmez.
 *
 * @returns {Response|null} reddedilecekse 403 yanıtı (çerez içermez), aksi halde null
 */
export function rejectUntrustedPublicPost(request, path) {
  const contentType = (request.headers.get("content-type") || "").split(";")[0].trim().toLowerCase();
  if (contentType !== "application/json") {
    return forbidden(path, "İstek biçimi desteklenmiyor.");
  }
  const fetchSite = request.headers.get("sec-fetch-site");
  if (fetchSite && fetchSite !== "same-origin" && fetchSite !== "none") {
    return forbidden(path);
  }
  const origin = request.headers.get("origin");
  if (origin && !allowedOrigins(request).has(origin)) {
    return forbidden(path);
  }
  return null;
}

function allowedOrigins(request) {
  const set = new Set();
  try {
    set.add(new URL(request.url).origin);
  } catch {
    // yoksay
  }
  for (const value of [OAUTH_REDIRECT_BASE_URL, ...(process.env.BFF_ALLOWED_ORIGINS || "").split(",")]) {
    try {
      if (value && value.trim()) set.add(new URL(value.trim()).origin);
    } catch {
      // geçersiz yapılandırma değeri yok sayılır
    }
  }
  return set;
}

function forbidden(path, message = "Bu istek uygulamanın kendi sayfalarından gönderilmelidir.") {
  return apiErrorResponse({ status: 403, error: "CSRF_ORIGIN_INVALID", message, path });
}
