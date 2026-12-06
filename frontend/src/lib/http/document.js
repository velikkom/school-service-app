import { ApiError } from "@/lib/http/apiError";

/**
 * Makbuz/ekstre gibi HTML belgeleri (API §27) BFF'ten alır. Backend `attachment` döndürdüğü için
 * doğrudan bağlantı indirir; "Aç / yazdır" için içerik blob olarak alınıp aynı origin'de açılır.
 * @param {string} path "/payments/12/receipt"
 * @returns {Promise<{ html: string, filename: string }>}
 */
export async function fetchHtmlDocument(path) {
  const res = await fetch(`/api${path}`, { credentials: "same-origin", cache: "no-store" });
  if (!res.ok) {
    let data = null;
    try {
      data = await res.json();
    } catch {
      data = null;
    }
    throw new ApiError(data ?? { status: res.status, error: "UNKNOWN_ERROR", message: "Belge açılamadı.", path });
  }
  const html = await res.text();
  const cd = res.headers.get("content-disposition") || "";
  const m = /filename="?([^";]+)"?/i.exec(cd);
  return { html, filename: m ? m[1] : "belge.html" };
}

// Blob belge uygulamanın origin'inde açılır ve sayfanın CSP'sini devralır; belgeye ayrıca betikleri,
// dış kaynakları ve formları tamamen yasaklayan bir CSP eklenir (güvenlik denetimi O-5, savunma derinliği).
const DOCUMENT_CSP = "default-src 'none'; style-src 'unsafe-inline'; img-src data:; form-action 'none'; base-uri 'none'";

export function withDocumentCsp(html) {
  const meta = `<meta http-equiv="Content-Security-Policy" content="${DOCUMENT_CSP}">`;
  const headOpen = /<head[^>]*>/i.exec(html);
  if (headOpen) return html.slice(0, headOpen.index + headOpen[0].length) + meta + html.slice(headOpen.index + headOpen[0].length);
  return meta + html;
}

/** Belgeyi yeni sekmede açar (yazdırma tarayıcıdan). Açılır pencere engellenirse indirir. */
export async function openHtmlDocument(path) {
  const win = window.open("", "_blank");
  const { html, filename } = await fetchHtmlDocument(path);
  const url = URL.createObjectURL(new Blob([withDocumentCsp(html)], { type: "text/html;charset=utf-8" }));
  if (win) {
    win.location.href = url;
  } else {
    const a = document.createElement("a");
    a.href = url;
    a.download = filename;
    a.click();
  }
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}
