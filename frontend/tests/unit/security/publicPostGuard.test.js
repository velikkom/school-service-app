// @vitest-environment node
// Güvenlik denetimi O-1 (login CSRF): oturum öncesi POST uçları yalnızca uygulamanın kendi sayfalarından
// gelen JSON isteklerini kabul eder; reddedilen girişte çerez yazılmaz ve backend çağrılmaz.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const URL_BASE = "http://localhost:3000";

function post(path, { contentType = "application/json", origin, fetchSite, xff, body = '{"email":"a@example.test","password":"x"}' } = {}) {
  const headers = new Headers();
  if (contentType) headers.set("content-type", contentType);
  if (origin) headers.set("origin", origin);
  if (fetchSite) headers.set("sec-fetch-site", fetchSite);
  if (xff) headers.set("x-forwarded-for", xff);
  return new Request(URL_BASE + path, { method: "POST", headers, body });
}

describe("rejectUntrustedPublicPost", () => {
  let guard;
  beforeEach(async () => {
    vi.resetModules();
    vi.stubEnv("OAUTH_REDIRECT_BASE_URL", URL_BASE);
    vi.stubEnv("BFF_ALLOWED_ORIGINS", "");
    ({ rejectUntrustedPublicPost: guard } = await import("@/lib/auth/publicPostGuard"));
  });
  afterEach(() => vi.unstubAllEnvs());

  it("aynı origin'den JSON isteğini kabul eder", () => {
    expect(guard(post("/api/auth/login", { origin: URL_BASE, fetchSite: "same-origin" }), "/api/auth/login")).toBeNull();
  });

  it("Origin/Sec-Fetch-Site göndermeyen tarayıcı dışı istemciyi engellemez", () => {
    expect(guard(post("/api/auth/login"), "/api/auth/login")).toBeNull();
  });

  it.each([
    ["form gönderimi", { contentType: "application/x-www-form-urlencoded", origin: URL_BASE }],
    ["text/plain basit istek", { contentType: "text/plain", origin: URL_BASE }],
    ["başka origin", { origin: "https://evil.example" }],
    ["cross-site fetch", { fetchSite: "cross-site" }],
    ["same-site alt alan", { fetchSite: "same-site" }],
  ])("%s 403 CSRF_ORIGIN_INVALID ile reddedilir", async (_label, opts) => {
    const res = guard(post("/api/auth/login", opts), "/api/auth/login");
    expect(res.status).toBe(403);
    expect((await res.json()).error).toBe("CSRF_ORIGIN_INVALID");
    expect(res.headers.get("set-cookie")).toBeNull();
  });

  it("BFF_ALLOWED_ORIGINS ile ek origin tanımlanabilir", async () => {
    vi.resetModules();
    vi.stubEnv("BFF_ALLOWED_ORIGINS", "https://app.example.test");
    const { rejectUntrustedPublicPost } = await import("@/lib/auth/publicPostGuard");
    expect(rejectUntrustedPublicPost(post("/api/auth/login", { origin: "https://app.example.test" }), "/x")).toBeNull();
  });
});

describe("POST /api/auth/login (BFF)", () => {
  let fetchMock;
  beforeEach(() => {
    vi.resetModules();
    vi.stubEnv("OAUTH_REDIRECT_BASE_URL", URL_BASE);
    vi.stubEnv("INTERNAL_SERVICE_KEY", "unit-test-internal-key-0123456789abcdefXYZ");
    vi.stubEnv("TRUSTED_PROXY_HOPS", "0");
    fetchMock = vi.fn(async () =>
      new Response(JSON.stringify({ accessToken: "a.b.c", refreshToken: "r", user: { id: 1, role: "ADMIN" } }), {
        status: 200,
        headers: { "content-type": "application/json" },
      })
    );
    vi.stubGlobal("fetch", fetchMock);
  });
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
  });

  it("başka origin'den gelen girişte backend çağrılmaz ve çerez yazılmaz", async () => {
    const { POST } = await import("@/app/api/auth/login/route");
    const res = await POST(post("/api/auth/login", { origin: "https://evil.example", fetchSite: "cross-site" }));
    expect(res.status).toBe(403);
    expect(res.headers.get("set-cookie")).toBeNull();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("geçerli girişte istemci IP'sini iç anahtarla kanıtlayarak iletir ve çerez yazar", async () => {
    const { POST } = await import("@/app/api/auth/login/route");
    const res = await POST(post("/api/auth/login", { origin: URL_BASE, fetchSite: "same-origin", xff: "6.6.6.6, 203.0.113.7" }));
    expect(res.status).toBe(200);
    expect(res.headers.get("set-cookie")).toContain("ssp_at=");
    const [, init] = fetchMock.mock.calls[0];
    // İstemcinin yazdığı sahte "6.6.6.6" değil, Next'in eklediği en sağdaki adres iletilir.
    expect(init.headers["X-SSP-Client-IP"]).toBe("203.0.113.7");
    expect(init.headers["X-Internal-Service-Key"]).toBeTruthy();
    const body = await res.json();
    expect(body).toEqual({ user: { id: 1, role: "ADMIN" } });
  });
});
