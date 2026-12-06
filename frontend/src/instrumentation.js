/**
 * Next.js sunucusu istek kabul etmeden önce bir kez çalışır (bkz. node_modules/next/dist/docs/
 * 01-app/03-api-reference/03-file-conventions/instrumentation.md). production'da BFF sırları eksik
 * veya örnek değerse süreç başlamaz (güvenlik denetimi K-1/O-2). `next build` sırasında sırlar
 * henüz verilmemiş olabileceği için build aşamasında kontrol yapılmaz.
 */
export async function register() {
  if (process.env.NEXT_RUNTIME !== "nodejs") return;
  if (process.env.NEXT_PHASE === "phase-production-build") return;
  const { assertServerSecrets } = await import("@/lib/auth/env");
  assertServerSecrets();
}
