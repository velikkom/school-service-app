import { http } from "@/lib/http/client";
import { downloadFile } from "@/lib/http/download";
import { todayISO } from "@/lib/formatting/date";
import {
  DEBTOR_REMINDERS_PATH,
  buildDebtorsPath,
  chunkIds,
  debtorsCsvFallbackName,
  mergeReminderResults,
  normalizeDebtors,
} from "@/features/payments/lib/debtors";

/** Borçlu veliler ve elle ödeme hatırlatması (API §32) — sadece ADMIN. Yanıtlar `lib/debtors` ile normalize edilir. */
export const debtorsService = {
  list: async (params) => normalizeDebtors(await http.get(buildDebtorsPath(params))),
  /** 200'den fazla öğrenci seçilirse parçalara bölünür; sonuçlar birleştirilir. */
  remind: async (studentIds) => {
    const results = [];
    for (const chunk of chunkIds(studentIds.map(Number))) {
      results.push(await http.post(DEBTOR_REMINDERS_PATH, { studentIds: chunk }));
    }
    return mergeReminderResults(results);
  },
  /** Aynı uç `format=csv` ile; tarayıcı indirmesini başlatır, hata `ApiError` olarak fırlar. */
  exportCsv: (params) => downloadFile(buildDebtorsPath(params, "csv"), debtorsCsvFallbackName(todayISO())),
};
