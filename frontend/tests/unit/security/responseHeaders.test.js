// @vitest-environment node
// Güvenlik denetimi O-5 / S-3: BFF yanıtları önbelleğe alınmaz; makbuz/ekstre HTML'i betik çalıştıramaz,
// çerçevelenemez; Content-Disposition korunur. next.config güvenlik başlıklarını tanımlar.
import { describe, expect, it } from "vitest";
import { passthrough } from "@/lib/auth/proxyHandler";
import { withDocumentCsp } from "@/lib/http/document";
import nextConfig from "../../../next.config.mjs";

describe("passthrough başlıkları", () => {
  it("JSON yanıtında no-store ve nosniff ekler", async () => {
    const res = await passthrough(new Response('{"ok":true}', { status: 200, headers: { "content-type": "application/json", "cache-control": "public, max-age=600" } }));
    expect(res.headers.get("cache-control")).toBe("no-store, max-age=0");
    expect(res.headers.get("x-content-type-options")).toBe("nosniff");
    expect(res.headers.get("content-security-policy")).toBeNull();
  });

  it("makbuz HTML'inde sandbox CSP ve indirme adı korunur", async () => {
    const res = await passthrough(
      new Response("<html><body>Makbuz</body></html>", {
        status: 200,
        headers: { "content-type": "text/html;charset=UTF-8", "content-disposition": 'attachment; filename="makbuz-12.html"' },
      })
    );
    const csp = res.headers.get("content-security-policy");
    expect(csp).toContain("default-src 'none'");
    expect(csp).toContain("frame-ancestors 'none'");
    expect(csp).toContain("sandbox");
    expect(res.headers.get("content-disposition")).toBe('attachment; filename="makbuz-12.html"');
    expect(await res.text()).toContain("Makbuz");
  });

  it("CSV gövdesi bayt bayt iletilir, UTF-8 BOM korunur (§31)", async () => {
    const csv = new Uint8Array([0xef, 0xbb, 0xbf, ...new TextEncoder().encode("Öğrenci ID;Ad\r\n")]);
    const res = await passthrough(
      new Response(csv, { status: 200, headers: { "content-type": "text/csv;charset=UTF-8", "content-disposition": 'attachment; filename="rapor-devam.csv"' } }),
    );
    const out = new Uint8Array(await res.arrayBuffer());
    expect([...out]).toEqual([...csv]);
    expect(res.headers.get("content-disposition")).toContain("rapor-devam.csv");
  });

  it("204 yanıtı gövdesiz iletilir", async () => {
    const res = await passthrough(new Response(null, { status: 204 }));
    expect(res.status).toBe(204);
    expect(res.headers.get("cache-control")).toBe("no-store, max-age=0");
  });
});

describe("withDocumentCsp", () => {
  it("CSP meta etiketini <head> içine, içerikten önce ekler", () => {
    const out = withDocumentCsp('<html><head><title>Ekstre</title></head><body><script>alert(1)</script></body></html>');
    expect(out.indexOf('http-equiv="Content-Security-Policy"')).toBeLessThan(out.indexOf("<title>"));
    expect(out).toContain("default-src 'none'");
  });

  it("<head> yoksa belgenin başına ekler", () => {
    expect(withDocumentCsp("<p>x</p>").startsWith("<meta http-equiv")).toBe(true);
  });
});

describe("next.config güvenlik başlıkları", () => {
  it("tüm sayfalara çerçeveleme ve tür koklama koruması, /api'ye no-store uygular", async () => {
    const rules = await nextConfig.headers();
    const all = rules.find((r) => r.source === "/:path*").headers;
    const get = (k) => all.find((h) => h.key.toLowerCase() === k)?.value;
    expect(get("content-security-policy")).toContain("frame-ancestors 'none'");
    expect(get("x-frame-options")).toBe("DENY");
    expect(get("x-content-type-options")).toBe("nosniff");
    const api = rules.find((r) => r.source === "/api/:path*").headers;
    expect(api.find((h) => h.key === "Cache-Control").value).toContain("no-store");
  });
});
