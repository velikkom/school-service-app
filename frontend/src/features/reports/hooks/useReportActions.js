"use client";

import { useState } from "react";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { toastError, toastSuccess } from "@/components/feedback/feedback";
import { errorMessage } from "@/lib/http/apiError";
import { reportsService } from "@/features/reports/service/reportsService";

/** "Excel'e aktar": CSV indirir; hata/başarıyı toast ile bildirir. */
export function useCsvExport() {
  const [busy, setBusy] = useState(null);
  const run = async (kind, params) => {
    setBusy(kind);
    try {
      const name = await reportsService.exportCsv(kind, params);
      toastSuccess("Dosya indirildi", name);
    } catch (err) {
      toastError("Dosya indirilemedi", errorMessage(err, "Rapor dışa aktarılamadı."));
    } finally {
      setBusy(null);
    }
  };
  return { run, busy };
}

/** `?tab=` ile adreslenen sekme (trips'teki desenle aynı). Bilinmeyen değer varsayılana düşer. */
export function useReportTab(allowed, fallback) {
  const router = useRouter();
  const pathname = usePathname();
  const search = useSearchParams();
  const raw = search.get("tab");
  const tab = allowed.includes(raw) ? raw : fallback;
  const setTab = (next) => {
    const sp = new URLSearchParams(search.toString());
    sp.set("tab", next);
    router.replace(`${pathname}?${sp.toString()}`, { scroll: false });
  };
  return [tab, setTab];
}
