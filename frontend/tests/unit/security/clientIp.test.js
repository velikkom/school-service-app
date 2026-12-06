// @vitest-environment node
// Güvenlik denetimi Y-2: istemci IP'si yalnızca güvenilen proxy zincirinden okunur, istemcinin yazdığı
// X-Forwarded-For değerleri yok sayılır; anahtar yoksa backend'e IP iddiası gönderilmez.
import { afterEach, describe, expect, it, vi } from "vitest";

const req = (xff) => new Request("http://localhost:3000/api/auth/login", { headers: xff ? { "x-forwarded-for": xff } : {} });

async function load(env) {
  vi.resetModules();
  for (const [k, v] of Object.entries(env)) vi.stubEnv(k, v);
  return import("@/lib/auth/clientIp");
}

afterEach(() => vi.unstubAllEnvs());

describe("clientIp", () => {
  it("normalizeIp yalnızca IP literal'lerini kabul eder", async () => {
    const { normalizeIp } = await load({});
    expect(normalizeIp("203.0.113.9")).toBe("203.0.113.9");
    expect(normalizeIp("::ffff:10.0.0.1")).toBe("10.0.0.1");
    expect(normalizeIp("2001:DB8::1")).toBe("2001:db8::1");
    expect(normalizeIp("evil.example")).toBeNull();
    expect(normalizeIp("1.2.3.4; drop")).toBeNull();
    expect(normalizeIp("999.1.1.1")).toBeNull();
  });

  it("TRUSTED_PROXY_HOPS=0 iken en sağdaki (Next'in eklediği) adresi kullanır", async () => {
    const { clientIpFromRequest } = await load({ TRUSTED_PROXY_HOPS: "0" });
    expect(clientIpFromRequest(req("1.1.1.1, 2.2.2.2, 198.51.100.4"))).toBe("198.51.100.4");
  });

  it("TRUSTED_PROXY_HOPS=2 iken sağdan ikinci adresi kullanır", async () => {
    const { clientIpFromRequest } = await load({ TRUSTED_PROXY_HOPS: "2" });
    expect(clientIpFromRequest(req("6.6.6.6, 198.51.100.4, 10.0.0.2"))).toBe("198.51.100.4");
  });

  it("INTERNAL_SERVICE_KEY yoksa güvenilir IP başlığı eklenmez", async () => {
    const { trustedClientIpHeaders } = await load({ INTERNAL_SERVICE_KEY: "" });
    expect(trustedClientIpHeaders(req("198.51.100.4"))).toEqual({});
  });

  it("anahtar varsa IP, anahtarla birlikte iletilir", async () => {
    const { trustedClientIpHeaders } = await load({ INTERNAL_SERVICE_KEY: "k".repeat(8) + "unit-test-0123456789abcdef" });
    const headers = trustedClientIpHeaders(req("198.51.100.4"));
    expect(headers["X-SSP-Client-IP"]).toBe("198.51.100.4");
    expect(headers["X-Internal-Service-Key"]).toBeTruthy();
  });
});
