"use client";

import { usePathname, useRouter, useSearchParams } from "next/navigation";

/** `?tab=` ile adreslenen sekme (ödemeler/raporlar deseni). Bilinmeyen değer varsayılana düşer. */
export function useServicePlanTab(allowed, fallback) {
  const router = useRouter();
  const pathname = usePathname();
  const search = useSearchParams();
  const raw = search.get("tab");
  const tab = allowed.includes(raw) ? raw : fallback;
  const setTab = (next) => {
    const sp = new URLSearchParams(search.toString());
    if (next === fallback) sp.delete("tab");
    else sp.set("tab", next);
    const s = sp.toString();
    router.replace(s ? `${pathname}?${s}` : pathname, { scroll: false });
  };
  return [tab, setTab];
}
