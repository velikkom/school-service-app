import ProtectedShell from "@/components/layout/ProtectedShell";

// S-3: oturum gerektiren sayfalar statik prerender edilmez; Next.js bu durumda HTML yanıtına
// `Cache-Control: private, no-cache, no-store, max-age=0, must-revalidate` yazar (paylaşılan önbellekte tutulmaz).
export const dynamic = "force-dynamic";

/** Oturum gerektiren tüm sayfalar: rol kabuğu + doğrudan URL erişim kontrolü. */
export default function ProtectedLayout({ children }) {
  return <ProtectedShell>{children}</ProtectedShell>;
}
