// @vitest-environment node
// Güvenlik denetimi O-2: BFF_COOKIE_SECRET için koda gömülü geri dönüş değeri yoktur; production'da eksik
// veya örnek değerle sunucu başlamaz. Hata mesajları sırrın değerini içermez.
import { afterEach, describe, expect, it, vi } from "vitest";

const STRONG = "Zq8#unit-test-only-secret-value-9xK!2mW7pL";

async function load(env) {
  vi.resetModules();
  for (const [k, v] of Object.entries(env)) vi.stubEnv(k, v);
  return import("@/lib/auth/env");
}

afterEach(() => vi.unstubAllEnvs());

describe("BFF sırları", () => {
  it("production'da eksik BFF_COOKIE_SECRET reddedilir", async () => {
    const env = await load({ NODE_ENV: "production", BFF_COOKIE_SECRET: "", INTERNAL_SERVICE_KEY: STRONG });
    expect(() => env.getBffCookieSecret()).toThrow(/BFF_COOKIE_SECRET/);
    expect(() => env.assertServerSecrets()).toThrow(/BFF_COOKIE_SECRET tanımlı değil/);
  });

  it.each(["replace_with_long_random_string_for_cookie_signing", "dev-only-insecure-bff-secret-change-me", "short"])(
    "örnek/zayıf değer (%s) her ortamda reddedilir ve mesajda görünmez",
    async (value) => {
      for (const nodeEnv of ["production", "development"]) {
        const env = await load({ NODE_ENV: nodeEnv, BFF_COOKIE_SECRET: value });
        let message = "";
        try {
          env.getBffCookieSecret();
        } catch (e) {
          message = e.message;
        }
        expect(message).toMatch(/BFF_COOKIE_SECRET/);
        expect(message).not.toContain(value);
      }
    }
  );

  it("production'da INTERNAL_SERVICE_KEY zorunludur", async () => {
    const env = await load({ NODE_ENV: "production", BFF_COOKIE_SECRET: STRONG, INTERNAL_SERVICE_KEY: "" });
    expect(() => env.assertServerSecrets()).toThrow(/INTERNAL_SERVICE_KEY/);
  });

  it("geçerli sırlarla production yapılandırması kabul edilir", async () => {
    const env = await load({ NODE_ENV: "production", BFF_COOKIE_SECRET: STRONG, INTERNAL_SERVICE_KEY: STRONG + "2" });
    expect(() => env.assertServerSecrets()).not.toThrow();
    expect(env.getBffCookieSecret()).toBe(STRONG);
  });

  it("geliştirmede sır hiç tanımlı değilse süreç başına rastgele bir değer üretilir", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    const a = (await load({ NODE_ENV: "development", BFF_COOKIE_SECRET: "" })).getBffCookieSecret();
    const b = (await load({ NODE_ENV: "development", BFF_COOKIE_SECRET: "" })).getBffCookieSecret();
    expect(a.length).toBeGreaterThanOrEqual(32);
    expect(a).not.toBe(b);
    warn.mockRestore();
  });
});
