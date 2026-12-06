import { INTERNAL_SERVICE_KEY, TRUSTED_PROXY_HOPS } from "@/lib/auth/env";

const IPV4 = /^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)){3}$/;
const IPV6 = /^[0-9a-fA-F:.]{2,45}$/;

/** Yalnızca IP literal'i kabul eder; "::ffff:1.2.3.4" gibi IPv4-mapped adresleri IPv4'e indirger. */
export function normalizeIp(value) {
  if (!value || typeof value !== "string") return null;
  let v = value.trim();
  if (v.startsWith("[") && v.includes("]")) v = v.slice(1, v.indexOf("]"));
  if (v.toLowerCase().startsWith("::ffff:") && IPV4.test(v.slice(7))) v = v.slice(7);
  if (IPV4.test(v)) return v;
  if (v.includes(":") && IPV6.test(v)) return v.toLowerCase();
  return null;
}

/**
 * Tarayıcının gerçek IP'si (güvenlik denetimi Y-2). Next.js, gelen istekte `x-forwarded-for` yoksa onu
 * TCP soket adresiyle doldurur; varsa olduğu gibi bırakır. Bu yüzden zincirin SAĞINDAN, güvenilen
 * proxy sayısı kadar içeri sayılır:
 * - TRUSTED_PROXY_HOPS=0 (yerel geliştirme, Next doğrudan erişilir): en sağdaki değer.
 * - TRUSTED_PROXY_HOPS=N (önünde N ters proxy var): sağdan N. değer — proxy'lerin eklediği girdiler
 *   istemcinin kendi yazdığı (sahte) değerlerin sağında kalır.
 * Üretimde Next bir ters proxy arkasında, yalnızca o proxy'den erişilebilir şekilde çalıştırılmalıdır
 * (bkz. docs/SECURITY.md "Hız sınırlama").
 */
export function clientIpFromRequest(request) {
  const header = request?.headers?.get?.("x-forwarded-for");
  if (!header) return null;
  const chain = header.split(",").map((s) => s.trim()).filter(Boolean);
  if (!chain.length) return null;
  const hops = Math.max(TRUSTED_PROXY_HOPS, 1);
  const index = chain.length - hops;
  return normalizeIp(chain[index < 0 ? 0 : index]);
}

/**
 * Backend'in istemci IP'sini kabul etmesi için gereken başlıklar. Backend `X-SSP-Client-IP` değerini
 * YALNIZCA geçerli `X-Internal-Service-Key` ile birlikte kabul eder; anahtar yoksa hiçbir şey eklenmez
 * (backend bağlantı adresini kullanır).
 */
export function trustedClientIpHeaders(request) {
  if (!INTERNAL_SERVICE_KEY) return {};
  const ip = clientIpFromRequest(request);
  if (!ip) return {};
  return { "X-Internal-Service-Key": INTERNAL_SERVICE_KEY, "X-SSP-Client-IP": ip };
}
